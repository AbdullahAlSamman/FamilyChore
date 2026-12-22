package org.aals.family.chore.feature.dashboard.presentation.components

import assertk.assertThat
import assertk.assertions.containsExactly
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.day_friday
import familychore.core.generated.resources.day_monday
import familychore.core.generated.resources.day_saturday
import familychore.core.generated.resources.day_sunday
import familychore.core.generated.resources.day_thursday
import familychore.core.generated.resources.day_tuesday
import familychore.core.generated.resources.day_wednesday
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.Recurrence
import org.aals.family.chore.core.domain.usecase.planChoreGeneration
import kotlin.test.Test

class WeekdayChipsTest {

    @Test
    fun `chips are shown from Sunday and carry ISO day numbers`() {
        assertThat(weekdayChips.map { it.label to it.isoDayNumber }).containsExactly(
            Res.string.day_sunday to 7,
            Res.string.day_monday to 1,
            Res.string.day_tuesday to 2,
            Res.string.day_wednesday to 3,
            Res.string.day_thursday to 4,
            Res.string.day_friday to 5,
            Res.string.day_saturday to 6,
        )
    }

    @Test
    fun `a chore weekly on the Monday chip is due on Monday and not on Tuesday`() {
        val monday = LocalDateTime(2026, 12, 21, 0, 0).toInstant(TimeZone.UTC).toEpochMilliseconds()
        val isoDay = weekdayChips.single { it.label == Res.string.day_monday }.isoDayNumber
        val template = Chore(
            id = "t1", familyId = "f1", name = "Dishes", description = null, points = 10,
            status = ChoreStatus.PENDING, assignedTo = "u1", createdBy = "p1", createdAt = 1L, updatedAt = 1L,
            recurrence = Recurrence.WEEKLY, activeDays = listOf(isoDay)
        )

        // Planning on Monday covers Monday and Tuesday.
        val plan = planChoreGeneration(listOf(template), monday + 9 * 3_600_000L, TimeZone.UTC)

        assertThat(plan.newInstances.map { it.dueDate }).containsExactly(monday)
    }
}
