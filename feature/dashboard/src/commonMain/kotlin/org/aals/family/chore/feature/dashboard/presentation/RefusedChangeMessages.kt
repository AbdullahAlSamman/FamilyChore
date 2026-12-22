package org.aals.family.chore.feature.dashboard.presentation

import familychore.core.generated.resources.Res
import familychore.core.generated.resources.sync_refused_chore_create
import familychore.core.generated.resources.sync_refused_chore_picture
import familychore.core.generated.resources.sync_refused_chore_status
import familychore.core.generated.resources.sync_refused_points
import org.aals.family.chore.core.domain.model.RefusedChange
import org.aals.family.chore.core.presentation.UiText

/** Message for a queued change the server refused for good. */
internal fun RefusedChange.toUiText(): UiText = when (this) {
    is RefusedChange.ChoreCreate -> UiText.StringResource(Res.string.sync_refused_chore_create, arrayOf(choreName))
    is RefusedChange.ChoreStatusChange -> UiText.StringResource(Res.string.sync_refused_chore_status, arrayOf(choreName))
    is RefusedChange.ChorePicture -> UiText.StringResource(Res.string.sync_refused_chore_picture, arrayOf(choreName))
    is RefusedChange.PointsEntry -> UiText.StringResource(Res.string.sync_refused_points, arrayOf(amount))
}
