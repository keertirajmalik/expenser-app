package com.expenser.app.data.model

/**
 * Which way money moved between you and a person.
 *
 * A person's direction is set by their first entry and never changes: [Borrowed] means
 * you owe them, [Lent] means they owe you. An entry in the person's own direction adds
 * to what is owed ("borrowed more", "lent more"); an entry the other way pays it back
 * ("returned", "got back").
 */
enum class LoanDirection {
    /** Money came to you. */
    Borrowed,

    /** Money went from you. */
    Lent,
    ;

    val opposite: LoanDirection
        get() = if (this == Borrowed) Lent else Borrowed
}

/**
 * An entry from the person's side: "Borrowed" / "Returned" when you owe them, "Lent" /
 * "Got back" when they owe you. Shared by the loan screens and the CSV export.
 */
fun entryLabel(personDirection: LoanDirection, entryDirection: LoanDirection): String {
    val adds = entryDirection == personDirection
    return when (personDirection) {
        LoanDirection.Borrowed -> if (adds) "Borrowed" else "Returned"
        LoanDirection.Lent -> if (adds) "Lent" else "Got back"
    }
}
