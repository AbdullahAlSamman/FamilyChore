package org.aals.family.chore.feature.dashboard.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.behavior_btn_confirm_give_back
import familychore.core.generated.resources.behavior_btn_give
import familychore.core.generated.resources.behavior_btn_remove
import familychore.core.generated.resources.behavior_add_title
import familychore.core.generated.resources.behavior_edit_title
import familychore.core.generated.resources.behavior_give_back_body
import familychore.core.generated.resources.behavior_give_back_title
import familychore.core.generated.resources.behavior_give_title
import familychore.core.generated.resources.behavior_kind_bad
import familychore.core.generated.resources.behavior_kind_good
import familychore.core.generated.resources.behavior_name_label
import familychore.core.generated.resources.behavior_note_hint
import familychore.core.generated.resources.behavior_note_label
import familychore.core.generated.resources.behavior_points_label
import familychore.core.generated.resources.behavior_remove_body
import familychore.core.generated.resources.behavior_remove_title
import familychore.core.generated.resources.cancel
import familychore.core.generated.resources.save
import org.aals.family.chore.core.presentation.UiText
import org.aals.family.chore.feature.dashboard.presentation.BehaviorAction
import org.aals.family.chore.feature.dashboard.presentation.BehaviorDialogState
import org.aals.family.chore.feature.dashboard.presentation.DashboardAction
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun BehaviorDialog(
    dialog: BehaviorDialogState,
    /** False while the server is disconnected: saving is paused. */
    canSave: Boolean,
    onAction: (DashboardAction) -> Unit
) {
    when (dialog) {
        BehaviorDialogState.Closed -> Unit
        is BehaviorDialogState.Give -> Shell(
            title = stringResource(Res.string.behavior_give_title, behaviorName(dialog.item.name).asString(), dialog.child.nickname),
            confirmLabel = stringResource(Res.string.behavior_btn_give),
            isSaving = dialog.isSaving,
            canConfirm = canSave && dialog.commentError == null,
            confirm = BehaviorAction.ConfirmGive,
            onAction = onAction
        ) {
            Text(signedPoints(dialog.item.points), style = MaterialTheme.typography.displaySmall)
            CommentField(dialog, dialog.child.nickname, onAction)
        }
        is BehaviorDialogState.GiveBack -> Shell(
            title = stringResource(Res.string.behavior_give_back_title, dialog.child.nickname),
            confirmLabel = stringResource(Res.string.behavior_btn_confirm_give_back),
            isSaving = dialog.isSaving,
            canConfirm = canSave && dialog.commentError == null,
            confirm = BehaviorAction.ConfirmGiveBack,
            onAction = onAction
        ) {
            Text(
                stringResource(
                    Res.string.behavior_give_back_body,
                    signedPoints(-dialog.deduction.amount),
                    behaviorName(dialog.deduction.note.orEmpty()).asString()
                )
            )
            CommentField(dialog, dialog.child.nickname, onAction)
        }
        is BehaviorDialogState.Edit -> EditDialog(dialog, canSave, onAction)
        is BehaviorDialogState.Remove -> Shell(
            title = stringResource(Res.string.behavior_remove_title),
            confirmLabel = stringResource(Res.string.behavior_btn_remove),
            isSaving = dialog.isSaving,
            canConfirm = canSave,
            confirm = BehaviorAction.ConfirmRemove,
            onAction = onAction
        ) {
            Text(stringResource(Res.string.behavior_remove_body, behaviorName(dialog.item.name).asString()))
            dialog.saveError?.let { ErrorText(it) }
        }
    }
}

@Composable
private fun EditDialog(form: BehaviorDialogState.Edit, canSave: Boolean, onAction: (DashboardAction) -> Unit) {
    Shell(
        title = stringResource(if (form.stored == null) Res.string.behavior_add_title else Res.string.behavior_edit_title),
        confirmLabel = stringResource(Res.string.save),
        isSaving = form.isSaving,
        canConfirm = canSave,
        confirm = BehaviorAction.SaveBehavior,
        onAction = onAction
    ) {
        OutlinedTextField(
            value = form.name ?: form.stored?.let { behaviorName(it.name).asString() }.orEmpty(),
            onValueChange = { onAction(BehaviorAction.OnNameChange(it)) },
            label = { Text(stringResource(Res.string.behavior_name_label)) },
            singleLine = true,
            enabled = !form.isSaving,
            isError = form.nameError != null,
            supportingText = { form.nameError?.let { Text(it.asString()) } },
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = form.isPositive,
                onClick = { onAction(BehaviorAction.OnKindChange(isPositive = true)) },
                label = { Text(stringResource(Res.string.behavior_kind_good)) }
            )
            FilterChip(
                selected = !form.isPositive,
                onClick = { onAction(BehaviorAction.OnKindChange(isPositive = false)) },
                label = { Text(stringResource(Res.string.behavior_kind_bad)) }
            )
        }
        OutlinedTextField(
            value = form.points,
            onValueChange = { onAction(BehaviorAction.OnPointsChange(it)) },
            label = { Text(stringResource(Res.string.behavior_points_label)) },
            singleLine = true,
            enabled = !form.isSaving,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            isError = form.pointsError != null,
            supportingText = { form.pointsError?.let { Text(it.asString()) } },
            modifier = Modifier.fillMaxWidth()
        )
        form.saveError?.let { ErrorText(it) }
    }
}

@Composable
private fun CommentField(dialog: BehaviorDialogState.WithComment, childName: String, onAction: (DashboardAction) -> Unit) {
    OutlinedTextField(
        value = dialog.comment,
        onValueChange = { onAction(BehaviorAction.OnCommentChange(it)) },
        label = { Text(stringResource(Res.string.behavior_note_label)) },
        enabled = !dialog.isSaving,
        maxLines = 4,
        isError = dialog.commentError != null,
        supportingText = { Text(dialog.commentError?.asString() ?: stringResource(Res.string.behavior_note_hint, childName)) },
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun ErrorText(error: UiText) {
    Text(error.asString(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun Shell(
    title: String,
    confirmLabel: String,
    isSaving: Boolean,
    canConfirm: Boolean,
    confirm: BehaviorAction,
    onAction: (DashboardAction) -> Unit,
    content: @Composable () -> Unit
) {
    AlertDialog(
        onDismissRequest = { onAction(BehaviorAction.DismissDialog) },
        title = { Text(title) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                content()
            }
        },
        confirmButton = {
            Button(onClick = { onAction(confirm) }, enabled = canConfirm && !isSaving) {
                if (isSaving) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp) else Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = { onAction(BehaviorAction.DismissDialog) }, enabled = !isSaving) { Text(stringResource(Res.string.cancel)) }
        }
    )
}
