package org.aals.family.chore.feature.dashboard.presentation

import androidx.compose.runtime.Immutable
import org.aals.family.chore.core.domain.model.Reward
import org.aals.family.chore.core.presentation.UiText

/** The Rewards tab's dialog; only one is open at a time. */
sealed interface RewardDialogState {
    val isSaving: Boolean

    data object Closed : RewardDialogState {
        override val isSaving = false
    }

    /** Add or edit form; [stored] is null for a new reward. */
    @Immutable
    data class Edit(
        val id: String,
        val stored: Reward? = null,
        val title: String = stored?.title.orEmpty(),
        val titleError: UiText? = null,
        val description: String = stored?.description.orEmpty(),
        val descriptionError: UiText? = null,
        val pointCost: String = stored?.pointCost?.toString() ?: "50",
        val pointCostError: UiText? = null,
        val iconName: String? = stored?.iconName,
        val isChoosingPicture: Boolean = false,
        val saveError: UiText? = null,
        override val isSaving: Boolean = false,
    ) : RewardDialogState {
        val hasErrors: Boolean get() = titleError != null || descriptionError != null || pointCostError != null
    }

    @Immutable
    data class Remove(
        val reward: Reward,
        val saveError: UiText? = null,
        override val isSaving: Boolean = false,
    ) : RewardDialogState
}
