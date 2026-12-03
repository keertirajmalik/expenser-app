package com.expenser.app.data.db.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.expenser.app.data.model.LoanDirection

/** One movement of money with a [LoanPersonEntity]: a borrow, a loan, or a repayment of either. */
@Entity(
    tableName = "loan_entries",
    foreignKeys = [
        ForeignKey(
            entity = LoanPersonEntity::class,
            parentColumns = ["id"],
            childColumns = ["personId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("personId")],
)
data class LoanEntryEntity(
    @PrimaryKey val id: String,
    val personId: String,
    /** Same as the person's direction: adds to the debt. Opposite: pays it back. */
    val direction: LoanDirection,
    /** Money in minor units. Always positive; [direction] carries the sign. */
    val amountMinor: Long,
    /** ISO date, yyyy-MM-dd. */
    val date: String,
    /** What the money was for ("Laptop repair"), or how it came back ("UPI transfer"). */
    val note: String?,
    /** Epoch millis when recorded: orders entries that share a [date]. */
    val createdAt: Long,
)
