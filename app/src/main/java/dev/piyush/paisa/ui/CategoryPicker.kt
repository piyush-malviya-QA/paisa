package dev.piyush.paisa.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.piyush.paisa.data.*

/** The icon for a [Category.icon] key. Unknown keys, and user-made categories, get a tag. */
fun categoryIcon(key: String?): ImageVector = when (key) {
    "food" -> Icons.Default.Restaurant
    "groceries" -> Icons.Default.LocalGroceryStore
    "shopping" -> Icons.Default.ShoppingBag
    "transport" -> Icons.Default.DirectionsCar
    "fuel" -> Icons.Default.LocalGasStation
    "bills" -> Icons.Default.Receipt
    "rent" -> Icons.Default.Home
    "emi" -> Icons.Default.AccountBalance
    "entertainment" -> Icons.Default.Movie
    "health" -> Icons.Default.LocalHospital
    "travel" -> Icons.Default.Flight
    "education" -> Icons.Default.School
    "investments" -> Icons.Default.ShowChart
    "people" -> Icons.Default.People
    "other" -> Icons.Default.Category
    else -> Icons.Default.Label
}

/**
 * Puts one spend in a category.
 *
 * "Apply to everything from X" is on by default because that is almost always
 * what is meant: a Swiggy order is food every time. Turning it off changes this
 * one row only, which is how a single odd payment is taken out of a payee's rule.
 */
@Composable
fun CategoryPickerDialog(
    t: Txn,
    ui: UiState,
    payee: Payee?,
    onDismiss: () -> Unit,
    onPick: (categoryId: Long?, forPayee: Boolean) -> Unit,
    onManage: () -> Unit
) {
    val current = ui.categoryOf(t)
    var forPayee by remember { mutableStateOf(payee != null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Category") },
        text = {
            Column {
                Text(
                    listOfNotNull(payee?.name ?: t.party, money(t.amount)).joinToString("  ·  "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (payee != null) {
                    Row(
                        Modifier.fillMaxWidth()
                            .toggleable(forPayee, role = Role.Switch) { forPayee = it }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Apply to everything from ${payee.name}", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "Past payments and new ones",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = forPayee, onCheckedChange = null)
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                if (ui.categories.isEmpty()) {
                    Text(
                        "No categories yet. Add some under Setup, Categories.",
                        Modifier.padding(vertical = 16.dp),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(ui.categories, key = { it.id }) { c ->
                        val selected = c.id == current
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable(role = Role.RadioButton) { onPick(c.id, forPayee) }
                                .heightIn(min = 48.dp)
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                categoryIcon(c.icon), null, Modifier.size(20.dp),
                                tint = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.width(14.dp))
                            Text(c.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                            if (selected) {
                                Icon(Icons.Default.Check, "Current", tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (current != null) {
                TextButton(onClick = { onPick(null, forPayee) }) { Text("Remove category") }
            }
        },
        dismissButton = {
            TextButton(onClick = onManage) { Text("Manage…") }
        }
    )
}

/**
 * Everything the Activity list can be narrowed by, beyond the search text and the
 * account chips. Nothing applies until "Show", so a half-set filter never flashes
 * an empty list behind the dialog.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TxnFilterDialog(
    initial: TxnFilter,
    ui: UiState,
    onDismiss: () -> Unit,
    onApply: (TxnFilter) -> Unit
) {
    var f by remember { mutableStateOf(initial) }
    var minText by remember { mutableStateOf(initial.minAmount?.let(::plainAmount).orEmpty()) }
    var maxText by remember { mutableStateOf(initial.maxAmount?.let(::plainAmount).orEmpty()) }
    var pickingRange by remember { mutableStateOf(false) }

    val now = System.currentTimeMillis()
    val thisMonth = Insights.monthStart(now)
    val presets = listOf(
        "This month" to (thisMonth to Insights.addMonths(thisMonth, 1)),
        "Last month" to (Insights.addMonths(thisMonth, -1) to thisMonth),
        "Last 3 months" to (Insights.addMonths(thisMonth, -2) to Insights.addMonths(thisMonth, 1))
    )

    if (pickingRange) {
        val state = rememberDateRangePickerState(
            initialSelectedStartDateMillis = f.fromTs?.let(::toUtcDay),
            initialSelectedEndDateMillis = f.toTs?.let { toUtcDay(it - 1) }
        )
        DatePickerDialog(
            onDismissRequest = { pickingRange = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val s = state.selectedStartDateMillis
                        val e = state.selectedEndDateMillis ?: s
                        if (s != null && e != null) {
                            f = f.copy(fromTs = fromUtcDay(s), toTs = fromUtcDay(e) + DAY_MS)
                        }
                        pickingRange = false
                    },
                    enabled = state.selectedStartDateMillis != null
                ) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickingRange = false }) { Text("Cancel") } }
        ) {
            DateRangePicker(state = state, modifier = Modifier.heightIn(max = 520.dp))
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Filters") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SectionLabel("When")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(f.fromTs == null && f.toTs == null, { f = f.copy(fromTs = null, toTs = null) }, { Text("Any time") })
                    presets.forEach { (label, range) ->
                        FilterChip(
                            f.fromTs == range.first && f.toTs == range.second,
                            { f = f.copy(fromTs = range.first, toTs = range.second) },
                            { Text(label) }
                        )
                    }
                    val custom = (f.fromTs != null || f.toTs != null) &&
                            presets.none { f.fromTs == it.second.first && f.toTs == it.second.second }
                    FilterChip(
                        custom, { pickingRange = true },
                        { Text(if (custom) dateRangeLabel(f.fromTs, f.toTs) else "Pick dates…") },
                        leadingIcon = { Icon(Icons.Default.DateRange, null, Modifier.size(18.dp)) }
                    )
                }

                SectionLabel("Kind")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KindGroup.entries.forEach { k ->
                        val on = k in f.kinds
                        FilterChip(on, { f = f.copy(kinds = if (on) f.kinds - k else f.kinds + k) }, { Text(k.label) })
                    }
                }

                SectionLabel("Amount")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = minText,
                        onValueChange = { minText = it.filter { c -> c.isDigit() || c == '.' }.take(12) },
                        label = { Text("Min") }, prefix = { Text("₹") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = maxText,
                        onValueChange = { maxText = it.filter { c -> c.isDigit() || c == '.' }.take(12) },
                        label = { Text("Max") }, prefix = { Text("₹") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }

                SectionLabel("Category")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(f.categoryId == null, { f = f.copy(categoryId = null) }, { Text("Any") })
                    FilterChip(
                        f.categoryId == TxnFilter.UNCATEGORIZED,
                        { f = f.copy(categoryId = TxnFilter.UNCATEGORIZED) },
                        { Text("Uncategorised") }
                    )
                    ui.categories.forEach { c ->
                        FilterChip(
                            f.categoryId == c.id, { f = f.copy(categoryId = c.id) }, { Text(c.name) },
                            leadingIcon = { Icon(categoryIcon(c.icon), null, Modifier.size(18.dp)) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val min = minText.toDoubleOrNull()?.takeIf { it > 0 }
                val max = maxText.toDoubleOrNull()?.takeIf { it > 0 }
                // A min above the max is a slip of the thumb, not an empty search.
                val (lo, hi) = if (min != null && max != null && min > max) max to min else min to max
                onApply(f.copy(minAmount = lo, maxAmount = hi))
            }) { Text("Show") }
        },
        dismissButton = {
            TextButton(onClick = {
                onApply(TxnFilter(query = initial.query, accountId = initial.accountId))
            }) { Text("Reset") }
        }
    )
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        Modifier.padding(top = 14.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

private const val DAY_MS = 24L * 60 * 60 * 1000

private fun plainAmount(v: Double): String =
    if (v == kotlin.math.floor(v)) v.toLong().toString() else v.toString()

/**
 * The date pickers speak UTC midnights; the rest of the app speaks local ones.
 * These move a day between the two without shifting it across a date line.
 */
private fun toUtcDay(localTs: Long): Long {
    val local = java.util.Calendar.getInstance().apply { timeInMillis = localTs }
    return java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(local.get(java.util.Calendar.YEAR), local.get(java.util.Calendar.MONTH), local.get(java.util.Calendar.DAY_OF_MONTH))
    }.timeInMillis
}

private fun fromUtcDay(utcTs: Long): Long {
    val utc = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcTs }
    return java.util.Calendar.getInstance().apply {
        clear()
        set(utc.get(java.util.Calendar.YEAR), utc.get(java.util.Calendar.MONTH), utc.get(java.util.Calendar.DAY_OF_MONTH))
    }.timeInMillis
}
