package org.aals.family.chore.chore

import org.aals.family.chore.core.data.mapper.toDto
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
import org.aals.family.chore.core.data.remote.dto.OUTSIDE_TIME_WINDOW
import org.aals.family.chore.core.data.remote.dto.SERVER_RECORDS_POINTS_HEADER
import org.aals.family.chore.core.data.remote.dto.UpdateChoreIconRequest
import org.aals.family.chore.core.data.remote.dto.UpdateChoreStatusRequest
import org.aals.family.chore.core.data.remote.dto.ValidationErrorDto
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.Recurrence
import org.aals.family.chore.core.domain.validation.ChoreValidator
import org.aals.family.chore.auth.AUTH_BEARER
import org.aals.family.chore.auth.requireParent
import org.aals.family.chore.auth.requireSession
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.domain.repository.ChoreIconChange
import org.aals.family.chore.domain.repository.ChoreRepository
import org.aals.family.chore.domain.repository.FamilyRepository
import io.ktor.server.auth.authenticate
import org.aals.family.chore.storage.FileStorage
import org.aals.family.chore.validation.validateIdFields
import co.touchlab.kermit.Logger
import java.io.File
import java.util.UUID

import org.aals.family.chore.chore.sync.ChoreSessionManager
import io.ktor.http.content.PartData
import io.ktor.server.request.receiveMultipart
import io.ktor.http.content.forEachPart
import io.ktor.http.content.streamProvider
import io.ktor.server.response.respondBytes
import io.ktor.http.ContentType

/** Statuses that can record points, see `chorePointsTransaction`. */
private val DECISIONS = setOf(ChoreStatus.APPROVED, ChoreStatus.REJECTED)

fun Route.choreRoutes(
    choreRepository: ChoreRepository,
    familyRepository: FamilyRepository,
    sessionManager: ChoreSessionManager,
    fileStorage: FileStorage,
    scheduler: ChoreScheduler,
    clock: () -> Long = System::currentTimeMillis,
) = authenticate(AUTH_BEARER) {
    route("/family/{familyId}/chores") {
        get {
            val familyId = call.parameters["familyId"] ?: return@get call.respond(HttpStatusCode.BadRequest)
            call.requireSession(familyId) ?: return@get
            val userId = call.request.queryParameters["userId"]
            
            val chores = if (userId != null) {
                choreRepository.getChoresByUser(userId, familyId)
            } else {
                choreRepository.getChoresByFamily(familyId)
            }
            
            call.respond(ChoresResponse(chores.map { it.toDto() }))
        }
        
        post {
            val familyId = call.parameters["familyId"] ?: return@post call.respond(HttpStatusCode.BadRequest)
            val caller = call.requireParent(familyId) ?: return@post
            val request = call.receive<CreateChoreRequest>()
            if (request.familyId != familyId) {
                return@post call.respond(
                    HttpStatusCode.BadRequest,
                    ErrorResponse("familyId in body does not match path")
                )
            }

            val nameError = ChoreValidator.validateName(request.name)
            val pointsError = ChoreValidator.validatePoints(request.points)
            val penaltyError = ChoreValidator.validatePenalty(request.penalty)
            val activeDaysError = ChoreValidator.validateActiveDays(request.recurrence, request.activeDays)
            val assigneeError = ChoreValidator.validateAssignee(request.assignedTo)
            val iconNameError = ChoreValidator.validateIconName(request.iconName)
            val assigneeOutsideFamily = assigneeError == null &&
                familyRepository.getUser(request.assignedTo)?.familyId != familyId
            
            // Ids must fit the varchar(50) columns; a blank client id still means "server picks one".
            val idErrors = validateIdFields(
                required = mapOf("familyId" to request.familyId, "createdBy" to request.createdBy),
                optional = mapOf(
                    "id" to request.id?.takeIf { it.isNotBlank() },
                    "assignedTo" to request.assignedTo.takeIf { assigneeError == null },
                    "parentChoreId" to request.parentChoreId
                )
            )

            if (nameError != null || pointsError != null || penaltyError != null || activeDaysError != null || assigneeError != null || iconNameError != null ||
                assigneeOutsideFamily || idErrors.isNotEmpty()
            ) {
                val validationErrors = mutableListOf<ValidationErrorDto>()
                nameError?.let { validationErrors.add(ValidationErrorDto("name", it.name, "Invalid name")) }
                pointsError?.let { validationErrors.add(ValidationErrorDto("points", it.name, "Invalid points")) }
                penaltyError?.let { validationErrors.add(ValidationErrorDto("penalty", it.name, "Invalid penalty")) }
                activeDaysError?.let { validationErrors.add(ValidationErrorDto("activeDays", it.name, "Invalid active days")) }
                assigneeError?.let { validationErrors.add(ValidationErrorDto("assignedTo", it.name, "Invalid assignee")) }
                if (assigneeOutsideFamily) {
                    validationErrors.add(ValidationErrorDto("assignedTo", "NOT_IN_FAMILY", "Assignee is not in this family"))
                }
                iconNameError?.let {
                    validationErrors.add(
                        ValidationErrorDto("iconName", it.name, "Icon name exceeds ${ChoreValidator.ICON_NAME_MAX_LENGTH} characters")
                    )
                }
                validationErrors.addAll(idErrors)
                Logger.w { "Rejected chore create for family $familyId: ${validationErrors.joinToString { "${it.field}=${it.errorCode}" }}" }

                return@post call.respond(
                    HttpStatusCode.BadRequest, 
                    ErrorResponse("Validation failed", validationErrors = validationErrors)
                )
            }

            // The creator is the signed-in parent, never a name taken from the body.
            if (request.createdBy != caller.userId) {
                Logger.w { "Refused chore create in family $familyId: createdBy ${request.createdBy} is not the caller ${caller.userId}" }
                return@post call.respond(HttpStatusCode.Forbidden, ErrorResponse("createdBy must be the signed-in parent"))
            }

            val chosenId = request.id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
            // Idempotent create: a retried request with the same client id returns the existing chore.
            choreRepository.getChoreById(chosenId)?.let {
                return@post if (it.familyId == familyId) {
                    call.respond(HttpStatusCode.OK, it.toDto())
                } else {
                    call.respond(HttpStatusCode.Conflict, ErrorResponse("Chore id already in use"))
                }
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
            val createdChore = choreRepository.createChore(chore, caller.userId)
            val choreDto = createdChore.toDto()
            sessionManager.broadcastChoreUpdate(familyId, choreDto)
            // Children only see instances: make today's now, not at the next timed run.
            if (chore.recurrence != Recurrence.NONE) scheduler.runForFamily(familyId)
            call.respond(HttpStatusCode.Created, choreDto)
        }

        patch("/{choreId}/status") {
            val familyId = call.parameters["familyId"] ?: return@patch call.respond(HttpStatusCode.BadRequest)
            val choreId = call.parameters["choreId"] ?: return@patch call.respond(HttpStatusCode.BadRequest)
            val caller = call.requireSession(familyId) ?: return@patch
            val request = call.receive<UpdateChoreStatusRequest>()
            
            val existingChore = choreRepository.getChoresByFamily(familyId).find { it.id == choreId }
                ?: return@patch call.respond(HttpStatusCode.NotFound, ErrorResponse("Chore not found"))

            // Parents decide; a child only starts or submits their own chore (no self-approval).
            if (caller.role != UserRole.PARENT &&
                (existingChore.assignedTo != caller.userId || !isChildTransition(existingChore.status, request.newStatus))
            ) {
                Logger.w {
                    "Refused ${existingChore.status} -> ${request.newStatus} on chore $choreId by child ${caller.userId} " +
                        "(assignee ${existingChore.assignedTo})"
                }
                return@patch call.respond(HttpStatusCode.Forbidden, ErrorResponse("Not allowed"))
            }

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
                if (!isChoreActiveNow(existingChore, clock())) {
                    return@patch call.respond(
                        HttpStatusCode.BadRequest,
                        ErrorResponse("Chore is outside of its active time window", code = OUTSIDE_TIME_WINDOW)
                    )
                }
            }

            val newStatus = judgeByWindow(existingChore, request.newStatus, clock())
                ?: return@patch call.respond(HttpStatusCode.Conflict, ErrorResponse("The chore's time window is not over yet"))
            if (newStatus != request.newStatus) {
                Logger.i { "Chore $choreId: ${request.newStatus} asked by ${caller.userId} becomes $newStatus by the server's time" }
            }

            val success = choreRepository.updateChoreStatus(
                choreId = choreId,
                familyId = familyId,
                newStatus = newStatus,
                actorId = caller.userId,
                expectedStatus = existingChore.status,
                recordPoints = call.request.headers[SERVER_RECORDS_POINTS_HEADER] != null
            )

            if (!success) {
                val stillExists = choreRepository.getChoresByFamily(familyId).any { it.id == choreId }
                return@patch if (stillExists) {
                    call.respond(HttpStatusCode.Conflict, ErrorResponse("Chore status changed concurrently; retry"))
                } else {
                    call.respond(HttpStatusCode.NotFound)
                }
            }
            // Fetch the updated chore to broadcast
            choreRepository.getChoresByFamily(familyId).find { it.id == choreId }?.let {
                sessionManager.broadcastChoreUpdate(familyId, it.toDto())
            }
            // After the chore, so its decision is known before the points arrive.
            if (existingChore.status != newStatus && newStatus in DECISIONS) {
                sessionManager.broadcastLedgerChange(familyId)
            }
            call.respond(HttpStatusCode.OK)
        }

        post("/{choreId}/image") {
            val familyId = call.parameters["familyId"] ?: return@post call.respond(HttpStatusCode.BadRequest)
            val choreId = call.parameters["choreId"] ?: return@post call.respond(HttpStatusCode.BadRequest)
            val caller = call.requireParent(familyId) ?: return@post

            val chores = choreRepository.getChoresByFamily(familyId)
            val chore = chores.find { it.id == choreId }
            if (chore == null) {
                return@post call.respond(HttpStatusCode.NotFound, ErrorResponse("Chore not found"))
            }

            val oldIconName = chore.iconName
            var fileId: String? = null
            var tooManyParts = false
            var notImage = false
            var tooLarge = false

            call.receiveMultipart().forEachPart { part ->
                if (part is PartData.FileItem) {
                    val type = part.contentType
                    when {
                        fileId != null -> tooManyParts = true
                        type != null && type.contentType != "image" -> notImage = true
                        else -> try {
                            fileId = fileStorage.saveFile(
                                familyId, choreId, part.originalFileName ?: "image.jpg",
                                SizeLimitedInputStream(part.streamProvider(), MAX_IMAGE_BYTES)
                            )
                        } catch (e: FileTooLargeException) {
                            tooLarge = true
                        }
                    }
                }
                part.dispose()
            }

            val savedFileId = fileId
            if (tooLarge) {
                savedFileId?.let { fileStorage.deleteFile(it) }
                return@post call.respond(HttpStatusCode.PayloadTooLarge, ErrorResponse("Image exceeds size limit"))
            }
            if (notImage) {
                savedFileId?.let { fileStorage.deleteFile(it) }
                return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Only image uploads are accepted"))
            }
            if (tooManyParts || savedFileId == null) {
                savedFileId?.let { fileStorage.deleteFile(it) }
                return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Exactly one file is required"))
            }

            val newIconName = File(savedFileId).name
            val change = choreRepository.updateChoreIcon(choreId, familyId, newIconName, caller.userId)
            if (change == null) {
                fileStorage.deleteFile(savedFileId)
                return@post call.respond(HttpStatusCode.NotFound, ErrorResponse("Chore not found"))
            }
            shareNewIcon(choreId, familyId, change, choreRepository, sessionManager, fileStorage)
            call.respond(HttpStatusCode.OK)
        }

        // Sets a preset picture or removes the picture; a photo goes to the image route.
        patch("/{choreId}/icon") {
            val familyId = call.parameters["familyId"] ?: return@patch call.respond(HttpStatusCode.BadRequest)
            val choreId = call.parameters["choreId"] ?: return@patch call.respond(HttpStatusCode.BadRequest)
            val caller = call.requireParent(familyId) ?: return@patch
            val iconName = call.receive<UpdateChoreIconRequest>().iconName

            ChoreValidator.validatePresetIcon(iconName)?.let { error ->
                Logger.w { "Rejected icon change of chore $choreId in family $familyId: iconName=$error" }
                return@patch call.respond(
                    HttpStatusCode.BadRequest,
                    ErrorResponse(
                        "Validation failed",
                        validationErrors = listOf(ValidationErrorDto("iconName", error.name, "Not a valid preset picture"))
                    )
                )
            }
            val chore = choreRepository.getChoreById(choreId)?.takeIf { it.familyId == familyId }
                ?: return@patch call.respond(HttpStatusCode.NotFound, ErrorResponse("Chore not found"))
            // A retry after a lost answer changes nothing.
            if (chore.iconName != iconName) {
                val change = choreRepository.updateChoreIcon(choreId, familyId, iconName, caller.userId)
                    ?: return@patch call.respond(HttpStatusCode.NotFound, ErrorResponse("Chore not found"))
                shareNewIcon(choreId, familyId, change, choreRepository, sessionManager, fileStorage)
            }
            call.respond(HttpStatusCode.OK)
        }

        get("/{choreId}/image") {
            val familyId = call.parameters["familyId"] ?: return@get call.respond(HttpStatusCode.BadRequest)
            val choreId = call.parameters["choreId"] ?: return@get call.respond(HttpStatusCode.BadRequest)
            call.requireSession(familyId) ?: return@get
            
            val chores = choreRepository.getChoresByFamily(familyId)
            val chore = chores.find { it.id == choreId }
            val iconName = chore?.iconName
            
            if (iconName == null || iconName.startsWith("bundled:")) {
                return@get call.respond(HttpStatusCode.NotFound)
            }
            
            // Stored file id convention: familyId/choreId/<iconName>; an instance shares its template's file.
            val fileName = File(iconName).name
            val fileStream = fileStorage.getFile("$familyId/$choreId/$fileName")
                ?: chore.parentChoreId?.let { fileStorage.getFile("$familyId/$it/$fileName") }
            
            if (fileStream != null) {
                val bytes = fileStream.readBytes()
                fileStream.close()
                call.respondBytes(bytes, contentTypeFor(iconName))
            } else {
                call.respond(HttpStatusCode.NotFound)
            }
        }
    }
}

/** After a stored icon [change] of [choreId]: broadcasts every changed chore, then deletes the replaced file. */
private suspend fun shareNewIcon(
    choreId: String,
    familyId: String,
    change: ChoreIconChange,
    choreRepository: ChoreRepository,
    sessionManager: ChoreSessionManager,
    fileStorage: FileStorage,
) {
    val chores = choreRepository.getChoresByFamily(familyId)
    chores.filter { it.id in change.changedIds }.forEach { sessionManager.broadcastChoreUpdate(familyId, it.toDto()) }
    val previous = change.previousIcon
    if (!previous.isNullOrBlank() && !previous.startsWith("bundled:") && chores.none { it.id == choreId && it.iconName == previous }) {
        fileStorage.deleteFile("$familyId/$choreId/${File(previous).name}")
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
    proofFileId = proofFileId,
    proofs = proofs.map { it.toDto() }
)

internal fun contentTypeFor(fileName: String): ContentType =
    when (fileName.substringAfterLast('.', "").lowercase()) {
        "jpg", "jpeg" -> ContentType.Image.JPEG
        "png" -> ContentType.Image.PNG
        "gif" -> ContentType.Image.GIF
        "webp" -> ContentType("image", "webp")
        else -> ContentType.Application.OctetStream
    }
