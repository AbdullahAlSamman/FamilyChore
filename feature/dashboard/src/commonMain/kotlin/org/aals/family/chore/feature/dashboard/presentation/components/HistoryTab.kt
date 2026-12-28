package org.aals.family.chore.feature.dashboard.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.RemoveCircle
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.dashboard_tab_history
import familychore.core.generated.resources.history_points_given_back
import familychore.core.generated.resources.transaction_type_bonus
import familychore.core.generated.resources.transaction_type_chore
import familychore.core.generated.resources.transaction_type_penalty
import familychore.core.generated.resources.transaction_type_redemption
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.util.formatSyncTime
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock

@Composable
fun HistoryTabContent(transactions: List<Transaction>, members: List<User>) {
    val givenBack = transactions.givenBackIds()
    Column(modifier = Modifier.padding(16.dp)) {
        Text(
            stringResource(Res.string.dashboard_tab_history),
            style = MaterialTheme.typography.titleLarge
        )
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(transactions, key = { it.id }) { transaction ->
                TransactionItem(transaction, members.nameOf(transaction.adminId), isGivenBack = transaction.id in givenBack)
            }
        }
    }
}

/** Ids of the deductions whose points were given back. */
internal fun List<Transaction>.givenBackIds(): Set<String> = mapNotNull { it.revertsId }.toSet()

internal fun List<User>.nameOf(userId: String?): String? = find { it.id == userId }?.nickname

@Composable
fun TransactionItem(
    transaction: Transaction,
    /** Who gave or took the points; null if unknown. */
    parentName: String?,
    isGivenBack: Boolean = false,
    action: @Composable () -> Unit = {}
) {
    val pointsColor = if (transaction.amount >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (transaction.amount >= 0) Icons.Default.AddCircle else Icons.Default.RemoveCircle,
                contentDescription = null,
                tint = pointsColor,
                modifier = Modifier.size(32.dp)
            )
            Column(modifier = Modifier.weight(1f).padding(horizontal = 16.dp)) {
                Text(transaction.title().asString(), style = MaterialTheme.typography.titleMedium)
                val typeText = when (transaction.type) {
                    TransactionType.CHORE -> stringResource(Res.string.transaction_type_chore)
                    TransactionType.BONUS -> stringResource(Res.string.transaction_type_bonus)
                    TransactionType.PENALTY -> stringResource(Res.string.transaction_type_penalty)
                    TransactionType.REDEMPTION -> stringResource(Res.string.transaction_type_redemption)
                }
                val time = leftToRight(formatSyncTime(transaction.timestamp, Clock.System.now().toEpochMilliseconds()))
                Text(
                    listOfNotNull(typeText, parentName, time).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall
                )
                transaction.comment?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                if (isGivenBack) {
                    Text(
                        stringResource(Res.string.history_points_given_back),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                action()
            }
            Text(
                signedPoints(transaction.amount),
                style = MaterialTheme.typography.titleLarge,
                color = pointsColor
            )
        }
    }
}
