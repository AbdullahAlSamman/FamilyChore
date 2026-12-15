package org.aals.family.chore.auth

import co.touchlab.kermit.Logger
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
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
import org.aals.family.chore.core.data.remote.dto.PairingUsersResponse
import org.aals.family.chore.core.data.remote.dto.SetupPinRequest
import org.aals.family.chore.core.data.remote.dto.UpdateUserSettingsRequest
import org.aals.family.chore.core.data.remote.dto.ValidationErrorDto
import org.aals.family.chore.core.data.remote.dto.VerifyPinRequest
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.validation.AuthValidator
import org.aals.family.chore.domain.repository.FamilyRepository

fun Route.pairingRoutes(
    familyRepository: FamilyRepository,
    pairingManager: PairingManager
) {
    route("/auth") {
        post("/family/create") {
            val request = call.receive<CreateFamilyRequest>()
            
            val familyNameError = AuthValidator.validateFamilyName(request.familyName)
            val nicknameError = AuthValidator.validateNickname(request.parentNickname)
            
            if (familyNameError != null || nicknameError != null) {
                val validationErrors = mutableListOf<ValidationErrorDto>()
                familyNameError?.let { validationErrors.add(ValidationErrorDto("familyName", it.name, "Invalid family name")) }
                nicknameError?.let { validationErrors.add(ValidationErrorDto("parentNickname", it.name, "Invalid nickname")) }
                
                return@post call.respond(
                    HttpStatusCode.BadRequest,
                    ErrorResponse("Validation failed", validationErrors = validationErrors)
                )
            }

            Logger.d { "API: Creating family ${request.familyName}" }
            val family = familyRepository.createFamily(request.familyName)
            val parent = familyRepository.addUserToFamily(family.id, request.parentNickname, UserRole.PARENT, true)
            
            // For now, "token" is just a dummy JWT
            call.respond(
                CreateFamilyResponse(
                    familyId = family.id,
                    parentUser = parent,
                    token = "dummy-jwt-${parent.id}"
                )
            )
        }

        get("/families") {
            Logger.d { "API: Fetching all families" }
            val families = familyRepository.getAllFamilies()
            call.respond(families)
        }

        get("/family/{familyId}/users") {
            val familyId = call.parameters["familyId"]
            if (familyId == null) {
                call.respond(HttpStatusCode.BadRequest, ErrorResponse("Missing familyId"))
                return@get
            }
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
            val request = call.receive<AddUserRequest>()
            
            val nicknameError = AuthValidator.validateNickname(request.nickname)
            if (nicknameError != null) {
                return@post call.respond(
                    HttpStatusCode.BadRequest,
                    ErrorResponse("Validation failed", validationErrors = listOf(ValidationErrorDto("nickname", nicknameError.name, "Invalid nickname")))
                )
            }

            val user = familyRepository.addUserToFamily(familyId, request.nickname, request.role, request.requiresPin)
            call.respond(user)
        }

        patch("/user/{userId}/settings") {
            val userId = call.parameters["userId"] ?: return@patch call.respond(HttpStatusCode.BadRequest)
            val request = call.receive<UpdateUserSettingsRequest>()
            
            familyRepository.updateUserPinRequirement(userId, request.requiresPin)
            call.respond(HttpStatusCode.OK)
        }

        post("/pair/generate") {
            val request = call.receive<GeneratePairingTokenRequest>()
            Logger.d { "API: Generating pairing token for ${request.familyId}" }
            // In a real app, we'd verify the requester is a parent in that family
            val family = familyRepository.getFamily(request.familyId)
            val token = pairingManager.generateToken(request.familyId)
            call.respond(
                GeneratePairingTokenResponse(token).let { 
                    // We can't easily change GeneratePairingTokenResponse without affecting client, 
                    // but we might want to include familyName in the QR data constructed on client.
                    // Wait, the client constructs the QR. So server just gives token.
                    it
                }
            )
        }

        get("/pair/users") {
            val token = call.request.queryParameters["token"]
            if (token == null) {
                call.respond(HttpStatusCode.BadRequest, ErrorResponse("Missing token"))
                return@get
            }
            val familyId = pairingManager.validateToken(token)
            if (familyId == null) {
                call.respond(HttpStatusCode.BadRequest, ErrorResponse("Invalid or expired token"))
                return@get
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

            call.respond(
                ConfirmPairingResponse(
                    familyId = familyId,
                    user = user,
                    token = "dummy-jwt-${user.id}"
                )
            )
        }

        post("/pin/setup") {
            val request = call.receive<SetupPinRequest>()
            
            val pinError = AuthValidator.validateHashedPin(request.pin)
            if (pinError != null) {
                return@post call.respond(
                    HttpStatusCode.BadRequest,
                    ErrorResponse("Invalid PIN format", validationErrors = listOf(ValidationErrorDto("pin", pinError.name, "Invalid PIN format")))
                )
            }

            Logger.d { "API: Setting up PIN for ${request.userId}" }
            familyRepository.setPin(request.userId, request.pin)
            call.respond(HttpStatusCode.OK)
        }

        post("/pin/verify") {
            val request = call.receive<VerifyPinRequest>()
            
            val pinError = AuthValidator.validateHashedPin(request.pin)
            if (pinError != null) {
                return@post call.respond(
                    HttpStatusCode.BadRequest,
                    ErrorResponse("Invalid PIN format", validationErrors = listOf(ValidationErrorDto("pin", pinError.name, "Invalid PIN format")))
                )
            }

            Logger.d { "API: Verifying PIN for ${request.userId}" }
            val isValid = familyRepository.verifyPin(request.userId, request.pin)
            if (isValid) {
                call.respond(HttpStatusCode.OK)
            } else {
                call.respond(HttpStatusCode.Unauthorized, ErrorResponse("Invalid PIN"))
            }
        }

        get("/user/{userId}") {
            val userId = call.parameters["userId"] ?: return@get call.respond(HttpStatusCode.BadRequest)
            val user = familyRepository.getUser(userId)
            if (user != null) {
                call.respond(user)
            } else {
                call.respond(HttpStatusCode.NotFound)
            }
        }
    }
}
