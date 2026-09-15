package dev.piyush.paisa.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.piyush.paisa.NotifPermRequest
import dev.piyush.paisa.data.BUDGET_MONTHLY
import dev.piyush.paisa.data.BUDGET_WEEKLY
import dev.piyush.paisa.data.Budget

/**
 * A weekly and a monthly spending limit, each with how much of it is used so
 * far this period. Setting either above zero is what turns on the over-budget
 * notification — [notifPerms] asks for that permission the first time it is
 * needed, the same lazy-request pattern already used for balance enquiries.
 */
@Composable
fun BudgetScreen(vm: Vm, ui: UiState, notifPerms: NotifPermRequest) {
    val budgets by vm.budgets.collectAsState()
    val weekly = budgets.firstOrNull { it.period == BUDGET_WEEKLY }
    val monthly = budgets.firstOrNull { it.period == BUDGET_MONTHLY }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = gutter, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { SectionTitle("Weekly budget") }
        item {
            BudgetEditor(
                current = weekly,
                spent = ui.spentThisWeek,
                onSave = { amount ->
                    if (amount > 0) notifPerms { vm.setBudget(BUDGET_WEEKLY, amount) }
                    else vm.setBudget(BUDGET_WEEKLY, amount)
                }
            )
        }

        item { SectionTitle("Monthly budget") }
        item {
            BudgetEditor(
                current = monthly,
                spent = ui.spentThisMonth,
                onSave = { amount ->
                    if (amount > 0) notifPerms { vm.setBudget(BUDGET_MONTHLY, amount) }
                    else vm.setBudget(BUDGET_MONTHLY, amount)
                }
            )
        }

        item {
            Text(
                "You'll get a notification if spending crosses a budget you've set here. " +
                        "Setting an amount to 0 turns that budget off.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        item { Spacer(Modifier.height(72.dp)) }
    }
}

@Composable
private fun BudgetEditor(current: Budget?, spent: Double, onSave: (Double) -> Unit) {
    var text by remember(current?.amount) {
        mutableStateOf(if (current == null || current.amount == 0.0) "" else amount(current.amount))
    }
    val m = moneyColors
    val amountSet = current?.amount ?: 0.0

    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(Modifier.padding(16.dp)) {
            val submit = { onSave(text.replace(",", "").toDoubleOrNull() ?: 0.0) }
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Budget amount") },
                prefix = { Text("₹") },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            Button(onClick = submit) { Text("Save") }

            if (amountSet > 0) {
                Spacer(Modifier.height(16.dp))
                val over = spent > amountSet
                SplitBar(
                    segments = listOf(
                        SplitSegment((spent / amountSet).toFloat().coerceAtMost(1f), if (over) m.negative else m.positive)
                    ),
                    track = MaterialTheme.colorScheme.surfaceContainerHigh,
                    description = "${money(spent)} spent of ${money(amountSet)} budgeted."
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    if (over) "${money(spent - amountSet)} over budget"
                    else "${money(amountSet - spent)} left, out of ${money(amountSet)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (over) m.negative else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
