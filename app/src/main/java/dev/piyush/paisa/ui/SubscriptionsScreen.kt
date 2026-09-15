package dev.piyush.paisa.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.piyush.paisa.data.Insights
import dev.piyush.paisa.data.Subscription
import java.util.Date

/**
 * Every transaction the user has explicitly marked as a recurring subscription.
 * Turning one off moves it to the inactive list rather than deleting it, so a
 * subscription that comes back later does not have to be re-marked from
 * scratch — just switched on again.
 */
@Composable
fun SubscriptionsScreen(vm: Vm, ui: UiState) {
    val active by vm.subscriptions.collectAsState()
    val inactive by vm.inactiveSubscriptions.collectAsState()
    val totalMonthly = active.sumOf { it.amount / it.intervalMonths }

    if (active.isEmpty() && inactive.isEmpty()) {
        EmptyState(
            Icons.Default.Autorenew,
            "No subscriptions yet",
            "Long-press a transaction in Activity and mark it as a subscription to track it here."
        )
        return
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = gutter, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (active.isNotEmpty()) {
            item { SectionTitle("Subscriptions", money(totalMonthly) + "/mo") }
            items(active, key = { it.id }) { s ->
                SubscriptionRow(s, active = true, onToggle = { vm.cancelSubscription(s.id) })
            }
        }
        if (inactive.isNotEmpty()) {
            item { SectionTitle("Turned off") }
            items(inactive, key = { it.id }) { s ->
                SubscriptionRow(s, active = false, onToggle = { vm.reactivateSubscription(s.id) })
            }
        }
        item { Spacer(Modifier.height(72.dp)) }
    }
}

private fun frequencyLabel(intervalMonths: Int): String = when (intervalMonths) {
    1 -> "Every month"
    3 -> "Every 3 months"
    12 -> "Every year"
    else -> "Every $intervalMonths months"
}

private fun nextDue(s: Subscription): Long {
    val step = s.intervalMonths.coerceAtLeast(1)
    val now = System.currentTimeMillis()
    var next = s.startTs
    while (next <= now) next = Insights.addMonths(next, step)
    return next
}

@Composable
private fun SubscriptionRow(s: Subscription, active: Boolean, onToggle: () -> Unit) {
    // A turned-off row reads as secondary through colour role and the OFF badge, not by
    // fading the text to 60% — that took the name and its detail line below 4.5:1.
    val nameColor =
        if (active) MaterialTheme.colorScheme.onSurface
        else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(
            Modifier.padding(16.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        s.payee,
                        style = MaterialTheme.typography.titleSmall,
                        color = nameColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!active) {
                        Spacer(Modifier.width(6.dp))
                        Surface(
                            shape = MaterialTheme.shapes.extraSmall,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Text(
                                "OFF",
                                Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Text(
                    if (active)
                        frequencyLabel(s.intervalMonths) + " · next around " +
                                fmtDay.format(Date(nextDue(s)))
                    else frequencyLabel(s.intervalMonths) + " · turned off",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                money(s.amount), style = numberStyle,
                color = nameColor
            )
            Spacer(Modifier.width(10.dp))
            Switch(
                checked = active,
                onCheckedChange = { onToggle() },
                modifier = Modifier.semantics {
                    contentDescription =
                        if (active) "Cancel ${s.payee} subscription" else "Turn on ${s.payee} subscription"
                }
            )
        }
    }
}
