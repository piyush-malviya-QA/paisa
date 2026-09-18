package dev.piyush.paisa.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.piyush.paisa.data.*
import dev.piyush.paisa.parse.BankSenders

/**
 * Account management, split out of Setup so that screen doesn't have to scroll
 * through every account just to reach Security or the balance codes below it.
 */
@Composable
fun ManageAccountsScreen(vm: Vm, ui: UiState) {
    var addOpen by remember { mutableStateOf(false) }

    if (addOpen) {
        AddAccountDialog(ui, onDismiss = { addOpen = false }) {
            vm.addAccount(bank, last4, type, name, creditLimit, linkedTo)
        }
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = gutter, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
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
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { draft = AccountDraft.of(a) },
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
                            ) {
                                Icon(Icons.Default.Edit, null, Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Edit")
                            }
                            OutlinedButton(
                                onClick = { confirmDelete = true },
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = moneyColors.negative
                                ),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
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
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                enabled = problem == null,
                                onClick = {
                                    vm.saveAccount(
                                        a, d.name, d.type, d.linkedTo, d.creditLimit, d.hidden
                                    )
                                    draft = null
                                },
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
                            ) {
                                Icon(Icons.Default.Check, null, Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Save")
                            }
                            OutlinedButton(
                                onClick = { draft = null },
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
                            ) { Text("Cancel") }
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
            val parentScroll = rememberLazyListState()
            LazyRow(
                Modifier.fadingEdges(parentScroll, horizontal = true),
                state = parentScroll,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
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
    // The label is part of the control, not a Text sitting next to one: tapping the words
    // ticks the box, and a screen reader reads it as a single checkbox with its name.
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(
                value = d.hidden,
                role = Role.Checkbox,
                onValueChange = { onChange(d.copy(hidden = it)) }
            )
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(d.hidden, onCheckedChange = null)
        Text("Hide this account. It is not mine.", style = MaterialTheme.typography.bodyMedium)
    }
}

// ------------------------------------------------------------------ account shape

@Composable
fun ShapePicker(selected: Shape, onPick: (Shape) -> Unit) {
    val shapeScroll = rememberLazyListState()
    LazyRow(
        Modifier.fadingEdges(shapeScroll, horizontal = true),
        state = shapeScroll,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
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
            val formScroll = rememberScrollState()
            Column(
                Modifier
                    .heightIn(max = 380.dp)
                    .verticalScroll(formScroll)
                    .fadingEdges(formScroll)
            ) {
                FieldLabel("What is this?")
                ShapePicker(shape) { shape = it; if (it != Shape.DEBIT) parent = null }
                Spacer(Modifier.height(14.dp))

                FieldLabel("Bank")
                val bankScroll = rememberLazyListState()
                LazyRow(
                    Modifier.fadingEdges(bankScroll, horizontal = true),
                    state = bankScroll,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(BankSenders.knownBanks) { b ->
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
                        val addParentScroll = rememberLazyListState()
                        LazyRow(
                            Modifier.fadingEdges(addParentScroll, horizontal = true),
                            state = addParentScroll,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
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
