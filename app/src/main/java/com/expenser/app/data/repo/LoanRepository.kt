package com.expenser.app.data.repo

import com.expenser.app.data.db.dao.LoanDao
import com.expenser.app.data.db.dao.LoanPersonWithEntries
import com.expenser.app.data.db.entity.LoanEntryEntity
import com.expenser.app.data.db.entity.LoanPersonEntity
import com.expenser.app.data.model.LoanDirection
import com.expenser.app.data.model.loanBalance
import com.expenser.app.data.model.normalizePersonName
import com.expenser.app.data.model.personNameKey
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

    /*
     * Every change keeps what is left at zero or above. Below zero would mean more was
     * paid back than borrowed, flipping who owes whom, which a person's fixed direction
     * can't show. So a repayment can't exceed what is left, an edit can't push it under,
     * and deleting a borrow that repayments depend on is refused.
     */

    /**
     * Records [amountMinor] moving in [direction] with [person]. A typed name reuses the
     * person who already has it (ignoring case and extra spaces) and otherwise creates
     * one, whose direction this first entry sets.
     */
    suspend fun addEntry(
        person: LoanPersonRef,
        direction: LoanDirection,
        amountMinor: Long,
        date: String,
        note: String?,
    ) {
        requirePositive(amountMinor)
        inTransaction {
            val target = resolve(person, direction)
            val entry = LoanEntryEntity(
                id = UUID.randomUUID().toString(),
                personId = target.id,
                direction = direction,
                amountMinor = amountMinor,
                date = date,
                note = note?.trim()?.ifBlank { null },
                createdAt = System.currentTimeMillis(),
            )
            requireNotOverpaid(target, dao.entriesFor(target.id) + entry, "That's more than ${target.name} has left to pay.")
            dao.insertEntry(entry)
        }
    }

    /** Changes an entry in place; it keeps its id, person and [LoanEntryEntity.createdAt]. */
    suspend fun updateEntry(entry: LoanEntryEntity, direction: LoanDirection, amountMinor: Long, date: String, note: String?) {
        requirePositive(amountMinor)
        inTransaction {
            val person = personOf(entry)
            val updated = entry.copy(direction = direction, amountMinor = amountMinor, date = date, note = note?.trim()?.ifBlank { null })
            val others = dao.entriesFor(person.id).filter { it.id != entry.id }
            requireNotOverpaid(person, others + updated, "That would leave more paid back than ${person.name} borrowed or lent.")
            dao.upsertEntries(listOf(updated))
        }
    }

    /** Deletes one entry. The person's last entry takes the person with it, like settling. */
    suspend fun deleteEntry(entry: LoanEntryEntity) = inTransaction {
        val person = personOf(entry)
        val rest = dao.entriesFor(person.id).filter { it.id != entry.id }
        if (rest.isEmpty()) {
            dao.deletePerson(person)
        } else {
            requireNotOverpaid(person, rest, "Delete the repayments first: they'd be more than what's left.")
            dao.deleteEntry(entry)
        }
    }

    private fun requirePositive(amountMinor: Long) {
        if (amountMinor <= 0) throw LoanRuleViolation("Enter an amount above zero.")
    }

    private fun requireNotOverpaid(person: LoanPersonEntity, entries: List<LoanEntryEntity>, message: String) {
        if (loanBalance(person.direction, entries).leftMinor < 0) throw LoanRuleViolation(message)
    }

    private suspend fun personOf(entry: LoanEntryEntity): LoanPersonEntity =
        dao.findPerson(entry.personId) ?: throw LoanRuleViolation("That person has been settled and removed.")

    private suspend fun resolve(person: LoanPersonRef, direction: LoanDirection): LoanPersonEntity =
        when (person) {
            is LoanPersonRef.Existing ->
                dao.findPerson(person.id) ?: throw LoanRuleViolation("That person has been settled and removed.")
            is LoanPersonRef.Named -> {
                val name = normalizePersonName(person.name)
                if (name.isEmpty()) throw LoanRuleViolation("Enter a name.")
                val userId = currentUserId()
                val key = personNameKey(name)
                dao.findPersonByKey(key, userId)
                    ?: LoanPersonEntity(UUID.randomUUID().toString(), name, key, direction, userId)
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
