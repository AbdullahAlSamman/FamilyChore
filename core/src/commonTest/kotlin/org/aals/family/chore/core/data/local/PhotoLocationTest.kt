package org.aals.family.chore.core.data.local

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import kotlin.random.Random
import kotlin.test.Test

/** What a photo looks like to [withoutLocation]: picture data around an Exif block. */
internal object TestPhotos {
    /** Stands in for the coordinates; must not be found in a cleaned photo. */
    val COORDINATES = "SECRETPLACE-GPS-24-BYTES".encodeToByteArray()
    private val jpegStart = byteArrayOf(0xFF.toByte(), 0xD8.toByte())
    private val jpegEnd = byteArrayOf(0xFF.toByte(), 0xD9.toByte())

    fun jpeg(exif: ByteArray, xmp: String = ""): ByteArray =
        jpegStart + app1("Exif\u0000\u0000".encodeToByteArray() + exif) +
            (if (xmp.isEmpty()) byteArrayOf() else app1("http://ns.adobe.com/xap/1.0/\u0000$xmp".encodeToByteArray())) +
            ByteArray(500) { (it % 251).toByte() } + jpegEnd

    private fun app1(data: ByteArray): ByteArray = segment(0xE1, data)

    fun segment(marker: Int, data: ByteArray): ByteArray {
        val length = data.size + 2
        return byteArrayOf(0xFF.toByte(), marker.toByte(), (length shr 8).toByte(), length.toByte()) + data
    }

    /** A box of an MP4 video. */
    fun box(name: ByteArray, content: ByteArray): ByteArray {
        val size = content.size + 8
        return byteArrayOf(0, 0, (size shr 8).toByte(), size.toByte()) + name + content
    }

    /**
     * Header, then a directory with orientation, optionally a pointer to GPS data, and software;
     * then the GPS directory with a latitude of three fractions and, with [editorTag], a tag that is no GPS tag.
     */
    fun exif(bigEndian: Boolean, withGps: Boolean = true, editorTag: Boolean = false): ByteArray {
        val out = ArrayList<Byte>()
        fun number(value: Int, size: Int) {
            val bytes = (0 until size).map { (value shr (8 * it)).toByte() }
            out += if (bigEndian) bytes.reversed() else bytes
        }
        fun entry(tag: Int, type: Int, count: Int, value: Int, valueSize: Int = 4) {
            number(tag, 2); number(type, 2); number(count, 4); number(value, valueSize)
            repeat(4 - valueSize) { out += 0 }
        }
        val order = if (bigEndian) 'M' else 'I'
        repeat(2) { out += order.code.toByte() }
        number(42, 2)
        number(8, 4)
        val entries = if (withGps) 3 else 2
        val gps = 8 + 2 + entries * 12 + 4
        number(entries, 2)
        entry(tag = 0x0112, type = 3, count = 1, value = 6, valueSize = 2)
        if (withGps) entry(tag = 0x8825, type = 4, count = 1, value = gps)
        entry(tag = 0xA001, type = 3, count = 1, value = 1, valueSize = 2)
        number(0, 4)
        if (withGps) {
            val gpsEntries = if (editorTag) 3 else 2
            number(gpsEntries, 2)
            entry(tag = 1, type = 2, count = 2, value = 'N'.code, valueSize = 2)
            entry(tag = 2, type = 5, count = 3, value = gps + 2 + gpsEntries * 12 + 4)
            if (editorTag) entry(tag = 0xEA1C, type = 7, count = 100, value = 8)
            number(0, 4)
            out += COORDINATES.toList()
        }
        return out.toByteArray()
    }

    /** The tags of the first directory of the Exif block in [photo], with their values. */
    fun tags(photo: ByteArray, bigEndian: Boolean): Map<Int, Int> {
        val start = photo.indexOf(if (bigEndian) byteArrayOf(0x4D, 0x4D, 0, 42) else byteArrayOf(0x49, 0x49, 42, 0))
        fun uint16(at: Int): Int {
            val a = photo[start + at].toInt() and 0xFF
            val b = photo[start + at + 1].toInt() and 0xFF
            return if (bigEndian) (a shl 8) or b else (b shl 8) or a
        }
        return (0 until uint16(8)).associate { uint16(10 + it * 12) to uint16(10 + it * 12 + 8) }
    }
}

internal fun ByteArray.indexOf(part: ByteArray): Int =
    (0..size - part.size).firstOrNull { at -> part.indices.all { this[at + it] == part[it] } } ?: -1

internal operator fun ByteArray.contains(part: ByteArray): Boolean = indexOf(part) >= 0

class PhotoLocationTest {

    @Test
    fun `the place is gone and the orientation stays in both byte orders`() {
        listOf(true, false).forEach { bigEndian ->
            val photo = TestPhotos.jpeg(TestPhotos.exif(bigEndian))
            assertThat(TestPhotos.COORDINATES in photo).isTrue()

            val cleaned = photo.withoutLocation()

            assertThat(TestPhotos.COORDINATES in cleaned).isFalse()
            assertThat(TestPhotos.tags(cleaned, bigEndian)).isEqualTo(mapOf(0x0112 to 6, 0xA001 to 1))
            // Same length and same picture data: HEIC and multi-picture files point into the file by offset.
            assertThat(cleaned.size).isEqualTo(photo.size)
            assertThat(cleaned.takeLast(502)).isEqualTo(photo.takeLast(502))
        }
    }

    @Test
    fun `every Exif block is cleaned wherever it is in the file`() {
        val heicLike = "    ftypheic".encodeToByteArray() + ByteArray(40) +
            TestPhotos.exif(bigEndian = true) + ByteArray(33) { 7 } + TestPhotos.exif(bigEndian = false)

        val cleaned = heicLike.withoutLocation()

        assertThat(TestPhotos.COORDINATES in cleaned).isFalse()
        assertThat(cleaned.size).isEqualTo(heicLike.size)
    }

    @Test
    fun `the place in XMP is gone`() {
        val xmp = """<x:xmpmeta><rdf:RDF><rdf:Description exif:GPSLatitude="33,20.1N"/></rdf:RDF></x:xmpmeta>"""
        val photo = TestPhotos.jpeg(TestPhotos.exif(bigEndian = true), xmp)

        val cleaned = photo.withoutLocation()

        assertThat("GPSLatitude".encodeToByteArray() in cleaned).isFalse()
        assertThat(cleaned.size).isEqualTo(photo.size)
    }

    @Test
    fun `the coordinates are gone although an editor added its own tag to them`() {
        val photo = TestPhotos.jpeg(TestPhotos.exif(bigEndian = true, editorTag = true))
        assertThat(TestPhotos.COORDINATES in photo).isTrue()

        val cleaned = photo.withoutLocation()

        assertThat(TestPhotos.COORDINATES in cleaned).isFalse()
        // The value of the unknown tag points at the first directory, which must survive.
        assertThat(TestPhotos.tags(cleaned, bigEndian = true)).isEqualTo(mapOf(0x0112 to 6, 0xA001 to 1))
    }

    @Test
    fun `a long XMP is gone from a file without segments`() {
        val history = "<rdf:li>قص</rdf:li>\n".repeat(5_000)
        val xmp = "<rdf:RDF>$history<rdf:Description exif:GPSLatitude=\"33,20.1N\"/></rdf:RDF>".encodeToByteArray()
        assertThat(xmp.size > 65_535).isTrue()
        val start = "    ftypheic".encodeToByteArray() + ByteArray(40)
        val picture = ByteArray(500) { (it % 251).toByte() }

        val cleaned = (start + xmp + picture).withoutLocation()

        assertThat(cleaned.toList()).isEqualTo((start + ByteArray(xmp.size) { 0x20 } + picture).toList())
    }

    @Test
    fun `an XMP without its end is gone and the picture stays`() {
        val picture = ByteArray(500) { (it % 251).toByte() }
        val broken = "<rdf:RDF><rdf:Description exif:GPSLatitude=\"33,20.1N\"/>".encodeToByteArray()
        val later = "<rdf:RDF></rdf:RDF>".encodeToByteArray()

        val cleaned = (ByteArray(20) + broken + picture + later).withoutLocation()

        assertThat("GPSLatitude".encodeToByteArray() in cleaned).isFalse()
        assertThat(picture in cleaned).isTrue()
    }

    @Test
    fun `an XMP over several JPEG segments is gone and the segments stay`() {
        val header = "http://ns.adobe.com/xmp/extension/\u0000".encodeToByteArray()
        val first = header + "<rdf:RDF><rdf:Description ".encodeToByteArray()
        val second = header + "exif:GPSLatitude=\"33,20.1N\"/></rdf:RDF>".encodeToByteArray()
        fun photo(first: ByteArray, second: ByteArray) = byteArrayOf(0xFF.toByte(), 0xD8.toByte()) +
            TestPhotos.segment(0xE1, first) + TestPhotos.segment(0xE1, second) + ByteArray(500) { (it % 251).toByte() }

        val cleaned = photo(first, second).withoutLocation()

        assertThat(cleaned.toList()).isEqualTo(photo(ByteArray(first.size), ByteArray(second.size)).toList())
    }

    @Test
    fun `the place names of IPTC are gone`() {
        val iptc = "Photoshop 3.0\u00008BIM".encodeToByteArray() + byteArrayOf(4, 4, 0, 0, 0, 0, 0, 13, 0x1C, 2, 90, 0, 8) +
            "Damascus".encodeToByteArray()
        fun photo(data: ByteArray) = byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + TestPhotos.segment(0xED, data) +
            ByteArray(500) { (it % 251).toByte() }

        assertThat(photo(iptc).withoutLocation().toList()).isEqualTo(photo(ByteArray(iptc.size)).toList())
    }

    @Test
    fun `the video of a motion photo loses its location boxes`() {
        val xyz = byteArrayOf(0xA9.toByte(), 0x78, 0x79, 0x7A)
        val place = byteArrayOf(0, 18, 0x15, 0xC7.toByte()) + "+33.5138+036.2765/".encodeToByteArray()
        val loci = ByteArray(4) + byteArrayOf(0x15, 0xC7.toByte()) + "Damascus\u0000".encodeToByteArray() + ByteArray(13) { 5 }
        fun photo(first: ByteArray, second: ByteArray) =
            TestPhotos.jpeg(TestPhotos.exif(bigEndian = true, withGps = false)) + first + second + ByteArray(30) { 9 }
        val free = "free".encodeToByteArray()

        val cleaned = photo(TestPhotos.box(xyz, place), TestPhotos.box("loci".encodeToByteArray(), loci)).withoutLocation()

        assertThat(cleaned.toList()).isEqualTo(
            photo(TestPhotos.box(free, ByteArray(place.size)), TestPhotos.box(free, ByteArray(loci.size))).toList()
        )
    }

    @Test
    fun `picture data that only looks like a location box stays`() {
        val lookalikes = "loci".encodeToByteArray() + ByteArray(20) { 0x7F } + // no flags
            byteArrayOf(0x7F, 0, 0, 0) + "loci".encodeToByteArray() + ByteArray(20) // longer than the file

        assertThat(lookalikes.withoutLocation().toList()).isEqualTo(lookalikes.toList())
    }

    @Test
    fun `a photo without a place is unchanged`() {
        val photo = TestPhotos.jpeg(TestPhotos.exif(bigEndian = false, withGps = false))

        assertThat(photo.withoutLocation().toList()).isEqualTo(photo.toList())
        assertThat(byteArrayOf().withoutLocation().size).isEqualTo(0)
        assertThat(byteArrayOf(0x4D, 0x4D, 0).withoutLocation().toList()).isEqualTo(listOf<Byte>(0x4D, 0x4D, 0))
    }

    @Test
    fun `a PNG loses its metadata chunks and keeps the others`() {
        fun chunk(type: String, data: ByteArray) =
            byteArrayOf(0, 0, 0, data.size.toByte()) + type.encodeToByteArray() + data + byteArrayOf(1, 2, 3, 4)
        val signature = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val header = chunk("IHDR", ByteArray(13))
        val picture = chunk("IDAT", byteArrayOf(9, 8, 7))
        val end = chunk("IEND", byteArrayOf())
        val photo = signature + header + chunk("eXIf", TestPhotos.exif(bigEndian = true)) +
            chunk("iTXt", "XML:com.adobe.xmp".encodeToByteArray()) + picture + end

        assertThat(photo.withoutLocation().toList()).isEqualTo((signature + header + picture + end).toList())
    }

    @Test
    fun `broken files do not crash`() {
        val photo = TestPhotos.segment(0xED, "Photoshop 3.0\u0000".encodeToByteArray()) +
            TestPhotos.box("loci".encodeToByteArray(), ByteArray(20)) +
            TestPhotos.jpeg(TestPhotos.exif(bigEndian = true, editorTag = true), "<rdf:RDF></rdf:RDF>")
        photo.indices.forEach { photo.copyOf(it).withoutLocation() }

        val random = Random(96)
        repeat(2_000) {
            val broken = photo.copyOf()
            repeat(4) { broken[random.nextInt(200)] = random.nextInt().toByte() }
            assertThat(broken.withoutLocation().size).isEqualTo(broken.size)
        }
    }
}
