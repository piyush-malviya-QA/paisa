package dev.piyush.paisa.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.piyush.paisa.data.Learned

/**
 * Every "this is not a transaction" the user has taught the app, and a way back
 * out of each one. Without this screen the learning would be one-way: a rule
 * learned from a mistap would quietly swallow real transactions forever.
 *
 * The rule's signature is shown as its own example. It is the message with the
 * numbers masked out, which stays perfectly readable - there is no need to keep
 * a copy of the original body alongside it.
 */
@Composable
fun IgnoredScreen(vm: Vm) {
    val rules by vm.ignoreRules.collectAsState()
    var confirmDelete by remember { mutableStateOf<Learned?>(null) }

    confirmDelete?.let { rule ->
        ConfirmDialog(
            title = "Count these messages again?",
            body = "Messages like this one from ${rule.senderTag} will be read as " +
                    "transactions again, and anything this rule hid comes back.",
            confirmText = "Remove rule",
            onDismiss = { confirmDelete = null },
            onConfirm = { confirmDelete = null; vm.deleteIgnoreRule(rule) }
        )
    }

    if (rules.isEmpty()) {
        EmptyState(
            Icons.Default.Block,
            "Nothing ignored yet",
            "When you mark a message as not a transaction, the kind of message it " +
                    "was shows up here."
        )
        return
    }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Text(
                "Messages matching these are skipped. The numbers are masked out, " +
                        "so one rule covers every copy of the same notice.",
                Modifier.padding(horizontal = gutter, vertical = 12.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        items(rules, key = { it.id }) { rule ->
            IgnoreRuleRow(rule) { confirmDelete = rule }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        item { Spacer(Modifier.height(72.dp)) }
    }
}

@Composable
private fun IgnoreRuleRow(rule: Learned, onDelete: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = gutter, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                rule.senderTag,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    rule.signature,
                    Modifier.padding(10.dp),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
            Icon(
                Icons.Default.DeleteOutline,
                "Stop ignoring messages like this",
                tint = MaterialTheme.colorScheme.error
            )
        }
    }
}
