package com.expenser.app.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.expenser.app.data.model.LoanDirection

/**
 * Someone you borrowed from or lent to. Exists only while there are entries with them:
 * settling deletes the person and, by cascade, their entries.
 *
 * `name` is NOCASE, so the unique index and `WHERE name = ?` both treat "priya nair"
 * and "Priya Nair" as the same person.
 */
@Entity(
    tableName = "loan_people",
    indices = [Index(value = ["name", "userId"], unique = true)],
)
data class LoanPersonEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
    /** Fixed by the first entry: [LoanDirection.Borrowed] = you owe them. */
    val direction: LoanDirection,
    val userId: String,
)
