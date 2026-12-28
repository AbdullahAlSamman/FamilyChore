package org.aals.family.chore.core.data.remote

import io.ktor.client.HttpClient
import io.ktor.http.encodeURLPathPart
import org.aals.family.chore.core.data.remote.dto.AskForRewardRequest
import org.aals.family.chore.core.data.remote.dto.CloseRewardRequest
import org.aals.family.chore.core.data.remote.dto.CreateRewardRequest
import org.aals.family.chore.core.data.remote.dto.RewardDto
import org.aals.family.chore.core.data.remote.dto.RewardRequestDto
import org.aals.family.chore.core.data.remote.dto.RewardsResponse
import org.aals.family.chore.core.data.remote.dto.UpdateRewardRequest
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result

open class RewardDataSource(
    private val httpClient: HttpClient
) {
    open suspend fun getRewards(familyId: String): Result<RewardsResponse, DataError.Network> =
        httpClient.get("family/$familyId/rewards")

    open suspend fun createReward(familyId: String, request: CreateRewardRequest): Result<RewardDto, DataError.Network> =
        httpClient.post("family/$familyId/rewards", request)

    open suspend fun updateReward(familyId: String, rewardId: String, request: UpdateRewardRequest): Result<RewardDto, DataError.Network> =
        httpClient.patch("family/$familyId/rewards/${rewardId.encodeURLPathPart()}", request)

    open suspend fun removeReward(familyId: String, rewardId: String): Result<Unit, DataError.Network> =
        httpClient.delete("family/$familyId/rewards/${rewardId.encodeURLPathPart()}")

    open suspend fun askForReward(familyId: String, request: AskForRewardRequest): Result<RewardRequestDto, DataError.Network> =
        httpClient.post("family/$familyId/reward-requests", request)

    open suspend fun closeRequest(familyId: String, requestId: String, request: CloseRewardRequest): Result<RewardRequestDto, DataError.Network> =
        httpClient.patch("family/$familyId/reward-requests/${requestId.encodeURLPathPart()}", request)
}
