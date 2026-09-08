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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.text.font.FontWeight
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

private val fmtDate = SimpleDateFormat("dd MMM yy, HH:mm", Locale.getDefault())
private val fmtDay = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
private val fmtTime = SimpleDateFormat("HH:mm", Locale.getDefault())
private val fmtHeader = SimpleDateFormat("EEEE, dd MMMM", Locale.getDefault())

fun money(v: Double?): String {
    if (v == null) return "--"
    val neg = v < 0
    val s = String.format(Locale.ENGLISH, "%,.2f", kotlin.math.abs(v))
    return (if (neg) "-₹" else "₹") + s
}

/** Amount without the currency mark, for rows that already say what they are. */
fun amount(v: Double?): String =
    if (v == null) "--" else String.format(Locale.ENGLISH, "%,.2f", kotlin.math.abs(v))

private val gutter = 16.dp

// ------------------------------------------------------------------ shared bits

/** The first letters of a bank, in a tinted circle. Cheaper than shipping logos. */
@Composable
fun Monogram(name: String, tint: Color, container: Color, size: Dp = 40.dp) {
    val initials = name.trim().split(Regex("\\s+"))
        .filter { it.isNotEmpty() }
        .take(2)
        .joinToString("") { it.first().uppercase() }
        .ifEmpty { "?" }
    Box(
        Modifier.size(size).clip(CircleShape).background(container),
        Alignment.Center
    ) {
        Text(
            initials,
            color = tint,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.35f).sp
        )
    }
}

@Composable
fun StatTile(title: String, value: String, sub: String? = null, tint: Color? = null) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Text(
                value,
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                color = tint ?: MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (sub != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    sub,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun StatusPill(s: BalStatus, anchorTs: Long?, onColored: Boolean = false) {
    val m = moneyColors
    val (label, color) = when (s) {
        BalStatus.CONFIRMED -> "Confirmed" to m.positive
        BalStatus.ESTIMATED -> "Estimated" to m.caution
        BalStatus.NEEDS_BALANCE -> "Needs balance" to m.negative
    }
    val fg = if (onColored) MaterialTheme.colorScheme.onPrimaryContainer else color
    val bg = if (onColored) Color.Transparent else color.copy(alpha = 0.13f)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(bg)
                .then(
                    if (onColored) Modifier.border(
                        1.dp, fg.copy(alpha = 0.35f), RoundedCornerShape(50)
                    ) else Modifier
                )
                .padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(fg))
            Spacer(Modifier.width(5.dp))
            Text(
                label,
                fontSize = 11.sp,
                color = fg,
                fontWeight = FontWeight.Medium
            )
        }
        if (s == BalStatus.ESTIMATED && anchorTs != null) {
            Spacer(Modifier.width(6.dp))
            Text(
                "since ${fmtDay.format(Date(anchorTs))}",
                fontSize = 11.sp,
                color = if (onColored) fg.copy(alpha = 0.75f)
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun SectionTitle(t: String, trailing: String? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 22.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            t.uppercase(),
            Modifier.weight(1f),
            style = MaterialTheme.typography.labelMedium,
            letterSpacing = 1.2.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (trailing != null) {
            Text(
                trailing,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun EmptyState(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(72.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                Alignment.Center
            ) {
                Icon(
                    icon, null,
                    Modifier.size(32.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

// ------------------------------------------------------------------ 1. Home

@Composable
fun HomeScreen(vm: Vm, ui: UiState, onGoReview: () -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = gutter, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { HeroBalance(ui) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) {
                    StatTile(
                        "Card outstanding",
                        money(ui.totalCardOutstanding),
                        if (ui.cards.size == 1) "1 card" else "${ui.cards.size} cards",
                        if (ui.totalCardOutstanding > 0) moneyColors.negative else null
                    )
                }
                Box(Modifier.weight(1f)) {
                    StatTile(
                        "Spent this month",
                        money(ui.spentThisMonth),
                        "${ui.txnCountThisMonth} transactions"
                    )
                }
            }
        }
        if (ui.reviewCount > 0) item { ReviewBanner(ui.reviewCount, onGoReview) }

        if (ui.banks.isEmpty() && ui.wallets.isEmpty() && ui.cards.isEmpty()) {
            item {
                Spacer(Modifier.height(40.dp))
                Text(
                    "No accounts yet. Open Setup and tap “Find my accounts”.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        val everyday = ui.banks + ui.wallets
        if (everyday.isNotEmpty()) {
            item { SectionTitle("Accounts", "${everyday.size}") }
            items(everyday, key = { it.account.id }) { AccountCard(it, vm) }
        }
        if (ui.cards.isNotEmpty()) {
            item { SectionTitle("Credit cards", "${ui.cards.size}") }
            items(ui.cards, key = { it.account.id }) { AccountCard(it, vm) }
        }
        item { Spacer(Modifier.height(72.dp)) }
    }
}

/** The one number the app exists to show. */
@Composable
fun HeroBalance(ui: UiState) {
    val cs = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = cs.primaryContainer
    ) {
        Box(
            Modifier.background(
                Brush.linearGradient(
                    listOf(
                        cs.primaryContainer,
                        cs.primaryContainer.copy(alpha = 0.55f).compositeOver(cs.surface)
                    )
                )
            )
        ) {
            Column(Modifier.padding(22.dp)) {
                Text(
                    "In bank accounts",
                    style = MaterialTheme.typography.labelLarge,
                    color = cs.onPrimaryContainer.copy(alpha = 0.75f)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    money(ui.totalInBanks),
                    style = MaterialTheme.typography.displaySmall,
                    color = cs.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (ui.anyBankUnknown) Icons.Default.ErrorOutline
                        else Icons.Default.CheckCircleOutline,
                        null,
                        Modifier.size(15.dp),
                        tint = cs.onPrimaryContainer.copy(alpha = 0.8f)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (ui.anyBankUnknown)
                            "Some accounts still need a balance"
                        else "Across ${ui.banks.size} " +
                                if (ui.banks.size == 1) "account" else "accounts",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onPrimaryContainer.copy(alpha = 0.8f)
                    )
                }
            }
        }
    }
}

@Composable
fun ReviewBanner(count: Int, onGoReview: () -> Unit) {
    val m = moneyColors
    Surface(
        Modifier.fillMaxWidth().clickable { onGoReview() },
        shape = MaterialTheme.shapes.medium,
        color = m.cautionContainer
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.HelpOutline, null, tint = m.caution)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (count == 1) "1 message needs review"
                    else "$count messages need review",
                    style = MaterialTheme.typography.titleSmall,
                    color = m.caution
                )
                Text(
                    "Fix one and the app remembers it",
                    style = MaterialTheme.typography.bodySmall,
                    color = m.caution.copy(alpha = 0.85f)
                )
            }
            Icon(Icons.Default.ChevronRight, null, tint = m.caution)
        }
    }
}

// ------------------------------------------------------------------ 2. Accounts

@Composable
fun AccountsScreen(vm: Vm, ui: UiState) {
    if (ui.allAccounts.isEmpty()) {
        EmptyState(
            Icons.Default.AccountBalance,
            "No accounts yet",
            "Open Setup and tap “Find my accounts”. Paisa reads your inbox once to see what you have."
        )
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = gutter, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (ui.banks.isNotEmpty()) {
            item { SectionTitle("Bank accounts", money(ui.totalInBanks)) }
            items(ui.banks, key = { it.account.id }) { AccountCard(it, vm) }
        }
        if (ui.cards.isNotEmpty()) {
            item { SectionTitle("Credit cards", money(ui.totalCardOutstanding)) }
            items(ui.cards, key = { it.account.id }) { AccountCard(it, vm) }
        }
        if (ui.wallets.isNotEmpty()) {
            item { SectionTitle("Wallets") }
            items(ui.wallets, key = { it.account.id }) { AccountCard(it, vm) }
        }
        item { Spacer(Modifier.height(72.dp)) }
    }
}

@Composable
fun AccountCard(row: AccountRow, vm: Vm) {
    val a = row.account
    val s = row.snap
    val m = moneyColors
    var askBalance by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    val isCard = a.type == TYPE_CARD
    val tint = if (isCard) m.negative else m.positive
    val container = if (isCard) m.negativeContainer else m.positiveContainer
    val chevron by animateFloatAsState(if (expanded) 180f else 0f, label = "chevron")

    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column {
            Row(
                Modifier.clickable { expanded = !expanded }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Monogram(a.bank, tint, container)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        a.name,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(5.dp))
                    StatusPill(s.status, s.anchorTs)
                }
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        money(s.balance),
                        style = MaterialTheme.typography.titleMedium
                            .copy(fontFeatureSettings = "tnum"),
                        color = tint,
                        maxLines = 1
                    )
                    Text(
                        if (isCard) "outstanding" else "•••• ${a.last4}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    Icons.Default.ExpandMore, null,
                    Modifier.padding(start = 4.dp).rotate(chevron),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (s.status == BalStatus.NEEDS_BALANCE) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                    Text(
                        if (isCard) "This card never states a balance. Set the credit limit in Setup, or type what you owe now."
                        else "No bank SMS stated a balance for this account. Type the balance you see in your bank app.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { vm.askBalance(a, byCall = true) }) { Text("Ask bank") }
                        OutlinedButton(onClick = { askBalance = true }) { Text("Type it") }
                    }
                }
            }

            AnimatedVisibility(expanded) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(Modifier.height(10.dp))
                    InfoLine("Transactions counted", s.txnCount.toString())
                    if (isCard) {
                        InfoLine("Spent this cycle", money(s.spentThisPeriod))
                        if (s.availableLimit != null)
                            InfoLine("Bank stated available limit", money(s.availableLimit))
                        if (a.creditLimit != null)
                            InfoLine("Credit limit", money(a.creditLimit))
                    } else {
                        InfoLine("Money out (all time)", money(s.spentThisPeriod))
                    }
                    if (s.anchorTs != null)
                        InfoLine("Balance last confirmed", fmtDate.format(Date(s.anchorTs)))

                    if (s.drifts.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = m.cautionContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Text(
                                    "Unrecorded activity found ${s.drifts.size} times",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = m.caution
                                )
                                Spacer(Modifier.height(4.dp))
                                s.drifts.takeLast(3).forEach {
                                    Text(
                                        "${fmtDay.format(Date(it.ts))}    ${money(it.amount)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = m.caution.copy(alpha = 0.9f)
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "This means an SMS never arrived, or you used cash.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = m.caution.copy(alpha = 0.85f)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Text(
                        "Get the balance from the bank",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { vm.askBalance(a, byCall = true) }) {
                            Icon(Icons.Default.Call, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Missed call")
                        }
                        OutlinedButton(onClick = { vm.askBalance(a, byCall = false) }) { Text("SMS") }
                        OutlinedButton(onClick = { askBalance = true }) { Text("Type it") }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "A missed call is free at every bank. The reply lands here on its own.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (askBalance) {
        var v by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { askBalance = false },
            icon = { Icon(Icons.Default.EditNote, null) },
            title = { Text(if (isCard) "What do you owe on ${a.name}?" else "Balance in ${a.name}") },
            text = {
                Column {
                    Text(
                        "Open your bank app and type the number you see now.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(14.dp))
                    OutlinedTextField(
                        v, { v = it },
                        label = { Text("Amount in rupees") },
                        prefix = { Text("₹") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    v.replace(",", "").trim().toDoubleOrNull()?.let { vm.setBalance(a, it) }
                    askBalance = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { askBalance = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun InfoLine(k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(
            k, Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            v,
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Medium
        )
    }
}

// ------------------------------------------------------------------ 3. Transactions

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TxnScreen(vm: Vm, ui: UiState) {
    val all by vm.recent.collectAsState()
    var filter by remember { mutableStateOf<String?>(null) }
    val names = ui.allAccounts.associate { it.id to it.name }
    val effective = ui.allAccounts.associate { it.id to (it.linkedTo ?: it.id) }
    val list = remember(all, filter) {
        if (filter == null) all
        else all.filter { (effective[it.accountId] ?: it.accountId) == filter }
    }
    val days = remember(list) { list.groupBy { startOfDay(it.ts) }.toList().sortedByDescending { it.first } }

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
                items(rows, key = { it.id }) { t -> TxnRow(t, names[t.accountId]) }
            }
            item { Spacer(Modifier.height(72.dp)) }
        }
    }
}

private fun startOfDay(ts: Long): Long {
    val c = Calendar.getInstance()
    c.timeInMillis = ts
    c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0)
    c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
    return c.timeInMillis
}

@Composable
private fun DayHeader(day: Long, rows: List<Txn>) {
    val today = startOfDay(System.currentTimeMillis())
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
private fun TxnRow(t: Txn, accountName: String?) {
    val m = moneyColors
    val minus = t.kind == "DEBIT" || t.kind == "CARD_SPEND"
    val tint = if (minus) m.negative else m.positive
    val container = if (minus) m.negativeContainer else m.positiveContainer
    val title = t.party ?: t.kind.lowercase().replace('_', ' ')
        .replaceFirstChar { it.uppercase() }

    Row(
        Modifier.fillMaxWidth().padding(horizontal = gutter, vertical = 10.dp),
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
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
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
    }
}

@Composable
fun AccountFilterRow(ui: UiState, sel: String?, onSel: (String?) -> Unit) {
    val visible = ui.allAccounts.filter { it.linkedTo == null && !it.hidden }
    LazyRow(
        Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = gutter, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item { FilterChip(sel == null, { onSel(null) }, { Text("All") }) }
        items(visible, key = { it.id }) { a ->
            FilterChip(sel == a.id, { onSel(a.id) }, { Text(a.name) })
        }
    }
}

// ------------------------------------------------------------------ 4. Review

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
    var acc by remember { mutableStateOf(t.accountId ?: ui.allAccounts.firstOrNull()?.id) }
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
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth().clickable { open = !open }
            ) {
                Text(
                    t.body,
                    Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = if (open) 30 else 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(14.dp))

            FieldLabel("Account")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ui.allAccounts.filter { it.linkedTo == null }, key = { it.id }) { a ->
                    FilterChip(acc == a.id, { acc = a.id }, { Text(a.name) })
                }
            }
            Spacer(Modifier.height(12.dp))
            FieldLabel("Type")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(kinds) { k ->
                    FilterChip(
                        kind == k, { kind = k },
                        { Text(k.lowercase().replace('_', ' ')) })
                }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                amt, { amt = it },
                label = { Text("Amount") },
                prefix = { Text("₹") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true, modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = acc != null && amt.toDoubleOrNull() != null,
                    onClick = { vm.resolve(t, acc!!, kind, amt.toDouble()) }
                ) { Text("Save") }
                OutlinedButton(onClick = { vm.ignore(t) }) { Text("Not a transaction") }
            }
        }
    }
}

@Composable
private fun FieldLabel(t: String) {
    Text(
        t,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 6.dp)
    )
}

// ------------------------------------------------------------------ 5. Setup

@Composable
fun SetupScreen(vm: Vm, ui: UiState, onScan: () -> Unit) {
    val scanning by vm.scanning.collectAsState()
    val cmds by vm.commands.collectAsState()
    val logs by vm.logs.collectAsState()
    var addOpen by remember { mutableStateOf(false) }
    var shareOpen by remember { mutableStateOf(false) }
    var changePinOpen by remember { mutableStateOf(false) }

    if (changePinOpen) {
        ChangePin(onFinished = { changePinOpen = false })
        return
    }

    if (addOpen) {
        AddAccountDialog(ui, onDismiss = { addOpen = false }) {
            vm.addAccount(bank, last4, type, name, creditLimit, linkedTo)
        }
    }

    if (shareOpen) {
        ShareDiagnosticsDialog(
            onDismiss = { shareOpen = false },
            onConfirm = { shareOpen = false; vm.shareLog() }
        )
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = gutter, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            ActionCard(
                icon = Icons.Default.Search,
                title = "Find my accounts",
                body = "The app reads your inbox once, only to learn which accounts and cards you have. " +
                        "It stores no old transaction. Tracking starts from the newest message."
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onScan, enabled = !scanning) {
                        if (scanning) {
                            CircularProgressIndicator(
                                Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(if (scanning) "Reading…" else "Find my accounts")
                    }
                    OutlinedButton(onClick = { vm.clearTransactions() }, enabled = !scanning) {
                        Text("Clear activity")
                    }
                }
            }
        }
        item {
            ActionCard(
                icon = Icons.Default.Sync,
                title = "Refresh all balances",
                body = "Asks every bank for the current balance. The replies arrive as SMS " +
                        "and the app reads them on its own.",
                footnote = "Use the missed call. It is free and it needs no registration. " +
                        "SMS banking works only if you registered for it at an ATM or in net banking."
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.askAllBalances(byCall = true) }) {
                        Text("Missed call, free")
                    }
                    OutlinedButton(onClick = { vm.askAllBalances(byCall = false) }) { Text("By SMS") }
                }
            }
        }

        item { SectionTitle("Balance enquiry codes") }
        item {
            Text(
                "Banks change these codes without notice. If a bank does not reply, correct " +
                        "the code here. Use {last4} where the bank wants your account digits.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        item {
            OutlinedButton(onClick = { vm.resetCodes() }) { Text("Reset codes to latest") }
        }
        items(cmds, key = { it.bank }) { c -> CommandRow(c, vm) }

        item { SectionTitle("Security") }
        item {
            ActionCard(
                icon = Icons.Default.Lock,
                title = "App lock",
                body = "Paisa asks for your fingerprint or your PIN each time it opens, " +
                        "and again whenever you leave it. What it stores on the phone is " +
                        "encrypted, so a copy of the file taken off this phone cannot be read.",
                footnote = "Screenshots and screen recording are blocked while Paisa is open."
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { changePinOpen = true }) { Text("Change PIN") }
                    OutlinedButton(onClick = { AppLock.lock() }) { Text("Lock now") }
                }
            }
        }

        item { SectionTitle("Bank messages received") }
        item {
            ActionCard(
                icon = Icons.Default.Description,
                title = "Message log",
                body = "Every message from a bank is listed below with what the app did " +
                        "with it. If something did not get counted, the reason is here."
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { shareOpen = true }) { Text("Share diagnostics") }
                    OutlinedButton(onClick = { vm.clearLog() }) { Text("Clear log") }
                }
            }
        }
        items(logs, key = { it.id }) { l -> LogRow(l) }

        item { SectionTitle("Your accounts") }
        item {
            Text(
                "Paisa finds these from your messages. Add one it has not seen yet, or " +
                        "remove one that is not yours.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        item {
            OutlinedButton(onClick = { addOpen = true }) {
                Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add account or card")
            }
        }
        items(ui.allAccounts, key = { it.id }) { a -> SetupRow(a, vm, ui) }
        item { Spacer(Modifier.height(72.dp)) }
    }
}

/**
 * Sharing hands a file to another app, and from there the app cannot follow it.
 * The user gets to see what is in that file before it goes.
 */
@Composable
private fun ShareDiagnosticsDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Share, null) },
        title = { Text("Share the message log?") },
        text = {
            Text(
                "The file holds the bank messages below, with every digit replaced by " +
                        "a 9 and your accounts renamed. It shows why a message did not " +
                        "parse. It does not show your balances, amounts or card numbers.\n\n" +
                        "Send it only to someone you trust to fix the app.",
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = { Button(onClick = onConfirm) { Text("Share it") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun ActionCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    body: String,
    footnote: String? = null,
    actions: @Composable () -> Unit
) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(32.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                    Alignment.Center
                ) {
                    Icon(
                        icon, null, Modifier.size(17.dp),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(title, style = MaterialTheme.typography.titleSmall)
            }
            Spacer(Modifier.height(10.dp))
            Text(
                body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(14.dp))
            actions()
            if (footnote != null) {
                Spacer(Modifier.height(10.dp))
                Text(
                    footnote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ExpanderHeader(
    title: String,
    subtitle: String,
    open: Boolean,
    onToggle: () -> Unit
) {
    val chevron by animateFloatAsState(if (open) 180f else 0f, label = "chevron")
    Row(
        Modifier.fillMaxWidth().clickable { onToggle() }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(2.dp))
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            Icons.Default.ExpandMore, null,
            Modifier.rotate(chevron),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun SetupRow(a: Account, vm: Vm, ui: UiState) {
    var name by remember(a.id) { mutableStateOf(a.name) }
    var limit by remember(a.id) { mutableStateOf(a.creditLimit?.toString() ?: "") }
    var open by remember { mutableStateOf(false) }
    var wantDebit by remember(a.id) { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val merged = ui.allAccounts.firstOrNull { it.id == a.linkedTo }?.name

    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column {
            ExpanderHeader(
                a.name,
                buildString {
                    append("${a.bank}  ·  ends ${a.last4}  ·  ${shapeLabel(shapeOf(a)).lowercase()}")
                    if (merged != null) append("  ·  counted inside $merged")
                    if (a.hidden) append("  ·  hidden")
                },
                open
            ) { open = !open }

            AnimatedVisibility(open) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                    OutlinedTextField(
                        name, { name = it },
                        label = { Text("Name") },
                        singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(12.dp))
                    FieldLabel("What is this?")
                    // Tapping "Debit card" cannot commit until a parent is chosen:
                    // a debit card IS its parent link, and picking one for the user
                    // would silently move their money to the wrong account.
                    val shape = if (wantDebit) Shape.DEBIT else shapeOf(a)
                    ShapePicker(shape) { picked ->
                        wantDebit = picked == Shape.DEBIT
                        when (picked) {
                            Shape.BANK -> vm.setAccountShape(a, TYPE_BANK, null)
                            Shape.CREDIT -> vm.setAccountShape(a, TYPE_CARD, null)
                            Shape.WALLET -> vm.setAccountShape(a, TYPE_FASTAG, null)
                            Shape.DEBIT -> Unit   // waits for the parent below
                        }
                    }

                    if (shape == Shape.CREDIT) {
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            limit, { limit = it },
                            label = { Text("Credit limit") },
                            prefix = { Text("₹") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true, modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "With the limit set, the app reads what you owe straight from the bank SMS.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (shape == Shape.DEBIT) {
                        Spacer(Modifier.height(12.dp))
                        FieldLabel("Which account does it spend from?")
                        val parents = ui.allAccounts.filter {
                            it.id != a.id && it.type == TYPE_BANK && it.linkedTo == null
                        }
                        if (parents.isEmpty()) {
                            Text(
                                "You have no other bank account to link it to yet. " +
                                        "Add the bank account first, then come back.",
                                style = MaterialTheme.typography.bodySmall,
                                color = moneyColors.caution
                            )
                        } else {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(parents, key = { it.id }) { o ->
                                    FilterChip(
                                        a.linkedTo == o.id && shapeOf(a) == Shape.DEBIT,
                                        {
                                            vm.setAccountShape(a, TYPE_BANK, o.id)
                                            wantDebit = false
                                        },
                                        { Text(o.name) })
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Its spending is counted against that account, and it stops " +
                                        "showing as an account of its own.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(a.hidden, { vm.setHidden(a, it) })
                        Text(
                            "Hide this account. It is not mine.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            vm.rename(a, name)
                            if (a.type == TYPE_CARD)
                                vm.setLimit(a, limit.replace(",", "").toDoubleOrNull())
                        }) { Text("Save") }
                        OutlinedButton(
                            onClick = { confirmDelete = true },
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = moneyColors.negative
                            )
                        ) {
                            Icon(Icons.Default.DeleteOutline, null, Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Delete")
                        }
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        val children = ui.allAccounts.filter { it.linkedTo == a.id }
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            icon = { Icon(Icons.Default.DeleteOutline, null, tint = moneyColors.negative) },
            title = { Text("Delete ${a.name}?") },
            text = {
                Column {
                    Text(
                        "This erases the transactions and balances recorded against it. " +
                                "It cannot be undone.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (children.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            children.joinToString(", ") { it.name } +
                                    (if (children.size == 1) " becomes an account of its own."
                                    else " become accounts of their own."),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Later messages from this account are ignored, so it will not come " +
                                "back on its own. If you only want it off your screen, cancel " +
                                "and tick “Hide this account” instead.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { vm.deleteAccount(a); confirmDelete = false },
                    colors = ButtonDefaults.textButtonColors(contentColor = moneyColors.negative)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun CommandRow(c: BankCommand, vm: Vm) {
    var to by remember(c.bank) { mutableStateOf(c.smsTo) }
    var body by remember(c.bank) { mutableStateOf(c.smsBody) }
    var call by remember(c.bank) { mutableStateOf(c.callNumber) }
    var open by remember { mutableStateOf(false) }

    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column {
            ExpanderHeader(
                c.bank,
                "SMS ${c.smsBody} to ${c.smsTo}   ·   call ${c.callNumber}",
                open
            ) { open = !open }
            AnimatedVisibility(open) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                    OutlinedTextField(
                        body, { body = it },
                        label = { Text("Message to send") },
                        singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        to, { to = it },
                        label = { Text("Send to number") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        call, { call = it },
                        label = { Text("Missed call number") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = {
                        vm.saveCommand(
                            c.copy(
                                smsTo = to.trim(), smsBody = body.trim(),
                                callNumber = call.trim()
                            )
                        )
                    }) { Text("Save") }
                }
            }
        }
    }
}

@Composable
fun LogRow(l: RawLog) {
    val m = moneyColors
    var open by remember { mutableStateOf(false) }
    val good = l.outcome.startsWith("saved") || l.outcome.startsWith("balance")
    val tint = if (good) m.positive else m.caution
    Surface(
        Modifier.fillMaxWidth().clickable { open = !open },
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(Modifier.padding(12.dp)) {
            Box(
                Modifier.padding(top = 5.dp).size(8.dp).clip(CircleShape).background(tint)
            )
            Spacer(Modifier.width(10.dp))
            Column {
                Text(
                    "${l.sender}  ·  ${fmtDate.format(Date(l.ts))}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(3.dp))
                Text(l.outcome, style = MaterialTheme.typography.labelMedium, color = tint)
                Spacer(Modifier.height(4.dp))
                Text(
                    l.body,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = if (open) 30 else 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

// ------------------------------------------------------------------ account shape

/**
 * What an account is, from the user's point of view.
 *
 * The database stores this as two fields: a debit card is a bank account that has
 * a parent, which is what makes the balance engine fold its spending into the
 * account the money really leaves. Users do not think in two fields, so the UI
 * offers one choice of four and translates.
 */
enum class Shape { BANK, CREDIT, DEBIT, WALLET }

fun shapeOf(a: Account): Shape = when {
    a.type == TYPE_CARD -> Shape.CREDIT
    a.type == TYPE_FASTAG -> Shape.WALLET
    a.linkedTo != null -> Shape.DEBIT
    else -> Shape.BANK
}

fun shapeLabel(s: Shape): String = when (s) {
    Shape.BANK -> "Bank account"
    Shape.CREDIT -> "Credit card"
    Shape.DEBIT -> "Debit card"
    Shape.WALLET -> "Wallet"
}

@Composable
fun ShapePicker(selected: Shape, onPick: (Shape) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(Shape.entries.toList()) { s ->
            FilterChip(selected == s, { onPick(s) }, { Text(shapeLabel(s)) })
        }
    }
}

/**
 * Adds an account the user has but no message has mentioned yet, or puts back one
 * they deleted. The id it will get is the same one a message would produce, so the
 * two meet up instead of becoming duplicates.
 */
@Composable
fun AddAccountDialog(ui: UiState, onDismiss: () -> Unit, onAdd: AddArgs.() -> Unit) {
    var bank by remember { mutableStateOf("") }
    var last4 by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var limit by remember { mutableStateOf("") }
    var shape by remember { mutableStateOf(Shape.BANK) }
    var parent by remember { mutableStateOf<String?>(null) }

    val bankUp = bank.trim().uppercase()
    val digits = last4.trim()
    val parents = ui.allAccounts.filter { it.type == TYPE_BANK && it.linkedTo == null }
    val id = "$bankUp:" + if (shape == Shape.WALLET) "FASTAG" else digits
    val duplicate = ui.allAccounts.any { it.id == id }

    val problem: String? = when {
        bankUp.isEmpty() -> "Pick or type the bank."
        shape != Shape.WALLET && digits.length != 4 -> "Enter the last 4 digits."
        shape != Shape.WALLET && !digits.all { it.isDigit() } -> "Digits only."
        duplicate -> "You already have that account."
        shape == Shape.DEBIT && parents.isEmpty() ->
            "Add the bank account it spends from first."
        shape == Shape.DEBIT && parent == null -> "Choose the account it spends from."
        else -> null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.AddCard, null) },
        title = { Text("Add an account or card") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FieldLabel("What is this?")
                ShapePicker(shape) { shape = it; if (it != Shape.DEBIT) parent = null }
                Spacer(Modifier.height(14.dp))

                FieldLabel("Bank")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(Parser.knownBanks) { b ->
                        FilterChip(bankUp == b, { bank = b }, { Text(b) })
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    bank, { bank = it },
                    label = { Text("Bank name") },
                    supportingText = { Text("Any other bank works too. Type its short name.") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )

                if (shape != Shape.WALLET) {
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        last4, { last4 = it.filter { c -> c.isDigit() }.take(4) },
                        label = { Text("Last 4 digits") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                }

                if (shape == Shape.DEBIT) {
                    Spacer(Modifier.height(12.dp))
                    FieldLabel("Which account does it spend from?")
                    if (parents.isEmpty()) {
                        Text(
                            "You have no bank account yet. Add that first.",
                            style = MaterialTheme.typography.bodySmall,
                            color = moneyColors.caution
                        )
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(parents, key = { it.id }) { o ->
                                FilterChip(parent == o.id, { parent = o.id }, { Text(o.name) })
                            }
                        }
                    }
                }

                if (shape == Shape.CREDIT) {
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        limit, { limit = it },
                        label = { Text("Credit limit (optional)") },
                        prefix = { Text("₹") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    name, { name = it },
                    label = { Text("Name (optional)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )

                if (problem != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        problem,
                        style = MaterialTheme.typography.bodySmall,
                        color = moneyColors.negative
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = problem == null,
                onClick = {
                    AddArgs(
                        bank = bankUp,
                        last4 = digits,
                        type = when (shape) {
                            Shape.CREDIT -> TYPE_CARD
                            Shape.WALLET -> TYPE_FASTAG
                            else -> TYPE_BANK
                        },
                        name = name,
                        creditLimit = if (shape == Shape.CREDIT)
                            limit.replace(",", "").toDoubleOrNull() else null,
                        linkedTo = if (shape == Shape.DEBIT) parent else null
                    ).onAdd()
                    onDismiss()
                }
            ) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** What the add dialog collected. */
data class AddArgs(
    val bank: String,
    val last4: String,
    val type: String,
    val name: String,
    val creditLimit: Double?,
    val linkedTo: String?
)
