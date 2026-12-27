package org.aals.family.chore.core.domain.util

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotEqualTo
import assertk.assertions.isTrue
import okio.ByteString.Companion.encodeUtf8
import kotlin.test.Test

class SlowPinHashTest {

    private val pinHash = "1234".toSha256()

    @Test
    fun `pbkdf2 matches the published SHA-256 vectors`() {
        fun key(iterations: Int) = pbkdf2Sha256("password".encodeUtf8(), "salt".encodeUtf8(), iterations).hex()

        assertThat(key(1)).isEqualTo("120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b")
        assertThat(key(2)).isEqualTo("ae4d0c95af6b46d32d0adff928f06dd02a303f8ef3c251dfd6e2d85a95474c43")
        assertThat(key(4096)).isEqualTo("c5e478d59288c841aa530db6845c4c8d962893a001ce4e11a4963873aa98134a")
    }

    @Test
    fun `only the same PIN matches`() {
        val stored = SlowPinHash.create(pinHash, iterations = 10)

        assertThat(SlowPinHash.matches(stored, pinHash)).isTrue()
        assertThat(SlowPinHash.matches(stored, "1235".toSha256())).isFalse()
    }

    @Test
    fun `every hash has its own salt and never contains the PIN hash`() {
        val first = SlowPinHash.create(pinHash, iterations = 10)
        val second = SlowPinHash.create(pinHash, iterations = 10)

        assertThat(first).isNotEqualTo(second)
        assertThat(first.contains(pinHash)).isFalse()
    }

    @Test
    fun `a hash made with another cost still matches`() {
        assertThat(SlowPinHash.matches(SlowPinHash.create(pinHash, iterations = 7), pinHash)).isTrue()
    }

    @Test
    fun `other stored values never match`() {
        // A plain SHA-256 is what single-device mode keeps in the same column.
        for (stored in listOf(pinHash, "", "none", "pbkdf2$10$00", "pbkdf2\$x$00$00", "pbkdf2$0$00$00", "pbkdf2$1\$zz$00")) {
            assertThat(SlowPinHash.matches(stored, pinHash)).isFalse()
        }
        assertThat(SlowPinHash.isSlowHash(pinHash)).isFalse()
        assertThat(SlowPinHash.isSlowHash(null)).isFalse()
    }
}
