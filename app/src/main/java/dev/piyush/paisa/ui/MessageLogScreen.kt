package dev.piyush.paisa.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.piyush.paisa.data.RawLog
import java.util.Date

/**
 * Every message Paisa received from a bank, and what it did with it, split out
 * of Setup so the log's growing list doesn't push everything below it down the
 * screen.
 */
@Composable
fun MessageLogScreen(vm: Vm) {
    val logs by vm.logs.collectAsState()
    var shareOpen by remember { mutableStateOf(false) }
    var confirmClearLog by remember { mutableStateOf(false) }
    var manualOpen by remember { mutableStateOf(false) }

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

    val listScroll = rememberLazyListState()
    LazyColumn(
        Modifier.fillMaxSize().fadingEdges(listScroll),
        state = listScroll,
        contentPadding = PaddingValues(horizontal = gutter, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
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

@Composable
fun LogRow(l: RawLog) {
    val m = moneyColors
    var open by remember { mutableStateOf(false) }
    val good = l.outcome.startsWith("saved") || l.outcome.startsWith("balance")
    val tint = if (good) m.positive else m.caution
    Surface(
        Modifier
            .fillMaxWidth()
            .clickable { open = !open }
            .semantics { stateDescription = if (open) "Expanded" else "Collapsed" },
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(Modifier.padding(12.dp)) {
            Box(
                Modifier.padding(top = 5.dp).size(8.dp).clip(CircleShape).background(tint)
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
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
            // A visible cue that the row expands — it used to be discoverable only by
            // accident.
            Icon(
                Icons.Default.ExpandMore, null,
                Modifier
                    .padding(start = 6.dp, top = 3.dp)
                    .size(16.dp)
                    .rotate(if (open) 180f else 0f),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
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
    val bodyFocus = remember { FocusRequester() }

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
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { bodyFocus.requestFocus() }),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    body, { body = it },
                    label = { Text("Message text") },
                    minLines = 3, maxLines = 6,
                    modifier = Modifier.fillMaxWidth().focusRequester(bodyFocus)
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
