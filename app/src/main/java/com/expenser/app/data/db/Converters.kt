package com.expenser.app.data.db

import androidx.room.TypeConverter
import com.expenser.app.data.model.EntryType
import com.expenser.app.data.model.LoanDirection

class Converters {
    @TypeConverter
    fun entryTypeToString(type: EntryType): String = type.name

    @TypeConverter
    fun stringToEntryType(value: String): EntryType = EntryType.valueOf(value)

    @TypeConverter
    fun loanDirectionToString(direction: LoanDirection): String = direction.name

    @TypeConverter
    fun stringToLoanDirection(value: String): LoanDirection = LoanDirection.valueOf(value)
}
