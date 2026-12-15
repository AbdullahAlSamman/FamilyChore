package org.aals.family.chore.core.data.repository

import co.touchlab.kermit.Logger
import okio.FileSystem
import okio.IOException
import okio.Path.Companion.toPath
import okio.SYSTEM
import okio.buffer
import okio.use
import kotlin.time.Clock
import org.aals.family.chore.core.data.local.ProfilePictureStorage
import org.aals.family.chore.core.data.local.dao.UserDao
import org.aals.family.chore.core.domain.repository.ProfilePictureRepository
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.EmptyResult
import org.aals.family.chore.core.domain.util.Result

const val BUNDLED_PREFIX = "bundled:"

class ProfilePictureRepositoryImpl(
    private val userDao: UserDao,
    private val storage: ProfilePictureStorage,
    private val logger: Logger,
) : ProfilePictureRepository {

    override suspend fun getProfilePicture(userId: String): String? =
        userDao.getProfilePicture(userId)

    override suspend fun saveCustomPicture(userId: String, imageBytes: ByteArray): EmptyResult<DataError.Local> {
        return try {
            val fs = FileSystem.SYSTEM
            val dir = storage.picturesDirectory()
            fs.createDirectories(dir)

            // Delete any previous local picture file to avoid orphaned images and free space.
            val oldPath = userDao.getProfilePicture(userId)
            if (oldPath != null && !oldPath.startsWith(BUNDLED_PREFIX)) {
                try {
                    fs.delete(oldPath.toPath())
                } catch (e: IOException) {
                    logger.w { "Failed to delete old picture $oldPath for $userId: $e" }
                }
            }

            // Use a unique filename so the path string in the DB changes on every save.
            // This forces the UI image loader (Coil) to treat it as a brand-new image and
            // reload the latest content immediately.
            val unique = Clock.System.now().toEpochMilliseconds()
            val target = "$dir/${userId}_$unique.jpg".toPath()

            fs.sink(target).buffer().use { write: okio.BufferedSink ->
                write.write(imageBytes)
            }

            userDao.updateProfilePicture(userId, target.toString())
            logger.d { "Saved profile picture for $userId -> $target" }
            Result.Success(Unit)
        } catch (e: Exception) {
            logger.e { "saveCustomPicture failed for $userId: $e" }
            Result.Error(DataError.Local.UNKNOWN)
        }
    }

    override suspend fun savePreset(userId: String, presetKey: String): EmptyResult<DataError.Local> {
        return try {
            userDao.updateProfilePicture(userId, "$BUNDLED_PREFIX$presetKey")
            logger.d { "Saved preset avatar for $userId -> $BUNDLED_PREFIX$presetKey" }
            Result.Success(Unit)
        } catch (e: Exception) {
            logger.e { "savePreset failed for $userId: $e" }
            Result.Error(DataError.Local.UNKNOWN)
        }
    }
}
