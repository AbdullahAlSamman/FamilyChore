package org.aals.family.chore.feature.dashboard.presentation

import androidx.compose.runtime.Immutable
import org.aals.family.chore.core.domain.model.BehaviorItem
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.presentation.UiText

/** The Behavior tab's dialog; only one is open at a time. */
sealed interface BehaviorDialogState {
    val isSaving: Boolean

    data object Closed : BehaviorDialogState {
        override val isSaving = false
    }

    /** Confirms points for [child] before they are saved. */
    @Immutable
    data class Give(
        val child: User,
        val item: BehaviorItem,
        override val comment: String = "",
        override val commentError: UiText? = null,
        override val isSaving: Boolean = false,
    ) : WithComment

    /** Confirms giving the points of [deduction] back. */
    @Immutable
    data class GiveBack(
        val child: User,
        val deduction: Transaction,
        override val comment: String = "",
        override val commentError: UiText? = null,
        override val isSaving: Boolean = false,
    ) : WithComment

    sealed interface WithComment : BehaviorDialogState {
        val comment: String
        val commentError: UiText?
    }

    /** Add or edit form; [stored] is null for a new behavior. */
    @Immutable
    data class Edit(
        val id: String,
        val stored: BehaviorItem? = null,
        /** Null until typed: the field then shows the translated name, and the stored one is kept. */
        val name: String? = null,
        val nameError: UiText? = null,
        val isPositive: Boolean = true,
        val points: String = "10",
        val pointsError: UiText? = null,
        val saveError: UiText? = null,
        override val isSaving: Boolean = false,
    ) : BehaviorDialogState

    @Immutable
    data class Remove(
        val item: BehaviorItem,
        val saveError: UiText? = null,
        override val isSaving: Boolean = false,
    ) : BehaviorDialogState
}
