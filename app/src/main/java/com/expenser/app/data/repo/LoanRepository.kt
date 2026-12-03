package com.expenser.app.data.repo

import com.expenser.app.data.db.dao.LoanDao
import com.expenser.app.data.db.dao.LoanPersonWithEntries
import com.expenser.app.data.db.entity.LoanEntryEntity
import com.expenser.app.data.db.entity.LoanPersonEntity
import com.expenser.app.data.model.LoanDirection
import com.expenser.app.data.model.loanLedger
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
     * No change is refused for its amount. Paying back more than is owed moves the person
     * to the other side (return ₹5,000 of ₹3,000 and they owe you ₹2,000), and so can an
     * edit or delete that crosses zero. After every change [settleOrSyncSide] either settles
     * a person who now owes nothing either way (deletes them, like the Settled button) or
     * stores the side the replayed entries end on, which is what the tabs and totals group by.
     * Each change returns the person it settled, if any, so the screen can offer Undo.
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
    ): LoanPersonWithEntries? {
        requirePositive(amountMinor)
        var settled: LoanPersonWithEntries? = null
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
            dao.insertEntry(entry)
            settled = settleOrSyncSide(target)
        }
        return settled
    }

    /** Changes an entry in place; it keeps its id, person and [LoanEntryEntity.createdAt]. */
    suspend fun updateEntry(entry: LoanEntryEntity, direction: LoanDirection, amountMinor: Long, date: String, note: String?): LoanPersonWithEntries? {
        requirePositive(amountMinor)
        var settled: LoanPersonWithEntries? = null
        inTransaction {
            val person = personOf(entry)
            val updated = entry.copy(direction = direction, amountMinor = amountMinor, date = date, note = note?.trim()?.ifBlank { null })
            dao.upsertEntries(listOf(updated))
            settled = settleOrSyncSide(person)
        }
        return settled
    }

    /** Deletes one entry. The person's last entry takes the person with it, like settling. */
    suspend fun deleteEntry(entry: LoanEntryEntity): LoanPersonWithEntries? {
        var settled: LoanPersonWithEntries? = null
        inTransaction {
            val person = personOf(entry)
            val rest = dao.entriesFor(person.id).filter { it.id != entry.id }
            if (rest.isEmpty()) {
                dao.deletePerson(person)
            } else {
                dao.deleteEntry(entry)
                settled = settleOrSyncSide(person)
            }
        }
        return settled
    }

    private fun requirePositive(amountMinor: Long) {
        if (amountMinor <= 0) throw LoanRuleViolation("Enter an amount above zero.")
    }

    /**
     * After a change to [person]'s entries: if nothing is owed either way any more, settle
     * them (delete the person and, by cascade, their entries) and return what was deleted,
     * for Undo. Otherwise store the side the entries now end on and return null.
     */
    private suspend fun settleOrSyncSide(person: LoanPersonEntity): LoanPersonWithEntries? {
        val entries = dao.entriesFor(person.id)
        val ledger = loanLedger(entries) ?: return null
        if (ledger.balance.leftMinor == 0L) {
            dao.deletePerson(person)
            return LoanPersonWithEntries(person, entries)
        }
        if (ledger.side != person.direction) dao.upsertPerson(person.copy(direction = ledger.side))
        return null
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
