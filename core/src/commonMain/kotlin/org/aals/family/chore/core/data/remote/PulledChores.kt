package org.aals.family.chore.core.data.remote

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonPrimitive
import org.aals.family.chore.core.data.remote.dto.ChoreDto
import org.aals.family.chore.core.domain.model.ChoreStatus

/** The family's chores; those with a status only a newer app knows come apart, so they cannot hide the others. */
data class PulledChores(val chores: List<ChoreDto>, val unknownStatus: List<UnknownStatusChore> = emptyList())

/** A chore whose [status] this app does not know. */
data class UnknownStatusChore(val id: String, val familyId: String, val status: String)

/** Unknown keys are ignored: a newer server may send more. */
internal val choreJson = Json { ignoreUnknownKeys = true }

/** Throws [IllegalArgumentException] for a chore this app cannot read. */
internal fun decodeChore(json: JsonElement): ChoreDto = choreJson.decodeFromJsonElement(json)

/** Null if [json] is no chore or has a known status. */
internal fun unknownStatusChore(json: JsonElement): UnknownStatusChore? {
    val fields = json as? JsonObject ?: return null
    fun text(name: String) = runCatching { fields[name]?.jsonPrimitive?.contentOrNull }.getOrNull()
    val status = text("status")?.takeIf { name -> ChoreStatus.entries.none { it.name == name } } ?: return null
    return UnknownStatusChore(text("id") ?: return null, text("familyId") ?: return null, status)
}
