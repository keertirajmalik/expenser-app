package com.expenser.app.data.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.expenser.app.data.model.LoanDirection

/**
 * Someone you borrowed from or lent to. Exists only while there are entries with them:
 * settling (or deleting their last entry) deletes the person and, by cascade, their entries.
 *
 * Uniqueness is on [nameKey], not [name], so "priya nair" and "Priya Nair" (or "Émile"
 * and "émile") are one person.
 */
@Entity(
    tableName = "loan_people",
    indices = [Index(value = ["nameKey", "userId"], unique = true)],
)
data class LoanPersonEntity(
    @PrimaryKey val id: String,
    /** As first typed, spaces tidied: what the screen shows. */
    val name: String,
    /** [com.expenser.app.data.model.personNameKey] of [name]: what lookups and the unique index use. */
    val nameKey: String,
    /**
     * Who owes whom now: [LoanDirection.Borrowed] = you owe them. Set by the first entry and
     * moved by LoanRepository whenever paying back more than was owed flips it.
     */
    val direction: LoanDirection,
    val userId: String,
)
