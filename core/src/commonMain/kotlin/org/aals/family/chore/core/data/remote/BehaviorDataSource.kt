package org.aals.family.chore.core.data.remote

import io.ktor.client.HttpClient
import org.aals.family.chore.core.data.remote.dto.BehaviorDto
import org.aals.family.chore.core.data.remote.dto.BehaviorsResponse
import org.aals.family.chore.core.data.remote.dto.CreateBehaviorRequest
import org.aals.family.chore.core.data.remote.dto.UpdateBehaviorRequest
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.domain.util.map

open class BehaviorDataSource(
    private val httpClient: HttpClient
) {
    open suspend fun getBehaviors(familyId: String): Result<List<BehaviorDto>, DataError.Network> =
        httpClient.get<BehaviorsResponse>("family/$familyId/behaviors").map { it.behaviors }

    open suspend fun createBehavior(familyId: String, request: CreateBehaviorRequest): Result<BehaviorDto, DataError.Network> =
        httpClient.post("family/$familyId/behaviors", request)

    open suspend fun updateBehavior(
        familyId: String,
        behaviorId: String,
        request: UpdateBehaviorRequest
    ): Result<BehaviorDto, DataError.Network> =
        httpClient.patch("family/$familyId/behaviors/$behaviorId", request)

    open suspend fun removeBehavior(familyId: String, behaviorId: String): Result<Unit, DataError.Network> =
        httpClient.delete("family/$familyId/behaviors/$behaviorId")
}
