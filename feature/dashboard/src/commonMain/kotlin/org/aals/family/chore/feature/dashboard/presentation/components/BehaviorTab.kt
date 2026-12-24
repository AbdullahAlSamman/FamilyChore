package org.aals.family.chore.feature.dashboard.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.behavior_btn_add
import familychore.core.generated.resources.behavior_btn_done
import familychore.core.generated.resources.behavior_btn_give_back
import familychore.core.generated.resources.behavior_btn_manage
import familychore.core.generated.resources.behavior_btn_try_again
import familychore.core.generated.resources.behavior_choose_child
import familychore.core.generated.resources.behavior_edit_title
import familychore.core.generated.resources.behavior_history_empty
import familychore.core.generated.resources.behavior_history_title
import familychore.core.generated.resources.behavior_list_empty
import familychore.core.generated.resources.behavior_list_failed
import familychore.core.generated.resources.behavior_list_not_loaded
import familychore.core.generated.resources.behavior_no_children
import familychore.core.generated.resources.behavior_remove_title
import familychore.core.generated.resources.behavior_title
import org.aals.family.chore.core.domain.model.BehaviorItem
import org.aals.family.chore.core.domain.model.BehaviorListStatus
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.usecase.isBehaviorDeduction
import org.aals.family.chore.core.domain.usecase.isBehaviorEntry
import org.aals.family.chore.feature.dashboard.presentation.BehaviorAction
import org.aals.family.chore.feature.dashboard.presentation.DashboardAction
import org.aals.family.chore.feature.dashboard.presentation.DashboardState
import org.aals.family.chore.feature.dashboard.presentation.ParentRoleState
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun BehaviorTabContent(
    state: DashboardState.Success<ParentRoleState>,
    onAction: (DashboardAction) -> Unit
) {
    val role = state.role
    val canModify = state.shared.canModify
    val children = state.shared.familyMembers.filter { it.role == UserRole.CHILD }
    val child = children.find { it.id == role.behaviorChildId }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(16.dp)
    ) {
        fullWidth("header") { BehaviorHeader(role.isManagingBehaviors, onAction) }
        if (!role.isManagingBehaviors) {
            fullWidth("children") { ChildPicker(children, child?.id, onAction) }
        }
        if (role.behaviorItems.isEmpty()) {
            val text = when {
                role.behaviorListStatus == BehaviorListStatus.LOADED -> Res.string.behavior_list_empty
                role.behaviorListStatus == BehaviorListStatus.FAILED || state.shared.isDisconnected -> Res.string.behavior_list_failed
                else -> Res.string.behavior_list_not_loaded
            }
            fullWidth("empty") { Text(stringResource(text), style = MaterialTheme.typography.bodyMedium) }
            if (role.behaviorListStatus == BehaviorListStatus.FAILED) {
                fullWidth("reload") {
                    FilledTonalButton(onClick = { onAction(BehaviorAction.ReloadList) }, enabled = canModify) {
                        Text(stringResource(Res.string.behavior_btn_try_again))
                    }
                }
            }
        }
        items(role.behaviorItems, key = { "behavior-${it.id}" }) { item ->
            if (role.isManagingBehaviors) {
                ManagedBehaviorCard(item, canModify, onAction)
            } else {
                BehaviorCard(item, enabled = canModify && child != null) { onAction(BehaviorAction.OpenGive(item)) }
            }
        }
        if (role.canAddBehavior) {
            fullWidth("add") {
                FilledTonalButton(onClick = { onAction(BehaviorAction.OpenAdd) }, enabled = canModify) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Text(stringResource(Res.string.behavior_btn_add), modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
        if (child != null && !role.isManagingBehaviors) behaviorHistory(state, child, onAction)
    }
}

private fun LazyGridScope.fullWidth(key: String, content: @Composable () -> Unit) =
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }

private fun LazyGridScope.behaviorHistory(
    state: DashboardState.Success<ParentRoleState>,
    child: User,
    onAction: (DashboardAction) -> Unit
) {
    val entries = state.shared.transactions.filter { it.userId == child.id && it.isBehaviorEntry }
    val givenBack = entries.givenBackIds()
    fullWidth("history") {
        Text(
            stringResource(Res.string.behavior_history_title, child.nickname),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 16.dp)
        )
    }
    if (entries.isEmpty()) {
        fullWidth("history-empty") { Text(stringResource(Res.string.behavior_history_empty), style = MaterialTheme.typography.bodyMedium) }
    }
    items(entries, key = { "entry-${it.id}" }, span = { GridItemSpan(maxLineSpan) }) { entry ->
        TransactionItem(
            transaction = entry,
            parentName = state.shared.familyMembers.nameOf(entry.adminId),
            isGivenBack = entry.id in givenBack
        ) {
            if (entry.isBehaviorDeduction && entry.id !in givenBack) {
                TextButton(onClick = { onAction(BehaviorAction.OpenGiveBack(entry.id)) }, enabled = state.shared.canModify) {
                    Text(stringResource(Res.string.behavior_btn_give_back))
                }
            }
        }
    }
}

@Composable
private fun BehaviorHeader(isManaging: Boolean, onAction: (DashboardAction) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(Res.string.behavior_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = { onAction(BehaviorAction.ToggleManaging) }) {
            Text(stringResource(if (isManaging) Res.string.behavior_btn_done else Res.string.behavior_btn_manage))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChildPicker(children: List<User>, selectedId: String?, onAction: (DashboardAction) -> Unit) {
    Column {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            children.forEach { child ->
                FilterChip(
                    selected = child.id == selectedId,
                    onClick = { onAction(BehaviorAction.SelectChild(child.id)) },
                    label = { Text(child.nickname) }
                )
            }
        }
        if (selectedId == null) {
            Text(
                stringResource(if (children.isEmpty()) Res.string.behavior_no_children else Res.string.behavior_choose_child),
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
private fun BehaviorCard(item: BehaviorItem, enabled: Boolean, onClick: () -> Unit) {
    Card(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth(), colors = item.cardColors()) {
        BehaviorSummary(item, Modifier.fillMaxWidth().padding(16.dp))
    }
}

@Composable
private fun ManagedBehaviorCard(item: BehaviorItem, enabled: Boolean, onAction: (DashboardAction) -> Unit) {
    Card(modifier = Modifier.fillMaxWidth(), colors = item.cardColors()) {
        BehaviorSummary(item, Modifier.fillMaxWidth().padding(start = 16.dp, top = 16.dp, end = 16.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            IconButton(onClick = { onAction(BehaviorAction.OpenEdit(item)) }, enabled = enabled) {
                Icon(Icons.Default.Edit, contentDescription = stringResource(Res.string.behavior_edit_title))
            }
            IconButton(onClick = { onAction(BehaviorAction.OpenRemove(item)) }, enabled = enabled) {
                Icon(Icons.Default.Delete, contentDescription = stringResource(Res.string.behavior_remove_title))
            }
        }
    }
}

@Composable
private fun BehaviorSummary(item: BehaviorItem, modifier: Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(behaviorName(item.name).asString(), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
        Text(signedPoints(item.points), style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
private fun BehaviorItem.cardColors() = CardDefaults.cardColors(
    containerColor = if (isPositive) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer
)
