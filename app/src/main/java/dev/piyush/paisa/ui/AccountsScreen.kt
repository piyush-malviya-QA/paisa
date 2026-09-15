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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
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
fun AccountsScreen(vm: Vm, ui: UiState, balancePerms: BalancePermRequest) {
    if (ui.allAccounts.isEmpty()) {
        EmptyState(
            Icons.Default.AccountBalance,
            "No accounts yet",
            "Open Setup and tap “Find my accounts”. Paisa reads your inbox once to see what you have."
        )
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = gutter, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (ui.banks.isNotEmpty()) {
            item { SectionTitle("Bank accounts", maskedMoney(ui.totalInBanks)) }
            items(ui.banks, key = { it.account.id }) { AccountCard(it, vm, balancePerms) }
        }
        if (ui.cards.isNotEmpty()) {
            item { SectionTitle("Credit cards", maskedMoney(ui.totalCardOutstanding)) }
            items(ui.cards, key = { it.account.id }) { AccountCard(it, vm, balancePerms) }
        }
        if (ui.wallets.isNotEmpty()) {
            item { SectionTitle("Wallets") }
            items(ui.wallets, key = { it.account.id }) { AccountCard(it, vm, balancePerms) }
        }
        item { Spacer(Modifier.height(72.dp)) }
    }
}

@Composable
fun AccountCard(row: AccountRow, vm: Vm, balancePerms: BalancePermRequest) {
    val a = row.account
    val s = row.snap
    val m = moneyColors
    var askBalance by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    val isCard = a.type == TYPE_CARD
    val tint = if (isCard) m.negative else m.positive
    val container = if (isCard) m.negativeContainer else m.positiveContainer
    val chevron by animateFloatAsState(if (expanded) 180f else 0f, label = "chevron")

    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column {
            Row(
                Modifier
                    .clickable { expanded = !expanded }
                    .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Monogram(a.bank, tint, container)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        a.name,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(5.dp))
                    StatusPill(s.status, s.anchorTs)
                }
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        maskedMoney(s.balance),
                        style = MaterialTheme.typography.titleMedium
                            .copy(fontFeatureSettings = "tnum"),
                        color = tint,
                        maxLines = 1
                    )
                    Text(
                        if (isCard) "outstanding" else "•••• ${a.last4}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    Icons.Default.ExpandMore, null,
                    Modifier.padding(start = 4.dp).rotate(chevron),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (s.status == BalStatus.NEEDS_BALANCE) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                    Text(
                        if (isCard) "This card never states a balance. Set the credit limit in Setup, or type what you owe now."
                        else "No bank SMS stated a balance for this account. Type the balance you see in your bank app.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { balancePerms(true) { vm.askBalance(a, byCall = true) } },
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp)
                        ) { Text("Ask bank") }
                        OutlinedButton(
                            onClick = { askBalance = true },
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp)
                        ) { Text("Type it") }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Ask bank is free and needs no typing — recommended.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            AnimatedVisibility(expanded) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(Modifier.height(10.dp))
                    InfoLine("Transactions counted", s.txnCount.toString())
                    if (isCard) {
                        InfoLine("Spent this cycle", money(s.spentThisPeriod))
                        if (s.availableLimit != null)
                            InfoLine("Bank stated available limit", maskedMoney(s.availableLimit))
                        if (a.creditLimit != null)
                            InfoLine("Credit limit", maskedMoney(a.creditLimit))
                    } else {
                        InfoLine("Money out (all time)", money(s.spentThisPeriod))
                    }
                    if (s.anchorTs != null)
                        InfoLine("Balance last confirmed", fmtDate.format(Date(s.anchorTs)))

                    if (s.drifts.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = m.cautionContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Text(
                                    "Unrecorded activity found ${s.drifts.size} times",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = m.caution
                                )
                                Spacer(Modifier.height(4.dp))
                                s.drifts.takeLast(3).forEach {
                                    Text(
                                        "${fmtDay.format(Date(it.ts))}    ${money(it.amount)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = m.caution.copy(alpha = 0.9f)
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "This means an SMS never arrived, or you used cash.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = m.caution.copy(alpha = 0.85f)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Text(
                        "Get the balance from the bank",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { balancePerms(true) { vm.askBalance(a, byCall = true) } },
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            Icon(Icons.Default.Call, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Missed call")
                        }
                        OutlinedButton(
                            onClick = { balancePerms(false) { vm.askBalance(a, byCall = false) } },
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
                        ) { Text("SMS") }
                        OutlinedButton(
                            onClick = { askBalance = true },
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
                        ) { Text("Type it") }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "A missed call is free at every bank. The reply lands here on its own.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (askBalance) {
        var v by remember { mutableStateOf("") }
        val submit = {
            v.replace(",", "").trim().toDoubleOrNull()?.let { vm.setBalance(a, it) }
            askBalance = false
        }
        AlertDialog(
            onDismissRequest = { askBalance = false },
            icon = { Icon(Icons.Default.EditNote, null) },
            title = { Text(if (isCard) "What do you owe on ${a.name}?" else "Balance in ${a.name}") },
            text = {
                Column {
                    Text(
                        "Open your bank app and type the number you see now.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(14.dp))
                    OutlinedTextField(
                        v, { v = it },
                        label = { Text("Amount in rupees") },
                        prefix = { Text("₹") },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Decimal,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(onDone = { submit() }),
                        singleLine = true
                    )
                }
            },
            confirmButton = { TextButton(onClick = submit) { Text("Save") } },
            dismissButton = { TextButton(onClick = { askBalance = false }) { Text("Cancel") } }
        )
    }
}

