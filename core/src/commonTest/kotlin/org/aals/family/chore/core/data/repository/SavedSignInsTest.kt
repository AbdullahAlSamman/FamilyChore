package org.aals.family.chore.core.data.repository

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import co.touchlab.kermit.Logger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.aals.family.chore.core.data.local.PinAttempts
import org.aals.family.chore.core.data.local.entity.UserEntity
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.domain.util.SlowPinHash
import org.aals.family.chore.core.domain.util.TimeProvider
import org.aals.family.chore.core.domain.util.toSha256
import kotlin.test.Test
import kotlin.time.Duration.Companion.days

class SavedSignInsTest {

    private val userDao = FakeUserDao()
    private val attemptStore = FakePinAttemptStore()
    private val tokenStorage = FakeTokenStorage()
    private var now = 1_000L
    private val signIns = newSignIns()

    private val mum = User("mum", "family1", "Mum", UserRole.PARENT)
    private val kid = User("kid", "family1", "Kid", UserRole.CHILD, requiresPin = false)
    private val pin = "1234".toSha256()
    private val wrong = "9999".toSha256()

    private fun newSignIns() =
        SavedSignIns(userDao, attemptStore, tokenStorage, object : TimeProvider { override fun now() = now }, Logger.withTag("Test"))

    private fun error(error: DataError.Network) = Result.Error(error)

    @Test
    fun `a remembered PIN is kept only as a slow hash and opens again`() = runTest {
        tokenStorage.saveFamilyId("family1")
        signIns.remember(mum, pin)

        val stored = userDao.users["mum"]?.pin
        assertThat(SlowPinHash.isSlowHash(stored)).isTrue()
        assertThat(stored!!.contains(pin)).isFalse()
        assertThat(signIns.check("mum", pin)).isEqualTo(Result.Success(Unit))
        assertThat(signIns.check("mum", wrong)).isEqualTo(error(DataError.Network.UNAUTHORIZED))
    }

    @Test
    fun `remembering keeps the local profile picture`() = runTest {
        userDao.users["mum"] = UserEntity("mum", "family1", "Old", "PARENT", null, true, "/local/mum.png")

        signIns.remember(mum, pin)

        assertThat(userDao.users["mum"]?.name).isEqualTo("Mum")
        assertThat(userDao.users["mum"]?.profilePicture).isEqualTo("/local/mum.png")
    }

    @Test
    fun `someone who never signed in here needs the server`() = runTest {
        tokenStorage.saveFamilyId("family1")
        userDao.users["mum"] = mum.toEntity()

        assertThat(signIns.check("mum", pin)).isEqualTo(error(DataError.Network.SIGN_IN_NEEDS_SERVER))
        assertThat(signIns.check("nobody", pin)).isEqualTo(error(DataError.Network.SIGN_IN_NEEDS_SERVER))
        assertThat(attemptStore.attempts.isEmpty()).isTrue()
    }

    @Test
    fun `a member of another family is refused`() = runTest {
        tokenStorage.saveFamilyId("family2")
        signIns.remember(mum, pin)

        assertThat(signIns.check("mum", pin)).isEqualTo(error(DataError.Network.SIGN_IN_NEEDS_SERVER))
    }

    @Test
    fun `a child enters without a PIN only if the last sign-in had none and none is required now`() = runTest {
        tokenStorage.saveFamilyId("family1")
        signIns.remember(kid, null)
        assertThat(signIns.check("kid", null)).isEqualTo(Result.Success(Unit))

        // A PIN was required since: this device cannot know it.
        userDao.saveServerUser(kid.copy(requiresPin = true).toEntity())
        assertThat(signIns.check("kid", null)).isEqualTo(error(DataError.Network.SIGN_IN_NEEDS_SERVER))

        signIns.remember(kid, pin)
        assertThat(signIns.check("kid", null)).isEqualTo(error(DataError.Network.FORBIDDEN))
    }

    @Test
    fun `five wrong PINs lock the user - also after a restart - until the time is over`() = runTest {
        tokenStorage.saveFamilyId("family1")
        signIns.remember(mum, pin)
        repeat(SavedSignIns.MAX_FAILURES) {
            assertThat(signIns.check("mum", wrong)).isEqualTo(error(DataError.Network.UNAUTHORIZED))
        }

        val restarted = newSignIns()
        assertThat(restarted.check("mum", pin)).isEqualTo(error(DataError.Network.TOO_MANY_REQUESTS))

        now += SavedSignIns.LOCKOUT.inWholeMilliseconds
        assertThat(restarted.check("mum", wrong)).isEqualTo(error(DataError.Network.UNAUTHORIZED))
        assertThat(attemptStore.attempts["mum"]).isEqualTo(PinAttempts(failures = 1))
        assertThat(restarted.check("mum", pin)).isEqualTo(Result.Success(Unit))
        assertThat(attemptStore.attempts["mum"]).isNull()
    }

    @Test
    fun `a clock set back does not make the lock longer`() = runTest {
        tokenStorage.saveFamilyId("family1")
        signIns.remember(mum, pin)
        val realTime = now
        now += 365.days.inWholeMilliseconds
        repeat(SavedSignIns.MAX_FAILURES) { signIns.check("mum", wrong) }
        now = realTime

        assertThat(signIns.check("mum", pin)).isEqualTo(error(DataError.Network.TOO_MANY_REQUESTS))
        // A second try must not start the 5 minutes again.
        now += SavedSignIns.LOCKOUT.inWholeMilliseconds - 1
        assertThat(signIns.check("mum", pin)).isEqualTo(error(DataError.Network.TOO_MANY_REQUESTS))
        now += 1
        assertThat(signIns.check("mum", pin)).isEqualTo(Result.Success(Unit))
    }

    @Test
    fun `parallel guesses do not get past the limit`() = runTest {
        tokenStorage.saveFamilyId("family1")
        signIns.remember(mum, pin)

        val results = List(8) { async { signIns.check("mum", wrong) } }.awaitAll()

        assertThat(results.count { it == error(DataError.Network.UNAUTHORIZED) }).isEqualTo(SavedSignIns.MAX_FAILURES)
        assertThat(results.count { it == error(DataError.Network.TOO_MANY_REQUESTS) }).isEqualTo(3)
    }

    @Test
    fun `a lock of one user leaves the others alone and a sign-in with the server ends it`() = runTest {
        tokenStorage.saveFamilyId("family1")
        signIns.remember(mum, pin)
        signIns.remember(kid, pin)
        repeat(SavedSignIns.MAX_FAILURES) { signIns.check("mum", wrong) }

        assertThat(signIns.check("kid", pin)).isEqualTo(Result.Success(Unit))
        signIns.remember(mum, pin)
        assertThat(signIns.check("mum", pin)).isEqualTo(Result.Success(Unit))
    }

    @Test
    fun `a PIN changed here replaces a saved one only`() = runTest {
        tokenStorage.saveFamilyId("family1")
        signIns.remember(mum, pin)
        userDao.users["kid"] = kid.toEntity()

        signIns.changePin("mum", wrong)
        signIns.changePin("kid", wrong)

        assertThat(signIns.check("mum", wrong)).isEqualTo(Result.Success(Unit))
        assertThat(userDao.users["kid"]?.pin).isNull()
    }

    @Test
    fun `forgetting removes one member or the whole family but no other family`() = runTest {
        val other = User("other", "family2", "Other", UserRole.PARENT)
        listOf(mum, kid, other).forEach { signIns.remember(it, pin) }

        signIns.forget("mum")
        assertThat(userDao.users.mapValues { it.value.pin != null }).isEqualTo(mapOf("mum" to false, "kid" to true, "other" to true))

        signIns.forgetFamily("family1")
        assertThat(userDao.users.mapValues { it.value.pin != null }).isEqualTo(mapOf("mum" to false, "kid" to false, "other" to true))
    }
}
