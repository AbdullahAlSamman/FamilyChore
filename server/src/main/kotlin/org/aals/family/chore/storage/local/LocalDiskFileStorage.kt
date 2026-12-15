package org.aals.family.chore.storage.local

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.aals.family.chore.storage.FileStorage
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

class LocalDiskFileStorage(baseDirectory: File) : FileStorage {

    private val canonicalBase = baseDirectory.canonicalFile

    init {
        if (!canonicalBase.exists()) {
            canonicalBase.mkdirs()
        }
    }

    private fun isInsideBase(file: File): Boolean = file.toPath().startsWith(canonicalBase.toPath())

    /** Splits a file id into segments, rejecting empty, "." and ".." segments. */
    private fun safeParts(fileId: String): List<String>? {
        val parts = fileId.split("/").filter { it.isNotEmpty() }
        if (parts.isEmpty() || parts.any { it == "." || it == ".." || it != File(it).name }) return null
        return parts
    }

    override suspend fun saveFile(familyId: String, choreId: String, fileName: String, inputStream: InputStream): String {
        return withContext(Dispatchers.IO) {
            val safeFileName = File(fileName).name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val fileIdName = UUID.randomUUID().toString() + "_" + safeFileName
            val familyDir = File(canonicalBase, File(familyId).name)
            val choreDir = File(familyDir, File(choreId).name)
            if (!choreDir.exists()) {
                choreDir.mkdirs()
            }
            val destination = File(choreDir, fileIdName).canonicalFile
            if (!isInsideBase(destination)) {
                throw IllegalArgumentException("Invalid destination file path")
            }
            try {
                inputStream.use { input ->
                    destination.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
            } catch (e: Throwable) {
                destination.delete()
                throw e
            }
            "${File(familyId).name}/${File(choreId).name}/$fileIdName"
        }
    }

    override suspend fun getFile(fileId: String): InputStream? {
        return withContext(Dispatchers.IO) {
            val parts = safeParts(fileId) ?: return@withContext null
            val safePath = parts.joinToString(File.separator)
            val targetFile = File(canonicalBase, safePath).canonicalFile
            if (targetFile.exists() && targetFile.isFile && isInsideBase(targetFile)) {
                targetFile.inputStream()
            } else {
                null
            }
        }
    }

    override suspend fun deleteFile(fileId: String): Boolean {
        return withContext(Dispatchers.IO) {
            val parts = safeParts(fileId) ?: return@withContext false
            val safePath = parts.joinToString(File.separator)
            val targetFile = File(canonicalBase, safePath).canonicalFile
            if (targetFile.exists() && targetFile.isFile && isInsideBase(targetFile)) {
                targetFile.delete()
            } else {
                false
            }
        }
    }
}
