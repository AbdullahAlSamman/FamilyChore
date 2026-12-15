package org.aals.family.chore.core.data.local

import androidx.room.TypeConverter
import org.aals.family.chore.core.domain.model.TransactionType

class TransactionTypeConverters {
    @TypeConverter
    fun fromTransactionType(type: TransactionType): String = type.name

    @TypeConverter
    fun toTransactionType(value: String): TransactionType = try {
        TransactionType.valueOf(value)
    } catch (e: Exception) {
        TransactionType.CHORE
    }
}
