package dev.piyush.paisa.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import dev.piyush.paisa.data.Category

/** Add, rename and delete the categories transactions can be put in. */
@Composable
fun CategoriesScreen(vm: Vm, ui: UiState) {
    var adding by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Category?>(null) }
    var deleting by remember { mutableStateOf<Category?>(null) }

    if (adding) {
        NameDialog("New category", "", "Add", onDismiss = { adding = false }) {
            adding = false; vm.addCategory(it)
        }
    }
    renaming?.let { c ->
        NameDialog("Rename category", c.name, "Save", onDismiss = { renaming = null }) {
            renaming = null; vm.renameCategory(c, it)
        }
    }
    deleting?.let { c ->
        // How much a delete touches, read before asking, so the question is honest.
        var usage by remember(c) { mutableStateOf<Pair<Int, Int>?>(null) }
        LaunchedEffect(c) { usage = vm.categoryUsage(c.id) }
        val (rules, rows) = usage ?: (0 to 0)
        val parts = listOfNotNull(
            rules.takeIf { it > 0 }?.let { if (it == 1) "1 payee" else "$it payees" },
            rows.takeIf { it > 0 }?.let { if (it == 1) "1 single transaction" else "$it single transactions" }
        )
        ConfirmDialog(
            title = "Delete \"${c.name}\"?",
            body = if (parts.isEmpty()) "Nothing is in this category yet."
            // A single row loses its own choice and falls back to its payee's rule,
            // if it has one, so "uncategorised" would not always be true.
            else "${parts.joinToString(" and ")} will lose this category. " +
                    "No transaction is deleted.",
            confirmText = "Delete",
            onDismiss = { deleting = null },
            onConfirm = { deleting = null; vm.deleteCategory(c) }
        )
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
        item {
            Text(
                "Put a spend in a category from Activity: long-press it, then Set category. " +
                        "A category set for a payee covers their past and future payments.",
                Modifier.padding(horizontal = gutter, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        items(ui.categories, key = { it.id }) { c ->
            ListItem(
                headlineContent = { Text(c.name) },
                leadingContent = { Icon(categoryIcon(c.icon), null) },
                trailingContent = {
                    Row {
                        IconButton(onClick = { renaming = c }) { Icon(Icons.Default.Edit, "Rename ${c.name}") }
                        IconButton(onClick = { deleting = c }) { Icon(Icons.Default.Delete, "Delete ${c.name}") }
                    }
                }
            )
        }
        item {
            TextButton(
                onClick = { adding = true },
                modifier = Modifier.padding(horizontal = 8.dp)
            ) {
                Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Add a category")
            }
        }
        item { Spacer(Modifier.height(72.dp)) }
    }
}

@Composable
private fun NameDialog(
    title: String,
    initial: String,
    confirm: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var text by remember { mutableStateOf(initial) }
    val ok = text.isNotBlank()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(30) },
                label = { Text("Name") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { if (ok) onSave(text) }),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = { Button(onClick = { onSave(text) }, enabled = ok) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
