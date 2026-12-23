package org.aals.family.chore.core.data.remote

import co.touchlab.kermit.Logger
import io.ktor.client.HttpClient
import org.aals.family.chore.core.data.remote.dto.ChoreDto
import org.aals.family.chore.core.data.remote.dto.CreateChoreRequest
import org.aals.family.chore.core.data.remote.dto.SERVER_RECORDS_POINTS_HEADER
import org.aals.family.chore.core.data.remote.dto.SyncEvent
import org.aals.family.chore.core.data.remote.dto.SyncEventDto
import org.aals.family.chore.core.data.remote.dto.UpdateChoreIconRequest
import org.aals.family.chore.core.data.remote.dto.UpdateChoreStatusRequest
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.domain.util.map

import io.ktor.client.plugins.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject

import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.forms.append
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders

open class ChoreDataSource(
    private val httpClient: HttpClient,
    private val baseUrlProvider: BaseUrlProvider,
    private val logger: Logger,
) {
    open suspend fun uploadPhotoProof(
        familyId: String,
        choreId: String,
        fileName: String,
        photoBytes: ByteArray,
        clientMinutesOfDay: Int? = null,
        clientIsoDayOfWeek: Int? = null
    ): Result<String, DataError.Network> {
        return safeCall<org.aals.family.chore.core.data.remote.dto.FileUploadResponseDto> {
            httpClient.post("family/$familyId/chores/$choreId/proof") {
                clientMinutesOfDay?.let { url.parameters.append("minutesOfDay", it.toString()) }
                clientIsoDayOfWeek?.let { url.parameters.append("isoDay", it.toString()) }
                setBody(
                    MultiPartFormDataContent(
                        formData {
                            append("file", photoBytes, Headers.build {
                                append(HttpHeaders.ContentDisposition, "filename=\"$fileName\"")
                            })
                        }
                    )
                )
            }
        }.map { it.fileId }
    }

    open suspend fun downloadPhotoProof(
        familyId: String,
        choreId: String,
        proofFileId: String
    ): Result<ByteArray, DataError.Network> {
        val relativePath = proofFileId.removePrefix("$familyId/$choreId/").removePrefix("/")
        return httpClient.get<ByteArray>("family/$familyId/chores/$choreId/proof/$relativePath")
    }
    /**
     * Streams chore changes and ledger notices pushed by the server over its WebSocket.
     *
     * Throws when the socket cannot be opened or drops (for example `EOFException` when the server stops)
     * and completes normally when the server closes it. Callers must treat both as a disconnect;
     * [org.aals.family.chore.core.data.repository.ChoreRepositoryImpl.observeRemoteChanges] reconnects.
     * Malformed frames are logged and skipped. Emits outside any `try` so downstream errors and
     * cancellation are never swallowed here.
     */
    open fun observeChoreSync(familyId: String): Flow<ChoreSyncMessage> = flow {
        val baseUrl = baseUrlProvider.getBaseUrl() ?: return@flow
        val wsUrl = baseUrl.replace("http://", "ws://").replace("https://", "wss://").trimEnd('/') + "/family/$familyId/chores/ws"
        httpClient.webSocket(wsUrl) {
            for (frame in incoming) {
                if (frame !is Frame.Text) continue
                val message = decodeSyncFrame(frame.readText()) ?: continue
                emit(message)
            }
        }
    }

    internal fun decodeSyncFrame(text: String): ChoreSyncMessage? = try {
        val json = choreJson.parseToJsonElement(text)
        if ("event" in json.jsonObject) {
            when (choreJson.decodeFromJsonElement<SyncEventDto>(json).event) {
                SyncEvent.SUBSCRIBED -> ChoreSyncMessage.Subscribed
                SyncEvent.LEDGER_CHANGED -> ChoreSyncMessage.LedgerChanged
                SyncEvent.BEHAVIORS_CHANGED -> ChoreSyncMessage.BehaviorsChanged
                SyncEvent.MEMBERS_CHANGED -> ChoreSyncMessage.MembersChanged
            }
        } else {
            unknownStatusChore(json)?.let { ChoreSyncMessage.ChoreWithUnknownStatus(it) }
                ?: ChoreSyncMessage.ChoreChanged(decodeChore(json))
        }
    } catch (e: IllegalArgumentException) {
        // SerializationException is an IllegalArgumentException.
        logger.w(e) { "Skipping malformed chore sync frame" }
        null
    }

    open suspend fun getChores(
        familyId: String,
        userId: String? = null
    ): Result<PulledChores, DataError.Network> {
        return httpClient.get<ChoreListJson>(
            route = "family/$familyId/chores",
            queryParameters = buildMap {
                userId?.let { put("userId", it) }
            }
        ).map { response ->
            val unknown = mutableListOf<UnknownStatusChore>()
            val chores = response.chores.mapNotNull { json ->
                try {
                    decodeChore(json)
                } catch (e: IllegalArgumentException) {
                    // One chore of a newer server must not hide the others.
                    logger.w(e) { "Leaving out a chore of family $familyId this app cannot read" }
                    unknownStatusChore(json)?.let { unknown += it }
                    null
                }
            }
            PulledChores(chores, unknown)
        }
    }

    open suspend fun createChore(
        request: CreateChoreRequest,
        sessionToken: String
    ): Result<ChoreDto, DataError.Network> {
        return httpClient.post(
            route = "family/${request.familyId}/chores",
            body = request,
            bearerToken = sessionToken
        )
    }

    open suspend fun updateChoreStatus(
        request: UpdateChoreStatusRequest,
        sessionToken: String
    ): Result<Unit, DataError.Network> {
        return httpClient.patch(
            route = "family/${request.familyId}/chores/${request.choreId}/status",
            body = request,
            bearerToken = sessionToken,
            headers = mapOf(SERVER_RECORDS_POINTS_HEADER to "true")
        )
    }

    open suspend fun uploadChoreImage(
        familyId: String,
        choreId: String,
        fileName: String,
        imageBytes: ByteArray,
        sessionToken: String? = null
    ): Result<Unit, DataError.Network> {
        return safeCall<Unit> {
            httpClient.post("family/$familyId/chores/$choreId/image") {
                sessionToken?.let { bearerAuth(it) }
                setBody(
                    MultiPartFormDataContent(
                        formData {
                            append("file", imageBytes, Headers.build {
                                append(HttpHeaders.ContentDisposition, "filename=\"$fileName\"")
                            })
                        }
                    )
                )
            }
        }
    }

    /** Sets a preset picture, or removes the picture with an empty preset key. */
    open suspend fun updateChoreIcon(
        familyId: String,
        choreId: String,
        iconName: String,
        sessionToken: String
    ): Result<Unit, DataError.Network> {
        return httpClient.patch(
            route = "family/$familyId/chores/$choreId/icon",
            body = UpdateChoreIconRequest(iconName),
            bearerToken = sessionToken
        )
    }

    open suspend fun downloadChoreImage(
        familyId: String,
        choreId: String
    ): Result<ByteArray, DataError.Network> {
        return httpClient.get<ByteArray>("family/$familyId/chores/$choreId/image")
    }
}

/** `ChoresResponse` with the chores still undecoded. */
@Serializable
private class ChoreListJson(val chores: List<JsonElement>)
