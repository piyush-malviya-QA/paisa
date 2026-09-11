package dev.piyush.paisa.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.piyush.paisa.BalancePermRequest
import dev.piyush.paisa.data.*
import dev.piyush.paisa.security.AppLock

@Composable
fun SetupScreen(
    vm: Vm,
    ui: UiState,
    balancePerms: BalancePermRequest,
    onOpenAccounts: () -> Unit,
    onOpenMessageLog: () -> Unit,
    onScan: () -> Unit
) {
    val scanning by vm.scanning.collectAsState()
    val cmds by vm.commands.collectAsState()
    val logCount by vm.logs.collectAsState()
    var changePinOpen by remember { mutableStateOf(false) }
    var confirmClearTxns by remember { mutableStateOf(false) }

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
            EntryPointRow(
                icon = Icons.Default.AccountBalance,
                title = "Manage accounts",
                subtitle = "${ui.allAccounts.size} accounts and cards",
                onClick = onOpenAccounts
            )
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
            EntryPointRow(
                icon = Icons.Default.Description,
                title = "Message log",
                subtitle = "${logCount.size} messages",
                onClick = onOpenMessageLog
            )
        }

        item { Spacer(Modifier.height(72.dp)) }
    }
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
fun ConfirmDialog(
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
fun ActionCard(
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

/** A tappable row that opens a dedicated screen, with a count/summary and a chevron. */
@Composable
private fun EntryPointRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Surface(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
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
                Icons.Default.KeyboardArrowRight, null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun ExpanderHeader(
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
 * One bank's balance enquiry code. Read only until Edit is tapped, for the same
 * reason as the account row on the Manage accounts screen: a code that looks
 * typed in but was never saved is worse than one that plainly cannot be typed
 * at all.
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
