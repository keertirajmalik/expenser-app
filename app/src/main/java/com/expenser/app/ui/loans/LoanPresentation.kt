package com.expenser.app.ui.loans

import androidx.compose.runtime.Immutable
import com.expenser.app.data.db.dao.LoanPersonWithEntries
import com.expenser.app.data.db.entity.LoanEntryEntity
import com.expenser.app.data.db.entity.LoanPersonEntity
import com.expenser.app.data.model.LoanBalance
import com.expenser.app.data.model.LoanDirection
import com.expenser.app.data.model.LoanLedger
import com.expenser.app.data.model.entryLabel
import com.expenser.app.data.model.loanLedger
import com.expenser.app.data.model.personNameKey
import com.expenser.app.ui.common.formatMoneyShort

/**
 * A person as the screen shows them: entries newest first, replayed once into a [ledger].
 * Immutable so an unchanged card skips recomposition when another person's entry is saved.
 */
@Immutable
data class LoanPersonView(
    val person: LoanPersonEntity,
    val entries: List<LoanEntryEntity>,
    val ledger: LoanLedger,
) {
    /** Who owes whom now; can differ from the first entry once someone paid back too much. */
    val side: LoanDirection get() = ledger.side
    val balance: LoanBalance get() = ledger.balance
    val youOwe: Boolean get() = side == LoanDirection.Borrowed
    val firstName: String get() = firstName(person.name)

    /** The side [entry] was recorded against, which is what its label reads from. */
    fun sideAt(entry: LoanEntryEntity): LoanDirection = ledger.sideAt[entry.id] ?: side

    fun toRecord() = LoanPersonWithEntries(person, entries)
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
            // A person always has entries (their last one going takes them with it); the
            // fallback only keeps a half-written row from breaking the list.
            ledger = loanLedger(row.entries) ?: LoanLedger(row.person.direction, LoanBalance(0, 0), emptyMap(), emptyMap()),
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
    // What added to the debt on today's side: same direction as the side it was recorded against.
    val principal = view.entries.filter { it.direction == view.side && view.sideAt(it) == view.side }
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

/** "1 person", "3 people". */
fun peopleLabel(count: Int): String = if (count == 1) "1 person" else "$count people"

/** "you owe ₹4,000" / "owes you ₹4,000": a person's balance, as a phrase. */
fun balancePhrase(youOwe: Boolean, leftMinor: Long): String =
    if (youOwe) "you owe ${formatMoneyShort(leftMinor)}" else "owes you ${formatMoneyShort(leftMinor)}"

/**
 * Where things would stand with a person after saving: [entries] (theirs, or none for
 * someone new) without [replacing] (the entry being edited), plus the [candidate]. Null
 * when there is nothing to replay.
 */
fun ledgerAfter(entries: List<LoanEntryEntity>, replacing: LoanEntryEntity?, candidate: LoanEntryEntity): LoanLedger? =
    loanLedger(entries.filter { it.id != replacing?.id } + candidate)

/**
 * The entry sheet's save button, saying what saving will leave you with: "Save · Priya
 * owes you ₹6,000", "Save · all square with Rahul". [after] is the replay with the new
 * entry in it ([ledgerAfter]), or null while there is no valid amount yet.
 */
fun saveLabel(personName: String?, after: LoanLedger?, money: (Long) -> String = ::formatMoneyShort): String {
    if (personName == null) return "Pick or add a person"
    if (after == null) return "Save"
    val first = firstName(personName)
    val left = after.balance.leftMinor
    return when {
        // Saving settles them: nobody owes anything, so the person is removed (with Undo).
        left == 0L -> "Save · all square, settles $first"
        after.side == LoanDirection.Borrowed -> "Save · you owe $first ${money(left)}"
        else -> "Save · $first owes you ${money(left)}"
    }
}

/**
 * For a history row that paid back more than was owed: "₹2,000 over · Rahul now owes you".
 * The excess moved the balance to the side the entry's money went.
 */
fun overpaidNote(view: LoanPersonView, entry: LoanEntryEntity, money: (Long) -> String = ::formatMoneyShort): String? {
    val over = view.ledger.overpaidMinor[entry.id] ?: return null
    val whoOwes = if (entry.direction == LoanDirection.Borrowed) "you now owe ${view.firstName}" else "${view.firstName} now owes you"
    return "${money(over)} over · $whoOwes"
}
