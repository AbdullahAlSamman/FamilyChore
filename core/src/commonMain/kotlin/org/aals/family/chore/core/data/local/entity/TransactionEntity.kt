package org.aals.family.chore.core.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import org.aals.family.chore.core.domain.model.TransactionType

@Entity(tableName = "transactions")
data class TransactionEntity(
    @PrimaryKey val id: String,
    val familyId: String,
    val userId: String,
    val adminId: String?,
    val amount: Int,
    val type: TransactionType,
    val timestamp: Long,
    val note: String?,
    // T51 pending sync, local only: PENDING_CREATE until the server confirms the transaction.
    val syncState: String = SyncState.SYNCED.name,
    // Held until the server confirms this chore status (approve bonus, reject penalty); see ChoreStatusConfirmation.
    val awaitsChoreId: String? = null,
    val awaitsChoreStatus: String? = null
)
