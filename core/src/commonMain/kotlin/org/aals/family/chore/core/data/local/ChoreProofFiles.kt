package org.aals.family.chore.core.data.local

import co.touchlab.kermit.Logger
import okio.FileSystem
import okio.IOException
import okio.SYSTEM
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.EmptyResult
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.domain.util.randomUUID

/** Photo proofs of single-device mode. Known by file name only: iOS can move the app's folder. */
class ChoreProofFiles(
    private val storage: ChoreImageStorage,
    private val logger: Logger,
) {
    private val fs = FileSystem.SYSTEM

    fun save(fileName: String, photoBytes: ByteArray): EmptyResult<DataError.Local> = try {
        val dir = storage.proofsDirectory()
        fs.createDirectories(dir)
        // Moved into place when complete: a file under the final name is never a partial one.
        val partial = dir / "${randomUUID()}.part"
        fs.write(partial) { write(photoBytes) }
        fs.atomicMove(partial, dir / fileName)
        Result.Success(Unit)
    } catch (e: IOException) {
        logger.e(e) { "Could not save proof $fileName" }
        Result.Error(DataError.Local.UNKNOWN)
    }

    fun read(fileName: String): Result<ByteArray, DataError.Local> = try {
        Result.Success(fs.read(storage.proofsDirectory() / fileName) { readByteArray() })
    } catch (e: IOException) {
        logger.e(e) { "Could not read proof $fileName" }
        Result.Error(DataError.Local.NOT_FOUND)
    }
}
