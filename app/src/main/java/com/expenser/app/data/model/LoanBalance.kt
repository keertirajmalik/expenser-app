package com.expenser.app.data.model

import com.expenser.app.data.db.entity.LoanEntryEntity

/**
 * The current balance with a person: what was borrowed or lent on their current side
 * ([principalMinor]), what has come back ([repaidMinor]), and the rest. Counts from the
 * last time the side flipped, so it describes what is owed now.
 */
data class LoanBalance(val principalMinor: Long, val repaidMinor: Long) {
    val leftMinor: Long get() = principalMinor - repaidMinor
}

/**
 * A person's entries replayed in order ([chronological]).
 *
 * @property side who owes whom now: [LoanDirection.Borrowed] = you owe them. When the
 *   balance is exactly zero it stays on the side it was on.
 * @property sideAt for each entry id, the side it was recorded against: an entry the same
 *   way adds to the debt, one the other way pays it back. Labels come from this, so an
 *   old "Returned" stays "Returned" after the side later flips.
 * @property overpaidMinor for each entry that paid back more than was owed, the excess,
 *   which became a debt the other way and flipped [side].
 */
data class LoanLedger(
    val side: LoanDirection,
    val balance: LoanBalance,
    val sideAt: Map<String, LoanDirection>,
    val overpaidMinor: Map<String, Long>,
)

/** Oldest first: by date, then by when each entry was recorded. */
val chronological: Comparator<LoanEntryEntity> = compareBy<LoanEntryEntity> { it.date }.thenBy { it.createdAt }

/**
 * Replays [entries] (any order) and returns where things stand, or null with no entries.
 *
 * Money moving the way of the current side adds to what is owed. Money moving the other
 * way pays it back, and whatever exceeds what was owed starts a new balance on the other
 * side: return ₹5,000 of a ₹3,000 debt and they now owe you ₹2,000.
 */
fun loanLedger(entries: List<LoanEntryEntity>): LoanLedger? {
    if (entries.isEmpty()) return null
    val ordered = entries.sortedWith(chronological)
    var side = ordered.first().direction
    var principal = 0L
    var repaid = 0L
    val sideAt = HashMap<String, LoanDirection>(ordered.size)
    val overpaid = HashMap<String, Long>()
    for (entry in ordered) {
        sideAt[entry.id] = side
        val left = principal - repaid
        when {
            entry.direction == side -> principal += entry.amountMinor
            // Nothing owed either way: this simply starts a debt the other way.
            left == 0L -> {
                side = entry.direction
                principal = entry.amountMinor
                repaid = 0
            }
            entry.amountMinor <= left -> repaid += entry.amountMinor
            else -> {
                overpaid[entry.id] = entry.amountMinor - left
                side = entry.direction
                principal = entry.amountMinor - left
                repaid = 0
            }
        }
    }
    return LoanLedger(side, LoanBalance(principal, repaid), sideAt, overpaid)
}

/** Collapse runs of whitespace and trim, so "  Priya   Nair " is stored as "Priya Nair". */
fun normalizePersonName(raw: String): String = raw.trim().replace(WHITESPACE, " ")

/**
 * What makes two names the same person: [normalizePersonName], then lowercased. Kotlin's
 * lowercase folds every script, unlike SQLite's NOCASE (ASCII only), so "Émile" and
 * "émile" share a key in the database just as they match in the entry sheet.
 */
fun personNameKey(raw: String): String = normalizePersonName(raw).lowercase()

private val WHITESPACE = Regex("\\s+")
