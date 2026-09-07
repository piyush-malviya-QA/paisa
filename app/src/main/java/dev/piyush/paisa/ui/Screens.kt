package dev.piyush.paisa.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.piyush.paisa.data.*
import java.text.SimpleDateFormat
import java.util.*

private val fmtDate = SimpleDateFormat("dd MMM yy, HH:mm", Locale.getDefault())
private val fmtDay = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())

fun money(v: Double?): String {
    if (v == null) return "--"
    val neg = v < 0
    val s = String.format(Locale.ENGLISH, "%,.2f", kotlin.math.abs(v))
    return (if (neg) "-Rs " else "Rs ") + s
}

private val GREEN = Color(0xFF1B7F4B)
private val RED = Color(0xFFB3261E)
private val AMBER = Color(0xFF8A6100)

// ------------------------------------------------------------------ shared bits
@Composable
fun Tile(title: String, value: String, sub: String? = null, tint: Color? = null) {
    Card(Modifier.padding(4.dp)) {
        Column(Modifier.padding(14.dp)) {
            Text(title, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Text(value, fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                color = tint ?: MaterialTheme.colorScheme.onSurface)
            if (sub != null) {
                Spacer(Modifier.height(2.dp))
                Text(sub, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun StatusChip(s: BalStatus, anchorTs: Long?) {
    val (label, color) = when (s) {
        BalStatus.CONFIRMED -> "Confirmed" to GREEN
        BalStatus.ESTIMATED -> "Estimated" to AMBER
        BalStatus.NEEDS_BALANCE -> "Needs balance" to RED
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.background(color.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp)
        ) { Text(label, fontSize = 10.sp, color = color, fontWeight = FontWeight.Medium) }
        if (s == BalStatus.ESTIMATED && anchorTs != null) {
            Spacer(Modifier.width(6.dp))
            Text("since ${fmtDay.format(Date(anchorTs))}", fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ------------------------------------------------------------------ 1. Home
@Composable
fun HomeScreen(vm: Vm, ui: UiState, onGoReview: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize().padding(8.dp)) {
        item {
            Row(Modifier.fillMaxWidth()) {
                Box(Modifier.weight(1f)) {
                    Tile("In bank accounts", money(ui.totalInBanks),
                        if (ui.anyBankUnknown) "Some accounts need a balance" else "${ui.banks.size} accounts",
                        GREEN)
                }
                Box(Modifier.weight(1f)) {
                    Tile("Credit card owed", money(ui.totalCardOutstanding),
                        "${ui.cards.size} cards", RED)
                }
            }
            Row(Modifier.fillMaxWidth()) {
                Box(Modifier.weight(1f)) {
                    Tile("Transactions this month", ui.txnCountThisMonth.toString())
                }
                Box(Modifier.weight(1f)) {
                    Tile("Spent this month", money(ui.spentThisMonth))
                }
            }
        }
        if (ui.reviewCount > 0) {
            item {
                Card(Modifier.fillMaxWidth().padding(4.dp).clickable { onGoReview() },
                    colors = CardDefaults.cardColors(containerColor = AMBER.copy(alpha = 0.10f))) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.HelpOutline, null, tint = AMBER)
                        Spacer(Modifier.width(10.dp))
                        Text("${ui.reviewCount} messages need review", color = AMBER)
                    }
                }
            }
        }
        item { SectionTitle("Accounts") }
        items(ui.banks + ui.wallets) { AccountCard(it, vm, compact = true) }
        if (ui.cards.isNotEmpty()) item { SectionTitle("Credit cards") }
        items(ui.cards) { AccountCard(it, vm, compact = true) }
        item { Spacer(Modifier.height(60.dp)) }
    }
}

@Composable
fun SectionTitle(t: String) {
    Text(t, Modifier.padding(start = 8.dp, top = 14.dp, bottom = 4.dp),
        fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

// ------------------------------------------------------------------ 2. Accounts
@Composable
fun AccountsScreen(vm: Vm, ui: UiState) {
    LazyColumn(Modifier.fillMaxSize().padding(8.dp)) {
        item { SectionTitle("Bank accounts") }
        items(ui.banks) { AccountCard(it, vm) }
        if (ui.cards.isNotEmpty()) item { SectionTitle("Credit cards") }
        items(ui.cards) { AccountCard(it, vm) }
        if (ui.wallets.isNotEmpty()) item { SectionTitle("Wallets") }
        items(ui.wallets) { AccountCard(it, vm) }
        item { Spacer(Modifier.height(60.dp)) }
    }
}

@Composable
fun AccountCard(row: AccountRow, vm: Vm, compact: Boolean = false) {
    val a = row.account; val s = row.snap
    var askBalance by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    val isCard = a.type == TYPE_CARD

    Card(Modifier.fillMaxWidth().padding(4.dp).clickable { expanded = !expanded }) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(a.name, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(3.dp))
                    StatusChip(s.status, s.anchorTs)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(money(s.balance), fontSize = 18.sp, fontWeight = FontWeight.Bold,
                        color = if (isCard) RED else GREEN)
                    Text(if (isCard) "outstanding" else "balance", fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (s.status == BalStatus.NEEDS_BALANCE) {
                Spacer(Modifier.height(8.dp))
                Text(
                    if (isCard) "This card never states a balance. Set the credit limit in Setup, or type what you owe now."
                    else "No bank SMS stated a balance for this account. Type the balance you see in your bank app.",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                Row {
                    Button(onClick = { vm.askBalance(a, byCall = true) }) { Text("Ask bank") }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = { askBalance = true }) { Text("Type it") }
                }
            }
            if (expanded) {
                Spacer(Modifier.height(10.dp)); HorizontalDivider(); Spacer(Modifier.height(8.dp))
                InfoLine("Transactions counted", s.txnCount.toString())
                if (isCard) {
                    InfoLine("Spent this cycle", money(s.spentThisPeriod))
                    if (s.availableLimit != null) InfoLine("Bank stated available limit", money(s.availableLimit))
                    if (a.creditLimit != null) InfoLine("Credit limit", money(a.creditLimit))
                } else {
                    InfoLine("Money out (all time)", money(s.spentThisPeriod))
                }
                if (s.anchorTs != null)
                    InfoLine("Balance last confirmed", fmtDate.format(Date(s.anchorTs)))
                if (s.drifts.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text("Unrecorded activity found: ${s.drifts.size} times", fontSize = 12.sp,
                        color = AMBER, fontWeight = FontWeight.Medium)
                    s.drifts.takeLast(3).forEach {
                        Text("  ${fmtDay.format(Date(it.ts))}   ${money(it.amount)}",
                            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("This means an SMS never arrived, or you used cash.", fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(10.dp))
                Text("Get the balance from the bank", fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                Row {
                    Button(onClick = { vm.askBalance(a, byCall = true) }) { Text("Missed call") }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = { vm.askBalance(a, byCall = false) }) { Text("SMS") }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = { askBalance = true }) { Text("Type it") }
                }
                Text("A missed call is free at every bank. The reply lands here on its own.",
                    fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    if (askBalance) {
        var v by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { askBalance = false },
            title = { Text(if (isCard) "What do you owe on ${a.name}?" else "Balance in ${a.name}") },
            text = {
                Column {
                    Text("Open your bank app and type the number you see now.", fontSize = 13.sp)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(v, { v = it }, label = { Text("Amount in rupees") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true)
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
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(k, Modifier.weight(1f), fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(v, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

// ------------------------------------------------------------------ 3. Transactions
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

    Column(Modifier.fillMaxSize()) {
        LazyRowChips(ui, filter) { filter = it }
        HorizontalDivider()
        if (list.isEmpty()) {
            Box(Modifier.fillMaxSize(), Alignment.Center) {
                Text("No transactions yet. Run a scan in Setup.", fontSize = 13.sp)
            }
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(list) { t ->
                val minus = t.kind == "DEBIT" || t.kind == "CARD_SPEND"
                ListItem(
                    headlineContent = {
                        Text(t.party ?: t.kind.lowercase().replace('_', ' '),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    supportingContent = {
                        Text("${names[t.accountId] ?: "unknown"}  .  ${fmtDate.format(Date(t.ts))}",
                            fontSize = 11.sp)
                    },
                    trailingContent = {
                        Text((if (minus) "- " else "+ ") + money(t.amount).removePrefix("Rs "),
                            color = if (minus) RED else GREEN, fontWeight = FontWeight.SemiBold)
                    }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            }
            item { Spacer(Modifier.height(60.dp)) }
        }
    }
}

@Composable
fun LazyRowChips(ui: UiState, sel: String?, onSel: (String?) -> Unit) {
    val visible = ui.allAccounts.filter { it.linkedTo == null }
    androidx.compose.foundation.lazy.LazyRow(Modifier.fillMaxWidth().padding(6.dp)) {
        item {
            FilterChip(sel == null, { onSel(null) }, { Text("All") })
            Spacer(Modifier.width(6.dp))
        }
        items(visible) { a ->
            FilterChip(sel == a.id, { onSel(a.id) }, { Text(a.name, fontSize = 12.sp) })
            Spacer(Modifier.width(6.dp))
        }
    }
}

// ------------------------------------------------------------------ 4. Review
@Composable
fun ReviewScreen(vm: Vm, ui: UiState) {
    val list by vm.reviewList.collectAsState()
    if (list.isEmpty()) {
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.CheckCircle, null, tint = GREEN, modifier = Modifier.size(48.dp))
                Spacer(Modifier.height(8.dp))
                Text("Nothing to review.")
            }
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize().padding(8.dp)) {
        item {
            Text("The parser was not sure about these messages. Fix one and the app remembers it.",
                fontSize = 12.sp, modifier = Modifier.padding(6.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(list) { t -> ReviewCard(t, vm, ui) }
        item { Spacer(Modifier.height(60.dp)) }
    }
}

@Composable
fun ReviewCard(t: Txn, vm: Vm, ui: UiState) {
    var acc by remember { mutableStateOf(t.accountId ?: ui.allAccounts.firstOrNull()?.id) }
    var kind by remember { mutableStateOf(if (t.kind == "UNKNOWN") "DEBIT" else t.kind) }
    var amt by remember { mutableStateOf(t.amount?.let { String.format(Locale.ENGLISH, "%.2f", it) } ?: "") }
    var open by remember { mutableStateOf(false) }
    val kinds = listOf("DEBIT", "CREDIT", "CARD_SPEND", "CARD_PAYMENT", "CARD_REFUND")

    Card(Modifier.fillMaxWidth().padding(4.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text("${t.sender}  .  ${fmtDate.format(Date(t.ts))}", fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            Text(t.body, fontSize = 12.sp, maxLines = if (open) 20 else 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable { open = !open })
            Spacer(Modifier.height(10.dp))

            Text("Account", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            androidx.compose.foundation.lazy.LazyRow {
                items(ui.allAccounts.filter { it.linkedTo == null }) { a ->
                    FilterChip(acc == a.id, { acc = a.id }, { Text(a.name, fontSize = 11.sp) })
                    Spacer(Modifier.width(4.dp))
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("Type", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            androidx.compose.foundation.lazy.LazyRow {
                items(kinds) { k ->
                    FilterChip(kind == k, { kind = k },
                        { Text(k.lowercase().replace('_', ' '), fontSize = 11.sp) })
                    Spacer(Modifier.width(4.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(amt, { amt = it }, label = { Text("Amount") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Row {
                Button(
                    enabled = acc != null && amt.toDoubleOrNull() != null,
                    onClick = { vm.resolve(t, acc!!, kind, amt.toDouble()) }
                ) { Text("Save") }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { vm.ignore(t) }) { Text("Not a transaction") }
            }
        }
    }
}

// ------------------------------------------------------------------ 5. Setup
@Composable
fun SetupScreen(vm: Vm, ui: UiState, onScan: () -> Unit) {
    val scanning by vm.scanning.collectAsState()
    val cmds by vm.commands.collectAsState()
    val logs by vm.logs.collectAsState()
    LazyColumn(Modifier.fillMaxSize().padding(8.dp)) {
        item {
            Card(Modifier.fillMaxWidth().padding(4.dp)) {
                Column(Modifier.padding(14.dp)) {
                    Text("Find my accounts", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text("The app reads your inbox once, only to learn which accounts and cards you have. " +
                            "It stores no old transaction. Tracking starts from the newest message.",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(10.dp))
                    Row {
                        Button(onClick = onScan, enabled = !scanning) {
                            Text(if (scanning) "Reading..." else "Find my accounts")
                        }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = { vm.clearTransactions() }, enabled = !scanning) {
                            Text("Clear activity")
                        }
                    }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth().padding(4.dp)) {
                Column(Modifier.padding(14.dp)) {
                    Text("Refresh all balances", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text("Asks every bank for the current balance. The replies arrive as SMS " +
                            "and the app reads them on its own.",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(10.dp))
                    Row {
                        Button(onClick = { vm.askAllBalances(byCall = true) }) { Text("Missed call, free") }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = { vm.askAllBalances(byCall = false) }) { Text("By SMS") }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("Use the missed call. It is free and it needs no registration. " +
                            "SMS banking works only if you registered for it at an ATM or in net banking.",
                        fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item { SectionTitle("Balance enquiry codes") }
        item {
            Text("Banks change these codes without notice. If a bank does not reply, correct " +
                    "the code here. Use {last4} where the bank wants your account digits.",
                fontSize = 11.sp, modifier = Modifier.padding(horizontal = 8.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item {
            Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                OutlinedButton(onClick = { vm.resetCodes() }) { Text("Reset codes to latest") }
            }
        }
        items(cmds) { c -> CommandRow(c, vm) }
        item { SectionTitle("Bank messages received") }
        item {
            Card(Modifier.fillMaxWidth().padding(4.dp)) {
                Column(Modifier.padding(14.dp)) {
                    Text("Every message from a bank is listed below with what the app did " +
                            "with it. If something did not get counted, the reason is here.",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(10.dp))
                    Row {
                        Button(onClick = { vm.shareLog() }) { Text("Share diagnostics") }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = { vm.clearLog() }) { Text("Clear log") }
                    }
                }
            }
        }
        items(logs) { l -> LogRow(l) }
        item { SectionTitle("Your accounts") }
        items(ui.allAccounts) { a -> SetupRow(a, vm, ui) }
        item { Spacer(Modifier.height(60.dp)) }
    }
}

@Composable
fun SetupRow(a: Account, vm: Vm, ui: UiState) {
    var name by remember(a.id) { mutableStateOf(a.name) }
    var limit by remember(a.id) { mutableStateOf(a.creditLimit?.toString() ?: "") }
    var open by remember { mutableStateOf(false) }

    Card(Modifier.fillMaxWidth().padding(4.dp)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable { open = !open }) {
                Column(Modifier.weight(1f)) {
                    Text(a.name, fontWeight = FontWeight.Medium)
                    val merged = ui.allAccounts.firstOrNull { it.id == a.linkedTo }?.name
                    Text(
                        buildString {
                            append("${a.bank}  .  ends ${a.last4}  .  ${a.type.lowercase()}")
                            if (merged != null) append("  .  counted inside $merged")
                            if (a.hidden) append("  .  hidden")
                        },
                        fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
            }
            if (open) {
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(name, { name = it }, label = { Text("Name") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                Text("What is this?", fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row {
                    listOf(TYPE_BANK to "Bank account", TYPE_CARD to "Credit card",
                        TYPE_FASTAG to "Wallet").forEach { (t, label) ->
                        FilterChip(a.type == t, { vm.setType(a, t) }, { Text(label, fontSize = 11.sp) })
                        Spacer(Modifier.width(4.dp))
                    }
                }
                if (a.type == TYPE_CARD) {
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(limit, { limit = it },
                        label = { Text("Credit limit") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text("With the limit set, the app reads what you owe straight from the bank SMS.",
                        fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (a.type == TYPE_BANK) {
                    Spacer(Modifier.height(8.dp))
                    Text("Is this a debit card of another account?", fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    androidx.compose.foundation.lazy.LazyRow {
                        item {
                            FilterChip(a.linkedTo == null, { vm.setLink(a, null) },
                                { Text("No, own account", fontSize = 11.sp) })
                            Spacer(Modifier.width(4.dp))
                        }
                        items(ui.allAccounts.filter { it.id != a.id && it.type == TYPE_BANK }) { o ->
                            FilterChip(a.linkedTo == o.id, { vm.setLink(a, o.id) },
                                { Text("Part of ${o.name}", fontSize = 11.sp) })
                            Spacer(Modifier.width(4.dp))
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(a.hidden, { vm.setHidden(a, it) })
                    Text("Hide this account. It is not mine.", fontSize = 12.sp)
                }
                Spacer(Modifier.height(6.dp))
                Button(onClick = {
                    vm.rename(a, name)
                    if (a.type == TYPE_CARD) vm.setLimit(a, limit.replace(",", "").toDoubleOrNull())
                }) { Text("Save") }
            }
        }
    }
}


@Composable
fun CommandRow(c: BankCommand, vm: Vm) {
    var to by remember(c.bank) { mutableStateOf(c.smsTo) }
    var body by remember(c.bank) { mutableStateOf(c.smsBody) }
    var call by remember(c.bank) { mutableStateOf(c.callNumber) }
    var open by remember { mutableStateOf(false) }

    Card(Modifier.fillMaxWidth().padding(4.dp)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable { open = !open }) {
                Column(Modifier.weight(1f)) {
                    Text(c.bank, fontWeight = FontWeight.Medium)
                    Text("SMS ${c.smsBody} to ${c.smsTo}   .   call ${c.callNumber}",
                        fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
            }
            if (open) {
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(body, { body = it }, label = { Text("Message to send") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(to, { to = it }, label = { Text("Send to number") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(call, { call = it }, label = { Text("Missed call number") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Button(onClick = {
                    vm.saveCommand(c.copy(smsTo = to.trim(), smsBody = body.trim(),
                        callNumber = call.trim()))
                }) { Text("Save") }
            }
        }
    }
}


@Composable
fun LogRow(l: RawLog) {
    var open by remember { mutableStateOf(false) }
    val good = l.outcome.startsWith("saved") || l.outcome.startsWith("balance")
    Card(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp)
        .clickable { open = !open }) {
        Column(Modifier.padding(10.dp)) {
            Row {
                Text("${l.sender}  .  ${fmtDate.format(Date(l.ts))}", fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(2.dp))
            Text(l.outcome, fontSize = 11.sp, fontWeight = FontWeight.Medium,
                color = if (good) GREEN else AMBER)
            Spacer(Modifier.height(3.dp))
            Text(l.body, fontSize = 11.sp, maxLines = if (open) 20 else 2,
                overflow = TextOverflow.Ellipsis)
        }
    }
}
