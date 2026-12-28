package org.aals.family.chore.feature.dashboard.presentation.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.behavior_btn_remove
import familychore.core.generated.resources.remove_image
import familychore.core.generated.resources.reward_add_title
import familychore.core.generated.resources.reward_choose_picture
import familychore.core.generated.resources.reward_description_label
import familychore.core.generated.resources.reward_edit_title
import familychore.core.generated.resources.reward_point_cost_label
import familychore.core.generated.resources.reward_remove_body
import familychore.core.generated.resources.reward_remove_title
import familychore.core.generated.resources.reward_title_label
import familychore.core.generated.resources.save
import org.aals.family.chore.core.presentation.components.ChoreImage
import org.aals.family.chore.feature.dashboard.presentation.DashboardAction
import org.aals.family.chore.feature.dashboard.presentation.RewardAction
import org.aals.family.chore.feature.dashboard.presentation.RewardDialogState
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun RewardDialog(
    dialog: RewardDialogState,
    /** False while the server is disconnected: saving is paused. */
    canSave: Boolean,
    onAction: (DashboardAction) -> Unit
) {
    when (dialog) {
        RewardDialogState.Closed -> Unit
        is RewardDialogState.Edit -> if (dialog.isChoosingPicture) {
            PresetPickerDialog(
                title = stringResource(Res.string.reward_choose_picture),
                onPick = { onAction(RewardAction.SelectPicture(it)) },
                onDismiss = { onAction(RewardAction.ClosePicturePicker) }
            )
        } else {
            EditRewardDialog(dialog, canSave, onAction)
        }
        is RewardDialogState.Remove -> SavingDialog(
            title = stringResource(Res.string.reward_remove_title),
            confirmLabel = stringResource(Res.string.behavior_btn_remove),
            isSaving = dialog.isSaving,
            canConfirm = canSave,
            onConfirm = { onAction(RewardAction.ConfirmRemove) },
            onDismiss = { onAction(RewardAction.DismissDialog) }
        ) {
            Text(stringResource(Res.string.reward_remove_body, dialog.reward.title))
            dialog.saveError?.let { ErrorText(it) }
        }
    }
}

@Composable
private fun EditRewardDialog(form: RewardDialogState.Edit, canSave: Boolean, onAction: (DashboardAction) -> Unit) {
    SavingDialog(
        title = stringResource(if (form.stored == null) Res.string.reward_add_title else Res.string.reward_edit_title),
        confirmLabel = stringResource(Res.string.save),
        isSaving = form.isSaving,
        canConfirm = canSave,
        onConfirm = { onAction(RewardAction.SaveReward) },
        onDismiss = { onAction(RewardAction.DismissDialog) }
    ) {
        DialogTextField(
            value = form.title,
            onValueChange = { onAction(RewardAction.OnTitleChange(it)) },
            resetKey = form.stored,
            label = { Text(stringResource(Res.string.reward_title_label)) },
            singleLine = true,
            enabled = !form.isSaving,
            isError = form.titleError != null,
            supportingText = { form.titleError?.let { Text(it.asString()) } },
            modifier = Modifier.fillMaxWidth()
        )
        DialogTextField(
            value = form.description,
            onValueChange = { onAction(RewardAction.OnDescriptionChange(it)) },
            resetKey = form.stored,
            label = { Text(stringResource(Res.string.reward_description_label)) },
            singleLine = false,
            maxLines = 3,
            enabled = !form.isSaving,
            isError = form.descriptionError != null,
            supportingText = { form.descriptionError?.let { Text(it.asString()) } },
            modifier = Modifier.fillMaxWidth()
        )
        DialogTextField(
            value = form.pointCost,
            onValueChange = { onAction(RewardAction.OnPointCostChange(it)) },
            resetKey = form.stored,
            label = { Text(stringResource(Res.string.reward_point_cost_label)) },
            singleLine = true,
            enabled = !form.isSaving,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            isError = form.pointCostError != null,
            supportingText = { form.pointCostError?.let { Text(it.asString()) } },
            modifier = Modifier.fillMaxWidth()
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            ChoreImage(imagePath = form.iconName, size = 48.dp, modifier = Modifier.padding(end = 8.dp))
            TextButton(onClick = { onAction(RewardAction.OpenPicturePicker) }, enabled = !form.isSaving) {
                Text(stringResource(Res.string.reward_choose_picture))
            }
        }
        if (form.iconName != null) {
            TextButton(onClick = { onAction(RewardAction.SelectPicture(null)) }, enabled = !form.isSaving) {
                Text(stringResource(Res.string.remove_image))
            }
        }
        form.saveError?.let { ErrorText(it) }
    }
}
