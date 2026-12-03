package com.expenser.app.data.backup

import com.expenser.app.data.db.entity.CategoryEntity
import com.expenser.app.data.db.entity.LoanEntryEntity
import com.expenser.app.data.db.entity.LoanPersonEntity
import com.expenser.app.data.db.entity.TransactionEntity
import com.expenser.app.data.model.EntryType
import com.expenser.app.data.model.LoanDirection.Borrowed
import com.expenser.app.data.model.LoanDirection.Lent
import org.junit.Assert.assertNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCodecTest {

    private val sample = BackupData(
        categories = listOf(
            CategoryEntity("c1", "Food", EntryType.Expense, "Groceries & dining", "u1"),
            CategoryEntity("c2", "Salary", EntryType.Income, null, "u1"),
        ),
        transactions = listOf(
            TransactionEntity("t1", "Coffee", 350, "c1", "2026-09-03", null, EntryType.Expense, "u1"),
            TransactionEntity("t2", "Pay", 5_000_00, "c2", "2026-09-01", "September", EntryType.Income, "u1"),
        ),
        loans = LoanBackup(
            people = listOf(LoanPersonEntity("p1", "Priya Nair", "priya nair", Lent, "u1")),
            entries = listOf(
                LoanEntryEntity("e1", "p1", Lent, 6_000_00, "2026-10-05", "Flat deposit", 1),
                LoanEntryEntity("e2", "p1", Borrowed, 2_000_00, "2026-10-20", null, 2),
            ),
        ),
    )

    @Test
    fun `encode then decode round-trips the data`() {
        val decoded = BackupCodec.decode(BackupCodec.encode(sample))
        assertEquals(sample.categories, decoded.categories)
        assertEquals(sample.transactions, decoded.transactions)
        assertEquals(sample.loans, decoded.loans)
    }

    /**
     * The wire format is a file users keep, so it is a contract, not an implementation
     * detail: a reordered or renamed key still round-trips within one build but silently
     * stops matching the backups already on disk. Now that the keys come from
     * `Category.all` / `Transaction.all`, one list edit could do that, so pin the bytes.
     */
    @Test
    fun `encode emits the documented keys, in order`() {
        val json = BackupCodec.encode(sample)
            .replace(Regex(""""exportedAt":"[^"]*""""), "\"exportedAt\":\"?\"")
        assertEquals(
            """{"version":2,"exportedAt":"?","categories":[""" +
                """{"id":"c1","name":"Food","type":"Expense","description":"Groceries & dining","userId":"u1"},""" +
                """{"id":"c2","name":"Salary","type":"Income","description":null,"userId":"u1"}""" +
                """],"transactions":[""" +
                """{"id":"t1","name":"Coffee","amountMinor":350,"categoryId":"c1","date":"2026-09-03","note":null,"type":"Expense","userId":"u1"},""" +
                """{"id":"t2","name":"Pay","amountMinor":500000,"categoryId":"c2","date":"2026-09-01","note":"September","type":"Income","userId":"u1"}""" +
                """],"loanPeople":[""" +
                """{"id":"p1","name":"Priya Nair","direction":"Lent","userId":"u1"}""" +
                """],"loanEntries":[""" +
                """{"id":"e1","personId":"p1","direction":"Lent","amountMinor":600000,"date":"2026-10-05","note":"Flat deposit","createdAt":1},""" +
                """{"id":"e2","personId":"p1","direction":"Borrowed","amountMinor":200000,"date":"2026-10-20","note":null,"createdAt":2}""" +
                """]}""",
            json,
        )
    }

    @Test
    fun `strings with quotes, commas, newlines and unicode survive`() {
        val tricky = BackupData(
            categories = listOf(CategoryEntity("c\"1", "a,b\nc", EntryType.Expense, "emoji 💸 \"q\"", "u")),
            transactions = listOf(
                TransactionEntity("t\\1", "line1\nline2", -1234, "c\"1", "2026-01-01", "tab\tnote", EntryType.Expense, "u"),
            ),
        )
        val decoded = BackupCodec.decode(BackupCodec.encode(tricky))
        assertEquals(tricky.categories, decoded.categories)
        assertEquals(tricky.transactions, decoded.transactions)
    }

    @Test
    fun `restore re-homing keeps large amounts as Long`() {
        val big = BackupData(
            categories = emptyList(),
            transactions = listOf(
                TransactionEntity("t", "big", 9_999_999_999L, "c", "2026-01-01", null, EntryType.Investment, "u"),
            ),
        )
        assertEquals(9_999_999_999L, BackupCodec.decode(BackupCodec.encode(big)).transactions.single().amountMinor)
    }

    @Test
    fun `decode rejects a non-backup json`() {
        val e = assertThrows(IllegalArgumentException::class.java) {
            BackupCodec.decode("""{"hello":"world"}""")
        }
        assertTrue(e.message!!.contains("backup"))
    }

    @Test
    fun `decode rejects malformed json`() {
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.decode("{ not json") }
    }

    @Test
    fun `decode rejects a transaction whose date is not an ISO date`() {
        for (bad in listOf("", "not-a-date", "2026-13-45", "2026/09/01", "03-09-2026")) {
            val e = assertThrows("accepted \"$bad\"", IllegalArgumentException::class.java) {
                BackupCodec.decode(backupWithDate(bad))
            }
            assertTrue(e.message!!, e.message!!.contains("yyyy-MM-dd"))
        }
    }

    @Test
    fun `decode rejects dates that parse but break lexicographic ordering`() {
        // LocalDate.parse takes both of these; comparing them as strings against a
        // zero-padded range would not order correctly, so the codec is stricter.
        for (bad in listOf("+10000-01-01", "2026-9-01")) {
            assertThrows("accepted \"$bad\"", IllegalArgumentException::class.java) {
                BackupCodec.decode(backupWithDate(bad))
            }
        }
    }

    @Test
    fun `decode accepts a well-formed date at the calendar edges`() {
        for (good in listOf("2026-01-01", "2026-12-31", "2024-02-29", "0001-01-01")) {
            assertEquals(good, BackupCodec.decode(backupWithDate(good)).transactions.single().date)
        }
    }

    private fun backupWithDate(date: String): String =
        """
        {"version":1,"categories":[],"transactions":[
          {"id":"t1","name":"Coffee","amountMinor":350,"categoryId":"c1",
           "date":"$date","note":null,"type":"Expense","userId":"u1"}
        ]}
        """.trimIndent()

    @Test
    fun `decode tolerates a missing categories array`() {
        val json = """{"version":1,"transactions":[]}"""
        val decoded = BackupCodec.decode(json)
        assertTrue(decoded.categories.isEmpty())
        assertTrue(decoded.transactions.isEmpty())
    }

    @Test
    fun `a version 1 backup, from before loans, decodes with no loans section`() {
        val decoded = BackupCodec.decode("""{"version":1,"categories":[],"transactions":[]}""")
        assertNull("restore must keep today's loans, not wipe them", decoded.loans)
    }

    @Test
    fun `decode rejects loans that break the app's rules`() {
        val person = """{"id":"p1","name":"Priya Nair","direction":"Lent","userId":"u"}"""
        fun entry(personId: String, direction: String, amount: Long) =
            """{"id":"e$amount","personId":"$personId","direction":"$direction","amountMinor":$amount,"date":"2026-10-05","note":null,"createdAt":1}"""
        fun backup(people: String, entries: String) =
            """{"version":2,"transactions":[],"loanPeople":[$people],"loanEntries":[$entries]}"""

        val cases = mapOf(
            "entry for a missing person" to backup(person, entry("p9", "Lent", 100)),
            "same name twice, differing case" to backup("$person,${person.replace("p1", "p2").replace("Priya Nair", "PRIYA nair")}", ""),
            "zero amount" to backup(person, entry("p1", "Lent", 0)),
            "more got back than lent" to backup(person, "${entry("p1", "Lent", 100)},${entry("p1", "Borrowed", 101)}"),
        )
        cases.forEach { (case, json) ->
            assertThrows(case, IllegalArgumentException::class.java) { BackupCodec.decode(json) }
        }
    }
}
