package com.expenser.app.data.model

import com.expenser.app.data.db.entity.LoanEntryEntity

/** What was borrowed or lent ([principalMinor]), what came back ([repaidMinor]), and the rest. */
data class LoanBalance(val principalMinor: Long, val repaidMinor: Long) {
    val leftMinor: Long get() = principalMinor - repaidMinor
}

/** Balance with a person whose direction is [direction]. */
fun loanBalance(direction: LoanDirection, entries: List<LoanEntryEntity>): LoanBalance {
    var principal = 0L
    var repaid = 0L
    for (entry in entries) {
        if (entry.direction == direction) principal += entry.amountMinor else repaid += entry.amountMinor
    }
    return LoanBalance(principal, repaid)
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
