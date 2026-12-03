package com.expenser.app.data.repo

import com.expenser.app.data.db.dao.LoanDao
import com.expenser.app.data.db.dao.LoanPersonWithEntries
import com.expenser.app.data.db.entity.LoanEntryEntity
import com.expenser.app.data.db.entity.LoanPersonEntity
import com.expenser.app.data.model.LoanDirection
import com.expenser.app.data.model.LoanDirection.Borrowed
import com.expenser.app.data.model.LoanDirection.Lent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LoanRepositoryTest {

    /** In-memory LoanDao: lookups by the stored nameKey, as the unique index does. */
    private class FakeLoanDao : LoanDao {
        val people = mutableMapOf<String, LoanPersonEntity>()
        val entries = mutableListOf<LoanEntryEntity>()

        override fun observePeople(): Flow<List<LoanPersonWithEntries>> =
            flowOf(people.values.map { p -> LoanPersonWithEntries(p, entries.filter { it.personId == p.id }) })

        override suspend fun findPerson(id: String) = people[id]
        override suspend fun findPersonByKey(nameKey: String, userId: String) =
            people.values.firstOrNull { it.nameKey == nameKey && it.userId == userId }

        override suspend fun entriesFor(personId: String) = entries.filter { it.personId == personId }
        override suspend fun insertPerson(person: LoanPersonEntity) { people[person.id] = person }
        override suspend fun insertEntry(entry: LoanEntryEntity) { entries += entry }
        override suspend fun deleteEntry(entry: LoanEntryEntity) { entries.removeAll { it.id == entry.id } }
        override suspend fun deletePerson(person: LoanPersonEntity) {
            people -= person.id
            entries.removeAll { it.personId == person.id }
        }
        override suspend fun upsertPerson(person: LoanPersonEntity) { people[person.id] = person }
        override suspend fun upsertEntries(entries: List<LoanEntryEntity>) {
            val ids = entries.map { it.id }.toSet()
            this.entries.removeAll { it.id in ids }
            this.entries += entries
        }
        override suspend fun getAllPeople() = people.values.toList()
        override suspend fun getAllEntries() = entries.toList()
        override suspend fun upsertPeople(people: List<LoanPersonEntity>) { people.forEach { this.people[it.id] = it } }
        override suspend fun deleteAllPeople() { people.clear(); entries.clear() }
    }

    private val priya = LoanPersonEntity("p1", "Priya Nair", "priya nair", Lent, "u1")
    private val emile = LoanPersonEntity("p2", "Émile Roy", "émile roy", Borrowed, "u1")

    private fun entry(id: String, direction: LoanDirection, amount: Long) =
        LoanEntryEntity(id, "p1", direction, amount, "2026-10-05", null, createdAt = id.hashCode().toLong())

    private fun repo(dao: LoanDao) = LoanRepository(dao, { "u1" }) { block -> block() }

    @Test
    fun `a typed name reuses the person who has it, ignoring case (any script) and spacing`() = runBlocking {
        val dao = FakeLoanDao().apply { insertPerson(priya); insertPerson(emile) }

        repo(dao).addEntry(LoanPersonRef.Named("  priya   NAIR "), Lent, 2_000_00, "2026-12-01", null)
        repo(dao).addEntry(LoanPersonRef.Named("ÉMILE roy"), Borrowed, 500_00, "2026-12-01", null)

        assertEquals(2, dao.people.size)
        assertEquals(listOf("p1", "p2"), dao.entries.map { it.personId })
    }

    @Test
    fun `a new name creates a person whose direction is the first entry's`() = runBlocking {
        val dao = FakeLoanDao()

        repo(dao).addEntry(LoanPersonRef.Named("Vikram Rao"), Borrowed, 1_500_00, "2026-11-30", "Train tickets")

        val person = dao.people.values.single()
        assertEquals(Triple("Vikram Rao", "vikram rao", Borrowed), Triple(person.name, person.nameKey, person.direction))
        assertEquals("Train tickets", dao.entries.single().note)
    }

    @Test
    fun `getting back more than is owed moves the person to the other side`() = runBlocking {
        val dao = FakeLoanDao().apply { insertPerson(priya); insertEntry(entry("e1", Lent, 6_000_00)) }

        val settled = repo(dao).addEntry(LoanPersonRef.Existing("p1"), Borrowed, 8_000_00, "2026-10-20", null)

        assertEquals("you now owe Priya the 2,000 over", Borrowed, dao.people.getValue("p1").direction)
        assertEquals(null, settled)
    }

    @Test
    fun `a change that leaves nobody owing anything settles the person, returned for undo`() = runBlocking {
        val lent = entry("e1", Lent, 6_000_00)
        val dao = FakeLoanDao().apply { insertPerson(priya); insertEntry(lent) }

        val settled = repo(dao).addEntry(LoanPersonRef.Existing("p1"), Borrowed, 6_000_00, "2026-10-20", null)

        assertEquals(emptyMap<String, LoanPersonEntity>() to emptyList<LoanEntryEntity>(), dao.people to dao.entries)
        assertEquals(priya to 2, settled?.let { it.person to it.entries.size })
    }

    @Test
    fun `an edit or delete that crosses zero moves the person back`() = runBlocking {
        val lent = entry("e1", Lent, 6_000_00)
        val gotBack = entry("e2", Borrowed, 8_000_00) // 2,000 more than lent: you owe Priya
        val dao = FakeLoanDao().apply { insertPerson(priya.copy(direction = Borrowed)); insertEntry(lent); insertEntry(gotBack) }
        val repo = repo(dao)

        repo.updateEntry(gotBack, Borrowed, 5_000_00, gotBack.date, null)
        assertEquals("only 5,000 came back: Priya owes you again", Lent, dao.people.getValue("p1").direction)

        repo.deleteEntry(lent)
        assertEquals("only the 5,000 is left: you owe Priya", Borrowed, dao.people.getValue("p1").direction)
    }

    @Test
    fun `deleting a person's last entry removes the person`() = runBlocking {
        val only = entry("e1", Lent, 6_000_00)
        val dao = FakeLoanDao().apply { insertPerson(priya); insertEntry(only) }

        repo(dao).deleteEntry(only)

        assertEquals(emptyMap<String, LoanPersonEntity>() to emptyList<LoanEntryEntity>(), dao.people to dao.entries)
    }
}
