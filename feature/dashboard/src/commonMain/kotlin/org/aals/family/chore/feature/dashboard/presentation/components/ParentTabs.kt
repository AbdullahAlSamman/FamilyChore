package org.aals.family.chore.feature.dashboard.presentation.components

import androidx.compose.foundation.layout.FlowRow
import org.aals.family.chore.core.domain.model.proofSubmissions
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.CardDefaults
import androidx.compose.ui.text.style.TextAlign
import familychore.core.generated.resources.behavior_title
import familychore.core.generated.resources.behavior_award_to
import familychore.core.generated.resources.behavior_politeness
import familychore.core.generated.resources.behavior_helping
import familychore.core.generated.resources.behavior_rudeness
import familychore.core.generated.resources.behavior_ignoring
import org.aals.family.chore.core.domain.model.BehaviorItem
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import familychore.core.generated.resources.approve
import familychore.core.generated.resources.decline
import familychore.core.generated.resources.view_proof
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.change_pin
import familychore.core.generated.resources.change_picture
import familychore.core.generated.resources.dashboard_overview_title
import familychore.core.generated.resources.family_management_add_member
import familychore.core.generated.resources.family_management_invite_member
import familychore.core.generated.resources.family_management_nickname_label
import familychore.core.generated.resources.family_management_title
import familychore.core.generated.resources.pin_label
import familychore.core.generated.resources.pin_mandatory
import familychore.core.generated.resources.pin_optional
import familychore.core.generated.resources.pts_count
import familychore.core.generated.resources.role_child
import familychore.core.generated.resources.role_parent
import familychore.core.generated.resources.save
import familychore.core.generated.resources.task_assigned_to
import familychore.core.generated.resources.task_btn_apply_penalty
import familychore.core.generated.resources.task_btn_excuse
import familychore.core.generated.resources.task_missed_hint
import familychore.core.generated.resources.task_management_add_chore
import familychore.core.generated.resources.task_management_empty
import familychore.core.generated.resources.task_management_title
import familychore.core.generated.resources.task_unknown_user
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.presentation.components.CameraCaptureView
import org.aals.family.chore.core.presentation.components.MemberAvatar
import org.aals.family.chore.core.presentation.permissions.rememberCameraPermissionManager
import org.aals.family.chore.feature.dashboard.presentation.AddChoreState
import org.aals.family.chore.feature.dashboard.presentation.DashboardAction
import org.aals.family.chore.feature.dashboard.presentation.DashboardState
import org.aals.family.chore.feature.dashboard.presentation.ParentRoleState
import org.jetbrains.compose.resources.stringResource

@Composable
fun ParentOverviewContent(
    state: DashboardState.Success<ParentRoleState>,
    onAction: (DashboardAction) -> Unit
) {
    Column(modifier = Modifier.padding(16.dp)) {
        Text(
            text = stringResource(Res.string.dashboard_overview_title),
            style = MaterialTheme.typography.titleLarge
        )
        Spacer(modifier = Modifier.size(16.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.shared.familyMembers) { member ->
                val count = state.shared.pendingCounts[member.id] ?: 0
                androidx.compose.material3.BadgedBox(
                    badge = {
                        if (count > 0) {
                            androidx.compose.material3.Badge { Text(count.toString()) }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(end = 16.dp)
                ) {
                    ChildSummaryCard(member)
                }
            }
        }
    }
}

@Composable
fun ChildSummaryCard(user: User) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(user.nickname, style = MaterialTheme.typography.titleMedium)
            }
            Text(
                stringResource(Res.string.pts_count, user.points),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ParentTasksContent(
    state: DashboardState.Success<ParentRoleState>,
    onAction: (DashboardAction) -> Unit
) {
    Column(modifier = Modifier.padding(16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(Res.string.task_management_title),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge
            )
            Button(onClick = { onAction(DashboardAction.OpenAddChore) }, enabled = state.shared.canModify) {
                Icon(Icons.Default.AddCircle, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(Res.string.task_management_add_chore))
            }
        }

        Spacer(modifier = Modifier.size(16.dp))

        if (state.shared.chores.isEmpty()) {
            Text(
                stringResource(Res.string.task_management_empty),
                modifier = Modifier.fillMaxWidth().padding(32.dp),
                style = MaterialTheme.typography.bodyMedium
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.shared.chores) { chore ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                org.aals.family.chore.core.presentation.components.ChoreImage(
                                    imagePath = state.shared.choreImages[chore.id] ?: chore.iconName,
                                    size = 48.dp,
                                    modifier = Modifier
                                        .padding(end = 12.dp)
                                        .clickable(enabled = state.shared.canModify) {
                                            onAction(DashboardAction.ShowChoreImageSourceDialog(chore.id))
                                        }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(chore.name, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        stringResource(
                                            Res.string.task_assigned_to,
                                            state.shared.familyMembers.find { it.id == chore.assignedTo }?.nickname
                                                ?: stringResource(Res.string.task_unknown_user)
                                        ),
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(stringResource(Res.string.pts_count, chore.points), color = MaterialTheme.colorScheme.primary)
                                    Text(chore.status.name, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            if (chore.status == org.aals.family.chore.core.domain.model.ChoreStatus.PENDING_APPROVAL) {
                                Spacer(modifier = Modifier.size(8.dp))
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (chore.proofSubmissions().isNotEmpty()) {
                                        OutlinedButton(onClick = { onAction(DashboardAction.ViewPhotoProof(chore)) }) {
                                            Text(stringResource(Res.string.view_proof))
                                        }
                                    }
                                    Button(
                                        onClick = { onAction(DashboardAction.ApproveChore(chore.id)) },
                                        enabled = state.shared.canModify,
                                    ) {
                                        Text(stringResource(Res.string.approve))
                                    }
                                    Button(
                                        onClick = { onAction(DashboardAction.DeclineChore(chore.id)) },
                                        enabled = state.shared.canModify,
                                    ) {
                                        Text(stringResource(Res.string.decline))
                                    }
                                }
                            }
                            if (chore.id in state.role.missedChoreIds) {
                                Spacer(modifier = Modifier.size(8.dp))
                                Text(
                                    stringResource(Res.string.task_missed_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { onAction(DashboardAction.ExcuseChore(chore.id)) },
                                        enabled = state.shared.canModify,
                                    ) {
                                        Text(stringResource(Res.string.task_btn_excuse))
                                    }
                                    Button(
                                        onClick = { onAction(DashboardAction.ApplyPenalty(chore.id)) },
                                        enabled = state.shared.canModify,
                                    ) {
                                        Text(stringResource(Res.string.task_btn_apply_penalty, chore.penalty))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    (state.role.addChore as? AddChoreState.Open)?.let { addChore ->
        AddChoreDialog(
            addChore = addChore,
            children = state.shared.familyMembers.filter { it.role == UserRole.CHILD },
            selectedAssigneeId = state.role.selectedAssigneeId,
            canModify = state.shared.canModify,
            onAction = onAction,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FamilyManagementContent(
    state: DashboardState.Success<ParentRoleState>,
    onAction: (DashboardAction) -> Unit
) {
    val addMemberForm = state.role.addMemberForm
    Column(modifier = Modifier.padding(16.dp)) {
        Text(
            stringResource(Res.string.family_management_title),
            style = MaterialTheme.typography.titleLarge
        )
        Spacer(modifier = Modifier.size(16.dp))

        // Add Member Section
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    stringResource(Res.string.family_management_add_member),
                    style = MaterialTheme.typography.titleMedium
                )
                
                // Role Selection
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    UserRole.entries.forEach { role ->
                        val label = when (role) {
                            UserRole.PARENT -> stringResource(Res.string.role_parent)
                            UserRole.CHILD -> stringResource(Res.string.role_child)
                        }
                        FilterChip(
                            selected = addMemberForm.role == role,
                            onClick = { onAction(DashboardAction.ChangeNewMemberRole(role)) },
                            label = { Text(label) }
                        )
                    }
                }

                OutlinedTextField(
                    value = addMemberForm.nickname,
                    onValueChange = { onAction(DashboardAction.OnMemberNicknameChange(it)) },
                    label = { Text(stringResource(Res.string.family_management_nickname_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = addMemberForm.nicknameError != null,
                    supportingText = { addMemberForm.nicknameError?.let { Text(it.asString()) } }
                )
                
                var pinVisible by remember { mutableStateOf(false) }
                val isParent = addMemberForm.role == UserRole.PARENT
                OutlinedTextField(
                    value = addMemberForm.pin,
                    onValueChange = { onAction(DashboardAction.OnNewMemberPinChange(it)) },
                    label = { 
                        val hint = if (isParent) stringResource(Res.string.pin_mandatory) 
                                   else stringResource(Res.string.pin_optional)
                        Text("${stringResource(Res.string.pin_label)} ($hint)") 
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    isError = addMemberForm.pinError != null,
                    supportingText = { addMemberForm.pinError?.let { Text(it.asString()) } },
                    visualTransformation = if (pinVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        val image = if (pinVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff
                        IconButton(onClick = { pinVisible = !pinVisible }) {
                            Icon(imageVector = image, contentDescription = null)
                        }
                    }
                )

                Button(
                    onClick = { 
                        onAction(DashboardAction.AddMember(
                            addMemberForm.nickname, 
                            addMemberForm.role,
                            addMemberForm.pin.ifBlank { null }
                        )) 
                    },
                    modifier = Modifier.align(Alignment.End),
                    enabled = !addMemberForm.isAdding && 
                        addMemberForm.nickname.isNotBlank() && 
                        (!isParent || addMemberForm.pin.isNotBlank()) &&
                        state.shared.canModify
                ) {
                    if (addMemberForm.isAdding) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp))
                    } else {
                        Text(stringResource(Res.string.save))
                    }
                }
            }
        }

        Spacer(modifier = Modifier.size(16.dp))

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.shared.familyMembers) { member ->
                FamilyMemberCard(
                    user = member,
                    picturePath = state.role.memberPictures[member.id],
                    onAction = onAction,
                    canModify = state.shared.canModify,
                )
            }
        }
    }

    state.role.pictureTarget?.let { target ->
        if (state.role.showPresetPicker) {
            PresetPickerDialog(target = target, onAction = onAction)
        } else if (!state.shared.showCameraCapture) {
            PictureSourceDialog(
                target = target,
                isCameraAvailable = state.shared.isCameraAvailable,
                onAction = onAction,
            )
        }
    }
    
    val permissionManager = rememberCameraPermissionManager()
    val permissionRequestCount = state.shared.cameraPermissionRequestCount
    LaunchedEffect(permissionRequestCount) {
        if (permissionRequestCount > 0) {
            permissionManager.requestPermission { granted ->
                onAction(DashboardAction.OnCameraPermissionResult(granted))
            }
        }
    }

    if (state.shared.showCameraCapture && state.role.pictureTarget != null) {
        CameraCaptureView(
            onImageCaptured = { bytes -> onAction(DashboardAction.OnPickedImage(state.role.pictureTarget.id, bytes)) },
            onCancel = { onAction(DashboardAction.CancelCameraCapture) }
        )
    }
}

@Composable
fun FamilyMemberCard(
    user: User,
    picturePath: String?,
    onAction: (DashboardAction) -> Unit,
    canModify: Boolean
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MemberAvatar(
                    user = user,
                    picturePath = picturePath,
                    size = 48.dp,
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(user.nickname, style = MaterialTheme.typography.titleMedium)
                    val roleText = when (user.role) {
                        UserRole.PARENT -> stringResource(Res.string.role_parent)
                        UserRole.CHILD -> stringResource(Res.string.role_child)
                    }
                    Text(roleText, style = MaterialTheme.typography.bodySmall)
                }
                IconButton(
                    onClick = { onAction(DashboardAction.ChangeMemberPin(user.id)) },
                    enabled = canModify
                ) {
                    Icon(
                        Icons.Default.Password,
                        contentDescription = stringResource(Res.string.change_pin)
                    )
                }
                IconButton(
                    onClick = { onAction(DashboardAction.ShowPictureSourceDialog(user.id)) },
                    enabled = canModify
                ) {
                    Icon(
                        Icons.Default.AddPhotoAlternate,
                        contentDescription = stringResource(Res.string.change_picture)
                    )
                }
                IconButton(onClick = { onAction(DashboardAction.ShowInviteQr(user.id)) }, enabled = canModify) {
                    Icon(Icons.Default.QrCode, contentDescription = stringResource(Res.string.family_management_invite_member))
                }
            }
            if (user.role == UserRole.CHILD) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(Res.string.pin_label),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Switch(
                        checked = user.requiresPin,
                        onCheckedChange = { onAction(DashboardAction.UpdateUserPinRequirement(user.id, it)) },
                        enabled = canModify
                    )
                }
            }
        }
    }
}

@Composable
fun BehaviorTabContent(
    state: DashboardState.Success<ParentRoleState>,
    onAction: (DashboardAction) -> Unit
) {
    Column(modifier = Modifier.padding(16.dp)) {
        Text(
            stringResource(Res.string.behavior_title),
            style = MaterialTheme.typography.titleLarge
        )
        Text(
            stringResource(Res.string.behavior_award_to, state.shared.familyMembers.find { it.id == state.role.selectedAssigneeId }?.nickname ?: ""),
            style = MaterialTheme.typography.bodyMedium
        )
        
        Spacer(modifier = Modifier.size(16.dp))
        
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            items(state.role.behaviorItems) { item ->
                BehaviorCard(item = item, enabled = state.shared.canModify && state.role.selectedAssigneeId != null) {
                    state.role.selectedAssigneeId?.let { userId ->
                        onAction(DashboardAction.AwardPoints(userId, item))
                    }
                }
            }
        }
    }
}

@Composable
fun BehaviorCard(item: BehaviorItem, enabled: Boolean = true, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (item.points >= 0) 
                MaterialTheme.colorScheme.secondaryContainer 
            else 
                MaterialTheme.colorScheme.errorContainer
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val localizedName = when(item.id) {
                "1" -> stringResource(Res.string.behavior_politeness)
                "2" -> stringResource(Res.string.behavior_helping)
                "3" -> stringResource(Res.string.behavior_rudeness)
                "4" -> stringResource(Res.string.behavior_ignoring)
                else -> item.name
            }
            Text(
                localizedName,
                style = MaterialTheme.typography.titleSmall,
                textAlign = TextAlign.Center
            )
            Text(
                "${if (item.points > 0) "+" else ""}${item.points}",
                style = MaterialTheme.typography.titleLarge
            )
        }
    }
}
