package org.aals.family.chore.feature.auth.presentation.qr_scanner

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import com.google.zxing.BarcodeFormat
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.serialization.json.Json
import org.aals.family.chore.core.domain.model.PairingToken
import org.aals.family.chore.core.domain.model.UserRole
import java.nio.ByteBuffer
import kotlin.random.Random
import kotlin.test.Test

class QrDecoderTest {

    private val decoder = QrDecoder()

    private val invite = PairingToken(
        token = "f3b1c2d4-5e6f-4a7b-8c9d-0e1f2a3b4c5d",
        serverIp = "http://192.168.178.123:8080",
        familyId = "0a1b2c3d-4e5f-4061-8273-94a5b6c7d8e9",
        userId = "9e8d7c6b-5a49-4382-9716-05f4e3d2c1b0",
        familyName = "عائلة السمان الكبيرة",
        role = UserRole.CHILD
    )
    private val inviteJson = Json.encodeToString(invite)

    @Test
    fun `reads an invite with an Arabic family name`() {
        val text = decoder.decode(frame(inviteJson))

        assertThat(text).isEqualTo(inviteJson)
        assertThat(Json.decodeFromString<PairingToken>(text!!)).isEqualTo(invite)
    }

    @Test
    fun `reads a frame with padded rows, with and without padding after the last row`() {
        val stride = WIDTH + 64

        assertThat(decoder.decode(frame(inviteJson, stride), stride)).isEqualTo(inviteJson)
        assertThat(decoder.decode(frame(inviteJson, stride, lastRowPadded = false), stride)).isEqualTo(inviteJson)
    }

    @Test
    fun `reads a code turned in any direction`() {
        listOf(90, 180, 270).forEach { degrees ->
            assertThat(decoder.decode(frame(inviteJson, degrees = degrees)), "$degrees degrees").isEqualTo(inviteJson)
        }
    }

    @Test
    fun `reads dim and noisy frames`() {
        assertThat(decoder.decode(frame(inviteJson, dark = 60, light = 140, noise = 20))).isEqualTo(inviteJson)
    }

    @Test
    fun `finds nothing in a frame without a code and still reads the next one`() {
        assertThat(decoder.decode(ByteBuffer.allocateDirect(WIDTH * HEIGHT))).isNull()
        val noise = ByteBuffer.wrap(Random(1).nextBytes(WIDTH * HEIGHT))
        assertThat(decoder.decode(noise)).isNull()

        assertThat(decoder.decode(frame("next"))).isNotNull().isEqualTo("next")
    }

    private fun QrDecoder.decode(luminance: ByteBuffer, stride: Int = WIDTH) = decode(luminance, stride, WIDTH, HEIGHT)

    /** A camera frame, as a direct buffer like the camera's, with the code in its middle. */
    private fun frame(
        content: String,
        stride: Int = WIDTH,
        lastRowPadded: Boolean = true,
        degrees: Int = 0,
        dark: Int = 20,
        light: Int = 230,
        noise: Int = 0
    ): ByteBuffer {
        val code = qrCode(content).apply { rotate(degrees) }
        val left = (WIDTH - code.width) / 2
        val top = (HEIGHT - code.height) / 2
        val random = Random(1)
        val size = if (lastRowPadded) stride * HEIGHT else stride * (HEIGHT - 1) + WIDTH
        val buffer = ByteBuffer.allocateDirect(size)
        for (index in 0 until size) {
            val x = index % stride - left
            val y = index / stride - top
            val isDark = x in 0 until code.width && y in 0 until code.height && code[x, y]
            val shade = (if (isDark) dark else light) + if (noise > 0) random.nextInt(-noise, noise + 1) else 0
            buffer.put(index, shade.toByte())
        }
        return buffer
    }

    /** UTF-8 bytes without a charset mark, like the app's own invite code; ZXing's UTF-8 hint would add the mark. */
    private fun qrCode(content: String): BitMatrix =
        QRCodeWriter().encode(String(content.toByteArray(), Charsets.ISO_8859_1), BarcodeFormat.QR_CODE, CODE_SIZE, CODE_SIZE)

    private companion object {
        const val WIDTH = 1280
        const val HEIGHT = 720
        const val CODE_SIZE = 400
    }
}
