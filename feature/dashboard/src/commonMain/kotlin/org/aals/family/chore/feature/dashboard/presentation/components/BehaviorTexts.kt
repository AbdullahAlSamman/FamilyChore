package org.aals.family.chore.feature.dashboard.presentation.components

import familychore.core.generated.resources.Res
import familychore.core.generated.resources.behavior_helping
import familychore.core.generated.resources.behavior_ignoring
import familychore.core.generated.resources.behavior_politeness
import familychore.core.generated.resources.behavior_rudeness
import org.aals.family.chore.core.domain.model.BehaviorDefaults
import org.aals.family.chore.core.presentation.UiText

/** The behavior's name in the reader's language: defaults are translated, a parent's own names are shown as typed. */
internal fun behaviorName(name: String): UiText = when (name) {
    BehaviorDefaults.POLITENESS -> UiText.StringResource(Res.string.behavior_politeness)
    BehaviorDefaults.HELPING -> UiText.StringResource(Res.string.behavior_helping)
    BehaviorDefaults.RUDENESS -> UiText.StringResource(Res.string.behavior_rudeness)
    BehaviorDefaults.IGNORING -> UiText.StringResource(Res.string.behavior_ignoring)
    else -> UiText.DynamicString(name)
}

internal fun signedPoints(points: Int): String = leftToRight(if (points > 0) "+$points" else "$points")

/** Keeps signs, dates and times in order inside Arabic text (Unicode isolate). */
internal fun leftToRight(text: String): String = "\u2066$text\u2069"
