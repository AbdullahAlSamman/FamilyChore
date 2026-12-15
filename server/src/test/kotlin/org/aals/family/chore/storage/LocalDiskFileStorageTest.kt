package org.aals.family.chore.storage

import kotlinx.coroutines.runBlocking
import org.aals.family.chore.storage.local.LocalDiskFileStorage
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class LocalDiskFileStorageTest {

    private val root = createTempDirectory("storage").toFile()
    private val storage = LocalDiskFileStorage(File(root, "storage"))

    @Test
    fun savedFileCanBeReadBack() { runBlocking {
        val id = storage.saveFile("fam", "chore", "a.jpg", "x".byteInputStream())
        assertEquals("x", storage.getFile(id)!!.use { it.readBytes().decodeToString() })
    } }

    @Test
    fun traversalToOtherFamilyIsRejected() { runBlocking {
        val other = storage.saveFile("famB", "c2", "b.jpg", "secret".byteInputStream())
        val traversal = "famA/c1/../../$other"
        assertNull(storage.getFile(traversal))
        assertNotNull(storage.getFile(other))
    } }

    @Test
    fun siblingDirectoryWithSharedPrefixIsRejected() { runBlocking {
        File(root, "storage-evil").mkdirs()
        File(root, "storage-evil/x.txt").writeText("evil")
        assertNull(storage.getFile("../storage-evil/x.txt"))
    } }

    @Test
    fun failedWriteLeavesNoPartialFile() { runBlocking {
        val failing = object : java.io.InputStream() {
            var n = 0
            override fun read(): Int = if (n++ < 3) 1 else throw java.io.IOException("boom")
        }
        runCatching { storage.saveFile("fam", "chore", "a.jpg", failing) }
        val dir = File(File(root, "storage"), "fam/chore")
        assertEquals(0, dir.listFiles()?.size ?: 0)
    } }
}
