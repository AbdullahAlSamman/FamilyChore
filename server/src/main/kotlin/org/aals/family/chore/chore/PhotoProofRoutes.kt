package org.aals.family.chore.chore

import io.ktor.http.HttpStatusCode
import io.ktor.http.content.PartData
import io.ktor.http.content.forEachPart
import io.ktor.http.content.streamProvider
import io.ktor.server.request.receiveMultipart
import io.ktor.server.response.respond
import io.ktor.server.response.respondOutputStream
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.auth.authenticate
import org.aals.family.chore.auth.AUTH_BEARER
import org.aals.family.chore.auth.requireOwnerOrParent
import org.aals.family.chore.auth.requireSession
import org.aals.family.chore.chore.sync.ChoreSessionManager
import org.aals.family.chore.domain.repository.ChoreRepository
import org.aals.family.chore.storage.FileStorage
import java.io.File
import co.touchlab.kermit.Logger
import org.aals.family.chore.core.data.remote.dto.ErrorResponse
import org.aals.family.chore.core.data.remote.dto.OUTSIDE_TIME_WINDOW
import org.aals.family.chore.core.domain.model.ChoreStatus
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

private const val MAX_PROOF_BYTES = 10L * 1024 * 1024
internal const val MAX_IMAGE_BYTES = MAX_PROOF_BYTES

internal class FileTooLargeException : IOException("File too large")

internal class SizeLimitedInputStream(source: InputStream, private val limit: Long) : FilterInputStream(source) {
    private var count = 0L
    private fun add(n: Int) { if (n > 0) { count += n; if (count > limit) throw FileTooLargeException() } }
    override fun read(): Int = super.read().also { if (it >= 0) add(1) }
    override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { add(it) }

    /** Reads the rest first: a client still sending would never get the answer. Ktor ends a part at 50 MB. */
    override fun close() {
        try {
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (`in`.read(buffer) >= 0) Unit
        } finally {
            super.close()
        }
    }
}

fun Route.photoProofRoutes(
    choreRepository: ChoreRepository,
    sessionManager: ChoreSessionManager,
    fileStorage: FileStorage,
    clock: () -> Long = System::currentTimeMillis,
) = authenticate(AUTH_BEARER) {
    route("/family/{familyId}/chores/{choreId}/proof") {

        post {
            val familyId = call.parameters["familyId"] ?: return@post call.respond(HttpStatusCode.BadRequest)
            val choreId = call.parameters["choreId"] ?: return@post call.respond(HttpStatusCode.BadRequest)
            val caller = call.requireSession(familyId) ?: return@post

            val familyChores = choreRepository.getChoresByFamily(familyId)
            val chore = familyChores.find { it.id == choreId }
            if (chore == null) {
                return@post call.respond(
                    HttpStatusCode.NotFound,
                    ErrorResponse("Chore not found")
                )
            }
            // Only the assignee submits proof of their own work.
            if (chore.assignedTo != caller.userId) {
                Logger.w { "Refused proof upload on chore $choreId by ${caller.role} ${caller.userId} (assignee ${chore.assignedTo})" }
                return@post call.respond(HttpStatusCode.Forbidden, ErrorResponse("Not allowed"))
            }

            if (chore.status != ChoreStatus.PENDING && chore.status != ChoreStatus.IN_PROGRESS) {
                return@post call.respond(
                    HttpStatusCode.Conflict,
                    ErrorResponse("Chore is ${chore.status}; proof can no longer be uploaded")
                )
            }
            if (!chore.requiresPhotoProof) {
                return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("Chore does not accept photo proof"))
            }
            if (!isChoreActiveNow(chore, clock())) {
                return@post call.respond(
                    HttpStatusCode.BadRequest,
                    ErrorResponse("Chore is outside of its active time window", code = OUTSIDE_TIME_WINDOW)
                )
            }

            var fileId: String? = null
            var invalid: String? = null

            call.receiveMultipart().forEachPart { part ->
                if (part is PartData.FileItem) {
                    val contentType = part.contentType
                    when {
                        fileId != null -> invalid = "Exactly one file is required"
                        contentType != null && contentType.contentType != "image" ->
                            invalid = "Only image uploads are accepted"
                        else -> {
                            val limited = SizeLimitedInputStream(part.streamProvider(), MAX_PROOF_BYTES)
                            try {
                                fileId = fileStorage.saveFile(
                                    familyId = familyId,
                                    choreId = choreId,
                                    fileName = part.originalFileName ?: "proof.jpg",
                                    inputStream = limited
                                )
                            } catch (e: FileTooLargeException) {
                                invalid = "File exceeds ${MAX_PROOF_BYTES / (1024 * 1024)} MB limit"
                            }
                        }
                    }
                }
                part.dispose()
            }

            val rejection = invalid
            if (rejection != null) {
                fileId?.let { fileStorage.deleteFile(it) }
                return@post call.respond(
                    if (rejection.contains("limit")) HttpStatusCode.PayloadTooLarge else HttpStatusCode.BadRequest,
                    ErrorResponse(rejection)
                )
            }

            val savedFileId = fileId
            if (savedFileId != null) {
                val updated = choreRepository.updateChoreProof(choreId, familyId, savedFileId, caller.userId)
                if (!updated) {
                    fileStorage.deleteFile(savedFileId)
                    return@post call.respond(
                        HttpStatusCode.Conflict,
                        ErrorResponse("Chore changed while uploading; proof was not saved")
                    )
                }
                // Earlier submissions stay on disk: they are the chore's proof history (see chore_proofs).
                val updatedChore = choreRepository.getChoresByFamily(familyId).find { it.id == choreId }
                if (updatedChore != null) {
                    sessionManager.broadcastChoreUpdate(familyId, updatedChore.toDto())
                }
                call.respond(HttpStatusCode.Created, mapOf("fileId" to savedFileId))
            } else {
                call.respond(HttpStatusCode.BadRequest, ErrorResponse("No file uploaded"))
            }
        }

        get("/{fileId...}") {
            val fileIdParams = call.parameters.getAll("fileId")
            if (fileIdParams.isNullOrEmpty()) {
                return@get call.respond(HttpStatusCode.BadRequest)
            }
            val familyId = call.parameters["familyId"] ?: return@get call.respond(HttpStatusCode.BadRequest)
            val choreId = call.parameters["choreId"] ?: return@get call.respond(HttpStatusCode.BadRequest)
            val caller = call.requireSession(familyId) ?: return@get
            val chore = choreRepository.getChoreById(choreId)?.takeIf { it.familyId == familyId }
                ?: return@get call.respond(HttpStatusCode.NotFound, ErrorResponse("Chore not found"))
            call.requireOwnerOrParent(caller, chore.assignedTo) ?: return@get

            if (fileIdParams.any { it.isBlank() || it == "." || it == ".." || it.contains('\\') }) {
                return@get call.respond(HttpStatusCode.BadRequest)
            }
            val fileId = "$familyId/$choreId/${fileIdParams.joinToString("/")}"
            // Only files recorded as this chore's proofs; other files in the chore folder (e.g. its icon) are not served here.
            if (!choreRepository.isProofOfChore(choreId, familyId, fileId)) {
                Logger.w { "Proof download refused: $fileId is not a proof of chore $choreId" }
                return@get call.respond(HttpStatusCode.NotFound, ErrorResponse("Proof not found"))
            }

            val inputStream = fileStorage.getFile(fileId)
            if (inputStream != null) {
                call.respondOutputStream(contentTypeFor(fileId)) {
                    inputStream.use { input ->
                        input.copyTo(this)
                    }
                }
            } else {
                call.respond(HttpStatusCode.NotFound)
            }
        }
    }
}
