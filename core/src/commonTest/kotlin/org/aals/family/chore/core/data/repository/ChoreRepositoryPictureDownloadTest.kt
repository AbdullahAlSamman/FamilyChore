package org.aals.family.chore.core.data.repository

import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import co.touchlab.kermit.Logger
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondOk
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.aals.family.chore.core.data.remote.BaseUrlProvider
import org.aals.family.chore.core.data.remote.ChoreDataSource
import org.aals.family.chore.core.data.remote.ChoreSyncMessage
import org.aals.family.chore.core.data.remote.PulledChores
import org.aals.family.chore.core.data.remote.dto.ChoreDto
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.RefusedChange
import org.aals.family.chore.core.domain.repository.ChoreImageRepository
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.domain.util.TimeProvider
import kotlin.test.BeforeTest
import kotlin.test.Test

/** Custom chore pictures added on another device are downloaded with the chores (#39). */
class ChoreRepositoryPictureDownloadTest {

    private lateinit var dao: FakeChoreDao
    private lateinit var tokenStorage: FakeTokenStorage
    private lateinit var server: ServedChores
    private lateinit var pictures: ServedPictures
    private lateinit var repository: ChoreRepositoryImpl

    @BeforeTest
    fun setUp() {
        dao = FakeChoreDao()
        tokenStorage = FakeTokenStorage()
        tokenStorage.signIn("child1")
        server = ServedChores()
        pictures = ServedPictures(dao)
        repository = ChoreRepositoryImpl(
            choreDao = dao,
            choreDataSource = server,
            choreImageRepository = pictures,
            proofFiles = testProofFiles(),
            tokenStorage = tokenStorage,
            connectivityRepository = FakeReachability(),
            timeProvider = object : TimeProvider { override fun now() = 1L },
            logger = Logger.withTag("ChoreRepositoryPictureDownloadTest"),
        )
    }

    private fun dto(id: String, icon: String?, parent: String? = null) = ChoreDto(
        id = id, familyId = "family1", name = "Dishes", description = null, points = 10,
        status = ChoreStatus.PENDING, assignedTo = "child1", createdBy = "parent1", createdAt = 1L, updatedAt = 1L,
        iconName = icon, parentChoreId = parent,
    )

    private fun icon(id: String) = dao.chores.getValue(id).iconName

    @Test
    fun `a pulled picture is downloaded once`() = runTest {
        server.chores = listOf(dto("c1", "u1_c1_1.jpg"))

        repository.syncChores("family1")
        repository.syncChores("family1")

        assertThat(icon("c1")).isEqualTo("/pictures/u1_c1_1.jpg")
        assertThat(pictures.downloads).containsExactly("c1 u1_c1_1.jpg")
    }

    @Test
    fun `instances share their template's download whatever the order`() = runTest {
        server.chores = listOf(dto("t_1", "u1_t_1.jpg", parent = "t"), dto("t", "u1_t_1.jpg"), dto("t_2", "u1_t_1.jpg", parent = "t"))

        repository.syncChores("family1")

        assertThat(pictures.downloads.size).isEqualTo(1)
        assertThat(listOf("t", "t_1", "t_2").map(::icon).toSet()).isEqualTo(setOf("/pictures/u1_t_1.jpg"))
    }

    @Test
    fun `the device that uploaded a picture keeps its own file`() = runTest {
        server.chores = listOf(dto("c1", null))
        repository.syncChores("family1")
        dao.updateChoreIcon("c1", "family1", "/pictures/c1_1.jpg")
        server.chores = listOf(dto("c1", "u1_c1_1.jpg"))

        repository.syncChores("family1")

        assertThat(icon("c1")).isEqualTo("/pictures/c1_1.jpg")
        assertThat(pictures.downloads).isEmpty()
    }

    @Test
    fun `a replaced picture is downloaded and the old file deleted once no chore shows it`() = runTest {
        server.chores = listOf(dto("t", "u1_a.jpg"), dto("t_1", "u1_a.jpg", parent = "t"))
        repository.syncChores("family1")
        server.chores = listOf(dto("t", "u2_b.jpg"), dto("t_1", "u2_b.jpg", parent = "t"))
        pictures.onDownload = { assertThat(icon("t")).isEqualTo("/pictures/u1_a.jpg") } // shown meanwhile

        repository.syncChores("family1")

        assertThat(icon("t")).isEqualTo("/pictures/u2_b.jpg")
        assertThat(icon("t_1")).isEqualTo("/pictures/u2_b.jpg")
        assertThat(pictures.deleted).containsExactly("/pictures/u1_a.jpg")
    }

    @Test
    fun `presets and chores without a picture download nothing`() = runTest {
        server.chores = listOf(dto("c1", "bundled:clean"), dto("c2", null), dto("c3", "/other/device.jpg"), dto("c4", ".."))

        repository.syncChores("family1")

        assertThat(pictures.downloads).isEmpty()
        assertThat(icon("c1")).isEqualTo("bundled:clean")
    }

    @Test
    fun `a missing picture does not stop the others and is tried again at the next sync`() = runTest {
        server.chores = listOf(dto("c1", "u1_c1.jpg"), dto("c2", "u2_c2.jpg"))
        pictures.errors["u1_c1.jpg"] = DataError.Network.NOT_FOUND

        val result = repository.syncChores("family1")
        assertThat(result).isEqualTo(Result.Success(Unit))
        assertThat(icon("c2")).isEqualTo("/pictures/u2_c2.jpg")

        pictures.errors.clear()
        repository.syncChores("family1")
        assertThat(icon("c1")).isEqualTo("/pictures/u1_c1.jpg")
    }

    @Test
    fun `a picture the server fails on does not stop the others`() = runTest {
        server.chores = listOf(dto("c1", "u1_c1.jpg"), dto("c2", "u2_c2.jpg"), dto("c3", "u3_c3.jpg"))
        pictures.errors["u1_c1.jpg"] = DataError.Network.SERVER_ERROR
        pictures.errors["u2_c2.jpg"] = DataError.Network.TOO_MANY_REQUESTS

        repository.syncChores("family1")

        assertThat(icon("c3")).isEqualTo("/pictures/u3_c3.jpg")
    }

    @Test
    fun `a picture whose file is gone is downloaded again`() = runTest {
        server.chores = listOf(dto("c1", "u1_c1.jpg"))
        repository.syncChores("family1")
        pictures.gone += "/pictures/u1_c1.jpg"
        pictures.onDownload = { pictures.gone.clear() }

        repository.syncChores("family1")

        assertThat(pictures.downloads.size).isEqualTo(2)
        assertThat(icon("c1")).isEqualTo("/pictures/u1_c1.jpg")
    }

    @Test
    fun `a picture whose folder moved is found without a download`() = runTest {
        server.chores = listOf(dto("c1", "u1_c1.jpg"))
        repository.syncChores("family1")
        pictures.moved["/pictures/u1_c1.jpg"] = "/new/pictures/u1_c1.jpg"

        repository.syncChores("family1")

        assertThat(icon("c1")).isEqualTo("/new/pictures/u1_c1.jpg")
        assertThat(pictures.downloads.size).isEqualTo(1)
    }

    // Pictures picked here whose upload failed

    private suspend fun pickedWhileUploadsFail(error: DataError = DataError.Network.REQUEST_TIMEOUT): Result<Unit, DataError> {
        server.chores = listOf(dto("c1", "u1_a.jpg"))
        repository.syncChores("family1")
        pictures.uploadError = error
        return repository.saveChoreImage("family1", "c1", byteArrayOf(1))
    }

    @Test
    fun `a new picture survives pulls until its upload succeeds`() = runTest {
        assertThat(pickedWhileUploadsFail()).isEqualTo(Result.Success(Unit))

        repository.syncChores("family1")
        assertThat(icon("c1")).isEqualTo("/pictures/c1_new.jpg")
        assertThat(pictures.deleted).isEmpty()

        pictures.uploadError = null
        pictures.onUpload = { server.chores = listOf(dto("c1", "u2_c1_new.jpg")) }
        repository.syncChores("family1")
        repository.syncChores("family1")

        assertThat(icon("c1")).isEqualTo("/pictures/c1_new.jpg")
        assertThat(dao.chores.getValue("c1").unsentPicture).isNull()
        assertThat(pictures.uploads.size).isEqualTo(3) // at once, one failed retry, one that got through
    }

    @Test
    fun `an uploaded picture gives way to a later one from another device`() = runTest {
        pictures.onUpload = { server.chores = listOf(dto("c1", "u2_c1_new.jpg")) }
        server.chores = listOf(dto("c1", null))
        repository.syncChores("family1")
        repository.saveChoreImage("family1", "c1", byteArrayOf(1))
        server.chores = listOf(dto("c1", "u3_other.jpg"))

        repository.syncChores("family1")

        assertThat(icon("c1")).isEqualTo("/pictures/u3_other.jpg")
    }

    @Test
    fun `a picture the server will never take goes back to the server's`() = runTest {
        val result = pickedWhileUploadsFail(DataError.Network.PAYLOAD_TOO_LARGE)
        assertThat(result).isEqualTo(Result.Error(DataError.Network.PAYLOAD_TOO_LARGE))

        repository.syncChores("family1")

        assertThat(icon("c1")).isEqualTo("/pictures/u1_a.jpg")
    }

    @Test
    fun `a parent's unsent picture waits while a child is signed in`() = runTest {
        pickedWhileUploadsFail(DataError.Network.FORBIDDEN)

        repository.syncChores("family1")

        assertThat(icon("c1")).isEqualTo("/pictures/c1_new.jpg")
        assertThat(dao.chores.getValue("c1").unsentPicture).isEqualTo("/pictures/c1_new.jpg")
    }

    @Test
    fun `a picture picked during a download is not replaced by it`() = runTest {
        server.chores = listOf(dto("c1", "u1_a.jpg"))
        pictures.onDownload = { repository.saveChoreImage("family1", "c1", byteArrayOf(1)) }

        repository.syncChores("family1")

        assertThat(icon("c1")).isEqualTo("/pictures/c1_new.jpg")
    }

    // Preset changes and removals (#76)

    @Test
    fun `a preset change is sent at once`() = runTest {
        server.chores = listOf(dto("c1", "bundled:clean"))
        repository.syncChores("family1")
        pictures.onUpload = { server.chores = listOf(dto("c1", "bundled:laundry")) }

        assertThat(repository.saveChoreImagePreset("family1", "c1", "laundry")).isEqualTo(Result.Success(Unit))
        repository.syncChores("family1")

        assertThat(pictures.presets).containsExactly("c1 bundled:laundry")
        assertThat(icon("c1")).isEqualTo("bundled:laundry")
        assertThat(dao.chores.getValue("c1").unsentPicture).isNull()
    }

    @Test
    fun `an unsent preset or removal survives pulls and is sent by the next sync`() = runTest {
        for (key in listOf("laundry", "")) {
            server.chores = listOf(dto("c1", "bundled:clean"))
            pictures.presets.clear()
            pictures.uploadError = DataError.Network.NO_INTERNET
            dao.upsertChore(dto("c1", "bundled:clean").toEntity())

            assertThat(repository.saveChoreImagePreset("family1", "c1", key)).isEqualTo(Result.Success(Unit))
            repository.syncChores("family1")
            assertThat(icon("c1")).isEqualTo("bundled:$key")

            pictures.uploadError = null
            pictures.onUpload = { server.chores = listOf(dto("c1", "bundled:$key")) }
            repository.syncChores("family1")

            assertThat(pictures.presets).containsExactly("c1 bundled:$key", "c1 bundled:$key", "c1 bundled:$key")
            assertThat(icon("c1")).isEqualTo("bundled:$key")
            assertThat(dao.chores.getValue("c1").unsentPicture).isNull()
        }
    }

    @Test
    fun `a refused preset goes back to the server's picture`() = runTest {
        server.chores = listOf(dto("c1", "bundled:clean"))
        repository.syncChores("family1")
        pictures.uploadError = DataError.Network.NOT_FOUND

        assertThat(repository.saveChoreImagePreset("family1", "c1", "laundry")).isEqualTo(Result.Error(DataError.Network.NOT_FOUND))
        repository.syncChores("family1")

        assertThat(icon("c1")).isEqualTo("bundled:clean")
    }

    @Test
    fun `a removal on another device replaces a downloaded picture`() = runTest {
        server.chores = listOf(dto("t", "u1_a.jpg"), dto("t_1", "u1_a.jpg", parent = "t"))
        repository.syncChores("family1")
        server.chores = listOf(dto("t", "bundled:"), dto("t_1", "bundled:", parent = "t"))

        repository.syncChores("family1")

        assertThat(icon("t")).isEqualTo("bundled:")
        assertThat(icon("t_1")).isEqualTo("bundled:")
        assertThat(pictures.deleted).containsExactly("/pictures/u1_a.jpg")
    }

    @Test
    fun `a preset deletes the photo it replaces once no chore shows it`() = runTest {
        for (offline in listOf(false, true)) {
            pictures.deleted.clear()
            tokenStorage.setOfflineMode(offline)
            dao.upsertChore(dto("c1", "/pictures/a.jpg").toEntity())
            dao.upsertChore(dto("c2", "/pictures/a.jpg").toEntity())

            repository.saveChoreImagePreset("family1", "c1", "")
            assertThat(pictures.deleted).isEmpty() // c2 still shows it

            repository.saveChoreImagePreset("family1", "c2", "laundry")
            assertThat(pictures.deleted).containsExactly("/pictures/a.jpg")
        }
    }

    @Test
    fun `a refused preset shows the previous photo again at once and keeps its file`() = runTest {
        dao.upsertChore(dto("c1", "/pictures/a.jpg").toEntity())
        pictures.uploadError = DataError.Network.NOT_FOUND

        val result = repository.saveChoreImagePreset("family1", "c1", "laundry")

        assertThat(result).isEqualTo(Result.Error(DataError.Network.NOT_FOUND))
        assertThat(icon("c1")).isEqualTo("/pictures/a.jpg")
        assertThat(dao.chores.getValue("c1").unsentPicture).isNull()
        assertThat(pictures.deleted).isEmpty()
    }

    @Test
    fun `a queued preset refused by a later sync is reported and the server's picture returns`() = runTest {
        server.chores = listOf(dto("c1", "bundled:clean"))
        repository.syncChores("family1")
        pictures.uploadError = DataError.Network.NO_INTERNET
        repository.saveChoreImagePreset("family1", "c1", "laundry")
        pictures.uploadError = DataError.Network.NOT_FOUND

        repository.syncChores("family1")

        repository.refusedChanges.test {
            assertThat(awaitItem()).isEqualTo(RefusedChange.ChorePicture("family1", "Dishes"))
        }
        assertThat(icon("c1")).isEqualTo("bundled:clean")
    }

    @Test
    fun `offline mode saves a preset without sending it`() = runTest {
        dao.upsertChore(dto("c1", null).toEntity())
        tokenStorage.setOfflineMode(true)

        repository.saveChoreImagePreset("family1", "c1", "laundry")

        assertThat(icon("c1")).isEqualTo("bundled:laundry")
        assertThat(dao.chores.getValue("c1").unsentPicture).isNull()
        assertThat(pictures.presets).isEmpty()
    }

    @Test
    fun `offline mode saves a picture without an upload`() = runTest {
        dao.upsertChore(dto("c1", null).toEntity())
        tokenStorage.setOfflineMode(true)

        repository.saveChoreImage("family1", "c1", byteArrayOf(1))

        assertThat(icon("c1")).isEqualTo("/pictures/c1_new.jpg")
        assertThat(dao.chores.getValue("c1").unsentPicture).isNull()
        assertThat(pictures.uploads).isEmpty()
    }

    @Test
    fun `an unreachable server ends the downloads of this sync`() = runTest {
        server.chores = listOf(dto("c1", "u1_c1.jpg"), dto("c2", "u2_c2.jpg"))
        pictures.errors["u1_c1.jpg"] = DataError.Network.REQUEST_TIMEOUT

        repository.syncChores("family1")

        assertThat(pictures.downloads).containsExactly("c1 u1_c1.jpg")
    }

    @Test
    fun `a picture replaced during its download is not shown over the newer one`() = runTest {
        server.chores = listOf(dto("c1", "u1_a.jpg"))
        pictures.onDownload = {
            pictures.onDownload = {}
            server.chores = listOf(dto("c1", "u2_b.jpg"))
            repository.syncChores("family1") // also proves the download does not hold the sync lock
        }

        repository.syncChores("family1")

        assertThat(icon("c1")).isEqualTo("/pictures/u2_b.jpg")
    }

    @Test
    fun `a picture announced on the socket is downloaded`() = runTest {
        server.live = flow {
            emit(ChoreSyncMessage.ChoreChanged(dto("c1", "u1_c1.jpg")))
            awaitCancellation()
        }

        repository.observeRemoteChanges("family1").test {
            awaitItem()
            assertThat(icon("c1")).isEqualTo("/pictures/u1_c1.jpg")
            cancelAndIgnoreRemainingEvents()
        }
    }
}

private class ServedChores : ChoreDataSource(
    HttpClient(MockEngine { respondOk() }),
    baseUrlProvider = object : BaseUrlProvider { override suspend fun getBaseUrl() = "http://localhost:8080" },
    logger = Logger.withTag("ServedChores"),
) {
    var chores = emptyList<ChoreDto>()
    var live: Flow<ChoreSyncMessage> = flow { awaitCancellation() }
    override suspend fun getChores(familyId: String, userId: String?): Result<PulledChores, DataError.Network> = Result.Success(PulledChores(chores))
    override fun observeChoreSync(familyId: String): Flow<ChoreSyncMessage> = live
}

/** Answers with `/pictures/<server name>`, or the error set for that name. */
private class ServedPictures(private val dao: FakeChoreDao) : ChoreImageRepository by NoOpChoreImageRepository() {
    val uploads = mutableListOf<String>()
    var uploadError: DataError? = null
    var onUpload: () -> Unit = {}
    /** Files deleted, or moved with the app's folder, behind the app's back. */
    val gone = mutableSetOf<String>()
    val moved = mutableMapOf<String, String>()

    override suspend fun saveCustomPicture(
        familyId: String, choreId: String, imageBytes: ByteArray, awaitsUpload: Boolean
    ): Result<Unit, DataError> {
        val path = "/pictures/${choreId}_new.jpg"
        dao.updateOwnPicture(choreId, familyId, path, path.takeIf { awaitsUpload })
        return Result.Success(Unit)
    }

    val presets = mutableListOf<String>()

    override suspend fun savePreset(
        familyId: String, choreId: String, presetKey: String, awaitsUpload: Boolean
    ): Result<Unit, DataError> {
        dao.updateOwnPicture(choreId, familyId, "bundled:$presetKey", "bundled:$presetKey".takeIf { awaitsUpload })
        return Result.Success(Unit)
    }

    override suspend fun sendPreset(
        familyId: String, choreId: String, iconName: String, sessionToken: String
    ): Result<Unit, DataError> {
        presets += "$choreId $iconName"
        uploadError?.let { return Result.Error(it) }
        onUpload()
        return Result.Success(Unit)
    }

    override suspend fun uploadSavedPicture(
        familyId: String, choreId: String, filePath: String, sessionToken: String
    ): Result<Unit, DataError> {
        uploads += filePath
        uploadError?.let { return Result.Error(it) }
        onUpload()
        return Result.Success(Unit)
    }

    override suspend fun findPicture(filePath: String): String? = if (filePath in gone) null else moved[filePath] ?: filePath

    val downloads = mutableListOf<String>()
    val deleted = mutableListOf<String>()
    val errors = mutableMapOf<String, DataError>()
    var onDownload: suspend () -> Unit = {}

    override suspend fun downloadPicture(familyId: String, choreId: String, serverName: String): Result<String, DataError> {
        downloads += "$choreId $serverName"
        onDownload()
        return errors[serverName]?.let { Result.Error(it) } ?: Result.Success("/pictures/$serverName")
    }

    override suspend fun deletePicture(filePath: String) {
        deleted += filePath
    }
}
