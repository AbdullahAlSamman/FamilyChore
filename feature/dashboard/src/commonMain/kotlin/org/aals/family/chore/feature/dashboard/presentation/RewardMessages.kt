package org.aals.family.chore.feature.dashboard.presentation

import familychore.core.generated.resources.Res
import familychore.core.generated.resources.reward_already_decided_error
import familychore.core.generated.resources.reward_ask_changed_error
import familychore.core.generated.resources.reward_not_enough_points_error
import familychore.core.generated.resources.reward_request_failed_error
import org.aals.family.chore.core.domain.repository.RewardRequestError
import org.aals.family.chore.core.presentation.UiText

/** Not `toUiText`: the general mapper for [org.aals.family.chore.core.domain.util.Error] would win over it where both are visible. */
internal fun RewardRequestError.toMessage(): UiText = UiText.StringResource(
    when (this) {
        RewardRequestError.NOT_ENOUGH_POINTS -> Res.string.reward_not_enough_points_error
        RewardRequestError.REWARD_CHANGED -> Res.string.reward_ask_changed_error
        RewardRequestError.ALREADY_DECIDED -> Res.string.reward_already_decided_error
        RewardRequestError.FAILED -> Res.string.reward_request_failed_error
    }
)
