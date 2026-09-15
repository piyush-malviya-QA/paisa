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
import androidx.compose.foundation.selection.selectableGroup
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
fun ReviewScreen(vm: Vm, ui: UiState) {
    val list by vm.reviewList.collectAsState()
    if (list.isEmpty()) {
        EmptyState(
            Icons.Default.CheckCircle,
            "Nothing to review",
            "Every bank message so far was understood. Anything unclear will show up here."
        )
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = gutter, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text(
                "The parser was not sure about these messages. Fix one and the app remembers it.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 6.dp)
            )
        }
        items(list, key = { it.id }) { t -> ReviewCard(t, vm, ui) }
        item { Spacer(Modifier.height(72.dp)) }
    }
}

@Composable
fun ReviewCard(t: Txn, vm: Vm, ui: UiState) {
    var acc by remember { mutableStateOf(t.accountId ?: ui.allAccounts.firstOrNull()?.id) }
    var kind by remember { mutableStateOf(if (t.kind == "UNKNOWN") "DEBIT" else t.kind) }
    var amt by remember {
        mutableStateOf(t.amount?.let { String.format(Locale.ENGLISH, "%.2f", it) } ?: "")
    }
    var open by remember { mutableStateOf(false) }
    val kinds = listOf("DEBIT", "CREDIT", "CARD_SPEND", "CARD_PAYMENT", "CARD_REFUND")

    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                "${t.sender}  ·  ${fmtDate.format(Date(t.ts))}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth().clickable { open = !open }
            ) {
                Text(
                    t.body,
                    Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = if (open) 30 else 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
            // A visible cue that the Surface above is tappable — it used to be discoverable
            // only by accident.
            Row(
                Modifier.clickable { open = !open }.padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.ExpandMore, null,
                    Modifier.size(14.dp).rotate(if (open) 180f else 0f),
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    if (open) "Show less" else "Show full message",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.height(14.dp))

            FieldLabel("Account")
            LazyRow(
                Modifier.selectableGroup().fadingEdges(end = true),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(ui.allAccounts.filter { it.linkedTo == null }, key = { it.id }) { a ->
                    FilterChip(acc == a.id, { acc = a.id }, { Text(a.name) })
                }
            }
            Spacer(Modifier.height(12.dp))
            FieldLabel("Type")
            LazyRow(
                Modifier.selectableGroup().fadingEdges(end = true),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(kinds) { k ->
                    FilterChip(
                        kind == k, { kind = k },
                        { Text(k.lowercase().replace('_', ' ')) })
                }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                amt, { amt = it },
                label = { Text("Amount") },
                prefix = { Text("₹") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true, modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    enabled = acc != null && amt.toDoubleOrNull() != null,
                    onClick = { vm.resolve(t, acc!!, kind, amt.toDouble()) },
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp)
                ) { Text("Save") }
                OutlinedButton(
                    onClick = { vm.ignore(t) },
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp)
                ) { Text("Not a transaction") }
            }
        }
    }
}

