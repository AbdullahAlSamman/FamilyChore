package org.aals.family.chore.core.data.repository

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import co.touchlab.kermit.Logger
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondOk
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path
import okio.SYSTEM
import org.aals.family.chore.core.data.local.ChoreImageStorage
import org.aals.family.chore.core.data.local.ChoreProofFiles
import org.aals.family.chore.core.data.local.entity.ChoreEntity
import org.aals.family.chore.core.data.remote.BaseUrlProvider
import org.aals.family.chore.core.data.remote.ChoreDataSource
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.ProofOutcome
import org.aals.family.chore.core.domain.model.SYSTEM_ACTOR_ID
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.domain.util.TimeProvider
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

private val testProofRoot: Path = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "fc-proof-test-${Random.nextLong().toULong()}"

/** Real files in a temporary folder, created only when a proof is saved. */
internal fun testProofFiles(dir: Path = testProofRoot) =
    ChoreProofFiles(ChoreImageStorage(dir.toString()), Logger.withTag("ChoreProofFiles"))

/** #53: single-device mode keeps photo proofs on the device, with the same history as the server. */
class ChoreRepositoryLocalProofTest {

    private val fs = FileSystem.SYSTEM
    private val dir = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "fc-local-proof-test-${Random.nextLong().toULong()}"
    private val dao = FakeChoreDao()
    private val requests = mutableListOf<String>()
    private var now = 100L
    private lateinit var repository: ChoreRepositoryImpl

    @BeforeTest
    fun setUp() = runTest {
        val tokenStorage = FakeTokenStorage().apply { setOfflineMode(true) }
        repository = ChoreRepositoryImpl(
            choreDao = dao,
            choreDataSource = ChoreDataSource(
                HttpClient(MockEngine { request ->
                    requests += request.url.encodedPath
                    respondOk()
                }),
                baseUrlProvider = object : BaseUrlProvider { override suspend fun getBaseUrl() = "" },
                logger = Logger.withTag("ChoreRepositoryLocalProofTest"),
            ),
            choreImageRepository = NoOpChoreImageRepository(),
            proofFiles = testProofFiles(dir),
            tokenStorage = tokenStorage,
            connectivityRepository = FakeReachability(),
            timeProvider = object : TimeProvider { override fun now() = now },
            logger = Logger.withTag("ChoreRepositoryLocalProofTest"),
        )
        dao.upsertChore(
            ChoreEntity(
                id = "c1", familyId = "family1", name = "Dishes", description = null, points = 1, status = "PENDING",
                assignedTo = "child1", createdBy = "parent1", createdAt = 1L, updatedAt = 1L, requiresPhotoProof = true
            )
        )
    }

    @AfterTest
    fun tearDown() {
        if (fs.exists(dir)) fs.deleteRecursively(dir)
    }

    private fun stored() = dao.chores.getValue("c1").toChore()

    private suspend fun submit(fileName: String, vararg bytes: Byte) =
        repository.uploadPhotoProof("family1", "c1", fileName, bytes)

    private suspend fun decide(status: ChoreStatus, by: String = "parent1") =
        repository.updateChoreStatus("family1", "c1", status, adminId = by)

    @Test
    fun `a proof is submitted and read back without the network`() = runTest {
        val result = submit("a.jpg", 1, 2, 3)
        // The dashboard also requests approval after every upload.
        decide(ChoreStatus.PENDING_APPROVAL, by = "child1")

        assertThat(result).isEqualTo(Result.Success("a.jpg"))
        assertThat(stored().status).isEqualTo(ChoreStatus.PENDING_APPROVAL)
        assertThat(stored().proofFileId).isEqualTo("a.jpg")
        assertThat(stored().proofs.map { it.outcome }).containsExactly(ProofOutcome.SUBMITTED)
        val photo = repository.downloadPhotoProof("family1", "c1", "a.jpg") as Result.Success
        assertThat(photo.data.toList()).isEqualTo(listOf<Byte>(1, 2, 3))
        assertThat(requests).isEmpty()
    }

    @Test
    fun `a declined proof stays in the history and the new one is approved`() = runTest {
        submit("a.jpg", 1)
        now = 200L
        decide(ChoreStatus.PENDING)

        assertThat(stored().proofFileId).isNull()
        assertThat(stored().proofs.map { it.outcome to it.decidedAt }).containsExactly(ProofOutcome.DECLINED to 200L)

        now = 300L
        submit("b.jpg", 2)
        now = 400L
        decide(ChoreStatus.APPROVED)

        assertThat(stored().status).isEqualTo(ChoreStatus.APPROVED)
        assertThat(stored().proofs.map { Triple(it.fileId, it.outcome, it.decidedAt) })
            .containsExactly(Triple("a.jpg", ProofOutcome.DECLINED, 200L), Triple("b.jpg", ProofOutcome.APPROVED, 400L))
        assertThat((repository.downloadPhotoProof("family1", "c1", "a.jpg") as Result.Success).data.toList()).isEqualTo(listOf<Byte>(1))
    }

    @Test
    fun `a proof rejected after the time window is marked rejected`() = runTest {
        submit("a.jpg", 1)

        decide(ChoreStatus.REJECTED)

        assertThat(stored().proofs.map { it.outcome }).containsExactly(ProofOutcome.REJECTED)
    }

    @Test
    fun `a missed chore without a proof is rejected with an empty history`() = runTest {
        decide(ChoreStatus.REJECTED, by = SYSTEM_ACTOR_ID)

        assertThat(stored().status).isEqualTo(ChoreStatus.REJECTED)
        assertThat(stored().proofs).isEmpty()
    }

    @Test
    fun `a chore already under review takes no second proof`() = runTest {
        submit("a.jpg", 1)

        assertThat(submit("b.jpg", 2)).isEqualTo(Result.Error(DataError.Network.CONFLICT))
        assertThat(stored().proofFileId).isEqualTo("a.jpg")
    }

    @Test
    fun `a photo that cannot be saved leaves the chore open`() = runTest {
        // A file where the folder should be.
        fs.createDirectories(dir)
        fs.write(dir / "chore_proofs") { writeUtf8("x") }

        assertThat(submit("a.jpg", 1)).isEqualTo(Result.Error(DataError.Local.UNKNOWN))
        assertThat(stored().status).isEqualTo(ChoreStatus.PENDING)
        assertThat(stored().proofs).isEmpty()
    }

    @Test
    fun `only a file recorded for the chore is read`() = runTest {
        submit("a.jpg", 1)

        assertThat(repository.downloadPhotoProof("family1", "c1", "../chore_images/x.jpg"))
            .isEqualTo(Result.Error(DataError.Local.NOT_FOUND))
    }
}
