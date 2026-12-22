package org.aals.family.chore.core.domain.repository

import kotlinx.coroutines.flow.Flow
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.RefusedChange
import org.aals.family.chore.core.domain.model.RemoteChange
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.EmptyResult
import org.aals.family.chore.core.domain.util.Result

interface ChoreRepository {
    fun getChoresForFamily(familyId: String): Flow<List<Chore>>
    fun getChoresForUser(userId: String): Flow<List<Chore>>
    
    /** Saves and sends [chore]. Unreachable or 5xx: queued, success. Error: refused and removed. */
    suspend fun createChore(chore: Chore): Result<Unit, DataError>
    suspend fun uploadPhotoProof(
        familyId: String,
        choreId: String,
        fileName: String,
        photoBytes: ByteArray
    ): Result<String, DataError>
    suspend fun downloadPhotoProof(
        familyId: String,
        choreId: String,
        proofFileId: String
    ): Result<ByteArray, DataError>
    /** Changes and sends the status. Unreachable: queued, success. Error: refused and restored; NOT_FOUND: never saved. */
    suspend fun updateChoreStatus(
        familyId: String,
        choreId: String, 
        newStatus: ChoreStatus, 
        adminId: String? = null // Optional adminId if approval is needed
    ): Result<Unit, DataError>
    
    /** Sends queued creates and status changes, then pulls the family's chores and their missing pictures. */
    suspend fun syncChores(familyId: String): Result<Unit, DataError>

    /** Queued changes the server refused for good; see [RefusedChange]. Kept until collected, each delivered once. */
    val refusedChanges: Flow<RefusedChange>
    
    /** Changes made on other devices while collected; also reports a ledger change after a reconnect, as one may have been missed. */
    fun observeRemoteChanges(familyId: String): Flow<RemoteChange>

    suspend fun saveChoreImage(familyId: String, choreId: String, imageBytes: ByteArray): EmptyResult<DataError>
    suspend fun saveChoreImagePreset(familyId: String, choreId: String, presetKey: String): EmptyResult<DataError>

    suspend fun saveTempChoreImage(imageBytes: ByteArray): Result<String, DataError>
    suspend fun clearTempChoreImage(filePath: String)
    suspend fun saveChoreImageFromPath(familyId: String, choreId: String, filePath: String): EmptyResult<DataError>
}
