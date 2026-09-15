@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package dev.piyush.paisa.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import dev.piyush.paisa.data.*
import dev.piyush.paisa.parse.Parser
import dev.piyush.paisa.security.AppLock
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun TxnScreen(vm: Vm, ui: UiState) {
    val all by vm.recent.collectAsState()
    val subs by vm.subscriptions.collectAsState()
    val subscribedTxnIds = remember(subs) { subs.map { it.txnId }.toSet() }
    var filter by remember { mutableStateOf<String?>(null) }
    var markDialogTxn by remember { mutableStateOf<Txn?>(null) }
    val names = ui.allAccounts.associate { it.id to it.name }
    val effective = ui.allAccounts.associate { it.id to (it.linkedTo ?: it.id) }
    val list = remember(all, filter) {
        if (filter == null) all
        else all.filter { (effective[it.accountId] ?: it.accountId) == filter }
    }
    val days = remember(list) { list.groupBy { Insights.startOfDay(it.ts) }.toList().sortedByDescending { it.first } }

    markDialogTxn?.let { t ->
        MarkSubscriptionDialog(
            t = t,
            onDismiss = { markDialogTxn = null },
            onConfirm = { months -> vm.markSubscription(t, months); markDialogTxn = null }
        )
    }

    Column(Modifier.fillMaxSize()) {
        AccountFilterRow(ui, filter) { filter = it }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        if (list.isEmpty()) {
            EmptyState(
                Icons.Default.ReceiptLong,
                "Nothing here yet",
                if (filter == null) "New bank messages will appear here as they arrive."
                else "No transactions for this account yet."
            )
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize()) {
            days.forEach { (day, rows) ->
                stickyHeader(key = day) { DayHeader(day, rows) }
                items(rows, key = { it.id }) { t ->
                    TxnRow(
                        t, names[t.accountId],
                        isSubscription = t.id in subscribedTxnIds,
                        onLongPress = { markDialogTxn = t }
                    )
                }
            }
            item { Spacer(Modifier.height(72.dp)) }
        }
    }
}

@Composable
private fun DayHeader(day: Long, rows: List<Txn>) {
    val today = Insights.startOfDay(System.currentTimeMillis())
    val label = when (day) {
        today -> "Today"
        today - 86_400_000L -> "Yesterday"
        else -> fmtHeader.format(Date(day))
    }
    val out = rows.filter { it.kind == "DEBIT" || it.kind == "CARD_SPEND" }
        .sumOf { it.amount ?: 0.0 }
    Row(
        Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = gutter, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label, Modifier.weight(1f),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (out > 0) {
            Text(
                "-${money(out)}",
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun TxnRow(
    t: Txn,
    accountName: String?,
    isSubscription: Boolean = false,
    onLongPress: () -> Unit = {}
) {
    val m = moneyColors
    val minus = t.kind == "DEBIT" || t.kind == "CARD_SPEND"
    val tint = if (minus) m.negative else m.positive
    val container = if (minus) m.negativeContainer else m.positiveContainer
    val title = t.party ?: t.kind.lowercase().replace('_', ' ')
        .replaceFirstChar { it.uppercase() }

    Row(
        // Long-press is a sighted shortcut; the overflow button at the end of the row is
        // the real affordance. It used to be a combinedClickable with an empty onClick,
        // which told a screen reader every row was activatable and then did nothing on
        // activation — a raw long-press detector claims nothing it cannot honour.
        Modifier.fillMaxWidth()
            .pointerInput(onLongPress) {
                detectTapGestures(onLongPress = { onLongPress() })
            }
            .padding(horizontal = gutter, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(container),
            Alignment.Center
        ) {
            Icon(
                if (minus) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
                null, Modifier.size(18.dp), tint = tint
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isSubscription) {
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        Icons.Default.Autorenew, "Subscription",
                        Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text(
                "${accountName ?: "Unknown account"}  ·  ${fmtTime.format(Date(t.ts))}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            (if (minus) "-" else "+") + "₹" + amount(t.amount),
            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
            color = tint
        )
        // A visible equivalent to the long-press above — nothing else on this row hints
        // that holding it down does something.
        // 48dp, the minimum touch target — it was forced down to 32dp.
        IconButton(onClick = onLongPress, modifier = Modifier.size(48.dp)) {
            Icon(
                Icons.Default.MoreVert, "More options",
                Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** The custom picker's range: every 2 to 36 months, the presets already cover 1, 3 and 12. */
/** Payee/amount snapshot plus a frequency pick — a preset, or every N months typed in directly. */
@Composable
private fun MarkSubscriptionDialog(t: Txn, onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    var months by remember { mutableStateOf(1) }
    var customOpen by remember { mutableStateOf(false) }
    var customText by remember { mutableStateOf("") }
    val presets = listOf(1 to "Monthly", 3 to "Quarterly", 12 to "Yearly")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Mark as a subscription?") },
        text = {
            Column {
                Text(
                    "${t.party ?: "This payment"} · ${money(t.amount)}",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(14.dp))
                Text("How often does it repeat?", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(8.dp))
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.selectableGroup()
                ) {
                    presets.forEach { (n, label) ->
                        FilterChip(
                            selected = !customOpen && months == n,
                            onClick = { months = n; customOpen = false },
                            label = { Text(label) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    FilterChip(
                        selected = customOpen,
                        onClick = { customOpen = true },
                        label = { Text("Every _ months") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                AnimatedVisibility(customOpen) {
                    Column {
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = customText,
                            onValueChange = { v ->
                                // Whole positive numbers only: strip anything else as it's typed.
                                val digits = v.filter { it.isDigit() }
                                customText = digits
                                digits.toIntOrNull()?.let { n -> if (n > 0) months = n }
                            },
                            label = { Text("Every how many months") },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(onDone = {
                                if (customText.toIntOrNull()?.let { it > 0 } == true) onConfirm(months)
                            }),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        },
        confirmButton = {
            val customValid = customText.toIntOrNull()?.let { it > 0 } ?: false
            Button(
                onClick = { onConfirm(months) },
                enabled = !customOpen || customValid
            ) { Text("Mark as subscription") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun AccountFilterRow(ui: UiState, sel: String?, onSel: (String?) -> Unit) {
    val visible = ui.allAccounts.filter { it.linkedTo == null && !it.hidden }
    val rowScroll = rememberLazyListState()
    LazyRow(
        Modifier.fillMaxWidth().fadingEdges(rowScroll, horizontal = true),
        state = rowScroll,
        contentPadding = PaddingValues(horizontal = gutter, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item { FilterChip(sel == null, { onSel(null) }, { Text("All") }) }
        items(visible, key = { it.id }) { a ->
            FilterChip(sel == a.id, { onSel(a.id) }, { Text(a.name) })
        }
    }
}
