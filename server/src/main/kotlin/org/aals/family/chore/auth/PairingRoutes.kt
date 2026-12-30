package org.aals.family.chore.auth

import co.touchlab.kermit.Logger
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.auth.HttpAuthHeader
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.parseAuthorizationHeader
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import org.aals.family.chore.core.data.remote.dto.AddUserRequest
import org.aals.family.chore.core.data.remote.dto.ConfirmPairingRequest
import org.aals.family.chore.core.data.remote.dto.ConfirmPairingResponse
import org.aals.family.chore.core.data.remote.dto.CreateFamilyRequest
import org.aals.family.chore.core.data.remote.dto.CreateFamilyResponse
import org.aals.family.chore.core.data.remote.dto.ErrorResponse
import org.aals.family.chore.core.data.remote.dto.GeneratePairingTokenRequest
import org.aals.family.chore.core.data.remote.dto.GeneratePairingTokenResponse
import org.aals.family.chore.core.data.remote.dto.InviteStatusRequest
import org.aals.family.chore.core.data.remote.dto.InviteStatusResponse
import org.aals.family.chore.core.data.remote.dto.PairingUsersRequest
import org.aals.family.chore.core.data.remote.dto.PairingUsersResponse
import org.aals.family.chore.core.data.remote.dto.SessionResponse
import org.aals.family.chore.core.data.remote.dto.SetupPinRequest
import org.aals.family.chore.core.data.remote.dto.StartSessionRequest
import org.aals.family.chore.core.data.remote.dto.UpdateUserSettingsRequest
import org.aals.family.chore.core.data.remote.dto.ValidationErrorDto
import org.aals.family.chore.core.data.remote.dto.VerifyPinRequest
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.validation.AuthValidationError
import org.aals.family.chore.chore.sync.ChoreSessionManager
import org.aals.family.chore.core.domain.validation.AuthValidator
import org.aals.family.chore.domain.repository.AuthTokenRepository
import org.aals.family.chore.domain.repository.FamilyRepository
import kotlin.math.ceil
import kotlin.time.Duration

fun Route.pairingRoutes(
    familyRepository: FamilyRepository,
    pairingManager: PairingManager,
    tokens: AuthTokenRepository,
    pinLimiter: PinAttemptLimiter,
    sessionManager: ChoreSessionManager,
) {
    route("/auth") {
        // Bootstrap: anyone on the LAN may start a new family; it gets its own device and parent session.
        post("/family/create") {
            val request = call.receive<CreateFamilyRequest>()

            val familyNameError = AuthValidator.validateFamilyName(request.familyName)
            val nicknameError = AuthValidator.validateNickname(request.parentNickname)
            // The founder's PIN comes with the family: no device or child can ever set a parent's PIN.
            val pinError = AuthValidator.validateHashedPin(request.pin)

            if (familyNameError != null || nicknameError != null || pinError != null) {
                val validationErrors = mutableListOf<ValidationErrorDto>()
                familyNameError?.let { validationErrors.add(ValidationErrorDto("familyName", it.name, "Invalid family name")) }
                nicknameError?.let { validationErrors.add(ValidationErrorDto("parentNickname", it.name, "Invalid nickname")) }
                pinError?.let { validationErrors.add(ValidationErrorDto("pin", it.name, "Invalid PIN")) }

                return@post call.respond(
                    HttpStatusCode.BadRequest,
                    ErrorResponse("Validation failed", validationErrors = validationErrors)
                )
            }

            Logger.d { "API: Creating family ${request.familyName}" }
            val family = familyRepository.createFamily(request.familyName)
            val parent = familyRepository.addUserToFamily(family.id, request.parentNickname, UserRole.PARENT, true)
            familyRepository.setPin(parent.id, request.pin)

            call.respond(
                CreateFamilyResponse(
                    familyId = family.id,
                    parentUser = parent,
                    deviceToken = tokens.issueDeviceToken(family.id),
                    sessionToken = tokens.issueSessionToken(family.id, parent.id)
                )
            )
        }

        // Bootstrap: the pairing code from the parent's QR is the credential here.
        // POST: a code in the URL would end up in client and proxy logs.
        post("/pair/users") {
            val familyId = pairingManager.validateToken(call.receive<PairingUsersRequest>().pairingToken)
            if (familyId == null) {
                call.respond(HttpStatusCode.BadRequest, ErrorResponse("Invalid or expired token"))
                return@post
            }

            val family = familyRepository.getFamily(familyId)
            val users = familyRepository.getUsersInFamily(familyId)

            call.respond(
                PairingUsersResponse(
                    familyName = family?.name,
                    users = users
                )
            )
        }

        post("/pair/confirm") {
            val request = call.receive<ConfirmPairingRequest>()
            Logger.d { "API: Confirming pairing for user ${request.userId}" }
            val familyId = pairingManager.validateToken(request.pairingToken)

            if (familyId == null) {
                call.respond(HttpStatusCode.BadRequest, ErrorResponse("Invalid or expired pairing token"))
                return@post
            }

            val user = familyRepository.getUser(request.userId)
            if (user == null || user.familyId != familyId) {
                call.respond(HttpStatusCode.BadRequest, ErrorResponse("User not found in this family"))
                return@post
            }

            if (!pairingManager.consumeToken(request.pairingToken)) {
                call.respond(HttpStatusCode.BadRequest, ErrorResponse("Invalid or expired pairing token"))
                return@post
            }

            // Device credential only: the user still signs in with a PIN or, for a no-PIN child, /auth/session.
            call.respond(
                ConfirmPairingResponse(
                    familyId = familyId,
                    user = user,
                    deviceToken = tokens.issueDeviceToken(familyId)
                )
            )
        }

        authenticate(AUTH_BEARER) {
            // Parent-only; a family is only ever shown to its own members.
            get("/families") {
                val caller = call.principal<CallerPrincipal>()
                    ?: return@get call.respond(HttpStatusCode.Unauthorized, ErrorResponse("Not signed in"))
                val parent = call.requireParent(caller.familyId) ?: return@get
                Logger.d { "API: Fetching the family of parent ${parent.userId}" }
                call.respond(listOfNotNull(familyRepository.getFamily(caller.familyId)))
            }

            get("/family/{familyId}/users") {
                val familyId = call.parameters["familyId"]
                    ?: return@get call.respond(HttpStatusCode.BadRequest, ErrorResponse("Missing familyId"))
                call.requireFamilyMember(familyId) ?: return@get
                val family = familyRepository.getFamily(familyId)
                val users = familyRepository.getUsersInFamily(familyId)

                call.respond(
                    PairingUsersResponse(
                        familyName = family?.name ?: "Unknown Family",
                        users = users
                    )
                )
            }

            post("/family/{familyId}/user") {
                val familyId = call.parameters["familyId"] ?: return@post call.respond(HttpStatusCode.BadRequest)
                val caller = call.requireParent(familyId) ?: return@post
                val request = call.receive<AddUserRequest>()

                val validationErrors = buildList {
                    AuthValidator.validateNickname(request.nickname)?.let {
                        add(ValidationErrorDto("nickname", it.name, "Invalid nickname"))
                    }
                    // Mirrors the add-member form: a parent always gets a PIN, a child's is optional.
                    val pin = request.pin
                    val pinError = when {
                        pin != null -> AuthValidator.validateHashedPin(pin)
                        request.role == UserRole.PARENT -> AuthValidationError.PinError.INVALID_LENGTH
                        else -> null
                    }
                    pinError?.let { add(ValidationErrorDto("pin", it.name, "Invalid PIN")) }
                }
                if (validationErrors.isNotEmpty()) {
                    return@post call.respond(
                        HttpStatusCode.BadRequest,
                        ErrorResponse("Validation failed", validationErrors = validationErrors)
                    )
                }

                val user = familyRepository.addUserToFamily(familyId, request.nickname, request.role, request.requiresPin)
                request.pin?.let { familyRepository.setPin(user.id, it) }
                Logger.i { "Parent ${caller.userId} added ${request.role} ${user.id} to family $familyId (pin: ${request.pin != null})" }
                sessionManager.broadcastMembersChange(familyId)
                call.respond(user)
            }

            patch("/user/{userId}/settings") {
                val target = call.targetUser(familyRepository) ?: return@patch
                val caller = call.requireParent(target.familyId) ?: return@patch
                val request = call.receive<UpdateUserSettingsRequest>()

                familyRepository.updateUserPinRequirement(target.id, request.requiresPin)
                Logger.i { "Parent ${caller.userId} set requiresPin=${request.requiresPin} for user ${target.id}" }
                sessionManager.broadcastMembersChange(target.familyId)
                call.respond(HttpStatusCode.OK)
            }

            get("/user/{userId}") {
                val target = call.targetUser(familyRepository) ?: return@get
                call.requireFamilyMember(target.familyId) ?: return@get
                call.respond(target)
            }

            post("/pair/generate") {
                val request = call.receive<GeneratePairingTokenRequest>()
                val caller = call.requireParent(request.familyId) ?: return@post
                Logger.i { "Parent ${caller.userId} generated a pairing code for family ${request.familyId}" }
                val token = pairingManager.generateToken(request.familyId)
                call.respond(GeneratePairingTokenResponse(token))
            }

            // Asked every few seconds while a parent shows the QR, so it is not logged.
            post("/pair/status") {
                val request = call.receive<InviteStatusRequest>()
                call.requireParent(request.familyId) ?: return@post
                call.respond(InviteStatusResponse(pairingManager.statusOf(request.pairingToken, request.familyId)))
            }

            // A child without a PIN signs in from a paired device; parents always need their PIN.
            post("/session") {
                val request = call.receive<StartSessionRequest>()
                val target = familyRepository.getUser(request.userId)
                    ?: return@post call.respond(HttpStatusCode.NotFound, ErrorResponse("User not found"))
                call.requireFamilyMember(target.familyId) ?: return@post
                if (target.role != UserRole.CHILD || target.requiresPin) {
                    Logger.w { "Refused a PIN-less session for ${target.role} ${target.id} (requiresPin=${target.requiresPin})" }
                    return@post call.respond(HttpStatusCode.Forbidden, ErrorResponse("PIN required"))
                }
                call.respond(SessionResponse(target, tokens.issueSessionToken(target.familyId, target.id)))
            }

            post("/pin/setup") {
                val request = call.receive<SetupPinRequest>()
                val target = familyRepository.getUser(request.userId)
                    ?: return@post call.respond(HttpStatusCode.NotFound, ErrorResponse("User not found"))
                val caller = call.requireFamilyMember(target.familyId) ?: return@post

                val pinError = AuthValidator.validateHashedPin(request.pin)
                if (pinError != null) {
                    return@post call.respond(
                        HttpStatusCode.BadRequest,
                        ErrorResponse("Invalid PIN format", validationErrors = listOf(ValidationErrorDto("pin", pinError.name, "Invalid PIN format")))
                    )
                }

                val isParent = caller is CallerPrincipal.User && caller.role == UserRole.PARENT
                val isSelf = caller is CallerPrincipal.User && caller.userId == target.id
                // Also for a first PIN: a sibling who sets it could sign in as this user.
                if (!isParent && !isSelf) {
                    Logger.w { "Refused PIN setup for ${target.role} ${target.id} by ${caller.describe()}" }
                    return@post call.respond(HttpStatusCode.Forbidden, ErrorResponse("Not allowed"))
                }

                Logger.i { "PIN set for user ${target.id} by ${caller.describe()}" }
                familyRepository.setPin(target.id, request.pin)
                pinLimiter.reset(target.id)
                call.respond(HttpStatusCode.OK)
            }

            post("/pin/verify") {
                val request = call.receive<VerifyPinRequest>()
                val target = familyRepository.getUser(request.userId)
                    ?: return@post call.respond(HttpStatusCode.NotFound, ErrorResponse("User not found"))
                call.requireFamilyMember(target.familyId) ?: return@post

                val pinError = AuthValidator.validateHashedPin(request.pin)
                if (pinError != null) {
                    return@post call.respond(
                        HttpStatusCode.BadRequest,
                        ErrorResponse("Invalid PIN format", validationErrors = listOf(ValidationErrorDto("pin", pinError.name, "Invalid PIN format")))
                    )
                }

                Logger.d { "API: Verifying PIN for ${target.id}" }
                val check = pinLimiter.attempt(target.id) {
                    val lockout = pinLimiter.remainingLockout(target.id)
                    when {
                        lockout != null -> PinCheck.Locked(lockout)
                        familyRepository.verifyPin(target.id, request.pin) -> {
                            pinLimiter.reset(target.id)
                            PinCheck.Correct
                        }
                        else -> {
                            if (pinLimiter.recordFailure(target.id)) {
                                Logger.w { "PIN verification locked for user ${target.id} after repeated wrong PINs" }
                            }
                            PinCheck.Wrong
                        }
                    }
                }
                when (check) {
                    is PinCheck.Locked -> {
                        call.response.header(HttpHeaders.RetryAfter, ceil(check.left.inWholeMilliseconds / 1000.0).toLong().toString())
                        call.respond(HttpStatusCode.TooManyRequests, ErrorResponse("Too many wrong PINs; try again later"))
                    }
                    PinCheck.Correct ->
                        call.respond(SessionResponse(target, tokens.issueSessionToken(target.familyId, target.id)))
                    PinCheck.Wrong -> call.respond(HttpStatusCode.Unauthorized, ErrorResponse("Invalid PIN"))
                }
            }

            // Ends the caller's session; the device credential stays so another user can sign in.
            post("/logout") {
                val caller = call.principal<CallerPrincipal>() as? CallerPrincipal.User
                    ?: return@post call.respond(HttpStatusCode.OK)
                val token = (call.request.parseAuthorizationHeader() as? HttpAuthHeader.Single)?.blob
                if (token != null && tokens.revoke(token)) {
                    Logger.i { "User ${caller.userId} signed out" }
                }
                call.respond(HttpStatusCode.OK)
            }
        }
    }
}

private sealed interface PinCheck {
    data object Correct : PinCheck
    data object Wrong : PinCheck
    data class Locked(val left: Duration) : PinCheck
}

/** The `{userId}` path user, or responds 400/404 and returns null. */
private suspend fun ApplicationCall.targetUser(familyRepository: FamilyRepository): User? {
    val userId = parameters["userId"]
        ?: return null.also { respond(HttpStatusCode.BadRequest, ErrorResponse("Missing userId")) }
    return familyRepository.getUser(userId)
        ?: null.also { respond(HttpStatusCode.NotFound, ErrorResponse("User not found")) }
}

private fun CallerPrincipal.describe(): String = when (this) {
    is CallerPrincipal.Device -> "a device of family $familyId"
    is CallerPrincipal.User -> "$role $userId"
}
