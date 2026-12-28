package org.aals.family.chore.feature.dashboard.presentation.components

import familychore.core.generated.resources.Res
import familychore.core.generated.resources.history_behavior_given_back
import familychore.core.generated.resources.history_chore_approved
import familychore.core.generated.resources.history_chore_declined
import familychore.core.generated.resources.history_reward_redeemed
import familychore.core.generated.resources.transaction_no_note
import org.aals.family.chore.core.domain.model.BehaviorDefaults
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType
import org.aals.family.chore.core.presentation.UiText

/** English sentences stored before #83, and still sent by older apps and servers. */
private val oldNotePrefixes = listOf("Chore Approved: ", "Chore Missed/Declined: ")

/** The entry's title in History: a behavior, or the decision on the chore named in the note. */
internal fun Transaction.title(): UiText {
    val note = note ?: return UiText.StringResource(Res.string.transaction_no_note)
    // First: a reward may be named like a default behavior.
    if (type == TransactionType.REDEMPTION) return UiText.StringResource(Res.string.history_reward_redeemed, arrayOf(note))
    if (revertsId != null) return UiText.StringResource(Res.string.history_behavior_given_back, arrayOf(behaviorName(note)))
    // Behavior points share the BONUS and PENALTY types with chore decisions; older ones have only their name.
    if (behaviorId != null || note in BehaviorDefaults.names) return behaviorName(note)
    val choreName = oldNotePrefixes.fold(note) { name, prefix -> name.removePrefix(prefix) }
    return when (type) {
        TransactionType.BONUS -> UiText.StringResource(Res.string.history_chore_approved, arrayOf(choreName))
        TransactionType.PENALTY -> UiText.StringResource(Res.string.history_chore_declined, arrayOf(choreName))
        TransactionType.CHORE, TransactionType.REDEMPTION -> UiText.DynamicString(choreName)
    }
}
