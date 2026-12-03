package com.expenser.app.data.db.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Upsert
import com.expenser.app.data.db.entity.LoanEntryEntity
import com.expenser.app.data.db.entity.LoanPersonEntity
import kotlinx.coroutines.flow.Flow

/** A person with every entry recorded with them. */
data class LoanPersonWithEntries(
    @Embedded val person: LoanPersonEntity,
    @Relation(parentColumn = "id", entityColumn = "personId")
    val entries: List<LoanEntryEntity>,
)

@Dao
interface LoanDao {
    @Transaction
    @Query("SELECT * FROM loan_people")
    fun observePeople(): Flow<List<LoanPersonWithEntries>>

    @Query("SELECT * FROM loan_people WHERE id = :id")
    suspend fun findPerson(id: String): LoanPersonEntity?

    @Query("SELECT * FROM loan_people WHERE nameKey = :nameKey AND userId = :userId")
    suspend fun findPersonByKey(nameKey: String, userId: String): LoanPersonEntity?

    @Query("SELECT * FROM loan_entries WHERE personId = :personId")
    suspend fun entriesFor(personId: String): List<LoanEntryEntity>

    @Insert
    suspend fun insertPerson(person: LoanPersonEntity)

    @Insert
    suspend fun insertEntry(entry: LoanEntryEntity)

    @Delete
    suspend fun deleteEntry(entry: LoanEntryEntity)

    /** Cascades to the person's entries. */
    @Delete
    suspend fun deletePerson(person: LoanPersonEntity)

    @Upsert
    suspend fun upsertPerson(person: LoanPersonEntity)

    @Upsert
    suspend fun upsertEntries(entries: List<LoanEntryEntity>)

    /** One-shot snapshots for backup export. */
    @Query("SELECT * FROM loan_people")
    suspend fun getAllPeople(): List<LoanPersonEntity>

    @Query("SELECT * FROM loan_entries")
    suspend fun getAllEntries(): List<LoanEntryEntity>

    @Upsert
    suspend fun upsertPeople(people: List<LoanPersonEntity>)

    /** Cascades to every entry. */
    @Query("DELETE FROM loan_people")
    suspend fun deleteAllPeople()
}
