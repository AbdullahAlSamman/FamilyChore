package org.aals.family.chore.core.data.mapper

import kotlinx.serialization.json.Json
import org.aals.family.chore.core.data.remote.dto.ChoreProofDto
import org.aals.family.chore.core.domain.model.ChoreProof

private val proofJson = Json { ignoreUnknownKeys = true }

fun ChoreProofDto.toDomain(): ChoreProof = ChoreProof(
    fileId = fileId,
    uploadedAt = uploadedAt,
    outcome = outcome,
    decidedAt = decidedAt
)

fun ChoreProof.toDto(): ChoreProofDto = ChoreProofDto(
    fileId = fileId,
    uploadedAt = uploadedAt,
    outcome = outcome,
    decidedAt = decidedAt
)

/** Room stores the proof history as a JSON column on `ChoreEntity`. */
fun encodeProofs(proofs: List<ChoreProofDto>): String = proofJson.encodeToString(proofs)

/** Corrupt or empty JSON yields no history rather than failing the whole chore list. */
fun decodeProofs(json: String): List<ChoreProofDto> =
    runCatching { proofJson.decodeFromString<List<ChoreProofDto>>(json) }.getOrDefault(emptyList())
