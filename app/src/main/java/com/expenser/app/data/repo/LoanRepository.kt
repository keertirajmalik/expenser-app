package com.expenser.app.data.repo

import com.expenser.app.data.db.dao.LoanDao
import com.expenser.app.data.db.dao.LoanPersonWithEntries
import com.expenser.app.data.db.entity.LoanEntryEntity
import com.expenser.app.data.db.entity.LoanPersonEntity
import com.expenser.app.data.model.LoanDirection
import com.expenser.app.data.model.loanBalance
import com.expenser.app.data.model.normalizePersonName
import kotlinx.coroutines.flow.Flow
import java.util.UUID

/** A loan rule the UI should have prevented; the message is safe to show. */
class LoanRuleViolation(message: String) : IllegalArgumentException(message)

/** Who an entry is for: a person already on the list, or a name typed in the entry sheet. */
sealed interface LoanPersonRef {
    data class Existing(val id: String) : LoanPersonRef
    data class Named(val name: String) : LoanPersonRef
}

class LoanRepository(
    private val dao: LoanDao,
    private val currentUserId: suspend () -> String,
    /** Runs the block in one database transaction (`db.withTransaction` in the app). */
    private val inTransaction: suspend (suspend () -> Unit) -> Unit,
) {
    fun observePeople(): Flow<List<LoanPersonWithEntries>> = dao.observePeople()

    /**
     * Records [amountMinor] moving in [direction] with [person]. A typed name reuses the
     * person who already has it (ignoring case and extra spaces) and otherwise creates
     * one, whose direction this first entry sets. A repayment can't be more than what is
     * left: overpaying would flip who owes whom, which a person's fixed direction can't show.
     */
    suspend fun addEntry(
        person: LoanPersonRef,
        direction: LoanDirection,
        amountMinor: Long,
        date: String,
        note: String?,
    ) {
        if (amountMinor <= 0) throw LoanRuleViolation("Enter an amount above zero.")
        inTransaction {
            val target = resolve(person, direction)
            if (direction != target.direction) {
                val left = loanBalance(target.direction, dao.entriesFor(target.id)).leftMinor
                if (amountMinor > left) throw LoanRuleViolation("That's more than ${target.name} has left to pay.")
            }
            dao.insertEntry(
                LoanEntryEntity(
                    id = UUID.randomUUID().toString(),
                    personId = target.id,
                    direction = direction,
                    amountMinor = amountMinor,
                    date = date,
                    note = note?.trim()?.ifBlank { null },
                    createdAt = System.currentTimeMillis(),
                ),
            )
        }
    }

    private suspend fun resolve(person: LoanPersonRef, direction: LoanDirection): LoanPersonEntity =
        when (person) {
            is LoanPersonRef.Existing ->
                dao.findPerson(person.id) ?: throw LoanRuleViolation("That person has been settled and removed.")
            is LoanPersonRef.Named -> {
                val name = normalizePersonName(person.name)
                if (name.isEmpty()) throw LoanRuleViolation("Enter a name.")
                val userId = currentUserId()
                dao.findPersonByName(name, userId)
                    ?: LoanPersonEntity(UUID.randomUUID().toString(), name, direction, userId)
                        .also { dao.insertPerson(it) }
            }
        }

    /** Remove the person and, by cascade, all their entries. Keep both to [restore] on undo. */
    suspend fun settle(person: LoanPersonEntity) = dao.deletePerson(person)

    suspend fun restore(person: LoanPersonEntity, entries: List<LoanEntryEntity>) = inTransaction {
        dao.upsertPerson(person)
        dao.upsertEntries(entries)
    }
}
