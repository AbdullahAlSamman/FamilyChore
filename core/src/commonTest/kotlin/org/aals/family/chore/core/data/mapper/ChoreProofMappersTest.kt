package org.aals.family.chore.core.data.mapper

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import org.aals.family.chore.core.data.remote.dto.ChoreDto
import org.aals.family.chore.core.data.remote.dto.ChoreProofDto
import org.aals.family.chore.core.data.repository.toChore
import org.aals.family.chore.core.data.repository.toEntity
import org.aals.family.chore.core.domain.model.ChoreProof
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.ProofOutcome
import org.aals.family.chore.core.domain.model.proofSubmissions
import kotlin.test.Test

class ChoreProofMappersTest {

    private val proofs = listOf(
        ChoreProofDto("f1/c1/a.jpg", uploadedAt = 1L, outcome = ProofOutcome.DECLINED, decidedAt = 2L),
        ChoreProofDto("f1/c1/b.jpg", uploadedAt = 3L, outcome = ProofOutcome.SUBMITTED)
    )

    private val dto = ChoreDto(
        id = "c1", familyId = "f1", name = "Dishes", description = null, points = 5,
        status = ChoreStatus.PENDING_APPROVAL, assignedTo = "u1", createdBy = "p1",
        createdAt = 1L, updatedAt = 3L, requiresPhotoProof = true, proofFileId = "f1/c1/b.jpg", proofs = proofs
    )

    @Test
    fun `server proof history survives the Room entity round trip`() {
        val chore = dto.toEntity().toChore()
        assertThat(chore.proofFileId).isEqualTo("f1/c1/b.jpg")
        assertThat(chore.proofs).isEqualTo(proofs.map { it.toDomain() })
    }

    @Test
    fun `domain chore to entity keeps proof pointer and history`() {
        val chore = dto.toChore()
        assertThat(chore.toEntity().toChore()).isEqualTo(chore)
    }

    @Test
    fun `corrupt proof json yields an empty history`() {
        assertThat(decodeProofs("not json")).isEmpty()
    }

    @Test
    fun `submissions are newest first and a legacy pointer counts as one submission`() {
        val chore = dto.toChore()
        assertThat(chore.proofSubmissions().map { it.fileId }).isEqualTo(listOf("f1/c1/b.jpg", "f1/c1/a.jpg"))

        val legacy = chore.copy(proofs = emptyList(), proofFileId = "f1/c1/old.jpg")
        assertThat(legacy.proofSubmissions()).isEqualTo(listOf(ChoreProof("f1/c1/old.jpg", uploadedAt = 3L)))
        assertThat(legacy.copy(proofFileId = null).proofSubmissions()).isEmpty()
    }

}
