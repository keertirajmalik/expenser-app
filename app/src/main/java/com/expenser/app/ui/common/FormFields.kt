package com.expenser.app.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Fields shared by the add/edit sheets: the amount well, the date picker and their labels. */

private val DISPLAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM yyyy")

/** LocalDate isn't bundleable; round-trip it through its ISO form. */
internal val LocalDateSaver = Saver<LocalDate, String>(
    save = { it.toString() },
    restore = ::parseIsoOrNull,
)

/**
 * "Date" with the chosen day beside it, over a Today / Yesterday / Pick date control.
 * Pick date opens a date picker; the other two set the date directly.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateField(date: LocalDate, onDateChange: (LocalDate) -> Unit) {
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    val today = LocalDate.now()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            FieldLabel("Date")
            Text(date.format(DISPLAY), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val choice = when (date) {
            today -> DateChoice.Today
            today.minusDays(1) -> DateChoice.Yesterday
            else -> DateChoice.Other
        }
        SegmentedControl(
            options = DateChoice.entries,
            selected = choice,
            onSelect = {
                when (it) {
                    DateChoice.Today -> onDateChange(today)
                    DateChoice.Yesterday -> onDateChange(today.minusDays(1))
                    DateChoice.Other -> showDatePicker = true
                }
            },
            label = { it.label },
            leading = { if (it == DateChoice.Other) Icon(Icons.Filled.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp)) },
        )
    }

    if (showDatePicker) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let {
                        onDateChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate())
                    }
                    showDatePicker = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("Cancel") } },
        ) { DatePicker(state = state) }
    }
}

private enum class DateChoice(val label: String) {
    Today("Today"),
    Yesterday("Yesterday"),
    Other("Pick date"),
}

@Composable
internal fun FieldLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
}

internal const val AMOUNT_FORMAT_ERROR = "Enter an amount like 640 or 12.50"

/**
 * The amount, large and first: it is the one thing every entry needs. The currency
 * symbol sits outside the editable text so the field only ever holds a plain number
 * for [parseMoneyOrNull]. [error], when set, is shown under the number.
 */
@Composable
internal fun AmountField(value: String, onValueChange: (String) -> Unit, error: String?) {
    val colors = MaterialTheme.colorScheme
    val focusRequester = remember { FocusRequester() }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.surfaceVariant)
            // The whole well is the target, not just the digits: the label and the
            // padding around a short number would otherwise swallow the tap.
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { focusRequester.requestFocus() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text("Amount", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                currencySymbol(),
                fontSize = 28.sp,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(end = 6.dp),
            )
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                textStyle = TextStyle(fontSize = 40.sp, fontWeight = FontWeight.Bold, color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) {
                            Text("0", fontSize = 40.sp, fontWeight = FontWeight.Bold, color = colors.onSurfaceVariant)
                        }
                        inner()
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester)
                    .semantics { contentDescription = "Amount" },
            )
        }
        if (error != null) {
            Text(error, style = MaterialTheme.typography.bodySmall, color = colors.error)
        }
    }
}
