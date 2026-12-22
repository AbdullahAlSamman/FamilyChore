package org.aals.family.chore.feature.auth.presentation.qr_scanner

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.nio.ByteBuffer

/** Reads a QR code from the brightness (Y) plane of a camera frame, on the device only. Not thread-safe. */
internal class QrDecoder {
    private val reader = QRCodeReader()
    private var frame = ByteArray(0)

    /** Text of the QR code in the frame, turned in any direction, or null when there is none. */
    fun decode(luminance: ByteBuffer, rowStride: Int, width: Int, height: Int): String? {
        // The camera may leave out the padding after the last row, so the buffer can be shorter than the frame.
        val size = rowStride * height
        if (frame.size != size) frame = ByteArray(size)
        luminance.rewind()
        luminance.get(frame, 0, minOf(luminance.remaining(), size))

        val source = PlanarYUVLuminanceSource(frame, rowStride, height, 0, 0, width, height, false)
        return try {
            reader.decode(BinaryBitmap(HybridBinarizer(source)), HINTS).text
        } catch (_: ReaderException) {
            null
        }
    }

    private companion object {
        val HINTS = mapOf(
            DecodeHintType.TRY_HARDER to true,
            // Invite codes do not name their charset: read them as UTF-8 instead of guessing.
            DecodeHintType.CHARACTER_SET to "UTF-8",
        )
    }
}
