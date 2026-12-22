package org.aals.family.chore.core.domain.repository

import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.EmptyResult
import org.aals.family.chore.core.domain.util.Result

/**
 * Stores and retrieves the local chore images or infographics (icons) for a chore.
 *
 * A "path" stored in the DB (iconName) may be:
 *  - a `file://...` absolute path to a copied image in app-private storage, or
 *  - a bundled preset marker like `bundled:<name>` referencing a compose resource.
 */
interface ChoreImageRepository {
    /** Returns the stored chore image reference for [choreId], or null if none. */
    suspend fun getChoreImage(familyId: String, choreId: String): String?

    /** Saves a custom image locally; [awaitsUpload] marks it as not on the server yet. Never uploads. */
    suspend fun saveCustomPicture(
        familyId: String,
        choreId: String,
        imageBytes: ByteArray,
        awaitsUpload: Boolean
    ): EmptyResult<DataError>

    /** [filePath] if the file exists, else the same file in today's pictures folder (iOS can move it), else null. */
    suspend fun findPicture(filePath: String): String?

    /** Shows a bundled preset, or no picture if [presetKey] is empty; [awaitsUpload] marks it as not on the server yet. */
    suspend fun savePreset(familyId: String, choreId: String, presetKey: String, awaitsUpload: Boolean): EmptyResult<DataError>

    /** Local path of the server picture [serverName], downloaded if missing; the caller stores it on its chores. */
    suspend fun downloadPicture(familyId: String, choreId: String, serverName: String): Result<String, DataError>

    /** Deletes a saved picture no chore shows any more. */
    suspend fun deletePicture(filePath: String)

    /** Saves raw image bytes to a temporary local file and returns the file path. */
    suspend fun saveTempImage(imageBytes: ByteArray): Result<String, DataError>

    /** Removes a temporary image file if it exists. */
    suspend fun clearTempImage(filePath: String)

    /** [saveCustomPicture] from a temporary file, which is then deleted. */
    suspend fun saveCustomPictureFromPath(
        familyId: String,
        choreId: String,
        filePath: String,
        awaitsUpload: Boolean
    ): EmptyResult<DataError>

    /** Uploads the saved local picture [filePath] for [choreId] with the queue's [sessionToken]; keeps the local file. */
    suspend fun uploadSavedPicture(familyId: String, choreId: String, filePath: String, sessionToken: String): EmptyResult<DataError>

    /** Sends the preset reference [iconName] of [choreId] with the queue's [sessionToken]. */
    suspend fun sendPreset(familyId: String, choreId: String, iconName: String, sessionToken: String): EmptyResult<DataError>
}
