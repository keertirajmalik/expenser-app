package com.expenser.app.ui.loans

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.expenser.app.data.model.EntryType
import com.expenser.app.data.model.LoanDirection
import com.expenser.app.data.db.entity.LoanEntryEntity
import com.expenser.app.data.model.normalizePersonName
import com.expenser.app.data.model.personNameKey
import com.expenser.app.data.repo.LoanPersonRef
import com.expenser.app.ui.common.AMOUNT_FORMAT_ERROR
import com.expenser.app.ui.common.AmountField
import com.expenser.app.ui.common.CategoryBadge
import com.expenser.app.ui.common.DateField
import com.expenser.app.ui.common.FieldLabel
import com.expenser.app.ui.common.FieldShape
import com.expenser.app.ui.common.LocalDateSaver
import com.expenser.app.ui.common.SegmentedControl
import com.expenser.app.ui.common.amountTextColor
import com.expenser.app.ui.common.filledFieldColors
import com.expenser.app.ui.common.formatMoneyShort
import com.expenser.app.ui.common.minorToInput
import com.expenser.app.ui.common.parseMoneyOrNull
import java.time.LocalDate

private const val MAX_SUGGESTIONS = 5

/**
 * Add money borrowed, lent, or paid back. From the + button the person is picked by
 * typing: matching people are offered, or the typed name becomes a new person. From a
 * person's history [lockedPersonId] fixes who it is for, and [editing] (an entry of
 * theirs) opens it to change or delete.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoanEntrySheet(
    people: List<LoanPersonView>,
    lockedPersonId: String?,
    initialDirection: LoanDirection,
    editing: LoanEntryEntity?,
    onDismiss: () -> Unit,
    /** [landsOn] is the side the person ends up on: their direction, or this entry's for someone new. */
    onSave: (
        person: LoanPersonRef,
        direction: LoanDirection,
        amountMinor: Long,
        date: String,
        note: String?,
        landsOn: LoanDirection,
    ) -> Unit,
    onUpdate: (entry: LoanEntryEntity, direction: LoanDirection, amountMinor: Long, date: String, note: String?) -> Unit,
    onDelete: (LoanEntryEntity) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var pickedId by rememberSaveable { mutableStateOf(lockedPersonId) }
    // The typed name (`query`) is the new person's name once "Add … as a new person" is tapped.
    var addingNew by rememberSaveable { mutableStateOf(false) }
    var direction by rememberSaveable { mutableStateOf(editing?.direction ?: initialDirection) }
    var amount by rememberSaveable { mutableStateOf(editing?.let { minorToInput(it.amountMinor) } ?: "") }
    var date by rememberSaveable(stateSaver = LocalDateSaver) {
        mutableStateOf(editing?.date?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now())
    }
    var note by rememberSaveable { mutableStateOf(editing?.note.orEmpty()) }

    val picked = pickedId?.let { id -> people.firstOrNull { it.person.id == id } }
    // Settled from elsewhere while this was open: nothing left to add to.
    if (lockedPersonId != null && picked == null) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val personDirection = picked?.person?.direction
    val repays = personDirection != null && direction != personDirection
    // What is left without the entry being edited: the base this entry is added to.
    val base = (picked?.balance?.leftMinor ?: 0L) -
        (editing?.let { e -> personDirection?.let { leftChange(it, e.direction, e.amountMinor) } } ?: 0L)

    val parsed = parseMoneyOrNull(amount)
    val after = parsed?.let { base + leftChange(personDirection ?: direction, direction, it) }
    // Same rule as LoanRepository: what is left never goes below zero.
    val amountError = when {
        amount.isNotBlank() && parsed == null -> AMOUNT_FORMAT_ERROR
        after == null || after >= 0 -> null
        !repays -> "Can't be under ${formatMoneyShort(-base)}: that much is already paid back."
        base <= 0 -> "Nothing is left to pay back."
        else -> "Only ${formatMoneyShort(base)} is left."
    }
    val newName = query.takeIf { addingNew }
    val personName = picked?.person?.name ?: newName
    val canSave = personName != null && parsed != null && parsed > 0 && amountError == null
    val fieldColors = filledFieldColors(MaterialTheme.colorScheme.surfaceVariant)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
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
                when {
                    editing != null -> "Edit entry"
                    lockedPersonId != null && picked != null -> picked.person.name
                    else -> "New entry"
                },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() },
            )

            SegmentedControl(
                options = directionOptions(personDirection),
                selected = direction,
                onSelect = { direction = it },
                label = { directionLabel(personDirection, it) },
            )

            AmountField(value = amount, onValueChange = { amount = it }, error = amountError)

            if (lockedPersonId == null) {
                PersonField(
                    query = query,
                    onQueryChange = {
                        query = it
                        pickedId = null
                        addingNew = false
                    },
                    people = people,
                    picked = picked,
                    addingNew = addingNew,
                    fieldColors = fieldColors,
                    onPick = {
                        pickedId = it.person.id
                        query = it.person.name
                    },
                    onPickNew = {
                        query = it
                        addingNew = true
                    },
                )
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text(if (repays) "Note (optional)" else "What's it for") },
                placeholder = { Text(if (repays) "e.g. UPI transfer" else "e.g. Train tickets") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                shape = FieldShape,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )

            DateField(date = date, onDateChange = { date = it })

            Button(
                onClick = {
                    if (editing != null) {
                        onUpdate(editing, direction, parsed!!, date.toString(), note.ifBlank { null })
                    } else {
                        val ref = picked?.let { LoanPersonRef.Existing(it.person.id) } ?: LoanPersonRef.Named(query)
                        onSave(ref, direction, parsed!!, date.toString(), note.ifBlank { null }, personDirection ?: direction)
                    }
                },
                enabled = canSave,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Text(
                    saveLabel(personName, personDirection, base, direction, parsed),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (editing != null && picked != null) {
                DeleteEntry(picked, base) { onDelete(editing) }
            }
        }
    }
}

/**
 * Delete for an entry being edited. Deleting the last entry removes the person, and
 * deleting a borrow that repayments depend on ([leftWithout] below zero) is refused.
 */
@Composable
private fun DeleteEntry(person: LoanPersonView, leftWithout: Long, onDelete: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val last = person.entries.size == 1
    val blocked = !last && leftWithout < 0
    OutlinedButton(
        onClick = onDelete,
        enabled = !blocked,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.5.dp, if (blocked) colors.outlineVariant else colors.error),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error),
        modifier = Modifier.fillMaxWidth().height(52.dp),
    ) { Text("Delete entry", fontWeight = FontWeight.SemiBold) }
    val caption = when {
        last -> "This is ${person.firstName}'s only entry: deleting it removes them."
        blocked -> "Delete the repayments first: they'd be more than what's left."
        else -> null
    }
    if (caption != null) {
        Text(caption, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, modifier = Modifier.fillMaxWidth())
    }
}

/**
 * Type a name: people whose name (or a word of it) starts with the text are offered,
 * plus "Add … as a new person" unless someone already has exactly that name. Once one
 * is picked the list closes and a line says what saving will do.
 */
@Composable
private fun PersonField(
    query: String,
    onQueryChange: (String) -> Unit,
    people: List<LoanPersonView>,
    picked: LoanPersonView?,
    addingNew: Boolean,
    fieldColors: TextFieldColors,
    onPick: (LoanPersonView) -> Unit,
    onPickNew: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FieldLabel("Person")
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = { Text("Type a name") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            trailingIcon = if (query.isEmpty()) null else {
                { IconButton(onClick = { onQueryChange("") }) { Icon(Icons.Filled.Close, contentDescription = "Clear name") } }
            },
            shape = FieldShape,
            colors = fieldColors,
            modifier = Modifier.fillMaxWidth(),
        )

        when {
            picked != null -> PickedLine(
                Icons.Filled.Check,
                "Adds to ${picked.firstName}'s history · ${balancePhrase(picked.youOwe, picked.balance.leftMinor)}",
                amountTextColor(EntryType.Income),
            )
            addingNew -> PickedLine(
                Icons.Filled.Add,
                "New person · their card appears after you save",
                amountTextColor(EntryType.Investment),
            )
            else -> Suggestions(query, people, onPick, onPickNew)
        }
    }
}

@Composable
private fun Suggestions(
    query: String,
    people: List<LoanPersonView>,
    onPick: (LoanPersonView) -> Unit,
    onPickNew: (String) -> Unit,
) {
    val typed = normalizePersonName(query)
    val key = personNameKey(typed)
    val matches = people
        .map { it to matchStart(it.person.name, key) }
        .filter { it.second >= 0 }
        .sortedBy { it.second }
        .take(MAX_SUGGESTIONS)
    val offerNew = typed.isNotEmpty() && people.none { it.person.nameKey == key }
    if (matches.isEmpty() && !offerNew) return

    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column {
            if (typed.isEmpty()) {
                Text(
                    "Your people",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp),
                )
            }
            matches.forEachIndexed { index, (person, start) ->
                if (index > 0) HorizontalDivider(color = colors.surfaceVariant)
                SuggestionRow(onClick = { onPick(person) }) {
                    CategoryBadge(person.person.name, person.person.id, size = 32.dp)
                    Text(
                        highlighted(person.person.name, start, typed.length),
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        balancePhrase(person.youOwe, person.balance.leftMinor).replaceFirstChar { it.uppercase() },
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = balanceColor(person.youOwe),
                    )
                }
            }
            if (offerNew) {
                if (matches.isNotEmpty()) HorizontalDivider(color = colors.surfaceVariant)
                SuggestionRow(onClick = { onPickNew(typed) }) {
                    Box(
                        modifier = Modifier.size(32.dp),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.Add, contentDescription = null, tint = colors.onSurfaceVariant) }
                    Text(
                        buildAnnotatedString {
                            append("Add “")
                            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(typed) }
                            append("” as a new person")
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun SuggestionRow(onClick: () -> Unit, content: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) { content() }
}

/** [name] in the muted colour with the typed part in bold; plain when nothing is typed. */
@Composable
private fun highlighted(name: String, start: Int, length: Int) = buildAnnotatedString {
    if (length == 0) {
        append(name)
        return@buildAnnotatedString
    }
    val end = (start + length).coerceAtMost(name.length)
    withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) { append(name.substring(0, start)) }
    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(name.substring(start, end)) }
    withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) { append(name.substring(end)) }
}

@Composable
private fun PickedLine(icon: ImageVector, text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = color)
    }
}
