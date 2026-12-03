package com.expenser.app.ui.loans

import com.expenser.app.data.db.dao.LoanPersonWithEntries
import com.expenser.app.data.db.entity.LoanEntryEntity
import com.expenser.app.data.db.entity.LoanPersonEntity
import com.expenser.app.data.model.LoanDirection
import com.expenser.app.data.model.LoanDirection.Borrowed
import com.expenser.app.data.model.LoanDirection.Lent
import com.expenser.app.data.model.entryLabel
import org.junit.Assert.assertEquals
import org.junit.Test

class LoanPresentationTest {

    private fun person(id: String, direction: LoanDirection, vararg entries: Pair<LoanDirection, Long>) =
        LoanPersonWithEntries(
            LoanPersonEntity(id, "Person $id", "person $id", direction, "u1"),
            entries.mapIndexed { i, (dir, amount) -> LoanEntryEntity("$id-$i", id, dir, amount, "2026-10-0${i + 1}", null, createdAt = i.toLong()) },
        )

    @Test
    fun `balances count opposite entries as repayments and totals split by who owes whom`() {
        val views = listOf(
            // You owe: borrowed 10,000 + 2,000, returned 8,000 -> 4,000 left.
            person("a", Borrowed, Borrowed to 10_000, Borrowed to 2_000, Lent to 8_000),
            person("r", Borrowed, Borrowed to 5_000, Lent to 2_000),
            // Owes you: lent 6,000, got back 2,000 -> 4,000 due.
            person("p", Lent, Lent to 6_000, Borrowed to 2_000),
        ).toViews()

        val ananya = views.single { it.person.id == "a" }.balance
        assertEquals(Triple(12_000L, 8_000L, 4_000L), Triple(ananya.principalMinor, ananya.repaidMinor, ananya.leftMinor))
        assertEquals(LoanTotals(oweMinor = 7_000, oweCount = 2, owedMinor = 4_000, owedCount = 1), views.totals())
        assertEquals(-3_000L, views.totals().netMinor)
    }

    @Test
    fun `same-day entries show the later-recorded one first, whatever order rows arrive in`() {
        val person = LoanPersonEntity("a", "Ananya Iyer", "ananya iyer", Borrowed, "u1")
        fun entry(id: String, date: String, createdAt: Long) = LoanEntryEntity(id, "a", Borrowed, 100, date, null, createdAt)
        // Rows as an undo re-inserts them: newest first, so their rowids run backwards.
        val rows = listOf(entry("late", "2026-11-18", 30), entry("early", "2026-11-18", 20), entry("old", "2026-10-02", 10))

        val shown = listOf(LoanPersonWithEntries(person, rows)).toViews().single().entries.map { it.id }

        assertEquals(listOf("late", "early", "old"), shown)
        assertEquals(shown, listOf(LoanPersonWithEntries(person, rows.reversed())).toViews().single().entries.map { it.id })
    }

    @Test
    fun `names match from the start of any word, ignoring case and spacing`() {
        val name = "Priya Nair"
        val cases = mapOf(
            "" to 0,
            "pri" to 0,
            "NAIR" to 6,
            "  priya   n " to 0,
            "ya" to -1, // inside a word, not at its start
            "Rahul" to -1,
        )
        cases.forEach { (query, expected) -> assertEquals("query '$query'", expected, nameMatchStart(name, query)) }
    }

    @Test
    fun `paying back past zero starts a balance on the other side, keeping earlier labels`() {
        // Borrowed 5,000, returned 2,000, then returned 6,000: 3,000 of it repaid, 3,000 over.
        val row = person("r", Borrowed, Borrowed to 5_000, Lent to 2_000, Lent to 6_000)
        val view = listOf(row).toViews().single()

        assertEquals(Lent, view.side) // Rahul now owes you
        assertEquals(Triple(3_000L, 0L, 3_000L), view.balance.let { Triple(it.principalMinor, it.repaidMinor, it.leftMinor) })
        assertEquals(
            listOf("Returned", "Returned", "Borrowed"), // newest first; the overpaying entry is still a "Returned"
            view.entries.map { entryLabel(view.sideAt(it), it.direction) },
        )
        assertEquals("3000 over · Person now owes you", overpaidNote(view, view.entries.first()) { "$it" })
    }

    @Test
    fun `save label says what saving leaves, including moving to the other side`() {
        val money = { minor: Long -> "₹$minor" }
        fun entry(id: String, dir: LoanDirection, amount: Long, at: Long) = LoanEntryEntity(id, "p", dir, amount, "2026-10-01", null, at)
        val owe400 = listOf(entry("b", Borrowed, 500, 1), entry("r", Lent, 100, 2)) // you owe 400
        fun label(name: String?, existing: List<LoanEntryEntity>, dir: LoanDirection?, amount: Long) =
            saveLabel(name, dir?.let { ledgerAfter(existing, null, entry("new", it, amount, Long.MAX_VALUE)) }, money)

        val cases = listOf(
            label(null, emptyList(), Lent, 100) to "Pick or add a person",
            label("Priya Nair", emptyList(), null, 0) to "Save",
            label("Priya Nair", emptyList(), Lent, 600) to "Save · Priya owes you ₹600",
            label("Ananya Iyer", owe400, Borrowed, 100) to "Save · you owe Ananya ₹500",
            label("Ananya Iyer", owe400, Lent, 100) to "Save · you owe Ananya ₹300",
            label("Ananya Iyer", owe400, Lent, 400) to "Save · all square, settles Ananya",
            label("Ananya Iyer", owe400, Lent, 700) to "Save · Ananya owes you ₹300",
        )
        cases.forEach { (actual, expected) -> assertEquals(expected, actual) }
    }
}
