package com.expenser.app.ui.loans

import androidx.compose.runtime.Immutable
import com.expenser.app.data.db.dao.LoanPersonWithEntries
import com.expenser.app.data.db.entity.LoanEntryEntity
import com.expenser.app.data.db.entity.LoanPersonEntity
import com.expenser.app.data.model.LoanBalance
import com.expenser.app.data.model.LoanDirection
import com.expenser.app.data.model.loanBalance
import com.expenser.app.data.model.personNameKey
import com.expenser.app.ui.common.formatMoneyShort

/**
 * A person as the screen shows them: entries newest first, balance worked out once.
 * Immutable so an unchanged card skips recomposition when another person's entry is saved.
 */
@Immutable
data class LoanPersonView(
    val person: LoanPersonEntity,
    val entries: List<LoanEntryEntity>,
    val balance: LoanBalance,
) {
    val youOwe: Boolean get() = person.direction == LoanDirection.Borrowed
    val firstName: String get() = firstName(person.name)
}

/** "Priya" from "Priya Nair": how the screen addresses a person. */
fun firstName(name: String): String = name.substringBefore(' ')

private val newestFirst = compareByDescending<LoanEntryEntity> { it.date }.thenByDescending { it.createdAt }

/** Newest entries first within a person; people with the most recent activity first. */
fun List<LoanPersonWithEntries>.toViews(): List<LoanPersonView> =
    map { row ->
        LoanPersonView(
            person = row.person,
            entries = row.entries.sortedWith(newestFirst),
            balance = loanBalance(row.person.direction, row.entries),
        )
    }.sortedWith(compareByDescending<LoanPersonView> { it.entries.firstOrNull()?.date.orEmpty() }.thenBy { it.person.name })

/** What you owe and are owed in total, and across how many people. */
data class LoanTotals(val oweMinor: Long, val oweCount: Int, val owedMinor: Long, val owedCount: Int) {
    /** Positive: you are owed more than you owe. */
    val netMinor: Long get() = owedMinor - oweMinor
}

fun List<LoanPersonView>.totals(): LoanTotals {
    val (owe, owed) = partition { it.youOwe }
    return LoanTotals(
        oweMinor = owe.sumOf { it.balance.leftMinor },
        oweCount = owe.size,
        owedMinor = owed.sumOf { it.balance.leftMinor },
        owedCount = owed.size,
    )
}

/** An entry from the person's side: "Borrowed" / "Returned" when you owe them, "Lent" / "Got back" when they owe you. */
fun entryLabel(personDirection: LoanDirection, entryDirection: LoanDirection): String {
    val adds = entryDirection == personDirection
    return when (personDirection) {
        LoanDirection.Borrowed -> if (adds) "Borrowed" else "Returned"
        LoanDirection.Lent -> if (adds) "Lent" else "Got back"
    }
}

/**
 * The entry sheet's direction choice. With nobody picked yet: "I borrowed" / "I lent".
 * Once the person is known it reads from their side: "Borrowed more" / "Returned".
 */
fun directionLabel(personDirection: LoanDirection?, direction: LoanDirection): String = when {
    personDirection == null -> if (direction == LoanDirection.Borrowed) "I borrowed" else "I lent"
    direction == personDirection -> "${entryLabel(personDirection, direction)} more"
    else -> entryLabel(personDirection, direction)
}

/** The sheet's two options, the one that adds to the debt first. */
fun directionOptions(personDirection: LoanDirection?): List<LoanDirection> =
    personDirection?.let { listOf(it, it.opposite) } ?: LoanDirection.entries

/** "For laptop repair · +1 more", from the notes on what was borrowed or lent; null when none has one. */
fun purposeLine(view: LoanPersonView): String? {
    val principal = view.entries.filter { it.direction == view.person.direction }
    // Kept as typed: lowercasing would turn "Goa trip" into "goa trip".
    val note = principal.lastOrNull { !it.note.isNullOrBlank() }?.note ?: return null
    val others = principal.size - 1
    return if (others > 0) "For $note · +$others more" else "For $note"
}

/**
 * Where [query] starts [name] or one of its words, ignoring case and extra spaces;
 * -1 when it doesn't. A blank query matches everyone at 0. Word starts only, so "ya"
 * doesn't pull up Priya.
 */
fun nameMatchStart(name: String, query: String): Int = matchStart(name, personNameKey(query))

/** [nameMatchStart] for a query already turned into a [personNameKey]; work that out once when matching many names. */
fun matchStart(name: String, q: String): Int {
    if (q.isEmpty()) return 0
    val lower = name.lowercase()
    if (lower.startsWith(q)) return 0
    val i = lower.indexOf(" $q")
    return if (i < 0) -1 else i + 1
}

/** What an entry does to what's left: adds in the person's own direction, takes away as a repayment. */
fun leftChange(personDirection: LoanDirection, direction: LoanDirection, amountMinor: Long): Long =
    if (direction == personDirection) amountMinor else -amountMinor

/** "1 person", "3 people". */
fun peopleLabel(count: Int): String = if (count == 1) "1 person" else "$count people"

/** "you owe ₹4,000" / "owes you ₹4,000": a person's balance, as a phrase. */
fun balancePhrase(youOwe: Boolean, leftMinor: Long): String =
    if (youOwe) "you owe ${formatMoneyShort(leftMinor)}" else "owes you ${formatMoneyShort(leftMinor)}"

/**
 * The entry sheet's save button, saying what saving will leave you with: "Save · Priya
 * owes you ₹6,000", "Save · all square with Rahul". [personDirection] is null for a
 * person who doesn't exist yet; [leftMinor] is what is left with an existing one.
 */
fun saveLabel(
    personName: String?,
    personDirection: LoanDirection?,
    leftMinor: Long,
    direction: LoanDirection,
    amountMinor: Long?,
    money: (Long) -> String = ::formatMoneyShort,
): String {
    if (personName == null) return "Pick or add a person"
    if (amountMinor == null || amountMinor <= 0) return "Save"
    val first = firstName(personName)
    val owner = personDirection ?: direction
    val after = when {
        personDirection == null -> amountMinor
        direction == personDirection -> leftMinor + amountMinor
        else -> leftMinor - amountMinor
    }
    return when {
        after < 0 -> "Save"
        after == 0L -> "Save · all square with $first"
        owner == LoanDirection.Borrowed -> "Save · you owe $first ${money(after)}"
        else -> "Save · $first owes you ${money(after)}"
    }
}
