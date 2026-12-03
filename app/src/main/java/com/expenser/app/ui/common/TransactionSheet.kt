package com.expenser.app.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.expenser.app.data.db.entity.CategoryEntity
import com.expenser.app.data.db.entity.TransactionEntity
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val ISO: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

/**
 * Add/edit sheet shared by every transaction type (expense, investment, ...).
 * [noun] is the lowercase entry name used in labels, e.g. "expense" or "investment".
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TransactionSheet(
    noun: String,
    editing: TransactionEntity?,
    categories: List<CategoryEntity>,
    onDismiss: () -> Unit,
    onSave: (id: String?, name: String, amountMinor: Long, categoryId: String, date: String, note: String?) -> Unit,
    onDelete: (TransactionEntity) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    // rememberSaveable throughout: a rotation or a process death mid-entry would
    // otherwise discard everything typed into the sheet.
    var name by rememberSaveable { mutableStateOf(editing?.name ?: "") }
    var amount by rememberSaveable { mutableStateOf(editing?.let { minorToInput(it.amountMinor) } ?: "") }
    var categoryId by rememberSaveable { mutableStateOf(editing?.categoryId) }
    var date by rememberSaveable(stateSaver = LocalDateSaver) {
        // Same fallback as the list: a row whose date predates the import validation
        // should open on today rather than crashing the sheet.
        mutableStateOf(editing?.date?.let(::parseIsoOrNull) ?: LocalDate.now())
    }
    var note by rememberSaveable { mutableStateOf(editing?.note ?: "") }

    val parsedAmount = parseMoneyOrNull(amount)
    val canSave = name.isNotBlank() && parsedAmount != null && parsedAmount > 0 && categoryId != null

    val fieldColors = filledFieldColors(MaterialTheme.colorScheme.surfaceVariant)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                if (editing == null) "New $noun" else "Edit $noun",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() },
            )

            AmountField(
                value = amount,
                onValueChange = { amount = it },
                error = if (amount.isNotBlank() && parsedAmount == null) AMOUNT_FORMAT_ERROR else null,
            )

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name") },
                singleLine = true,
                shape = FieldShape,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FieldLabel("Category")
                if (categories.isEmpty()) {
                    Text(
                        "Add a ${noun.replaceFirstChar { it.uppercase() }} category first, from the Categories screen.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        categories.forEach { category ->
                            PillChip(
                                text = category.name,
                                selected = category.id == categoryId,
                                onClick = { categoryId = category.id },
                                unselectedColor = MaterialTheme.colorScheme.surfaceVariant,
                            )
                        }
                    }
                }
            }

            DateField(date = date, onDateChange = { date = it })

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Note (optional)") },
                shape = FieldShape,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )

            Button(
                onClick = {
                    onSave(editing?.id, name, parsedAmount!!, categoryId!!, date.format(ISO), note.ifBlank { null })
                },
                enabled = canSave,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("Save $noun", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold) }
            if (editing != null) {
                OutlinedButton(
                    onClick = { onDelete(editing) },
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) { Text("Delete $noun") }
            }
        }
    }
}
