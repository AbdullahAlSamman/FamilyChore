package org.aals.family.chore.core.presentation

import familychore.core.generated.resources.Res
import familychore.core.generated.resources.auth_family_name_empty_error
import familychore.core.generated.resources.auth_family_name_invalid_error
import familychore.core.generated.resources.auth_family_name_too_short_error
import familychore.core.generated.resources.auth_nickname_empty_error
import familychore.core.generated.resources.auth_nickname_invalid_error
import familychore.core.generated.resources.auth_nickname_too_short_error
import familychore.core.generated.resources.auth_family_name_too_long_error
import familychore.core.generated.resources.auth_nickname_too_long_error
import familychore.core.generated.resources.auth_pin_invalid_length_error
import familychore.core.generated.resources.auth_pin_not_digits_error
import familychore.core.generated.resources.auth_pin_mismatch_error
import familychore.core.generated.resources.behavior_name_empty_error
import familychore.core.generated.resources.behavior_name_invalid_error
import familychore.core.generated.resources.behavior_name_too_long_error
import familychore.core.generated.resources.behavior_name_too_short_error
import familychore.core.generated.resources.behavior_note_too_long_error
import familychore.core.generated.resources.chore_active_days_missing_error
import familychore.core.generated.resources.chore_assignee_missing_error
import familychore.core.generated.resources.chore_name_empty_error
import familychore.core.generated.resources.chore_name_invalid_error
import familychore.core.generated.resources.chore_name_is_behavior_error
import familychore.core.generated.resources.chore_name_too_long_error
import familychore.core.generated.resources.chore_name_too_short_error
import familychore.core.generated.resources.chore_points_negative_error
import familychore.core.generated.resources.chore_points_too_high_error
import familychore.core.generated.resources.chore_points_zero_error
import familychore.core.generated.resources.discovery_error_unreachable
import familychore.core.generated.resources.discovery_url_empty_error
import familychore.core.generated.resources.discovery_url_invalid_error
import familychore.core.generated.resources.error_disk_full
import familychore.core.generated.resources.error_invalid_number
import familychore.core.generated.resources.error_local_database
import familychore.core.generated.resources.error_not_found
import familychore.core.generated.resources.error_serialization
import familychore.core.generated.resources.error_server
import familychore.core.generated.resources.error_unauthorized
import familychore.core.generated.resources.error_sign_in_needs_server
import familychore.core.generated.resources.error_too_many_attempts
import familychore.core.generated.resources.error_forbidden
import familychore.core.generated.resources.error_unknown
import familychore.core.generated.resources.reward_description_too_long_error
import familychore.core.generated.resources.reward_not_enough_points_error
import familychore.core.generated.resources.reward_point_cost_too_high_error
import familychore.core.generated.resources.reward_title_empty_error
import familychore.core.generated.resources.reward_title_invalid_error
import familychore.core.generated.resources.reward_title_too_long_error
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Error
import org.aals.family.chore.core.domain.validation.AuthValidationError
import org.aals.family.chore.core.domain.validation.BehaviorValidationError
import org.aals.family.chore.core.domain.validation.ChoreValidationError
import org.aals.family.chore.core.domain.validation.DiscoveryValidationError
import org.aals.family.chore.core.domain.validation.RewardValidationError

fun ChoreValidationError.NameError.toUiText(): UiText {
    return when (this) {
        ChoreValidationError.NameError.EMPTY -> UiText.StringResource(Res.string.chore_name_empty_error)
        ChoreValidationError.NameError.TOO_SHORT -> UiText.StringResource(Res.string.chore_name_too_short_error)
        ChoreValidationError.NameError.TOO_LONG -> UiText.StringResource(Res.string.chore_name_too_long_error)
        ChoreValidationError.NameError.INVALID_CHARACTERS -> UiText.StringResource(Res.string.chore_name_invalid_error)
        ChoreValidationError.NameError.IS_BEHAVIOR -> UiText.StringResource(Res.string.chore_name_is_behavior_error)
    }
}

fun ChoreValidationError.PointsError.toUiText(): UiText {
    return when (this) {
        ChoreValidationError.PointsError.NEGATIVE -> UiText.StringResource(Res.string.chore_points_negative_error)
        ChoreValidationError.PointsError.ZERO -> UiText.StringResource(Res.string.chore_points_zero_error)
        ChoreValidationError.PointsError.TOO_HIGH -> UiText.StringResource(Res.string.chore_points_too_high_error)
        ChoreValidationError.PointsError.INVALID_NUMBER -> UiText.StringResource(Res.string.error_invalid_number)
    }
}

fun ChoreValidationError.PenaltyError.toUiText(): UiText {
    return when (this) {
        ChoreValidationError.PenaltyError.NEGATIVE -> UiText.StringResource(Res.string.chore_points_negative_error)
        ChoreValidationError.PenaltyError.TOO_HIGH -> UiText.StringResource(Res.string.chore_points_too_high_error)
        ChoreValidationError.PenaltyError.INVALID_NUMBER -> UiText.StringResource(Res.string.error_invalid_number)
    }
}

fun ChoreValidationError.ActiveDaysError.toUiText(): UiText {
    return when (this) {
        ChoreValidationError.ActiveDaysError.MISSING,
        ChoreValidationError.ActiveDaysError.INVALID_DAY -> UiText.StringResource(Res.string.chore_active_days_missing_error)
    }
}

fun ChoreValidationError.AssigneeError.toUiText(): UiText {
    return when (this) {
        ChoreValidationError.AssigneeError.MISSING -> UiText.StringResource(Res.string.chore_assignee_missing_error)
    }
}

fun BehaviorValidationError.NameError.toUiText(): UiText {
    return when (this) {
        BehaviorValidationError.NameError.EMPTY -> UiText.StringResource(Res.string.behavior_name_empty_error)
        BehaviorValidationError.NameError.TOO_SHORT -> UiText.StringResource(Res.string.behavior_name_too_short_error)
        BehaviorValidationError.NameError.TOO_LONG -> UiText.StringResource(Res.string.behavior_name_too_long_error)
        BehaviorValidationError.NameError.INVALID_CHARACTERS -> UiText.StringResource(Res.string.behavior_name_invalid_error)
    }
}

fun BehaviorValidationError.PointsError.toUiText(): UiText {
    return when (this) {
        BehaviorValidationError.PointsError.NEGATIVE -> UiText.StringResource(Res.string.chore_points_negative_error)
        BehaviorValidationError.PointsError.ZERO -> UiText.StringResource(Res.string.chore_points_zero_error)
        BehaviorValidationError.PointsError.TOO_HIGH -> UiText.StringResource(Res.string.chore_points_too_high_error)
        BehaviorValidationError.PointsError.INVALID_NUMBER -> UiText.StringResource(Res.string.error_invalid_number)
    }
}

fun BehaviorValidationError.CommentError.toUiText(): UiText {
    return when (this) {
        BehaviorValidationError.CommentError.TOO_LONG -> UiText.StringResource(Res.string.behavior_note_too_long_error)
    }
}

fun RewardValidationError.TitleError.toUiText(): UiText {
    return when (this) {
        RewardValidationError.TitleError.EMPTY -> UiText.StringResource(Res.string.reward_title_empty_error)
        RewardValidationError.TitleError.TOO_LONG -> UiText.StringResource(Res.string.reward_title_too_long_error)
        RewardValidationError.TitleError.INVALID_CHARACTERS -> UiText.StringResource(Res.string.reward_title_invalid_error)
    }
}

fun RewardValidationError.DescriptionError.toUiText(): UiText {
    return when (this) {
        RewardValidationError.DescriptionError.TOO_LONG -> UiText.StringResource(Res.string.reward_description_too_long_error)
    }
}

fun RewardValidationError.PointCostError.toUiText(): UiText {
    return when (this) {
        RewardValidationError.PointCostError.NEGATIVE -> UiText.StringResource(Res.string.chore_points_negative_error)
        RewardValidationError.PointCostError.ZERO -> UiText.StringResource(Res.string.chore_points_zero_error)
        RewardValidationError.PointCostError.TOO_HIGH -> UiText.StringResource(Res.string.reward_point_cost_too_high_error)
        RewardValidationError.PointCostError.INVALID_NUMBER -> UiText.StringResource(Res.string.error_invalid_number)
    }
}

fun AuthValidationError.FamilyNameError.toUiText(): UiText {
    return when (this) {
        AuthValidationError.FamilyNameError.EMPTY -> UiText.StringResource(Res.string.auth_family_name_empty_error)
        AuthValidationError.FamilyNameError.TOO_SHORT -> UiText.StringResource(Res.string.auth_family_name_too_short_error)
        AuthValidationError.FamilyNameError.TOO_LONG -> UiText.StringResource(Res.string.auth_family_name_too_long_error)
        AuthValidationError.FamilyNameError.INVALID_CHARACTERS -> UiText.StringResource(Res.string.auth_family_name_invalid_error)
    }
}

fun AuthValidationError.NicknameError.toUiText(): UiText {
    return when (this) {
        AuthValidationError.NicknameError.EMPTY -> UiText.StringResource(Res.string.auth_nickname_empty_error)
        AuthValidationError.NicknameError.TOO_SHORT -> UiText.StringResource(Res.string.auth_nickname_too_short_error)
        AuthValidationError.NicknameError.TOO_LONG -> UiText.StringResource(Res.string.auth_nickname_too_long_error)
        AuthValidationError.NicknameError.INVALID_CHARACTERS -> UiText.StringResource(Res.string.auth_nickname_invalid_error)
    }
}

fun AuthValidationError.PinError.toUiText(): UiText {
    return when (this) {
        AuthValidationError.PinError.INVALID_LENGTH -> UiText.StringResource(Res.string.auth_pin_invalid_length_error)
        AuthValidationError.PinError.NOT_DIGITS -> UiText.StringResource(Res.string.auth_pin_not_digits_error)
    }
}

fun AuthValidationError.PinConfirmationError.toUiText(): UiText {
    return when (this) {
        AuthValidationError.PinConfirmationError.MISMATCH -> UiText.StringResource(Res.string.auth_pin_mismatch_error)
    }
}

fun DiscoveryValidationError.UrlError.toUiText(): UiText {
    return when (this) {
        DiscoveryValidationError.UrlError.EMPTY -> UiText.StringResource(Res.string.discovery_url_empty_error)
        DiscoveryValidationError.UrlError.INVALID_FORMAT -> UiText.StringResource(Res.string.discovery_url_invalid_error)
    }
}

fun Error.toUiText(): UiText {
    return when (this) {
        is DataError.Network -> when (this) {
            DataError.Network.NO_INTERNET -> UiText.StringResource(Res.string.discovery_error_unreachable)
            DataError.Network.SERVICE_UNAVAILABLE -> UiText.StringResource(Res.string.discovery_error_unreachable)
            DataError.Network.REQUEST_TIMEOUT -> UiText.StringResource(Res.string.discovery_error_unreachable)
            DataError.Network.UNAUTHORIZED -> UiText.StringResource(Res.string.error_unauthorized)
            DataError.Network.FORBIDDEN -> UiText.StringResource(Res.string.error_forbidden)
            DataError.Network.TOO_MANY_REQUESTS -> UiText.StringResource(Res.string.error_too_many_attempts)
            DataError.Network.SIGN_IN_NEEDS_SERVER -> UiText.StringResource(Res.string.error_sign_in_needs_server)
            DataError.Network.SERIALIZATION -> UiText.StringResource(Res.string.error_serialization)
            DataError.Network.SERVER_ERROR -> UiText.StringResource(Res.string.error_server)
            DataError.Network.VALIDATION_ERROR -> UiText.StringResource(Res.string.auth_pin_invalid_length_error)
            DataError.Network.NOT_ENOUGH_POINTS -> UiText.StringResource(Res.string.reward_not_enough_points_error)
            DataError.Network.BAD_REQUEST -> UiText.StringResource(Res.string.error_invalid_number)
            else -> UiText.StringResource(Res.string.discovery_error_unreachable)
        }
        is DataError.Local -> when (this) {
            DataError.Local.DISK_FULL -> UiText.StringResource(Res.string.error_disk_full)
            DataError.Local.NOT_FOUND -> UiText.StringResource(Res.string.error_not_found)
            DataError.Local.UNKNOWN -> UiText.StringResource(Res.string.error_local_database)
        }
        else -> UiText.StringResource(Res.string.error_unknown)
    }
}
