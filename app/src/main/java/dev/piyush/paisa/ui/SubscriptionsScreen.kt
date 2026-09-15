package dev.piyush.paisa.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.piyush.paisa.data.Brands
import dev.piyush.paisa.data.FreqFilter
import dev.piyush.paisa.data.Subs
import dev.piyush.paisa.data.Subscription
import java.util.Date

/**
 * Every transaction the user has explicitly marked as a recurring subscription.
 *
 * The screen answers three questions before the list starts: what this costs a
 * month, what it costs a year, and what comes out of the account next. Turning one
 * off moves it to the inactive list rather than deleting it, so a subscription that
 * comes back later does not have to be re-marked from scratch.
 *
 * There is no title here on purpose — the app bar already says "Subscriptions", and
 * a second heading saying the same word only costs a screen-reader user a swipe.
 */
@Composable
fun SubscriptionsScreen(vm: Vm, ui: UiState) {
    val active by vm.subscriptions.collectAsState()
    val inactive by vm.inactiveSubscriptions.collectAsState()
    // One clock for the whole composition, so every row's "due in" is measured from
    // the same instant and two rows cannot disagree by a millisecond over midnight.
    val now = remember(active) { System.currentTimeMillis() }
    var filter by remember { mutableStateOf(FreqFilter.ALL) }
    var renaming by remember { mutableStateOf<Subscription?>(null) }

    if (active.isEmpty() && inactive.isEmpty()) {
        EmptyState(
            Icons.Default.Autorenew,
            "No subscriptions yet",
            "Long-press a transaction in Activity and mark it as a subscription to track it here."
        )
        return
    }

    renaming?.let { s ->
        RenameDialog(
            current = Subs.displayName(s),
            onDismiss = { renaming = null },
            onConfirm = { name -> vm.renameSubscription(s, name); renaming = null }
        )
    }

    val shown = remember(active, filter) { active.filter { Subs.matches(it, filter) } }
    val next = remember(active, now) { Subs.nextRenewal(active, now) }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = gutter, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { StatTiles(active) }
        if (next != null && Subs.daysUntil(next, now) <= 30) {
            item { RenewalBanner(next, now) }
        }
        if (active.isNotEmpty()) {
            item { FrequencyChips(filter, Subs.hasOther(active)) { filter = it } }
        }

        if (active.isNotEmpty()) {
            item { SectionTitle("Active", "${shown.size}") }
            if (shown.isEmpty()) {
                item { FilterEmptyNote() }
            }
            items(shown, key = { it.id }) { s ->
                SubscriptionRow(
                    s, active = true, now = now,
                    onToggle = { vm.cancelSubscription(s.id) },
                    onRename = { renaming = s }
                )
            }
        }
        if (inactive.isNotEmpty()) {
            item { SectionTitle("Turned off", "${inactive.size}") }
            items(inactive, key = { it.id }) { s ->
                SubscriptionRow(
                    s, active = false, now = now,
                    onToggle = { vm.reactivateSubscription(s.id) },
                    onRename = { renaming = s }
                )
            }
        }
        item { Spacer(Modifier.height(72.dp)) }
    }
}

/** What the whole list costs, before any of it is read row by row. */
@Composable
private fun StatTiles(active: List<Subscription>) {
    val monthly = Subs.monthlyTotal(active)
    val yearly = Subs.yearlyTotal(active)
    val tiles: List<Triple<String, String, String>> = listOf(
        Triple(maskedMoney(monthly), "MONTHLY", "${money(monthly)} a month"),
        Triple(maskedMoney(yearly), "YEARLY", "${money(yearly)} a year"),
        Triple(
            active.size.toString(), "ACTIVE",
            if (active.size == 1) "1 active subscription" else "${active.size} active subscriptions"
        )
    )
    // Three tiles across leaves each about a third of the width, which is fine at a
    // normal text size and not nearly enough for "₹3,159.43" once the user has scaled
    // text up. Past 1.5x they stack instead, and each gets the full width.
    if (LocalDensity.current.fontScale > 1.5f) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            tiles.forEach { (v, l, spoken) -> StatTile(v, l, spoken, Modifier.fillMaxWidth()) }
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            tiles.forEach { (v, l, spoken) -> StatTile(v, l, spoken, Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun StatTile(value: String, label: String, spoken: String, modifier: Modifier = Modifier) {
    Surface(
        // No fixed height: at a large font scale "₹2,976" over "YEARLY" has to grow
        // rather than clip.
        modifier.clearAndSetSemantics { contentDescription = spoken },
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            Modifier.padding(vertical = 14.dp, horizontal = 8.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                value,
                style = numberStyle,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                letterSpacing = 1.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

/**
 * The next renewal, but only while it is close enough to act on. A banner
 * announcing something two hundred days out is noise, so it hides itself.
 */
@Composable
private fun RenewalBanner(s: Subscription, now: Long) {
    val m = moneyColors
    val days = Subs.daysUntil(s, now)
    val name = Subs.displayName(s)
    val whenText = when {
        days <= 0 -> "renews today"
        days == 1 -> "renews tomorrow"
        else -> "renews in $days days"
    }
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = m.cautionContainer
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Schedule, null, Modifier.size(18.dp), tint = m.caution)
            Spacer(Modifier.width(10.dp))
            Text(
                "$name $whenText · ${maskedMoney(s.amount)}",
                style = MaterialTheme.typography.bodyMedium,
                color = m.caution
            )
        }
    }
}

@Composable
private fun FrequencyChips(selected: FreqFilter, showOther: Boolean, onSelect: (FreqFilter) -> Unit) {
    // "Other" appears only when something needs it — the mark dialog lets a user
    // type "every 7 months", and those rows must not become unreachable.
    val options = FreqFilter.entries.filter { it != FreqFilter.OTHER || showOther }
    val state = rememberLazyListState()
    LazyRow(
        Modifier.fillMaxWidth().selectableGroup().fadingEdges(state, horizontal = true),
        state = state,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(options, key = { it.name }) { f ->
            FilterChip(selected == f, { onSelect(f) }, { Text(f.label) })
        }
    }
}

@Composable
private fun FilterEmptyNote() {
    Text(
        "Nothing at this frequency.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 8.dp)
    )
}

@Composable
private fun SubscriptionRow(
    s: Subscription,
    active: Boolean,
    now: Long,
    onToggle: () -> Unit,
    onRename: () -> Unit
) {
    val m = moneyColors
    val name = Subs.displayName(s)
    // A turned-off row reads as secondary through colour role and the OFF badge, not
    // by fading the text — that took the name and its detail line below 4.5:1.
    val nameColor =
        if (active) MaterialTheme.colorScheme.onSurface
        else MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(
            Modifier.padding(12.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BrandTile(name, Brands.of(s), size = 52.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        name,
                        style = MaterialTheme.typography.titleSmall,
                        color = nameColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!active) {
                        Spacer(Modifier.width(6.dp))
                        OffBadge()
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    if (active)
                        Subs.frequencyLabel(s.intervalMonths) + " · " +
                                fmtDay.format(Date(Subs.nextDue(s, now)))
                    else Subs.frequencyLabel(s.intervalMonths) + " · turned off",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (active) {
                    Spacer(Modifier.height(6.dp))
                    DuePill(Subs.daysUntil(s, now))
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    maskedMoney(s.amount),
                    style = numberStyle,
                    color = if (active) m.negative else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                Text(
                    Subs.frequencySuffix(s.intervalMonths),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onRename, modifier = Modifier.size(48.dp)) {
                Icon(
                    Icons.Default.Edit, "Rename $name",
                    Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = active,
                onCheckedChange = { onToggle() },
                modifier = Modifier.semantics {
                    contentDescription =
                        if (active) "Cancel $name subscription" else "Turn on $name subscription"
                }
            )
        }
    }
}

@Composable
private fun OffBadge() {
    Surface(
        shape = MaterialTheme.shapes.extraSmall,
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Text(
            "OFF",
            Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** How soon the money leaves. Turns amber inside a week, when it is worth noticing. */
@Composable
private fun DuePill(days: Int) {
    val m = moneyColors
    val soon = days <= 7
    val fg = if (soon) m.caution else m.positive
    val bg = if (soon) m.cautionContainer else m.positiveContainer
    val label = when {
        days <= 0 -> "DUE TODAY"
        days == 1 -> "DUE TOMORROW"
        else -> "DUE IN ${days}D"
    }
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(label, fontSize = 11.sp, color = fg, fontWeight = FontWeight.Medium)
    }
}

/** Corrects a name the parser guessed wrong, or names one it never guessed at all. */
@Composable
private fun RenameDialog(current: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Edit, null) },
        title = { Text("What is this for?") },
        text = {
            Column {
                Text(
                    "Name it the way you would say it — Netflix, Jio, the gym.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BrandTile(text, Brands.match(text), size = 40.dp)
                    Spacer(Modifier.width(12.dp))
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it.take(40) },
                        label = { Text("Name") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
