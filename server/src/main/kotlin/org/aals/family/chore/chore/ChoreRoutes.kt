package org.aals.family.chore.chore

import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import org.aals.family.chore.core.data.remote.dto.ChoreDto
import org.aals.family.chore.core.data.remote.dto.ChoresResponse
import org.aals.family.chore.core.data.remote.dto.CreateChoreRequest
import org.aals.family.chore.core.data.remote.dto.ErrorResponse
import org.aals.family.chore.core.data.remote.dto.UpdateChoreStatusRequest
import org.aals.family.chore.core.data.remote.dto.ValidationErrorDto
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.validation.ChoreValidator
import org.aals.family.chore.domain.repository.ChoreRepository
import org.aals.family.chore.storage.FileStorage
import java.io.File
import java.util.UUID

import org.aals.family.chore.chore.sync.ChoreSessionManager
import io.ktor.http.content.PartData
import io.ktor.server.request.receiveMultipart
import io.ktor.http.content.forEachPart
import io.ktor.http.content.streamProvider
import io.ktor.server.response.respondBytes

fun Route.choreRoutes(choreRepository: ChoreRepository, sessionManager: ChoreSessionManager, fileStorage: FileStorage) {
    route("/family/{familyId}/chores") {
        get {
            val familyId = call.parameters["familyId"] ?: return@get call.respond(HttpStatusCode.BadRequest)
            val userId = call.request.queryParameters["userId"]
            
            val chores = if (userId != null) {
                choreRepository.getChoresByUser(userId)
            } else {
                choreRepository.getChoresByFamily(familyId)
            }
            
            call.respond(ChoresResponse(chores.map { it.toDto() }))
        }
        
        post {
            val familyId = call.parameters["familyId"] ?: return@post call.respond(HttpStatusCode.BadRequest)
            val request = call.receive<CreateChoreRequest>()
            if (request.familyId != familyId) {
                return@post call.respond(
                    HttpStatusCode.BadRequest,
                    ErrorResponse("familyId in body does not match path")
                )
            }

            val nameError = ChoreValidator.validateName(request.name)
            val pointsError = ChoreValidator.validatePoints(request.points)
            val assigneeError = ChoreValidator.validateAssignee(request.assignedTo)
            
            if (nameError != null || pointsError != null || assigneeError != null) {
                val validationErrors = mutableListOf<ValidationErrorDto>()
                nameError?.let { validationErrors.add(ValidationErrorDto("name", it.name, "Invalid name")) }
                pointsError?.let { validationErrors.add(ValidationErrorDto("points", it.name, "Invalid points")) }
                assigneeError?.let { validationErrors.add(ValidationErrorDto("assignedTo", it.name, "Invalid assignee")) }
                
                return@post call.respond(
                    HttpStatusCode.BadRequest, 
                    ErrorResponse("Validation failed", validationErrors = validationErrors)
                )
            }

            val chosenId = request.id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
            // Idempotent create: a retried request with the same client id returns the existing chore.
            choreRepository.getChoresByFamily(familyId).find { it.id == chosenId }?.let {
                return@post call.respond(HttpStatusCode.OK, it.toDto())
            }

            val now = System.currentTimeMillis()
            val chore = Chore(
                id = chosenId,
                familyId = request.familyId,
                name = request.name,
                description = request.description,
                points = request.points,
                status = ChoreStatus.PENDING,
                assignedTo = request.assignedTo,
                createdBy = request.createdBy,
                createdAt = now,
                updatedAt = now,
                recurrence = request.recurrence,
                activeDays = request.activeDays,
                activeWindowStart = request.activeWindowStart,
                activeWindowEnd = request.activeWindowEnd,
                penalty = request.penalty,
                requiresPhotoProof = request.requiresPhotoProof,
                iconName = request.iconName,
                parentChoreId = request.parentChoreId,
                dueDate = request.dueDate
            )
            val createdChore = choreRepository.createChore(chore)
            val choreDto = createdChore.toDto()
            sessionManager.broadcastChoreUpdate(familyId, choreDto)
            call.respond(HttpStatusCode.Created, choreDto)
        }

        patch("/{choreId}/status") {
            val familyId = call.parameters["familyId"] ?: return@patch call.respond(HttpStatusCode.BadRequest)
            val choreId = call.parameters["choreId"] ?: return@patch call.respond(HttpStatusCode.BadRequest)
            val request = call.receive<UpdateChoreStatusRequest>()
            
            val existingChore = choreRepository.getChoresByFamily(familyId).find { it.id == choreId }
                ?: return@patch call.respond(HttpStatusCode.NotFound, ErrorResponse("Chore not found"))

            if (!isValidTransition(existingChore.status, request.newStatus)) {
                return@patch call.respond(
                    HttpStatusCode.Conflict,
                    ErrorResponse("Cannot change chore from ${existingChore.status} to ${request.newStatus}")
                )
            }

            if (isChildSubmission(existingChore.status, request.newStatus)) {
                if (existingChore.requiresPhotoProof && existingChore.proofFileId.isNullOrBlank()) {
                    return@patch call.respond(
                        HttpStatusCode.BadRequest,
                        ErrorResponse("Photo proof is required for this chore")
                    )
                }
                if (!isChoreActiveNow(existingChore, request.clientMinutesOfDay, request.clientIsoDayOfWeek)) {
                    return@patch call.respond(
                        HttpStatusCode.BadRequest,
                        ErrorResponse("Chore is outside of its active time window")
                    )
                }
            }

            val success = choreRepository.updateChoreStatus(
                choreId = choreId,
                familyId = familyId,
                newStatus = request.newStatus,
                adminId = request.adminId
            )
            
            if (success) {
                // Fetch the updated chore to broadcast
                val updatedChoreList = choreRepository.getChoresByFamily(familyId)
                val updatedChore = updatedChoreList.find { it.id == choreId }
                if (updatedChore != null) {
                    sessionManager.broadcastChoreUpdate(familyId, updatedChore.toDto())
                }
                call.respond(HttpStatusCode.OK)
            } else {
                call.respond(HttpStatusCode.NotFound)
            }
        }

        post("/{choreId}/image") {
            val familyId = call.parameters["familyId"] ?: return@post call.respond(HttpStatusCode.BadRequest)
            val choreId = call.parameters["choreId"] ?: return@post call.respond(HttpStatusCode.BadRequest)
            
            val chores = choreRepository.getChoresByFamily(familyId)
            val chore = chores.find { it.id == choreId }
            if (chore == null) {
                return@post call.respond(HttpStatusCode.NotFound, ErrorResponse("Chore not found"))
            }

            val oldIconName = chore.iconName
            var fileId: String? = null
            var tooManyParts = false

            call.receiveMultipart().forEachPart { part ->
                if (part is PartData.FileItem) {
                    if (fileId != null) {
                        tooManyParts = true
                    } else {
                        val fileName = part.originalFileName ?: "image.jpg"
                        fileId = fileStorage.saveFile(familyId, choreId, fileName, part.streamProvider())
                    }
                }
                part.dispose()
            }

            val savedFileId = fileId
            if (tooManyParts || savedFileId == null) {
                savedFileId?.let { fileStorage.deleteFile(it) }
                return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Exactly one file is required"))
            }

            val newIconName = File(savedFileId).name
            if (!choreRepository.updateChoreIcon(choreId, familyId, newIconName)) {
                fileStorage.deleteFile(savedFileId)
                return@post call.respond(HttpStatusCode.NotFound, ErrorResponse("Chore not found"))
            }
            if (!oldIconName.isNullOrBlank() && !oldIconName.startsWith("bundled:") && oldIconName != newIconName) {
                fileStorage.deleteFile("$familyId/$choreId/${File(oldIconName).name}")
            }
            choreRepository.getChoresByFamily(familyId).find { it.id == choreId }?.let {
                sessionManager.broadcastChoreUpdate(familyId, it.toDto())
            }
            call.respond(HttpStatusCode.OK)
        }

        get("/{choreId}/image") {
            val familyId = call.parameters["familyId"] ?: return@get call.respond(HttpStatusCode.BadRequest)
            val choreId = call.parameters["choreId"] ?: return@get call.respond(HttpStatusCode.BadRequest)
            
            val chores = choreRepository.getChoresByFamily(familyId)
            val chore = chores.find { it.id == choreId }
            val iconName = chore?.iconName
            
            if (iconName == null || iconName.startsWith("bundled:")) {
                return@get call.respond(HttpStatusCode.NotFound)
            }
            
            // Stored file id convention: familyId/choreId/<iconName>
            val fileId = "$familyId/$choreId/${File(iconName).name}"
            val fileStream = fileStorage.getFile(fileId)
            
            if (fileStream != null) {
                val bytes = fileStream.readBytes()
                fileStream.close()
                call.respondBytes(bytes)
            } else {
                call.respond(HttpStatusCode.NotFound)
            }
        }
    }
}

fun Chore.toDto(): ChoreDto = ChoreDto(
    id = id,
    familyId = familyId,
    name = name,
    description = description,
    points = points,
    status = status,
    assignedTo = assignedTo,
    createdBy = createdBy,
    createdAt = createdAt,
    updatedAt = updatedAt,
    recurrence = recurrence,
    activeDays = activeDays,
    activeWindowStart = activeWindowStart,
    activeWindowEnd = activeWindowEnd,
    penalty = penalty,
    requiresPhotoProof = requiresPhotoProof,
    iconName = iconName,
    parentChoreId = parentChoreId,
    dueDate = dueDate,
    proofFileId = proofFileId
)
