package org.aals.family.chore.core.data.remote

import org.aals.family.chore.core.data.remote.dto.ChoreDto

/** One message of the chore WebSocket. */
sealed interface ChoreSyncMessage {
    data class ChoreChanged(val chore: ChoreDto) : ChoreSyncMessage
    data class ChoreWithUnknownStatus(val chore: UnknownStatusChore) : ChoreSyncMessage
    data object Subscribed : ChoreSyncMessage
    data object LedgerChanged : ChoreSyncMessage
    data object BehaviorsChanged : ChoreSyncMessage
    data object RewardsChanged : ChoreSyncMessage
    data object MembersChanged : ChoreSyncMessage
}
