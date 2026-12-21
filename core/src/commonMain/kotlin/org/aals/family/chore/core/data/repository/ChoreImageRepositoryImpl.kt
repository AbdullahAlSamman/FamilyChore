package org.aals.family.chore.core.data.repository

import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import okio.FileSystem
import okio.IOException
import okio.Path.Companion.toPath
import okio.SYSTEM
import okio.buffer
import okio.use
import kotlin.time.Clock
import org.aals.family.chore.core.data.local.ChoreImageStorage
import org.aals.family.chore.core.data.local.dao.ChoreDao
import org.aals.family.chore.core.data.local.entity.SyncState
import org.aals.family.chore.core.data.remote.ChoreDataSource
import org.aals.family.chore.core.domain.repository.ChoreImageRepository
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.EmptyResult
import org.aals.family.chore.core.domain.util.Result

class ChoreImageRepositoryImpl(
    private val choreDao: ChoreDao,
    private val storage: ChoreImageStorage,
    private val remoteDataSource: ChoreDataSource,
    private val logger: Logger,
) : ChoreImageRepository {

    override suspend fun getChoreImage(familyId: String, choreId: String): String? =
        choreDao.getChoreIcon(choreId, familyId)

    override suspend fun saveCustomPicture(familyId: String, choreId: String, imageBytes: ByteArray): EmptyResult<DataError> {
        return try {
            val fs = FileSystem.SYSTEM
            val dir = storage.picturesDirectory()
            fs.createDirectories(dir)

            // Delete any previous local picture file to avoid orphaned images
            val oldPath = choreDao.getChoreIcon(choreId, familyId)
            if (oldPath != null && !oldPath.startsWith(BUNDLED_PREFIX)) {
                try {
                    fs.delete(oldPath.toPath())
                } catch (e: IOException) {
                    logger.w { "Failed to delete old picture $oldPath for chore $choreId: $e" }
                }
            }

            val unique = Clock.System.now().toEpochMilliseconds()
            val target = "$dir/${choreId}_$unique.jpg".toPath()

            fs.sink(target).buffer().use { write ->
                write.write(imageBytes)
            }

            choreDao.updateChoreIcon(choreId, familyId, target.toString())
            logger.d { "Saved chore image for chore $choreId -> $target" }

            if (choreDao.getChoreById(choreId, familyId)?.syncState == SyncState.PENDING_CREATE.name) {
                logger.d { "Chore $choreId is not on the server yet; its picture is sent with the queued create" }
                return Result.Success(Unit)
            }

            // Upload to server
            val uploadResult = remoteDataSource.uploadChoreImage(familyId, choreId, "${choreId}_$unique.jpg", imageBytes)
            if (uploadResult is Result.Error) {
                logger.e { "Failed to upload chore image to server: ${uploadResult.error}" }
                return Result.Error(uploadResult.error)
            }

            Result.Success(Unit)
        } catch (e: Exception) {
            logger.e { "saveCustomPicture failed for chore $choreId: $e" }
            Result.Error(DataError.Local.UNKNOWN)
        }
    }

    override suspend fun savePreset(familyId: String, choreId: String, presetKey: String): EmptyResult<DataError> {
        return try {
            choreDao.updateChoreIcon(choreId, familyId, "$BUNDLED_PREFIX$presetKey")
            logger.d { "Saved preset avatar for chore $choreId -> $BUNDLED_PREFIX$presetKey" }
            Result.Success(Unit)
        } catch (e: Exception) {
            logger.e { "savePreset failed for chore $choreId: $e" }
            Result.Error(DataError.Local.UNKNOWN)
        }
    }

    override suspend fun downloadImage(familyId: String, choreId: String): EmptyResult<DataError> {
        return try {
            val response = remoteDataSource.downloadChoreImage(familyId, choreId)
            if (response is Result.Error) {
                return Result.Error(response.error)
            }

            val imageBytes = (response as Result.Success).data

            val fs = FileSystem.SYSTEM
            val dir = storage.picturesDirectory()
            fs.createDirectories(dir)

            val oldPath = choreDao.getChoreIcon(choreId, familyId)
            if (oldPath != null && !oldPath.startsWith(BUNDLED_PREFIX)) {
                try {
                    fs.delete(oldPath.toPath())
                } catch (e: IOException) {
                    logger.w { "Failed to delete old picture $oldPath for chore $choreId: $e" }
                }
            }

            val unique = Clock.System.now().toEpochMilliseconds()
            val target = "$dir/${choreId}_$unique.jpg".toPath()

            fs.sink(target).buffer().use { write ->
                write.write(imageBytes)
            }

            choreDao.updateChoreIcon(choreId, familyId, target.toString())
            logger.d { "Downloaded and saved chore image for chore $choreId -> $target" }

            Result.Success(Unit)
        } catch (e: Exception) {
            logger.e { "downloadImage failed for chore $choreId: $e" }
            Result.Error(DataError.Local.UNKNOWN)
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

    override suspend fun saveCustomPictureFromPath(familyId: String, choreId: String, filePath: String): EmptyResult<DataError> {
        return try {
            val fs = FileSystem.SYSTEM
            val sourcePath = filePath.toPath()
            if (!fs.exists(sourcePath)) {
                return Result.Error(DataError.Local.UNKNOWN)
            }

            val bytes = fs.source(sourcePath).buffer().use { it.readByteArray() }
            val result = saveCustomPicture(familyId, choreId, bytes)
            clearTempImage(filePath)
            result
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
            val path = filePath.toPath()
            val fs = FileSystem.SYSTEM
            if (!fs.exists(path)) {
                logger.w { "Saved picture $filePath of chore $choreId is missing; not uploaded" }
                return Result.Error(DataError.Local.UNKNOWN)
            }
            val bytes = fs.source(path).buffer().use { it.readByteArray() }
            remoteDataSource.uploadChoreImage(familyId, choreId, path.name, bytes, sessionToken)
        } catch (e: CancellationException) {
            throw e // cancelled: the create stays queued, not an upload failure
        } catch (e: Exception) {
            logger.e { "uploadSavedPicture failed for chore $choreId: $e" }
            Result.Error(DataError.Local.UNKNOWN)
        }
    }
}
