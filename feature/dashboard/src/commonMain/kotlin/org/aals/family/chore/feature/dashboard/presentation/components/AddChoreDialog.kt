package org.aals.family.chore.feature.dashboard.presentation.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.active_days_label
import familychore.core.generated.resources.cancel
import familychore.core.generated.resources.date_hint
import familychore.core.generated.resources.day_friday
import familychore.core.generated.resources.day_monday
import familychore.core.generated.resources.day_saturday
import familychore.core.generated.resources.day_sunday
import familychore.core.generated.resources.day_thursday
import familychore.core.generated.resources.day_tuesday
import familychore.core.generated.resources.day_wednesday
import familychore.core.generated.resources.due_date_label
import familychore.core.generated.resources.ok
import familychore.core.generated.resources.recurrence_custom
import familychore.core.generated.resources.recurrence_daily
import familychore.core.generated.resources.recurrence_label
import familychore.core.generated.resources.recurrence_monthly
import familychore.core.generated.resources.recurrence_none
import familychore.core.generated.resources.recurrence_weekly
import familychore.core.generated.resources.requires_photo_proof_label
import familychore.core.generated.resources.task_management_add_chore
import familychore.core.generated.resources.task_management_assign_to
import familychore.core.generated.resources.task_management_name_label
import familychore.core.generated.resources.task_management_penalty_hint
import familychore.core.generated.resources.task_management_penalty_label
import familychore.core.generated.resources.task_management_points_label
import familychore.core.generated.resources.task_management_save_action
import familychore.core.generated.resources.time_hint
import familychore.core.generated.resources.time_window_label
import familychore.core.generated.resources.window_end_label
import familychore.core.generated.resources.window_start_label
import kotlin.time.Clock
import org.aals.family.chore.core.domain.model.Recurrence
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.util.formatPickedDate
import org.aals.family.chore.core.domain.util.parseTimeString
import org.aals.family.chore.core.domain.util.todayInDatePicker
import org.aals.family.chore.core.presentation.UiText
import org.aals.family.chore.core.presentation.components.ChoreImage
import org.aals.family.chore.feature.dashboard.presentation.AddChoreState
import org.aals.family.chore.feature.dashboard.presentation.DashboardAction
import org.aals.family.chore.feature.dashboard.presentation.NEW_CHORE_ID
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** A weekday chip: its label and the ISO day number (1=Monday .. 7=Sunday) that `Chore.activeDays` stores. */
internal data class WeekdayChip(val label: StringResource, val isoDayNumber: Int)

/** Shown from Sunday; the number is the ISO day, not the position in this list. */
internal val weekdayChips = listOf(
    WeekdayChip(Res.string.day_sunday, 7),
    WeekdayChip(Res.string.day_monday, 1),
    WeekdayChip(Res.string.day_tuesday, 2),
    WeekdayChip(Res.string.day_wednesday, 3),
    WeekdayChip(Res.string.day_thursday, 4),
    WeekdayChip(Res.string.day_friday, 5),
    WeekdayChip(Res.string.day_saturday, 6),
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun AddChoreDialog(
    addChore: AddChoreState.Open,
    children: List<User>,
    selectedAssigneeId: String?,
    canModify: Boolean,
    onAction: (DashboardAction) -> Unit
) {
    val form = addChore.form
    var showDatePicker by remember { mutableStateOf(false) }
    var showStartTimePicker by remember { mutableStateOf(false) }
    var showEndTimePicker by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = { onAction(DashboardAction.DismissAddChore) }) {
        Card {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                Text(
                    stringResource(Res.string.task_management_add_chore),
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.size(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ChoreImage(
                        imagePath = form.tempImagePath ?: form.iconName,
                        size = 56.dp,
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .clickable(enabled = !addChore.isSaving) {
                                onAction(DashboardAction.ShowChoreImageSourceDialog(NEW_CHORE_ID))
                            }
                    )
                    OutlinedTextField(
                        value = form.name,
                        onValueChange = { onAction(DashboardAction.OnChoreNameChange(it)) },
                        label = { Text(stringResource(Res.string.task_management_name_label)) },
                        singleLine = true,
                        isError = form.nameError != null,
                        supportingText = { form.nameError?.let { Text(it.asString()) } },
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = form.points,
                    onValueChange = { onAction(DashboardAction.OnChorePointsChange(it)) },
                    label = { Text(stringResource(Res.string.task_management_points_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = form.pointsError != null,
                    supportingText = { form.pointsError?.let { Text(it.asString()) } }
                )

                Text(stringResource(Res.string.task_management_assign_to))
                Row(modifier = Modifier.fillMaxWidth()) {
                    children.forEach { child ->
                        FilterChip(
                            selected = selectedAssigneeId == child.id,
                            onClick = { onAction(DashboardAction.SelectAssignee(child.id)) },
                            label = { Text(child.nickname) }
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                }
                form.assigneeError?.let { FormError(it) }

                Spacer(Modifier.size(16.dp))
                Text(stringResource(Res.string.recurrence_label), style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Recurrence.entries.forEach { rec ->
                        val labelRes = when (rec) {
                            Recurrence.NONE -> Res.string.recurrence_none
                            Recurrence.CUSTOM -> Res.string.recurrence_custom
                            Recurrence.DAILY -> Res.string.recurrence_daily
                            Recurrence.WEEKLY -> Res.string.recurrence_weekly
                            Recurrence.MONTHLY -> Res.string.recurrence_monthly
                        }
                        FilterChip(
                            selected = form.recurrence == rec,
                            onClick = { onAction(DashboardAction.OnChoreRecurrenceChange(rec)) },
                            label = { Text(stringResource(labelRes)) }
                        )
                    }
                }

                if (form.recurrence == Recurrence.WEEKLY) {
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(Res.string.active_days_label), style = MaterialTheme.typography.labelMedium)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        weekdayChips.forEach { day ->
                            FilterChip(
                                selected = day.isoDayNumber in form.activeDays,
                                onClick = { onAction(DashboardAction.OnChoreActiveDayToggle(day.isoDayNumber)) },
                                label = { Text(stringResource(day.label)) }
                            )
                        }
                    }
                    form.activeDaysError?.let { FormError(it) }
                }

                if (form.recurrence == Recurrence.CUSTOM) {
                    Spacer(Modifier.size(12.dp))
                    Box(modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = form.dueDate,
                            onValueChange = {},
                            label = { Text(stringResource(Res.string.due_date_label)) },
                            placeholder = { Text(stringResource(Res.string.date_hint)) },
                            singleLine = true,
                            readOnly = true,
                            isError = form.dueDateError != null,
                            supportingText = { form.dueDateError?.let { Text(it.asString()) } },
                            modifier = Modifier.fillMaxWidth(),
                            trailingIcon = {
                                IconButton(onClick = { showDatePicker = true }) {
                                    Icon(Icons.Default.CalendarToday, contentDescription = null)
                                }
                            }
                        )
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .clickable { showDatePicker = true }
                        )
                    }

                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(Res.string.time_window_label), style = MaterialTheme.typography.labelMedium)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(modifier = Modifier.weight(1f)) {
                            OutlinedTextField(
                                value = form.activeWindowStart,
                                onValueChange = {},
                                label = { Text(stringResource(Res.string.window_start_label)) },
                                placeholder = { Text(stringResource(Res.string.time_hint)) },
                                singleLine = true,
                                readOnly = true,
                                isError = form.timeWindowError != null,
                                modifier = Modifier.fillMaxWidth(),
                                trailingIcon = {
                                    IconButton(onClick = { showStartTimePicker = true }) {
                                        Icon(Icons.Default.Schedule, contentDescription = null)
                                    }
                                }
                            )
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .clickable { showStartTimePicker = true }
                            )
                        }
                        Box(modifier = Modifier.weight(1f)) {
                            OutlinedTextField(
                                value = form.activeWindowEnd,
                                onValueChange = {},
                                label = { Text(stringResource(Res.string.window_end_label)) },
                                placeholder = { Text(stringResource(Res.string.time_hint)) },
                                singleLine = true,
                                readOnly = true,
                                isError = form.timeWindowError != null,
                                modifier = Modifier.fillMaxWidth(),
                                trailingIcon = {
                                    IconButton(onClick = { showEndTimePicker = true }) {
                                        Icon(Icons.Default.Schedule, contentDescription = null)
                                    }
                                }
                            )
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .clickable { showEndTimePicker = true }
                            )
                        }
                    }
                    form.timeWindowError?.let { FormError(it) }
                    if (form.hasTimeWindow) {
                        Spacer(Modifier.size(8.dp))
                        OutlinedTextField(
                            value = form.penalty,
                            onValueChange = { onAction(DashboardAction.OnChorePenaltyChange(it)) },
                            label = { Text(stringResource(Res.string.task_management_penalty_label)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            isError = form.penaltyError != null,
                            supportingText = {
                                Text(form.penaltyError?.asString() ?: stringResource(Res.string.task_management_penalty_hint))
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                Spacer(Modifier.size(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .toggleable(
                            value = form.requiresPhotoProof,
                            role = Role.Switch,
                            onValueChange = { onAction(DashboardAction.OnChoreRequiresPhotoProofToggle(it)) }
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(stringResource(Res.string.requires_photo_proof_label), modifier = Modifier.weight(1f))
                    Switch(checked = form.requiresPhotoProof, onCheckedChange = null)
                }

                addChore.submitError?.let { FormError(it) }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Button(
                        enabled = canModify && !addChore.isSaving,
                        onClick = { onAction(DashboardAction.CreateChore) }
                    ) {
                        if (addChore.isSaving) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp))
                        } else {
                            Text(stringResource(Res.string.task_management_save_action))
                        }
                    }
                }
            }
        }
    }

    if (showDatePicker) {
        val today = remember { todayInDatePicker(Clock.System.now().toEpochMilliseconds()) }
        val datePickerState = rememberDatePickerState(
            selectableDates = remember {
                object : SelectableDates {
                    override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                        return utcTimeMillis >= today
                    }
                }
            }
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    datePickerState.selectedDateMillis?.let { millis ->
                        onAction(DashboardAction.OnChoreDueDateChange(formatPickedDate(millis)))
                    }
                    showDatePicker = false
                }) {
                    Text(stringResource(Res.string.ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(stringResource(Res.string.cancel))
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showStartTimePicker) {
        val (initHour, initMinute) = parseTimeString(form.activeWindowStart)
        val timePickerState = rememberTimePickerState(
            initialHour = initHour,
            initialMinute = initMinute,
            is24Hour = true
        )
        TimePickerDialog(
            onDismissRequest = { showStartTimePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val formatted = "${timePickerState.hour.toString().padStart(2, '0')}:${timePickerState.minute.toString().padStart(2, '0')}"
                    onAction(DashboardAction.OnChoreWindowStartChange(formatted))
                    showStartTimePicker = false
                }) {
                    Text(stringResource(Res.string.ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { showStartTimePicker = false }) {
                    Text(stringResource(Res.string.cancel))
                }
            }
        ) {
            TimePicker(state = timePickerState)
        }
    }

    if (showEndTimePicker) {
        val (initHour, initMinute) = parseTimeString(form.activeWindowEnd)
        val timePickerState = rememberTimePickerState(
            initialHour = initHour,
            initialMinute = initMinute,
            is24Hour = true
        )
        TimePickerDialog(
            onDismissRequest = { showEndTimePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val formatted = "${timePickerState.hour.toString().padStart(2, '0')}:${timePickerState.minute.toString().padStart(2, '0')}"
                    onAction(DashboardAction.OnChoreWindowEndChange(formatted))
                    showEndTimePicker = false
                }) {
                    Text(stringResource(Res.string.ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { showEndTimePicker = false }) {
                    Text(stringResource(Res.string.cancel))
                }
            }
        ) {
            TimePicker(state = timePickerState)
        }
    }
}

@Composable
private fun FormError(error: UiText) {
    Text(
        text = error.asString(),
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(start = 4.dp, top = 2.dp)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimePickerDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
    content: @Composable () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        dismissButton = dismissButton,
        text = content
    )
}
