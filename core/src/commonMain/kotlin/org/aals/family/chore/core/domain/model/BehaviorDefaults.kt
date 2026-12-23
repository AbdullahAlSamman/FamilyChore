package org.aals.family.chore.core.domain.model

import org.aals.family.chore.core.domain.util.randomUUID

/** The behaviors every new family starts with. The UI translates them by these names. */
object BehaviorDefaults {
    const val POLITENESS = "Politeness"
    const val HELPING = "Helping others"
    const val RUDENESS = "Rudeness"
    const val IGNORING = "Ignoring instructions"

    val names = setOf(POLITENESS, HELPING, RUDENESS, IGNORING)

    fun create(familyId: String, now: Long): List<BehaviorItem> =
        listOf(POLITENESS to 10, HELPING to 15, RUDENESS to -10, IGNORING to -20)
            .mapIndexed { index, (name, points) -> BehaviorItem(randomUUID(), familyId, name, points, now + index) }
}
