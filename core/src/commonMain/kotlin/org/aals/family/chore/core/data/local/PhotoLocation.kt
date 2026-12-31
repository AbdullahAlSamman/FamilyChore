package org.aals.family.chore.core.data.local

private const val TAG_GPS_IFD = 0x8825
private const val IFD_ENTRY_SIZE = 12
private const val MAX_IFD_ENTRIES = 512
private const val MAX_GPS_TAG = 0x1F

/** Longer than any real GPS value; a broken length must not wipe the picture. */
private const val MAX_GPS_VALUE_SIZE = 4096

/** A normal XMP packet fits in one JPEG segment. */
private const val MAX_XMP_SIZE = 65_000

private val POINTER_TYPES = setOf(4, 13)
private val TYPE_SIZES = intArrayOf(0, 1, 1, 2, 4, 8, 1, 1, 2, 4, 8, 4, 8, 4)
private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
private val PNG_METADATA_CHUNKS = setOf("eXIf", "iTXt", "tEXt", "zTXt")
private val XMP_START = "<rdf:RDF".encodeToByteArray()
private val XMP_END = "</rdf:RDF>".encodeToByteArray()

/**
 * The photo without where it was taken: no GPS data in its Exif blocks, and no XMP.
 * Works in place, so the picture, its orientation and all file offsets (JPEG, HEIC, WebP) stay as they are.
 * PNG checks a sum over each chunk, so there the metadata chunks are left out.
 */
internal fun ByteArray.withoutLocation(): ByteArray {
    if (startsWithAt(PNG_SIGNATURE, 0)) return withoutPngMetadata()
    val photo = copyOf()
    var i = 0
    while (i < photo.size - 7) {
        when (photo[i]) {
            'I'.code.toByte(), 'M'.code.toByte() -> TiffBlock.at(photo, i)?.removeGps()
            '<'.code.toByte() -> photo.blankXmpAt(i)
        }
        i++
    }
    return photo
}

/** An Exif block of [bytes], which starts with a TIFF header at [start]; its offsets count from there. */
private class TiffBlock(private val bytes: ByteArray, private val start: Int, private val bigEndian: Boolean) {

    fun removeGps() {
        val ifd = position(uint32(start + 4)) ?: return
        val count = entryCount(ifd) ?: return
        val entries = (0 until count).map { ifd + 2 + it * IFD_ENTRY_SIZE }
        // The bytes of a header also turn up by chance in picture data: only touch a real GPS pointer.
        val pointer = entries.firstOrNull {
            uint16(it) == TAG_GPS_IFD && uint16(it + 2) in POINTER_TYPES && uint32(it + 4) == 1L
        } ?: return
        position(uint32(pointer + 8))?.let(::wipeGpsDirectory)
        // Close the gap, so that no pointer to an empty directory is left; the link to the next one moves along.
        val end = ifd + 2 + count * IFD_ENTRY_SIZE + 4
        bytes.copyInto(bytes, pointer, pointer + IFD_ENTRY_SIZE, end)
        bytes.fill(0, end - IFD_ENTRY_SIZE, end)
        writeUint16(ifd, count - 1)
    }

    private fun wipeGpsDirectory(ifd: Int) {
        val count = entryCount(ifd) ?: return
        val entries = (0 until count).map { ifd + 2 + it * IFD_ENTRY_SIZE }
        if (entries.any { uint16(it) > MAX_GPS_TAG }) return
        entries.forEach { entry ->
            val size = (TYPE_SIZES.getOrElse(uint16(entry + 2)) { 0 }) * uint32(entry + 4)
            if (size in 5..MAX_GPS_VALUE_SIZE) {
                position(uint32(entry + 8))?.let { bytes.fill(0, it, minOf(bytes.size, it + size.toInt())) }
            }
        }
        bytes.fill(0, ifd, ifd + 2 + count * IFD_ENTRY_SIZE)
    }

    /** The number of entries of the directory at [ifd], or null if it does not fit in the file. */
    private fun entryCount(ifd: Int): Int? {
        if (ifd + 2 > bytes.size) return null
        val count = uint16(ifd)
        return count.takeIf { it in 1..MAX_IFD_ENTRIES && ifd + 2 + it * IFD_ENTRY_SIZE + 4 <= bytes.size }
    }

    private fun position(offset: Long): Int? = (start + offset).takeIf { offset >= 8 && it < bytes.size }?.toInt()

    private fun uint8(at: Int) = bytes[at].toInt() and 0xFF

    private fun uint16(at: Int) =
        if (bigEndian) (uint8(at) shl 8) or uint8(at + 1) else (uint8(at + 1) shl 8) or uint8(at)

    private fun uint32(at: Int): Long =
        if (bigEndian) (uint16(at).toLong() shl 16) or uint16(at + 2).toLong()
        else (uint16(at + 2).toLong() shl 16) or uint16(at).toLong()

    private fun writeUint16(at: Int, value: Int) {
        val high = (value shr 8).toByte()
        val low = value.toByte()
        bytes[at] = if (bigEndian) high else low
        bytes[at + 1] = if (bigEndian) low else high
    }

    companion object {
        private val BIG_ENDIAN = byteArrayOf(0x4D, 0x4D, 0, 42)
        private val LITTLE_ENDIAN = byteArrayOf(0x49, 0x49, 42, 0)

        fun at(bytes: ByteArray, start: Int): TiffBlock? = when {
            bytes.startsWithAt(BIG_ENDIAN, start) -> TiffBlock(bytes, start, bigEndian = true)
            bytes.startsWithAt(LITTLE_ENDIAN, start) -> TiffBlock(bytes, start, bigEndian = false)
            else -> null
        }
    }
}

/** Editors and some phones repeat the place in XMP; spaces keep the length. */
private fun ByteArray.blankXmpAt(start: Int) {
    if (!startsWithAt(XMP_START, start)) return
    val last = minOf(size, start + MAX_XMP_SIZE) - XMP_END.size
    val end = (start..last).firstOrNull { startsWithAt(XMP_END, it) } ?: return
    fill(' '.code.toByte(), start, end + XMP_END.size)
}

private fun ByteArray.withoutPngMetadata(): ByteArray {
    val kept = ArrayList<IntRange>()
    var at = PNG_SIGNATURE.size
    while (at + 12 <= size) {
        val length = (0..3).fold(0L) { sum, i -> (sum shl 8) or (this[at + i].toLong() and 0xFF) }
        val end = at + 12 + length
        if (end > size) break
        if (decodeToString(at + 4, at + 8) !in PNG_METADATA_CHUNKS) kept += at until end.toInt()
        at = end.toInt()
    }
    // A broken rest is kept as it is: decoders decide about it.
    if (at < size) kept += at until size
    val result = ByteArray(PNG_SIGNATURE.size + kept.sumOf { it.last - it.first + 1 })
    PNG_SIGNATURE.copyInto(result)
    var to = PNG_SIGNATURE.size
    kept.forEach { chunk ->
        copyInto(result, to, chunk.first, chunk.last + 1)
        to += chunk.last - chunk.first + 1
    }
    return result
}

private fun ByteArray.startsWithAt(prefix: ByteArray, at: Int): Boolean =
    at + prefix.size <= size && prefix.indices.all { this[at + it] == prefix[it] }
