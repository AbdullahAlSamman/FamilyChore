package org.aals.family.chore.core.data.repository

import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.IOException
import okio.Path.Companion.toPath
import okio.SYSTEM
import okio.buffer
import okio.use
import kotlin.time.Clock
import org.aals.family.chore.core.data.local.ChoreImageStorage
import org.aals.family.chore.core.data.local.dao.ChoreDao
import org.aals.family.chore.core.data.local.withoutLocation
import org.aals.family.chore.core.data.remote.ChoreDataSource
import org.aals.family.chore.core.domain.repository.ChoreImageRepository
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.EmptyResult
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.domain.util.randomUUID

class ChoreImageRepositoryImpl(
    private val choreDao: ChoreDao,
    private val storage: ChoreImageStorage,
    private val remoteDataSource: ChoreDataSource,
    private val logger: Logger,
) : ChoreImageRepository {

    override suspend fun getChoreImage(familyId: String, choreId: String): String? =
        choreDao.getChoreIcon(choreId, familyId)

    override suspend fun saveCustomPicture(
        familyId: String,
        choreId: String,
        imageBytes: ByteArray,
        awaitsUpload: Boolean
    ): EmptyResult<DataError> {
        return try {
            val fs = FileSystem.SYSTEM
            val dir = storage.picturesDirectory()
            fs.createDirectories(dir)

            val oldPath = choreDao.getChoreIcon(choreId, familyId)
            val unique = Clock.System.now().toEpochMilliseconds()
            val target = "$dir/${choreId}_$unique.jpg".toPath()

            fs.sink(target).buffer().use { write ->
                write.write(imageBytes)
            }

            choreDao.updateOwnPicture(choreId, familyId, target.toString(), target.toString().takeIf { awaitsUpload })
            logger.d { "Saved chore image for chore $choreId -> $target" }
            // An instance shares its template's file: delete it only when no chore shows it any more.
            if (oldPath != null && isLocalPicturePath(oldPath) && choreDao.countChoresWithIcon(oldPath) == 0) {
                deletePicture(oldPath)
            }
            Result.Success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.e { "saveCustomPicture failed for chore $choreId: $e" }
            Result.Error(DataError.Local.UNKNOWN)
        }
    }

    override suspend fun findPicture(filePath: String): String? = try {
        val fs = FileSystem.SYSTEM
        val path = filePath.toPath()
        listOf(path, storage.picturesDirectory() / path.name).firstOrNull { fs.exists(it) }?.toString()
    } catch (e: IOException) {
        logger.w { "Could not look up picture $filePath: $e" }
        null
    }

    override suspend fun savePreset(
        familyId: String,
        choreId: String,
        presetKey: String,
        awaitsUpload: Boolean
    ): EmptyResult<DataError> {
        return try {
            val iconName = "$BUNDLED_PREFIX$presetKey"
            choreDao.updateOwnPicture(choreId, familyId, iconName, iconName.takeIf { awaitsUpload })
            logger.d { "Saved preset picture for chore $choreId -> $iconName" }
            Result.Success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.e { "savePreset failed for chore $choreId: $e" }
            Result.Error(DataError.Local.UNKNOWN)
        }
    }

    override suspend fun downloadPicture(familyId: String, choreId: String, serverName: String): Result<String, DataError> {
        return try {
            val fs = FileSystem.SYSTEM
            val dir = storage.picturesDirectory()
            fs.createDirectories(dir)
            // Named like the server's file, so a later pull can tell whether this copy is still current.
            val target = "$dir/$serverName".toPath()
            if (fs.exists(target)) return Result.Success(target.toString())

            val imageBytes = when (val response = remoteDataSource.downloadChoreImage(familyId, choreId)) {
                is Result.Error -> return Result.Error(response.error)
                is Result.Success -> response.data
            }
            // Moved into place when complete: a file under the final name is never a partial one.
            val partial = "$dir/${randomUUID()}.part".toPath()
            fs.sink(partial).buffer().use { it.write(imageBytes) }
            fs.atomicMove(partial, target)
            logger.d { "Downloaded picture of chore $choreId -> $target" }
            Result.Success(target.toString())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.e { "downloadPicture failed for chore $choreId: $e" }
            Result.Error(DataError.Local.UNKNOWN)
        }
    }

    override suspend fun deletePicture(filePath: String) {
        try {
            FileSystem.SYSTEM.delete(filePath.toPath())
        } catch (e: IOException) {
            logger.w { "Failed to delete old picture $filePath: $e" }
        }
    }

    override suspend fun saveTempImage(imageBytes: ByteArray): Result<String, DataError> {
        return try {
            val fs = FileSystem.SYSTEM
            val dir = storage.picturesDirectory()
            fs.createDirectories(dir)

            val unique = Clock.System.now().toEpochMilliseconds()
            val target = "$dir/temp_$unique.jpg".toPath()

            fs.sink(target).buffer().use { write ->
                write.write(imageBytes)
            }

            logger.d { "Saved temp chore image to $target" }
            Result.Success(target.toString())
        } catch (e: Exception) {
            logger.e { "saveTempImage failed: $e" }
            Result.Error(DataError.Local.UNKNOWN)
        }
    }

    override suspend fun clearTempImage(filePath: String) {
        try {
            val fs = FileSystem.SYSTEM
            val path = filePath.toPath()
            if (fs.exists(path)) {
                fs.delete(path)
                logger.d { "Deleted temp chore image $filePath" }
            }
        } catch (e: Exception) {
            logger.w { "Failed to delete temp image $filePath: $e" }
        }
    }

    override suspend fun saveCustomPictureFromPath(
        familyId: String,
        choreId: String,
        filePath: String,
        awaitsUpload: Boolean
    ): EmptyResult<DataError> {
        return try {
            val fs = FileSystem.SYSTEM
            val sourcePath = filePath.toPath()
            if (!fs.exists(sourcePath)) {
                return Result.Error(DataError.Local.UNKNOWN)
            }

            val bytes = fs.source(sourcePath).buffer().use { it.readByteArray() }
            val result = saveCustomPicture(familyId, choreId, bytes, awaitsUpload)
            clearTempImage(filePath)
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.e { "saveCustomPictureFromPath failed for chore $choreId: $e" }
            Result.Error(DataError.Local.UNKNOWN)
        }
    }

    override suspend fun uploadSavedPicture(
        familyId: String,
        choreId: String,
        filePath: String,
        sessionToken: String
    ): EmptyResult<DataError> {
        return try {
            val fs = FileSystem.SYSTEM
            val path = findPicture(filePath)?.toPath()
            if (path == null) {
                logger.w { "Saved picture $filePath of chore $choreId is missing; not uploaded" }
                return Result.Error(DataError.Local.UNKNOWN)
            }
            // Here, the one way out of the device: the family sees the picture, not where it was taken.
            val bytes = withContext(Dispatchers.Default) {
                fs.source(path).buffer().use { it.readByteArray() }.withoutLocation()
            }
            remoteDataSource.uploadChoreImage(familyId, choreId, path.name, bytes, sessionToken)
        } catch (e: CancellationException) {
            throw e // cancelled: the create stays queued, not an upload failure
        } catch (e: Exception) {
            logger.e { "uploadSavedPicture failed for chore $choreId: $e" }
            Result.Error(DataError.Local.UNKNOWN)
        }
    }

    override suspend fun sendPreset(
        familyId: String,
        choreId: String,
        iconName: String,
        sessionToken: String
    ): EmptyResult<DataError> = remoteDataSource.updateChoreIcon(familyId, choreId, iconName, sessionToken)
}
