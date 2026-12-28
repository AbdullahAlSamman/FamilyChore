package org.aals.family.chore.feature.dashboard.presentation.components

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.behavior_helping
import familychore.core.generated.resources.behavior_ignoring
import familychore.core.generated.resources.behavior_politeness
import familychore.core.generated.resources.behavior_rudeness
import familychore.core.generated.resources.history_behavior_given_back
import familychore.core.generated.resources.history_chore_approved
import familychore.core.generated.resources.history_chore_declined
import familychore.core.generated.resources.history_reward_redeemed
import familychore.core.generated.resources.transaction_no_note
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType
import org.aals.family.chore.core.presentation.UiText
import org.aals.family.chore.core.domain.model.BehaviorDefaults
import org.aals.family.chore.core.domain.usecase.giveBackTransaction
import kotlin.test.Test

class TransactionNoteTest {

    private fun title(note: String?, type: TransactionType = TransactionType.BONUS) =
        Transaction("t", "f", "u", "p", 5, type, 1L, note).title()

    private fun resource(note: String?, type: TransactionType = TransactionType.BONUS) =
        title(note, type) as UiText.StringResource

    @Test
    fun `a decision is a sentence around the chore name`() {
        val approved = resource("Dishes")
        assertThat(approved.id).isEqualTo(Res.string.history_chore_approved)
        assertThat(approved.args.toList()).containsExactly("Dishes")

        val declined = resource("Dishes", TransactionType.PENALTY)
        assertThat(declined.id).isEqualTo(Res.string.history_chore_declined)
        assertThat(declined.args.toList()).containsExactly("Dishes")
    }

    @Test
    fun `English sentences stored earlier read like new entries`() {
        val approved = resource("Chore Approved: Dishes")
        assertThat(approved.id).isEqualTo(Res.string.history_chore_approved)
        assertThat(approved.args.toList()).containsExactly("Dishes")

        val declined = resource("Chore Missed/Declined: Dishes", TransactionType.PENALTY)
        assertThat(declined.id).isEqualTo(Res.string.history_chore_declined)
        assertThat(declined.args.toList()).containsExactly("Dishes")
    }

    @Test
    fun `every behavior keeps its own name`() {
        val titles = BehaviorDefaults.names.map { resource(it).id }

        assertThat(titles).containsExactly(
            Res.string.behavior_politeness, Res.string.behavior_helping, Res.string.behavior_rudeness, Res.string.behavior_ignoring
        )
    }

    @Test
    fun `a parent's own behavior is shown by its name and not as a chore`() {
        val entry = Transaction("t", "f", "u", "p", -5, TransactionType.PENALTY, 1L, "Lying", behaviorId = "b1")
        assertThat(entry.title()).isEqualTo(UiText.DynamicString("Lying"))

        val givenBack = giveBackTransaction(entry.copy(note = BehaviorDefaults.RUDENESS), "p", null, 2L)!!.title() as UiText.StringResource
        assertThat(givenBack.id).isEqualTo(Res.string.history_behavior_given_back)
        assertThat((givenBack.args.single() as UiText.StringResource).id).isEqualTo(Res.string.behavior_rudeness)
    }

    @Test
    fun `a redemption shows the reward's name even if it is named like a behavior`() {
        val entry = resource(BehaviorDefaults.POLITENESS, TransactionType.REDEMPTION)

        assertThat(entry.id).isEqualTo(Res.string.history_reward_redeemed)
        assertThat(entry.args.toList()).containsExactly(BehaviorDefaults.POLITENESS)
    }

    @Test
    fun `an entry without a note says so and a chore entry shows its note`() {
        assertThat(resource(null).id).isEqualTo(Res.string.transaction_no_note)
        assertThat(title("Dishes", TransactionType.CHORE)).isEqualTo(UiText.DynamicString("Dishes"))
    }
}
