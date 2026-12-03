package com.expenser.app.ui.profile

import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import com.expenser.app.ExpenserApp
import com.expenser.app.data.backup.BackupCodec
import com.expenser.app.data.backup.BackupData
import com.expenser.app.data.backup.BackupFileIO
import com.expenser.app.data.backup.ContentResolverBackupFileIO
import com.expenser.app.data.backup.CsvExport
import com.expenser.app.data.repo.BackupRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class BackupViewModel(
    private val backup: BackupRepository,
    private val fileIO: BackupFileIO,
) : ViewModel() {

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    fun exportBackup(uri: Uri) = run("Couldn't save the backup.") {
        val data = backup.export()
        fileIO.write(uri, BackupCodec.encode(data))
        "Backup saved · ${counts(data)}"
    }

    fun exportCsv(uri: Uri) = run("Couldn't export the CSV.") {
        val data = backup.export()
        fileIO.write(uri, CsvExport.transactionsToCsv(data))
        val loanEntries = data.loans?.entries.orEmpty().size
        "CSV exported · ${data.transactions.size} transactions" + if (loanEntries > 0) ", $loanEntries loan entries" else ""
    }

    fun importBackup(uri: Uri) = run("Couldn't read that backup file.") {
        val data = BackupCodec.decode(fileIO.read(uri))
        backup.restore(data)
        "Restored · ${counts(data)}" + if (data.loans == null) " (loans kept: older backup)" else ""
    }

    fun consumeMessage() { _message.value = null }

    /** "12 transactions, 6 categories, 3 people": people only when the backup has any. */
    private fun counts(data: BackupData): String {
        val people = data.loans?.people.orEmpty().size
        return "${data.transactions.size} transactions, ${data.categories.size} categories" +
            if (people > 0) ", $people ${if (people == 1) "person" else "people"}" else ""
    }

    private fun run(errorMessage: String, block: suspend () -> String) {
        if (_busy.value) return
        _busy.value = true
        viewModelScope.launch {
            _message.value = runCatching { block() }.getOrElse {
                Log.e(TAG, errorMessage, it)
                // BackupCodec.decode and BackupRepository.restore reject bad input with
                // IllegalArgumentException carrying text written for the user ("This backup
                // was made with a newer version of the app..."). Show that; anything else is
                // unexpected and gets the generic line rather than leaking internals.
                (it as? IllegalArgumentException)?.message ?: errorMessage
            }
            _busy.value = false
        }
    }

    companion object {
        private const val TAG = "BackupViewModel"

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as ExpenserApp
                BackupViewModel(
                    app.container.backupRepository,
                    ContentResolverBackupFileIO(app.contentResolver),
                )
            }
        }
    }
}
