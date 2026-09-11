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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import dev.piyush.paisa.BalancePermRequest
import dev.piyush.paisa.data.*
import dev.piyush.paisa.parse.Parser
import dev.piyush.paisa.security.AppLock
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun SetupScreen(vm: Vm, ui: UiState, balancePerms: BalancePermRequest, onScan: () -> Unit) {
    val scanning by vm.scanning.collectAsState()
    val cmds by vm.commands.collectAsState()
    val logs by vm.logs.collectAsState()
    var addOpen by remember { mutableStateOf(false) }
    var shareOpen by remember { mutableStateOf(false) }
    var changePinOpen by remember { mutableStateOf(false) }
    var confirmClearTxns by remember { mutableStateOf(false) }
    var confirmClearLog by remember { mutableStateOf(false) }
    var manualOpen by remember { mutableStateOf(false) }

    if (changePinOpen) {
        ChangePin(onFinished = { changePinOpen = false })
        return
    }

    if (confirmClearTxns) {
        ConfirmDialog(
            title = "Clear all recorded activity?",
            body = "Every transaction Paisa has recorded is removed. Your accounts, " +
                    "names and card limits stay. New messages are tracked again from now. " +
                    "This cannot be undone.",
            confirmText = "Clear activity",
            onDismiss = { confirmClearTxns = false },
            onConfirm = { confirmClearTxns = false; vm.clearTransactions() }
        )
    }

    if (confirmClearLog) {
        ConfirmDialog(
            title = "Clear the message log?",
            body = "The list of bank messages and what Paisa did with each one is " +
                    "removed. Your accounts and recorded activity are not touched.",
            confirmText = "Clear log",
            onDismiss = { confirmClearLog = false },
            onConfirm = { confirmClearLog = false; vm.clearLog() }
        )
    }

    if (addOpen) {
        AddAccountDialog(ui, onDismiss = { addOpen = false }) {
            vm.addAccount(bank, last4, type, name, creditLimit, linkedTo)
        }
    }

    if (manualOpen) {
        ManualSmsDialog(
            onDismiss = { manualOpen = false },
            onSubmit = { sender, body -> manualOpen = false; vm.ingestManual(sender, body) }
        )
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
                    OutlinedButton(onClick = { confirmClearTxns = true }, enabled = !scanning) {
                        Text("Clear activity")
                    }
                }
            }
        }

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
                    Button(onClick = {
                        balancePerms(true) { vm.askAllBalances(byCall = true) }
                    }) {
                        Text("Missed call, free")
                    }
                    OutlinedButton(onClick = {
                        balancePerms(false) { vm.askAllBalances(byCall = false) }
                    }) { Text("By SMS") }
                }
            }
        }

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
        item { RelockGraceChooser() }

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
                    OutlinedButton(onClick = { confirmClearLog = true }) { Text("Clear log") }
                }
            }
        }
        item {
            OutlinedButton(onClick = { manualOpen = true }) {
                Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add a message by hand")
            }
        }
        items(logs, key = { it.id }) { l -> LogRow(l) }

        item { Spacer(Modifier.height(72.dp)) }
    }
}

/**
 * Lets a bank message that never reached the app - the phone was off, the app
 * wasn't the default SMS app in time - be typed or pasted in and parsed exactly
 * like one that just arrived.
 */
@Composable
private fun ManualSmsDialog(onDismiss: () -> Unit, onSubmit: (sender: String, body: String) -> Unit) {
    var sender by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Edit, null) },
        title = { Text("Add a message by hand") },
        text = {
            Column {
                Text(
                    "Paste the sender and the full text of a bank SMS Paisa missed. " +
                            "It is saved with today's date and time.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    sender, { sender = it },
                    label = { Text("Sender, e.g. JD-HDFCBK-S") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    body, { body = it },
                    label = { Text("Message text") },
                    minLines = 3, maxLines = 6, modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = sender.isNotBlank() && body.isNotBlank(),
                onClick = { onSubmit(sender.trim(), body.trim()) }
            ) { Text("Parse and save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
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

/**
 * How long Paisa may sit in the background before it locks again. Immediate is
 * the safe default; the other choices trade a short exposure window for not
 * re-authenticating every time the user flips to another app and back.
 */
@Composable
private fun RelockGraceChooser() {
    val ctx = LocalContext.current
    var chosen by remember { mutableStateOf(AppLock.relockGraceMs(ctx)) }

    fun label(ms: Long): String = when (ms) {
        0L -> "Immediately"
        else -> "After ${ms / 1000}s"
    }

    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("Lock when I leave the app", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            Text(
                "A delay means flipping to another app and straight back does not ask " +
                        "for your PIN again. It is also a short window in which someone " +
                        "holding the phone could reopen Paisa without it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppLock.RELOCK_GRACE_CHOICES.forEach { ms ->
                    FilterChip(
                        selected = chosen == ms,
                        onClick = { chosen = ms; AppLock.setRelockGrace(ctx, ms) },
                        label = { Text(label(ms)) }
                    )
                }
            }
        }
    }
}

/** A yes/no gate in front of an action that throws data away for good. */
@Composable
private fun ConfirmDialog(
    title: String,
    body: String,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.DeleteOutline, null) },
        title = { Text(title) },
        text = { Text(body, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) { Text(confirmText) }
        },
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

/**
 * One account in Setup.
 *
 * Every box in this row used to be live. Some controls wrote to the database on
 * a tap while others waited for Save, Save gave no sign that anything had
 * happened, and there was nothing on screen to tell a typed edit apart from a
 * saved one.
 *
 * The row is now read only until Edit is tapped. Edit takes a copy of the stored
 * account, every control changes only that copy, and Save writes it in one go
 * and puts the row back to read only. Cancel throws the copy away.
 */
@Composable
fun SetupRow(a: Account, vm: Vm, ui: UiState) {
    var open by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    // The edit in progress. Null means the row is read only. It is filled from
    // the stored account at the moment Edit is tapped, so a change made anywhere
    // else is never undone by a buffer left over from an earlier visit.
    var draft by remember(a.id) { mutableStateOf<AccountDraft?>(null) }

    val merged = ui.allAccounts.firstOrNull { it.id == a.linkedTo }?.name
    val parents = ui.allAccounts.filter {
        it.id != a.id && it.type == TYPE_BANK && it.linkedTo == null
    }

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
                    val d = draft
                    if (d == null) {
                        AccountFacts(a, merged)
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { draft = AccountDraft.of(a) }) {
                                Icon(Icons.Default.Edit, null, Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Edit")
                            }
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
                    } else {
                        AccountEditor(d, parents) { draft = it }
                        Spacer(Modifier.height(16.dp))
                        val problem = d.problem(parents.isNotEmpty())
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                enabled = problem == null,
                                onClick = {
                                    vm.saveAccount(
                                        a, d.name, d.type, d.linkedTo, d.creditLimit, d.hidden
                                    )
                                    draft = null
                                }
                            ) {
                                Icon(Icons.Default.Check, null, Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Save")
                            }
                            OutlinedButton(onClick = { draft = null }) { Text("Cancel") }
                        }
                        if (problem != null) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                problem,
                                style = MaterialTheme.typography.bodySmall,
                                color = moneyColors.caution
                            )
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

/** The account as it is stored. Read only, and what Save puts back. */
@Composable
private fun AccountFacts(a: Account, parentName: String?) {
    val shape = shapeOf(a)
    InfoLine("Name", a.name)
    InfoLine("What it is", shapeLabel(shape))
    InfoLine("Bank", a.bank)
    InfoLine("Ends with", a.last4)
    if (shape == Shape.DEBIT) InfoLine("Spends from", parentName ?: "Not set")
    if (shape == Shape.CREDIT) {
        InfoLine("Credit limit", a.creditLimit?.let { money(it) } ?: "Not set")
    }
    InfoLine("Hidden", if (a.hidden) "Yes" else "No")
}

/** The same account while it is being changed. Nothing here touches the database. */
@Composable
private fun AccountEditor(
    d: AccountDraft,
    parents: List<Account>,
    onChange: (AccountDraft) -> Unit
) {
    OutlinedTextField(
        d.name, { onChange(d.copy(name = it)) },
        label = { Text("Name") },
        singleLine = true, modifier = Modifier.fillMaxWidth()
    )
    Spacer(Modifier.height(12.dp))
    FieldLabel("What is this?")
    ShapePicker(d.shape) { onChange(d.copy(shape = it)) }

    if (d.shape == Shape.CREDIT) {
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            d.limit, { onChange(d.copy(limit = it)) },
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

    if (d.shape == Shape.DEBIT) {
        Spacer(Modifier.height(12.dp))
        FieldLabel("Which account does it spend from?")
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
                        d.parent == o.id,
                        { onChange(d.copy(parent = o.id)) },
                        { Text(o.name) }
                    )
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
        Checkbox(d.hidden, { onChange(d.copy(hidden = it)) })
        Text("Hide this account. It is not mine.", style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * One bank's balance enquiry code. Read only until Edit is tapped, for the same
 * reason as [SetupRow]: a code that looks typed in but was never saved is worse
 * than one that plainly cannot be typed at all.
 */
@Composable
fun CommandRow(c: BankCommand, vm: Vm) {
    var open by remember { mutableStateOf(false) }
    var draft by remember(c.bank) { mutableStateOf<CommandDraft?>(null) }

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
                    val d = draft
                    if (d == null) {
                        InfoLine("Message to send", c.smsBody)
                        InfoLine("Send to number", c.smsTo)
                        InfoLine("Missed call number", c.callNumber)
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = { draft = CommandDraft.of(c) }) {
                            Icon(Icons.Default.Edit, null, Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Edit")
                        }
                    } else {
                        OutlinedTextField(
                            d.body, { draft = d.copy(body = it) },
                            label = { Text("Message to send") },
                            singleLine = true, modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            d.to, { draft = d.copy(to = it) },
                            label = { Text("Send to number") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            singleLine = true, modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            d.call, { draft = d.copy(call = it) },
                            label = { Text("Missed call number") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            singleLine = true, modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(16.dp))
                        val problem = d.problem
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                enabled = problem == null,
                                onClick = {
                                    vm.saveCommand(
                                        c.copy(
                                            smsTo = d.to.trim(),
                                            smsBody = d.body.trim(),
                                            callNumber = d.call.trim()
                                        )
                                    )
                                    draft = null
                                }
                            ) {
                                Icon(Icons.Default.Check, null, Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Save")
                            }
                            OutlinedButton(onClick = { draft = null }) { Text("Cancel") }
                        }
                        if (problem != null) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                problem,
                                style = MaterialTheme.typography.bodySmall,
                                color = moneyColors.caution
                            )
                        }
                    }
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
