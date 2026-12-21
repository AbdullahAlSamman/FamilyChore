package org.aals.family.chore.core.data.repository

import org.aals.family.chore.core.domain.repository.SessionRepository
import org.aals.family.chore.core.domain.repository.TokenStorage

class SessionRepositoryImpl(
    private val tokenStorage: TokenStorage
) : SessionRepository {
    override suspend fun getToken(): String? = tokenStorage.getToken()
    override suspend fun saveToken(token: String) = tokenStorage.saveToken(token)
    override suspend fun getDeviceToken(): String? = tokenStorage.getDeviceToken()
    override suspend fun getFamilyId(): String? = tokenStorage.getFamilyId()
    override suspend fun saveFamilyId(familyId: String) = tokenStorage.saveFamilyId(familyId)
    override suspend fun saveUserId(userId: String) = tokenStorage.saveUserId(userId)
    override suspend fun clearPairing() = tokenStorage.clearPairing()
    override suspend fun clear() = tokenStorage.clear()
}
