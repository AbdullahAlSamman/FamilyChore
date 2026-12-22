package org.aals.family.chore.feature.dashboard.presentation.components

import familychore.core.generated.resources.Res
import familychore.core.generated.resources.behavior_helping
import familychore.core.generated.resources.behavior_ignoring
import familychore.core.generated.resources.behavior_politeness
import familychore.core.generated.resources.behavior_rudeness
import familychore.core.generated.resources.history_chore_approved
import familychore.core.generated.resources.history_chore_declined
import familychore.core.generated.resources.transaction_no_note
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType
import org.aals.family.chore.core.presentation.UiText

/** English sentences stored before #83, and still sent by older apps and servers. */
private val oldNotePrefixes = listOf("Chore Approved: ", "Chore Missed/Declined: ")

/** The entry's title in History: a behavior, or the decision on the chore named in the note. */
internal fun Transaction.title(): UiText {
    val note = note ?: return UiText.StringResource(Res.string.transaction_no_note)
    // Behavior points share the BONUS and PENALTY types with chore decisions, so their notes go first.
    when (note) {
        "Politeness" -> return UiText.StringResource(Res.string.behavior_politeness)
        "Helping others" -> return UiText.StringResource(Res.string.behavior_helping)
        "Rudeness" -> return UiText.StringResource(Res.string.behavior_rudeness)
        "Ignoring instructions" -> return UiText.StringResource(Res.string.behavior_ignoring)
    }
    val choreName = oldNotePrefixes.fold(note) { name, prefix -> name.removePrefix(prefix) }
    return when (type) {
        TransactionType.BONUS -> UiText.StringResource(Res.string.history_chore_approved, arrayOf(choreName))
        TransactionType.PENALTY -> UiText.StringResource(Res.string.history_chore_declined, arrayOf(choreName))
        TransactionType.CHORE -> UiText.DynamicString(choreName)
    }
}
