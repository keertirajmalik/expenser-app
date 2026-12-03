package com.expenser.app.data.repo

import com.expenser.app.data.db.dao.LoanDao
import com.expenser.app.data.db.dao.LoanPersonWithEntries
import com.expenser.app.data.db.entity.LoanEntryEntity
import com.expenser.app.data.db.entity.LoanPersonEntity
import com.expenser.app.data.model.LoanDirection.Borrowed
import com.expenser.app.data.model.LoanDirection.Lent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LoanRepositoryTest {

    /** In-memory LoanDao; `findPersonByName` ignores case like the NOCASE column does. */
    private class FakeLoanDao : LoanDao {
        val people = mutableMapOf<String, LoanPersonEntity>()
        val entries = mutableListOf<LoanEntryEntity>()

        override fun observePeople(): Flow<List<LoanPersonWithEntries>> =
            flowOf(people.values.map { p -> LoanPersonWithEntries(p, entries.filter { it.personId == p.id }) })

        override suspend fun findPerson(id: String) = people[id]
        override suspend fun findPersonByName(name: String, userId: String) =
            people.values.firstOrNull { it.name.equals(name, ignoreCase = true) && it.userId == userId }

        override suspend fun entriesFor(personId: String) = entries.filter { it.personId == personId }
        override suspend fun insertPerson(person: LoanPersonEntity) { people[person.id] = person }
        override suspend fun insertEntry(entry: LoanEntryEntity) { entries += entry }
        override suspend fun deletePerson(person: LoanPersonEntity) {
            people -= person.id
            entries.removeAll { it.personId == person.id }
        }
        override suspend fun upsertPerson(person: LoanPersonEntity) { people[person.id] = person }
        override suspend fun upsertEntries(entries: List<LoanEntryEntity>) { this.entries += entries }
    }

    private val priya = LoanPersonEntity("p1", "Priya Nair", Lent, "u1")

    private fun repo(dao: LoanDao) = LoanRepository(dao, { "u1" }) { block -> block() }

    @Test
    fun `a typed name reuses the person who has it, ignoring case and spacing`() = runBlocking {
        val dao = FakeLoanDao().apply { insertPerson(priya) }

        repo(dao).addEntry(LoanPersonRef.Named("  priya   NAIR "), Lent, 2_000_00, "2026-12-01", null)

        assertEquals(1, dao.people.size)
        assertEquals(listOf("p1"), dao.entries.map { it.personId })
    }

    @Test
    fun `a new name creates a person whose direction is the first entry's`() = runBlocking {
        val dao = FakeLoanDao()

        repo(dao).addEntry(LoanPersonRef.Named("Vikram Rao"), Borrowed, 1_500_00, "2026-11-30", "Train tickets")

        val person = dao.people.values.single()
        assertEquals("Vikram Rao" to Borrowed, person.name to person.direction)
        assertEquals("Train tickets", dao.entries.single().note)
    }

    @Test
    fun `a repayment may clear what is left but not exceed it`() = runBlocking {
        val dao = FakeLoanDao().apply {
            insertPerson(priya)
            insertEntry(LoanEntryEntity("e1", "p1", Lent, 6_000_00, "2026-10-05", "Flat deposit", createdAt = 1))
        }
        val repo = repo(dao)

        assertThrows(LoanRuleViolation::class.java) {
            runBlocking { repo.addEntry(LoanPersonRef.Existing("p1"), Borrowed, 6_000_01, "2026-10-20", null) }
        }
        assertEquals("rejected repayment must not be written", 1, dao.entries.size)

        repo.addEntry(LoanPersonRef.Existing("p1"), Borrowed, 6_000_00, "2026-10-20", null)
        assertEquals(2, dao.entries.size)
    }
}
