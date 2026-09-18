package dev.piyush.paisa.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import dev.piyush.paisa.data.*
import dev.piyush.paisa.security.AppLock
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun ReviewScreen(vm: Vm, ui: UiState) {
    val list by vm.reviewList.collectAsState()
    if (list.isEmpty()) {
        EmptyState(
            Icons.Default.CheckCircle,
            "Nothing to review",
            "Every bank message so far was understood. Anything unclear will show up here."
        )
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = gutter, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text(
                "The parser was not sure about these messages. Fix one and the app remembers it.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 6.dp)
            )
        }
        items(list, key = { it.id }) { t -> ReviewCard(t, vm, ui) }
        item { Spacer(Modifier.height(72.dp)) }
    }
}

@Composable
fun ReviewCard(t: Txn, vm: Vm, ui: UiState) {
    // Never default to an arbitrary account when the parser couldn't work one out -
    // that used to preselect ui.allAccounts.firstOrNull(), which silently attached
    // an unidentified card spend to whichever account happened to be first (a bank
    // account, or an unrelated card), inflating that account's balance the moment
    // Save was tapped without the picker being touched. Leaving it unset forces a
    // deliberate choice: Save stays disabled (see `enabled = acc != null` below)
    // until the user actually picks the right account.
    var acc by remember { mutableStateOf(t.accountId) }
    var kind by remember { mutableStateOf(if (t.kind == "UNKNOWN") "DEBIT" else t.kind) }
    var amt by remember {
        mutableStateOf(t.amount?.let { String.format(Locale.ENGLISH, "%.2f", it) } ?: "")
    }
    var open by remember { mutableStateOf(false) }
    val kinds = listOf("DEBIT", "CREDIT", "CARD_SPEND", "CARD_PAYMENT", "CARD_REFUND")

    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                "${t.sender}  ·  ${fmtDate.format(Date(t.ts))}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TransferNotice(t)
            Spacer(Modifier.height(8.dp))
            // The message body itself is not a control — one expander below owns the
            // toggle, so a screen reader is offered it once rather than twice.
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    t.body,
                    Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = if (open) 30 else 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
            // A visible cue that there is more message than this — it used to be
            // discoverable only by accident.
            Row(
                Modifier
                    .clickable { open = !open }
                    .semantics { stateDescription = if (open) "Expanded" else "Collapsed" }
                    .heightIn(min = 48.dp)
                    .padding(top = 6.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.ExpandMore, null,
                    Modifier.size(14.dp).rotate(if (open) 180f else 0f),
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    if (open) "Show less" else "Show full message",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.height(14.dp))

            FieldLabel("Account")
            val accScroll = rememberLazyListState()
            LazyRow(
                Modifier.fadingEdges(accScroll, horizontal = true),
                state = accScroll,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(ui.allAccounts.filter { it.linkedTo == null }, key = { it.id }) { a ->
                    FilterChip(acc == a.id, { acc = a.id }, { Text(a.name) })
                }
            }
            Spacer(Modifier.height(12.dp))
            FieldLabel("Type")
            val kindScroll = rememberLazyListState()
            LazyRow(
                Modifier.fadingEdges(kindScroll, horizontal = true),
                state = kindScroll,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(kinds) { k ->
                    FilterChip(
                        kind == k, { kind = k },
                        { Text(k.lowercase().replace('_', ' ')) })
                }
            }
            Spacer(Modifier.height(12.dp))
            val amountValid = amt.toDoubleOrNull() != null
            OutlinedTextField(
                amt, { amt = it },
                label = { Text("Amount") },
                prefix = { Text("₹") },
                isError = amt.isNotBlank() && !amountValid,
                supportingText = if (amt.isNotBlank() && !amountValid) {
                    { Text("Enter a number, for example 250.00") }
                } else null,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = {
                    if (acc != null && amountValid) vm.resolve(t, acc!!, kind, amt.toDouble())
                }),
                singleLine = true, modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            val awaiting = t.status == STATUS_AWAITING_CONFIRMATION
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // For a transfer still waiting on its bank, saving is an override, not
                // the expected next step, so it neither reads nor looks like the
                // recommended action. Doing nothing is.
                if (awaiting) {
                    OutlinedButton(
                        enabled = acc != null && amountValid,
                        onClick = { vm.resolve(t, acc!!, kind, amt.toDouble()) },
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp)
                    ) { Text("Post it anyway") }
                } else {
                    Button(
                        enabled = acc != null && amountValid,
                        onClick = { vm.resolve(t, acc!!, kind, amt.toDouble()) },
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp)
                    ) { Text("Save") }
                }
                OutlinedButton(
                    onClick = { vm.notATransaction(t) },
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp)
                ) { Text("Not a transaction") }
            }
        }
    }
}

/**
 * Says why a transfer row is here, because "needs review" alone reads as "the app
 * couldn't parse this" when the truth is the opposite: it parsed fine, and the bank
 * simply hasn't said the money moved yet. Without this the obvious move is to save
 * it, which records a transfer that may still fail.
 */
@Composable
private fun TransferNotice(t: Txn) {
    val (line, detail) = when (t.status) {
        STATUS_AWAITING_CONFIRMATION ->
            "Waiting for the bank to confirm" to
                    "This transfer has started but isn't confirmed, so it isn't counted " +
                    "in your balance yet. It'll post on its own when the bank confirms it."
        STATUS_UNMATCHED_CONFIRMATION ->
            "Completion notice we couldn't match" to
                    ("Your bank says a transfer went through" +
                            (t.transferRef?.let { " (ref $it)" } ?: "") +
                            ", but we couldn't tell which one, so nothing was changed.")
        else -> return
    }
    Spacer(Modifier.height(8.dp))
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.HourglassEmpty, null,
                    Modifier.size(15.dp),
                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    line,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
            )
        }
    }
}

