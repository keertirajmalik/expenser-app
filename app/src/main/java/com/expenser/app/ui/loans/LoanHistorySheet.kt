package com.expenser.app.ui.loans

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.NorthEast
import androidx.compose.material.icons.filled.SouthWest
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.expenser.app.data.db.entity.LoanEntryEntity
import com.expenser.app.data.model.EntryType
import com.expenser.app.data.model.LoanDirection
import com.expenser.app.data.model.entryLabel
import com.expenser.app.ui.common.CategoryBadge
import com.expenser.app.ui.common.SectionLabel
import com.expenser.app.ui.common.amountTextColor
import com.expenser.app.ui.common.entriesLabel
import com.expenser.app.ui.common.formatMoneyShort
import com.expenser.app.ui.common.linkColor
import com.expenser.app.ui.common.shortDayLabel

/**
 * One person's full history, newest first. Only the list scrolls, so a long history
 * never pushes the add and settle buttons off the sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoanHistorySheet(
    view: LoanPersonView,
    onDismiss: () -> Unit,
    /** Open the entry sheet for this person in [LoanDirection]: theirs adds, the opposite repays. */
    onAdd: (LoanDirection) -> Unit,
    onSettle: () -> Unit,
    /** Open one entry to change or delete it. */
    onEditEntry: (LoanEntryEntity) -> Unit,
) {
    val direction = view.side
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CategoryBadge(view.person.name, view.person.id, size = 44.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (view.youOwe) "You owe ${view.firstName}" else "${view.firstName} owes you",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        "${formatMoneyShort(view.balance.repaidMinor)} of ${formatMoneyShort(view.balance.principalMinor)} " +
                            if (view.youOwe) "returned" else "back",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                Text(
                    formatMoneyShort(view.balance.leftMinor),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = balanceColor(view.youOwe),
                )
            }

            SectionLabel(
                "History",
                trailing = "${entriesLabel(view.entries.size)} · tap one to edit",
                modifier = Modifier.semantics { heading() },
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 300.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.surfaceVariant),
            ) {
                itemsIndexed(view.entries, key = { _, entry -> entry.id }) { index, entry ->
                    if (index > 0) HorizontalDivider(color = colors.surface)
                    HistoryRow(view.sideAt(entry), entry, overpaidNote(view, entry)) { onEditEntry(entry) }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SheetAction(Icons.Filled.Add, directionLabel(direction, direction)) { onAdd(direction) }
                SheetAction(
                    Icons.AutoMirrored.Filled.Undo,
                    directionLabel(direction, direction.opposite),
                    enabled = view.balance.leftMinor > 0,
                ) { onAdd(direction.opposite) }
            }
            OutlinedButton(
                onClick = onSettle,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.5.dp, colors.error),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error),
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("Settled", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp))
            }
            Text(
                "Settled removes ${view.firstName} and ${if (view.entries.size == 1) "their entry" else "all ${view.entries.size} entries"}.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * One entry, labelled by the side it was recorded against ([personDirection]), so a
 * "Returned" stays one after the person later moves sides. [overpaid] explains an entry
 * that paid back more than was owed.
 */
@Composable
private fun HistoryRow(personDirection: LoanDirection, entry: LoanEntryEntity, overpaid: String?, onClick: () -> Unit) {
    val repays = entry.direction != personDirection
    val accent = when {
        repays -> amountTextColor(EntryType.Income)
        personDirection == LoanDirection.Borrowed -> linkColor()
        else -> amountTextColor(EntryType.Investment)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = "Edit", role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier.size(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface),
            contentAlignment = Alignment.Center,
        ) {
            // Money coming to you points in, money going out points away.
            Icon(
                if (entry.direction == LoanDirection.Borrowed) Icons.Filled.SouthWest else Icons.Filled.NorthEast,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(16.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(entryLabel(personDirection, entry.direction), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                listOfNotNull(entry.note, shortDayLabel(entry.date)).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (overpaid != null) {
                Text(overpaid, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, color = accent)
            }
        }
        val sign = when {
            !repays -> ""
            personDirection == LoanDirection.Borrowed -> "−"
            else -> "+"
        }
        Text(
            sign + formatMoneyShort(entry.amountMinor),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (repays) accent else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun RowScope.SheetAction(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        modifier = Modifier.weight(1f).height(48.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Text(label, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(start = 6.dp))
    }
}
