package com.expenser.app.ui.loans

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.expenser.app.ExpenserApp
import com.expenser.app.data.db.entity.LoanEntryEntity
import com.expenser.app.data.model.LoanDirection
import com.expenser.app.data.repo.LoanPersonRef
import com.expenser.app.data.repo.LoanRepository
import com.expenser.app.data.repo.LoanRuleViolation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Backs the Borrowed & lent screen: everyone you owe or who owes you, and the totals. */
class LoansViewModel(private val loans: LoanRepository) : ViewModel() {

    /** Null until the first load, so "not loaded yet" isn't mistaken for "nobody". */
    val people: StateFlow<List<LoanPersonView>?> =
        loans.observePeople().map { it.toViews() }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val totals: StateFlow<LoanTotals> =
        people.map { it.orEmpty().totals() }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LoanTotals(0, 0, 0, 0))

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    fun addEntry(person: LoanPersonRef, direction: LoanDirection, amountMinor: Long, date: String, note: String?) =
        launchReporting("Couldn't save the entry.") { loans.addEntry(person, direction, amountMinor, date, note) }

    fun updateEntry(entry: LoanEntryEntity, direction: LoanDirection, amountMinor: Long, date: String, note: String?) =
        launchReporting("Couldn't save the entry.") { loans.updateEntry(entry, direction, amountMinor, date, note) }

    fun deleteEntry(entry: LoanEntryEntity) =
        launchReporting("Couldn't delete the entry.") { loans.deleteEntry(entry) }

    fun settle(person: LoanPersonView) =
        launchReporting("Couldn't settle with ${person.firstName}.") { loans.settle(person.person) }

    fun restore(person: LoanPersonView) =
        launchReporting("Couldn't undo.") { loans.restore(person.person, person.entries) }

    private fun launchReporting(fallback: String, block: suspend () -> Unit) {
        viewModelScope.launch { runCatching { block() }.onFailure { report(it, fallback) } }
    }

    /** A [LoanRuleViolation] says what went wrong in words; anything else is a raw DB error for logcat. */
    private fun report(cause: Throwable, fallback: String) {
        Log.e(TAG, fallback, cause)
        _message.value = (cause as? LoanRuleViolation)?.message ?: fallback
    }

    fun consumeMessage() { _message.value = null }

    companion object {
        private const val TAG = "LoansVM"

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as ExpenserApp
                LoansViewModel(app.container.loanRepository)
            }
        }
    }
}
