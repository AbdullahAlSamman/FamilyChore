package org.aals.family.chore.reward

import co.touchlab.kermit.Logger
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import org.aals.family.chore.auth.AUTH_BEARER
import org.aals.family.chore.auth.CallerPrincipal
import org.aals.family.chore.auth.requireParent
import org.aals.family.chore.auth.requireSession
import org.aals.family.chore.chore.sync.ChoreSessionManager
import org.aals.family.chore.core.data.mapper.toDto
import org.aals.family.chore.core.data.remote.dto.AskForRewardRequest
import org.aals.family.chore.core.data.remote.dto.CloseRewardRequest
import org.aals.family.chore.core.data.remote.dto.CreateRewardRequest
import org.aals.family.chore.core.data.remote.dto.ErrorResponse
import org.aals.family.chore.core.data.remote.dto.NOT_ENOUGH_POINTS
import org.aals.family.chore.core.data.remote.dto.RewardValuesDto
import org.aals.family.chore.core.data.remote.dto.RewardsResponse
import org.aals.family.chore.core.data.remote.dto.UpdateRewardRequest
import org.aals.family.chore.core.data.remote.dto.ValidationErrorDto
import org.aals.family.chore.core.domain.model.Reward
import org.aals.family.chore.core.domain.model.RewardRequestStatus
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.validation.ChoreValidator
import org.aals.family.chore.core.domain.validation.RewardValidator
import org.aals.family.chore.domain.repository.AddRewardResult
import org.aals.family.chore.domain.repository.AskForRewardResult
import org.aals.family.chore.domain.repository.CloseRequestResult
import org.aals.family.chore.domain.repository.RewardAsk
import org.aals.family.chore.domain.repository.RewardRepository
import org.aals.family.chore.domain.repository.RewardValues
import org.aals.family.chore.domain.repository.UpdateRewardResult
import org.aals.family.chore.validation.validateIdFields
import org.aals.family.chore.validation.validateRewardRequestId

/** The family's rewards, which parents manage, and the requests of its children. */
fun Route.rewardRoutes(
    rewardRepository: RewardRepository,
    sessionManager: ChoreSessionManager,
    clock: () -> Long = System::currentTimeMillis,
) = authenticate(AUTH_BEARER) {
    route("/family/{familyId}/rewards") {
        get {
            val familyId = call.parameters["familyId"] ?: return@get call.respond(HttpStatusCode.BadRequest)
            val caller = call.requireSession(familyId) ?: return@get
            // A child sees every reward but only their own requests.
            val requests = rewardRepository.getRequests(familyId, userId = caller.userId.takeIf { caller.role != UserRole.PARENT })
            call.respond(RewardsResponse(rewardRepository.getRewards(familyId).map { it.toDto() }, requests.map { it.toDto() }))
        }

        post {
            val familyId = call.parameters["familyId"] ?: return@post call.respond(HttpStatusCode.BadRequest)
            val caller = call.requireParent(familyId) ?: return@post
            val request = call.receive<CreateRewardRequest>()
            val errors = validateIdFields(mapOf("id" to request.id)) + validateReward(request.values)
            if (errors.isNotEmpty()) return@post call.respondInvalid(familyId, errors)
            val values = request.values.toRewardValues()
            val reward = Reward(request.id, familyId, values.title, values.description, values.pointCost, values.iconName, clock())
            when (val result = rewardRepository.addReward(reward, caller.userId)) {
                is AddRewardResult.Created -> {
                    sessionManager.broadcastRewardsChange(familyId)
                    call.respond(HttpStatusCode.Created, result.reward.toDto())
                }
                is AddRewardResult.AlreadyAdded -> call.respond(result.reward.toDto())
                AddRewardResult.Removed -> call.respond(HttpStatusCode.NotFound, ErrorResponse("Reward was removed"))
                AddRewardResult.IdInUse -> call.respond(HttpStatusCode.Conflict, ErrorResponse("Reward id already in use"))
            }
        }

        patch("/{rewardId}") {
            val familyId = call.parameters["familyId"] ?: return@patch call.respond(HttpStatusCode.BadRequest)
            val rewardId = call.parameters["rewardId"] ?: return@patch call.respond(HttpStatusCode.BadRequest)
            val caller = call.requireParent(familyId) ?: return@patch
            val request = call.receive<UpdateRewardRequest>()
            val errors = validateReward(request.values)
            if (errors.isNotEmpty()) return@patch call.respondInvalid(familyId, errors)
            val new = request.values.toRewardValues()
            val seen = request.seen.run { RewardValues(title, description, pointCost, iconName) }
            when (val result = rewardRepository.updateReward(familyId, rewardId, new, seen, caller.userId)) {
                is UpdateRewardResult.Updated -> {
                    sessionManager.broadcastRewardsChange(familyId)
                    call.respond(result.reward.toDto())
                }
                UpdateRewardResult.ChangedMeanwhile ->
                    call.respond(HttpStatusCode.Conflict, ErrorResponse("Reward was changed meanwhile"))
                UpdateRewardResult.NotFound -> call.respond(HttpStatusCode.NotFound, ErrorResponse("Reward not found"))
            }
        }

        delete("/{rewardId}") {
            val familyId = call.parameters["familyId"] ?: return@delete call.respond(HttpStatusCode.BadRequest)
            val rewardId = call.parameters["rewardId"] ?: return@delete call.respond(HttpStatusCode.BadRequest)
            val caller = call.requireParent(familyId) ?: return@delete
            if (!rewardRepository.removeReward(familyId, rewardId, caller.userId)) {
                return@delete call.respond(HttpStatusCode.NotFound, ErrorResponse("Reward not found"))
            }
            sessionManager.broadcastRewardsChange(familyId)
            call.respond(HttpStatusCode.NoContent)
        }
    }

    route("/family/{familyId}/reward-requests") {
        post {
            val familyId = call.parameters["familyId"] ?: return@post call.respond(HttpStatusCode.BadRequest)
            val caller = call.requireChild(familyId) ?: return@post
            val request = call.receive<AskForRewardRequest>()
            val errors = validateRewardRequestId(request.id) + validateIdFields(mapOf("rewardId" to request.rewardId))
            if (errors.isNotEmpty()) return@post call.respondInvalid(familyId, errors)
            val ask = RewardAsk(request.id, familyId, request.rewardId, caller.userId, request.seenPointCost, clock())
            when (val result = rewardRepository.askForReward(ask)) {
                is AskForRewardResult.Created -> {
                    sessionManager.broadcastRewardsChange(familyId)
                    call.respond(HttpStatusCode.Created, result.request.toDto())
                }
                is AskForRewardResult.AlreadyAsked -> call.respond(result.request.toDto())
                AskForRewardResult.NoSuchReward -> call.respond(HttpStatusCode.NotFound, ErrorResponse("Reward not found"))
                AskForRewardResult.PriceChanged -> call.respond(HttpStatusCode.Conflict, ErrorResponse("Reward has another price now"))
                AskForRewardResult.NotEnoughPoints -> call.respondNotEnoughPoints()
                AskForRewardResult.IdInUse -> call.respond(HttpStatusCode.Conflict, ErrorResponse("Request id already in use"))
            }
        }

        patch("/{requestId}") {
            val familyId = call.parameters["familyId"] ?: return@patch call.respond(HttpStatusCode.BadRequest)
            val requestId = call.parameters["requestId"] ?: return@patch call.respond(HttpStatusCode.BadRequest)
            val session = call.requireSession(familyId) ?: return@patch
            val status = call.receive<CloseRewardRequest>().status
            val caller = when (status) {
                RewardRequestStatus.APPROVED, RewardRequestStatus.DECLINED -> call.requireParent(familyId)
                RewardRequestStatus.CANCELLED -> call.requireChild(familyId)
                RewardRequestStatus.OPEN -> return@patch call.respondInvalid(
                    familyId, listOf(ValidationErrorDto("status", "NOT_A_DECISION", "A request cannot be opened again"))
                )
            } ?: return@patch
            val ownerId = session.userId.takeIf { status == RewardRequestStatus.CANCELLED }
            when (val result = rewardRepository.closeRequest(familyId, requestId, status, caller.userId, clock(), ownerId)) {
                is CloseRequestResult.Closed -> {
                    // The ledger first: the apps never see the points freed before they are taken.
                    if (status == RewardRequestStatus.APPROVED) sessionManager.broadcastLedgerChange(familyId)
                    sessionManager.broadcastRewardsChange(familyId)
                    call.respond(result.request.toDto())
                }
                is CloseRequestResult.AlreadyClosed -> call.respond(result.request.toDto())
                CloseRequestResult.NotFound -> call.respond(HttpStatusCode.NotFound, ErrorResponse("Request not found"))
                CloseRequestResult.DecidedOtherwise -> call.respond(HttpStatusCode.Conflict, ErrorResponse("Request was already decided"))
                CloseRequestResult.NotEnoughPoints -> call.respondNotEnoughPoints()
                CloseRequestResult.EntryIdInUse -> call.respond(HttpStatusCode.Conflict, ErrorResponse("Request id already in the ledger"))
            }
        }
    }
}

/** A signed-in child of [familyId]: parents do not ask for rewards. */
private suspend fun ApplicationCall.requireChild(familyId: String): CallerPrincipal.User? {
    val caller = requireSession(familyId) ?: return null
    if (caller.role == UserRole.CHILD) return caller
    Logger.w { "Denied reward request of family $familyId: user ${caller.userId} is not a child" }
    respond(HttpStatusCode.Forbidden, ErrorResponse("Not allowed"))
    return null
}

private fun RewardValuesDto.toRewardValues() = RewardValues(title.trim(), description.trim(), pointCost, iconName)

private fun validateReward(values: RewardValuesDto): List<ValidationErrorDto> = listOfNotNull(
    RewardValidator.validateTitle(values.title)?.let { ValidationErrorDto("title", it.name, "Invalid title") },
    RewardValidator.validateDescription(values.description)?.let { ValidationErrorDto("description", it.name, "Invalid description") },
    RewardValidator.validatePointCost(values.pointCost)?.let { ValidationErrorDto("pointCost", it.name, "Invalid price") },
    values.iconName?.let { ChoreValidator.validatePresetIcon(it) }?.let { ValidationErrorDto("iconName", it.name, "Invalid icon") }
)

private suspend fun ApplicationCall.respondInvalid(familyId: String, errors: List<ValidationErrorDto>) {
    Logger.w { "Rejected reward data for family $familyId: ${errors.joinToString { "${it.field}=${it.errorCode}" }}" }
    respond(HttpStatusCode.BadRequest, ErrorResponse("Validation failed", validationErrors = errors))
}

private suspend fun ApplicationCall.respondNotEnoughPoints() =
    respond(HttpStatusCode.BadRequest, ErrorResponse("Not enough points", code = NOT_ENOUGH_POINTS))
