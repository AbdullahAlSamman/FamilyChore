package org.aals.family.chore.core.data.repository

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import assertk.assertions.isTrue
import co.touchlab.kermit.Logger
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.SYSTEM
import org.aals.family.chore.core.data.local.ChoreImageStorage
import org.aals.family.chore.core.data.local.TestPhotos
import org.aals.family.chore.core.data.local.contains
import org.aals.family.chore.core.data.local.withoutLocation
import org.aals.family.chore.core.data.local.entity.ChoreEntity
import org.aals.family.chore.core.data.remote.BaseUrlProvider
import org.aals.family.chore.core.data.remote.ChoreDataSource
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

/** Uploading a saved picture after a queued create, and downloading pictures made on other devices. */
class ChoreImageRepositoryImplTest {

    private val fs = FileSystem.SYSTEM
    private lateinit var dir: Path
    private val dao = FakeChoreDao()
    private val requests = mutableListOf<String>()
    private val authorizations = mutableListOf<String?>()
    private var sent = byteArrayOf()
    private var cancelUpload = false
    private var answer = byteArrayOf()
    private var status = HttpStatusCode.OK

    @BeforeTest
    fun setUp() {
        dir = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "fc-image-test-${Random.nextLong().toULong()}"
        fs.createDirectories(dir)
    }

    @AfterTest
    fun tearDown() {
        fs.deleteRecursively(dir)
    }

    private fun repository() = ChoreImageRepositoryImpl(
        choreDao = dao,
        storage = ChoreImageStorage(dir.toString()),
        remoteDataSource = ChoreDataSource(
            HttpClient(MockEngine { request ->
                requests += request.url.encodedPath
                sent = request.body.toByteArray()
                authorizations += request.headers[HttpHeaders.Authorization]
                if (cancelUpload) throw CancellationException("sync cancelled")
                respond(answer, status)
            }),
            baseUrlProvider = object : BaseUrlProvider { override suspend fun getBaseUrl() = "http://localhost:8080" },
            logger = Logger.withTag("ChoreImageRepositoryImplTest"),
        ),
        logger = Logger.withTag("ChoreImageRepositoryImplTest"),
    )

    private fun chore(id: String, icon: String?) = ChoreEntity(
        id = id, familyId = "family1", name = "Dishes", description = null, points = 1, status = "PENDING",
        assignedTo = "u1", createdBy = "p1", createdAt = 1L, updatedAt = 1L, iconName = icon
    )

    private fun savedPicture(): Path = (dir / "c1_1.jpg").also { fs.write(it) { write(byteArrayOf(1, 2, 3)) } }

    @Test
    fun `a saved picture is uploaded and the local file is kept`() = runTest {
        val picture = savedPicture()

        val result = repository().uploadSavedPicture("family1", "c1", picture.toString(), "session")

        assertThat(result).isEqualTo(Result.Success(Unit))
        assertThat(requests).containsExactly("/family/family1/chores/c1/image")
        assertThat(authorizations).containsExactly("Bearer session")
        assertThat(fs.exists(picture)).isTrue()
    }

    @Test
    fun `an uploaded photo does not tell where it was taken`() = runTest {
        val photo = TestPhotos.jpeg(TestPhotos.exif(bigEndian = true))
        val picture = (dir / "c1_1.jpg").also { fs.write(it) { write(photo) } }

        repository().uploadSavedPicture("family1", "c1", picture.toString(), "session")

        assertThat(TestPhotos.COORDINATES in sent).isFalse()
        assertThat(photo.withoutLocation() in sent).isTrue()
    }

    @Test
    fun `a missing picture file is a local error and nothing is sent`() = runTest {
        val result = repository().uploadSavedPicture("family1", "c1", (dir / "gone.jpg").toString(), "session")

        assertThat(result).isEqualTo(Result.Error(DataError.Local.UNKNOWN))
        assertThat(requests).isEqualTo(emptyList<String>())
    }

    @Test
    fun `a cancelled upload is not reported as a failed upload`() = runTest {
        val picture = savedPicture()
        cancelUpload = true

        assertFailure { repository().uploadSavedPicture("family1", "c1", picture.toString(), "session") }
            .isInstanceOf(CancellationException::class)
    }

    @Test
    fun `a picture is downloaded once under the server's name`() = runTest {
        answer = byteArrayOf(4, 5, 6)

        val first = repository().downloadPicture("family1", "c1", "uuid_c1_1.jpg")
        val second = repository().downloadPicture("family1", "c1", "uuid_c1_1.jpg")

        val path = (first as Result.Success).data.toPath()
        assertThat(path.name).isEqualTo("uuid_c1_1.jpg")
        assertThat(fs.read(path) { readByteArray() }.toList()).isEqualTo(listOf<Byte>(4, 5, 6))
        assertThat(second).isEqualTo(first)
        assertThat(requests).containsExactly("/family/family1/chores/c1/image")
    }

    @Test
    fun `a picture the server does not have leaves no file`() = runTest {
        status = HttpStatusCode.NotFound

        val result = repository().downloadPicture("family1", "c1", "uuid_c1_1.jpg")

        assertThat(result).isEqualTo(Result.Error(DataError.Network.NOT_FOUND))
        assertThat(fs.listRecursively(dir).filter { fs.metadata(it).isRegularFile }.toList()).isEqualTo(emptyList<Path>())
    }

    @Test
    fun `a new picture deletes the old file only when no other chore shows it`() = runTest {
        val shared = savedPicture()
        listOf("t", "t_1").forEach { id -> dao.upsertChore(chore(id, icon = shared.toString())) }

        repository().saveCustomPicture("family1", "t_1", byteArrayOf(7), awaitsUpload = false)
        assertThat(fs.exists(shared)).isTrue()

        repository().saveCustomPicture("family1", "t", byteArrayOf(8), awaitsUpload = false)
        assertThat(fs.exists(shared)).isFalse()
        assertThat(fs.read(dao.chores.getValue("t").iconName!!.toPath()) { readByteArray() }.toList()).isEqualTo(listOf<Byte>(8))
    }

    @Test
    fun `a new picture is marked as unsent only when it awaits an upload`() = runTest {
        dao.upsertChore(chore("c1", icon = null))

        repository().saveCustomPicture("family1", "c1", byteArrayOf(7), awaitsUpload = true)
        assertThat(dao.chores.getValue("c1").unsentPicture).isEqualTo(dao.chores.getValue("c1").iconName)

        repository().saveCustomPicture("family1", "c1", byteArrayOf(8), awaitsUpload = false)
        assertThat(dao.chores.getValue("c1").unsentPicture).isNull()
        assertThat(requests).isEqualTo(emptyList<String>()) // the chore repository uploads
    }

    @Test
    fun `a picture is found again after the app folder moved and not when it is gone`() = runTest {
        val name = "uuid_c1_1.jpg"
        val current = (repository().downloadPicture("family1", "c1", name) as Result.Success).data

        assertThat(repository().findPicture(current)).isEqualTo(current)
        assertThat(repository().findPicture("/old/container/chore_images/$name")).isEqualTo(current)
        assertThat(repository().findPicture("/old/container/chore_images/gone.jpg")).isNull()
    }

    @Test
    fun `Windows picture paths are recognised as device files`() {
        val path = (ChoreImageStorage("C:\\Users\\x\\.familychore").picturesDirectory() / "uuid_c1_1.jpg").toString()

        assertThat(path).isEqualTo("C:\\Users\\x\\.familychore\\chore_images\\uuid_c1_1.jpg")
        assertThat(isLocalPicturePath(path)).isTrue()
        assertThat(isServerPictureName(path)).isFalse()
        assertThat(isCopyOf(path, "uuid_c1_1.jpg")).isTrue()
        assertThat(isLocalPicturePath("bundled:clean")).isFalse()
        assertThat(isLocalPicturePath("uuid_c1_1.jpg")).isFalse()
    }
}
