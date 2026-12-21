package org.aals.family.chore.core.data.repository

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isTrue
import co.touchlab.kermit.Logger
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path
import okio.SYSTEM
import org.aals.family.chore.core.data.local.ChoreImageStorage
import org.aals.family.chore.core.data.remote.BaseUrlProvider
import org.aals.family.chore.core.data.remote.ChoreDataSource
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

/** [ChoreImageRepositoryImpl.uploadSavedPicture] after a queued create. */
class ChoreImageRepositoryImplTest {

    private val fs = FileSystem.SYSTEM
    private lateinit var dir: Path
    private val requests = mutableListOf<String>()
    private val authorizations = mutableListOf<String?>()
    private var cancelUpload = false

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
        choreDao = FakeChoreDao(),
        storage = ChoreImageStorage(dir.toString()),
        remoteDataSource = ChoreDataSource(
            HttpClient(MockEngine { request ->
                requests += request.url.encodedPath
                authorizations += request.headers[HttpHeaders.Authorization]
                if (cancelUpload) throw CancellationException("sync cancelled")
                respond("", HttpStatusCode.OK)
            }),
            baseUrlProvider = object : BaseUrlProvider { override suspend fun getBaseUrl() = "http://localhost:8080" },
            logger = Logger.withTag("ChoreImageRepositoryImplTest"),
        ),
        logger = Logger.withTag("ChoreImageRepositoryImplTest"),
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
}
