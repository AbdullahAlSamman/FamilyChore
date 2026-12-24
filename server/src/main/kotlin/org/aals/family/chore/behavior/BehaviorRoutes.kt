package org.aals.family.chore.behavior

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
import org.aals.family.chore.auth.requireParent
import org.aals.family.chore.chore.sync.ChoreSessionManager
import org.aals.family.chore.core.data.mapper.toDto
import org.aals.family.chore.core.data.remote.dto.BehaviorsResponse
import org.aals.family.chore.core.data.remote.dto.CreateBehaviorRequest
import org.aals.family.chore.core.data.remote.dto.ErrorResponse
import org.aals.family.chore.core.data.remote.dto.UpdateBehaviorRequest
import org.aals.family.chore.core.data.remote.dto.ValidationErrorDto
import org.aals.family.chore.core.domain.model.BehaviorItem
import org.aals.family.chore.core.domain.validation.BehaviorValidator
import org.aals.family.chore.domain.repository.AddBehaviorResult
import org.aals.family.chore.domain.repository.BehaviorRepository
import org.aals.family.chore.domain.repository.BehaviorValues
import org.aals.family.chore.domain.repository.UpdateBehaviorResult
import org.aals.family.chore.validation.validateIdFields

/** The family's behavior list; parents only. */
fun Route.behaviorRoutes(
    behaviorRepository: BehaviorRepository,
    sessionManager: ChoreSessionManager,
) = authenticate(AUTH_BEARER) {
    route("/family/{familyId}/behaviors") {
        get {
            val familyId = call.parameters["familyId"] ?: return@get call.respond(HttpStatusCode.BadRequest)
            call.requireParent(familyId) ?: return@get
            call.respond(BehaviorsResponse(behaviorRepository.getBehaviors(familyId).map { it.toDto() }))
        }

        post {
            val familyId = call.parameters["familyId"] ?: return@post call.respond(HttpStatusCode.BadRequest)
            val caller = call.requireParent(familyId) ?: return@post
            val request = call.receive<CreateBehaviorRequest>()
            val errors = validateIdFields(mapOf("id" to request.id)) + validateBehavior(request.name, request.points)
            if (errors.isNotEmpty()) return@post call.respondInvalid(familyId, errors)
            val item = BehaviorItem(request.id, familyId, request.name.trim(), request.points, System.currentTimeMillis())
            when (val result = behaviorRepository.addBehavior(item, caller.userId)) {
                is AddBehaviorResult.Created -> {
                    sessionManager.broadcastBehaviorsChange(familyId)
                    call.respond(HttpStatusCode.Created, result.item.toDto())
                }
                is AddBehaviorResult.AlreadyAdded -> call.respond(result.item.toDto())
                AddBehaviorResult.Removed -> call.respond(HttpStatusCode.NotFound, ErrorResponse("Behavior was removed"))
                AddBehaviorResult.IdInUse -> call.respond(HttpStatusCode.Conflict, ErrorResponse("Behavior id already in use"))
            }
        }

        patch("/{behaviorId}") {
            val familyId = call.parameters["familyId"] ?: return@patch call.respond(HttpStatusCode.BadRequest)
            val behaviorId = call.parameters["behaviorId"] ?: return@patch call.respond(HttpStatusCode.BadRequest)
            val caller = call.requireParent(familyId) ?: return@patch
            val request = call.receive<UpdateBehaviorRequest>()
            val errors = validateBehavior(request.name, request.points)
            if (errors.isNotEmpty()) return@patch call.respondInvalid(familyId, errors)
            val new = BehaviorValues(request.name.trim(), request.points)
            val seen = BehaviorValues(request.seenName, request.seenPoints)
            when (val result = behaviorRepository.updateBehavior(familyId, behaviorId, new, seen, caller.userId)) {
                is UpdateBehaviorResult.Updated -> {
                    sessionManager.broadcastBehaviorsChange(familyId)
                    call.respond(result.item.toDto())
                }
                UpdateBehaviorResult.ChangedMeanwhile ->
                    call.respond(HttpStatusCode.Conflict, ErrorResponse("Behavior was changed meanwhile"))
                UpdateBehaviorResult.NotFound -> call.respond(HttpStatusCode.NotFound, ErrorResponse("Behavior not found"))
            }
        }

        delete("/{behaviorId}") {
            val familyId = call.parameters["familyId"] ?: return@delete call.respond(HttpStatusCode.BadRequest)
            val behaviorId = call.parameters["behaviorId"] ?: return@delete call.respond(HttpStatusCode.BadRequest)
            val caller = call.requireParent(familyId) ?: return@delete
            if (!behaviorRepository.removeBehavior(familyId, behaviorId, caller.userId)) {
                return@delete call.respond(HttpStatusCode.NotFound, ErrorResponse("Behavior not found"))
            }
            sessionManager.broadcastBehaviorsChange(familyId)
            call.respond(HttpStatusCode.NoContent)
        }
    }
}

private fun validateBehavior(name: String, points: Int): List<ValidationErrorDto> = listOfNotNull(
    BehaviorValidator.validateName(name)?.let { ValidationErrorDto("name", it.name, "Invalid name") },
    BehaviorValidator.validateSignedPoints(points)?.let { ValidationErrorDto("points", it.name, "Invalid points") }
)

private suspend fun ApplicationCall.respondInvalid(familyId: String, errors: List<ValidationErrorDto>) {
    Logger.w { "Rejected behavior for family $familyId: ${errors.joinToString { "${it.field}=${it.errorCode}" }}" }
    respond(HttpStatusCode.BadRequest, ErrorResponse("Validation failed", validationErrors = errors))
}
