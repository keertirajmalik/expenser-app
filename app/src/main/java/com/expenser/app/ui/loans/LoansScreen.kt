package com.expenser.app.ui.loans

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.expenser.app.data.model.EntryType
import com.expenser.app.data.model.LoanDirection
import com.expenser.app.data.model.entryLabel
import com.expenser.app.ui.common.AddFab
import com.expenser.app.ui.common.CategoryBadge
import com.expenser.app.ui.common.EmptyState
import com.expenser.app.ui.common.HeroMutedText
import com.expenser.app.ui.common.RowDivider
import com.expenser.app.ui.common.SegmentedControl
import com.expenser.app.ui.common.Tint
import com.expenser.app.ui.common.amountTextColor
import com.expenser.app.ui.common.entriesLabel
import com.expenser.app.ui.common.entryTypeTint
import com.expenser.app.ui.common.formatMoneyShort
import com.expenser.app.ui.common.heroCardColor
import com.expenser.app.ui.common.isDarkScheme
import com.expenser.app.ui.common.linkColor
import com.expenser.app.ui.common.shortDayLabel
import com.expenser.app.ui.profile.ScreenTopActions
import kotlin.math.abs
import kotlinx.coroutines.launch

// Amounts and rules on the dark totals card, which stays dark in both themes.
private val OweOnHero = Color(0xFFFDA4AF)
private val OwedOnHero = Color(0xFF86EFAC)
private val HeroRule = Color.White.copy(alpha = 0.16f)

/** Colour for what is left with someone: rose when you owe, green when you're owed. */
@Composable
internal fun balanceColor(youOwe: Boolean): Color = if (youOwe) linkColor() else amountTextColor(EntryType.Income)

/**
 * Borrowed & lent: what you owe and are owed, one card per person. Tapping a card opens
 * that person's history; "Settled" there removes them and every entry with them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoansScreen(
    onCategoriesClick: () -> Unit,
    onProfileClick: () -> Unit,
    viewModel: LoansViewModel = viewModel(factory = LoansViewModel.Factory),
) {
    val loaded by viewModel.people.collectAsStateWithLifecycle()
    val people = loaded.orEmpty()
    val totals by viewModel.totals.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val autoSettled by viewModel.autoSettled.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    // Saveable so a rotation keeps the tab and any open sheet. Sheets hold a person id and
    // re-resolve it from `people`, which avoids a Saver for the entity.
    var tab by rememberSaveable { mutableStateOf(LoanDirection.Borrowed) }
    var historyId by rememberSaveable { mutableStateOf<String?>(null) }
    var entryOpen by rememberSaveable { mutableStateOf(false) }
    var entryPersonId by rememberSaveable { mutableStateOf<String?>(null) }
    var entryDirection by rememberSaveable { mutableStateOf(LoanDirection.Borrowed) }
    var entryEditId by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(message) {
        message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    // A repayment (or edit, or delete) left nobody owing anything: the person is already
    // removed, as if Settled were tapped. Same short Undo as the Settled button.
    LaunchedEffect(autoSettled) {
        autoSettled?.let { record ->
            val res = snackbarHostState.showSnackbar(
                message = "All square with ${firstName(record.person.name)} · settled",
                actionLabel = "Undo",
                duration = SnackbarDuration.Short,
            )
            // Consumed only once the snackbar is done: clearing it first changes this
            // effect's key, which cancels the effect and the snackbar with it.
            viewModel.consumeAutoSettled()
            if (res == SnackbarResult.ActionPerformed) viewModel.restore(record)
        }
    }

    // Sides with anyone on them. The I owe / Owed to me switch only appears when both do;
    // with one side there is nothing to switch between, so that side is shown.
    val sides = remember(people) { LoanDirection.entries.filter { side -> people.any { it.side == side } } }
    val side = sides.singleOrNull() ?: tab
    val shown = remember(people, side) { people.filter { it.side == side } }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Borrowed & lent", fontWeight = FontWeight.Bold) },
                actions = { ScreenTopActions(onCategoriesClick, onProfileClick) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            AddFab("Add borrowed or lent money") {
                entryPersonId = null
                entryEditId = null
                entryDirection = side
                entryOpen = true
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            // Bottom room so the last card can scroll clear of the add button.
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "totals") { TotalsCard(totals) }
            if (sides.size > 1) item(key = "tabs") {
                SegmentedControl(
                    options = LoanDirection.entries,
                    selected = tab,
                    onSelect = { tab = it },
                    label = {
                        if (it == LoanDirection.Borrowed) "I owe ${formatMoneyShort(totals.oweMinor)}"
                        else "Owed to me ${formatMoneyShort(totals.owedMinor)}"
                    },
                )
            }
            if (loaded == null) {
                // First load: nothing yet, rather than a flash of "nothing borrowed".
            } else if (shown.isEmpty()) {
                // Only when nobody is on either side: otherwise one side is always shown.
                item(key = "empty") { EmptyState("Nothing borrowed or lent yet.\nTap + to add an entry.") }
            } else {
                items(shown, key = { it.person.id }) { person ->
                    PersonCard(person) { historyId = person.person.id }
                }
            }
        }
    }

    // Sheets wait for the first load: restored after process death, an open sheet's person
    // isn't in an empty not-yet-loaded list, and would otherwise be taken as settled.
    if (loaded == null) return

    historyId?.let { id ->
        val person = people.firstOrNull { it.person.id == id }
        // Settled while the sheet was closed: nothing to show.
        if (person == null) {
            historyId = null
        } else {
            LoanHistorySheet(
                view = person,
                onDismiss = { historyId = null },
                onAdd = { direction ->
                    historyId = null
                    entryPersonId = id
                    entryDirection = direction
                    entryEditId = null
                    entryOpen = true
                },
                onEditEntry = { entry ->
                    historyId = null
                    entryPersonId = id
                    entryEditId = entry.id
                    entryOpen = true
                },
                onSettle = {
                    historyId = null
                    viewModel.settle(person)
                    scope.launch {
                        val res = snackbarHostState.showSnackbar(
                            message = "Settled with ${person.firstName}",
                            actionLabel = "Undo",
                            duration = SnackbarDuration.Short,
                        )
                        if (res == SnackbarResult.ActionPerformed) viewModel.restore(person)
                    }
                },
            )
        }
    }

    if (entryOpen) {
        // Opened from a person's history: go back to it afterwards, to see the change. If
        // that was deleting their last entry, they're gone and the history clears itself.
        val close = {
            entryOpen = false
            entryEditId = null
            historyId = entryPersonId
        }
        val editing = entryEditId?.let { id -> people.firstNotNullOfOrNull { p -> p.entries.firstOrNull { it.id == id } } }
        // The entry went away (settled elsewhere): close rather than reopen as a blank new entry.
        if (entryEditId != null && editing == null) {
            LaunchedEffect(Unit) { close() }
            return
        }
        LoanEntrySheet(
            people = people,
            lockedPersonId = entryPersonId,
            initialDirection = entryDirection,
            editing = editing,
            onDismiss = close,
            onSave = { person, direction, amountMinor, date, note, landsOn ->
                viewModel.addEntry(person, direction, amountMinor, date, note)
                // Show the tab the entry lands on, or a first "I lent" would vanish off "I owe".
                tab = landsOn
                close()
            },
            onUpdate = { entry, direction, amountMinor, date, note ->
                viewModel.updateEntry(entry, direction, amountMinor, date, note)
                close()
            },
            onDelete = { entry ->
                viewModel.deleteEntry(entry)
                close()
            },
        )
    }
}

@Composable
private fun TotalsCard(totals: LoanTotals) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = heroCardColor(),
        contentColor = Color.White,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(modifier = Modifier.height(IntrinsicSize.Min)) {
                TotalColumn("You owe", totals.oweMinor, totals.oweCount, OweOnHero)
                VerticalDivider(color = HeroRule, modifier = Modifier.padding(horizontal = 12.dp))
                TotalColumn("Owed to you", totals.owedMinor, totals.owedCount, OwedOnHero)
            }
            HorizontalDivider(color = HeroRule, modifier = Modifier.padding(top = 14.dp, bottom = 10.dp))
            Text(netLine(totals), style = MaterialTheme.typography.bodySmall, color = Color(0xFFD4D4D8))
        }
    }
}

@Composable
private fun RowScope.TotalColumn(label: String, amountMinor: Long, count: Int, amountColor: Color) {
    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = HeroMutedText)
        Text(
            formatMoneyShort(amountMinor),
            fontSize = 26.sp,
            lineHeight = 32.sp,
            fontWeight = FontWeight.Bold,
            color = amountColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { heading() },
        )
        Text(peopleLabel(count), style = MaterialTheme.typography.bodySmall, color = HeroMutedText)
    }
}

private fun netLine(totals: LoanTotals): String = when {
    totals.oweCount + totals.owedCount == 0 -> "Nothing outstanding"
    totals.netMinor > 0 -> "Net: you're owed ${formatMoneyShort(totals.netMinor)}"
    totals.netMinor < 0 -> "Net: you owe ${formatMoneyShort(abs(totals.netMinor))}"
    else -> "Net: all square"
}

/** One person, compact whatever the length of their history; the history opens on tap. */
@Composable
private fun PersonCard(view: LoanPersonView, onClick: () -> Unit) {
    val purpose = remember(view) { purposeLine(view) }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CategoryBadge(view.person.name, view.person.id, size = 44.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        view.person.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (purpose != null) {
                        Text(
                            purpose,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            BalanceTiles(view)
            RowDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                val last = view.entries.firstOrNull()?.date?.let { " · ${shortDayLabel(it)}" }.orEmpty()
                Text(
                    entriesLabel(view.entries.size) + last,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text("History", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = linkColor())
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = linkColor(),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

/** Borrowed / Returned / Left (or Lent / Got back / Still due), as three tinted tiles. */
@Composable
private fun BalanceTiles(view: LoanPersonView) {
    val owe = view.youOwe
    val direction = view.side
    val leftTint = Tint(if (isDarkScheme()) Color(0xFF3F3F46) else heroCardColor(), Color.White)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BalanceTile(
            entryLabel(direction, direction),
            view.balance.principalMinor,
            entryTypeTint(if (owe) EntryType.Expense else EntryType.Investment),
        )
        BalanceTile(entryLabel(direction, direction.opposite), view.balance.repaidMinor, entryTypeTint(EntryType.Income))
        BalanceTile(if (owe) "Left" else "Still due", view.balance.leftMinor, leftTint)
    }
}

@Composable
private fun RowScope.BalanceTile(label: String, amountMinor: Long, tint: Tint) {
    Surface(shape = RoundedCornerShape(14.dp), color = tint.container, contentColor = tint.content, modifier = Modifier.weight(1f)) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            // Shrinks rather than cutting off a long amount in a narrow tile.
            BasicText(
                formatMoneyShort(amountMinor),
                maxLines = 1,
                style = TextStyle(fontWeight = FontWeight.Bold, color = tint.content),
                autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = 17.sp),
            )
        }
    }
}
