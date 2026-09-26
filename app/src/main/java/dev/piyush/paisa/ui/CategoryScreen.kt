package dev.piyush.paisa.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.piyush.paisa.data.*

/**
 * One category up close: six months of it, and who took the money this month.
 * [categoryId] null is the uncategorised pile, which gets the same view so it can
 * be worked down.
 */
@Composable
fun CategoryScreen(vm: Vm, ui: UiState, categoryId: Long?, onSeeAll: () -> Unit) {
    val detail by remember(categoryId) { vm.categoryDetail(categoryId) }.collectAsState(initial = null)
    val show = LocalAmountsVisible.current
    val m = moneyColors
    val d = detail
    if (d == null) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val cat = ui.categories.firstOrNull { it.id == categoryId }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = gutter, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (categoryId == null) Icons.Default.HelpOutline else categoryIcon(cat?.icon),
                    null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(money(d.totalThisMonth, show), style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "this month, " + if (d.countThisMonth == 1) "1 payment" else "${d.countThisMonth} payments",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        item {
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("Last six months", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(12.dp))
                    MonthBars(
                        points = d.months.map { it.label to it.spend },
                        color = m.negative,
                        track = MaterialTheme.colorScheme.surfaceContainerHigh,
                        description = d.months.joinToString(". ") { "${it.label}, ${money(it.spend, show)}" }
                    )
                }
            }
        }
        if (d.topPayees.isNotEmpty()) {
            item {
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text("Who took it this month", style = MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.height(8.dp))
                        val peak = d.topPayees.maxOf { it.total }
                        d.topPayees.forEach { p ->
                            Column(Modifier.padding(vertical = 6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        p.payee.name, Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis
                                    )
                                    Text(money(p.total, show), style = numberStyle, color = m.negative)
                                }
                                Spacer(Modifier.height(6.dp))
                                RankBar(
                                    if (peak > 0) (p.total / peak).toFloat() else 0f,
                                    m.negative, MaterialTheme.colorScheme.surfaceContainerHigh
                                )
                            }
                        }
                    }
                }
            }
        }
        item {
            FilledTonalButton(onClick = onSeeAll, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.ReceiptLong, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("See all transactions")
            }
        }
    }
}
