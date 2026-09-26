package dev.piyush.paisa.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.piyush.paisa.data.*
import dev.piyush.paisa.update.setUpdateChecksEnabled
import dev.piyush.paisa.update.updateChecksEnabled
import dev.piyush.paisa.security.AppLock

@Composable
fun SetupScreen(
    vm: Vm,
    ui: UiState,
    onOpenAccounts: () -> Unit,
    onOpenMessageLog: () -> Unit,
    onOpenIgnored: () -> Unit,
    onOpenSecurity: () -> Unit,
    onOpenSubscriptions: () -> Unit,
    onOpenBudgets: () -> Unit,
    onOpenCategories: () -> Unit,
    onScan: () -> Unit
) {
    val scanning by vm.scanning.collectAsState()
    val logCount by vm.logs.collectAsState()
    val ignoredCount by vm.ignoreRules.collectAsState()
    var confirmClearTxns by remember { mutableStateOf(false) }

    if (confirmClearTxns) {
        ConfirmDialog(
            title = "Clear all recorded activity?",
            body = "Every transaction Paisa has recorded is removed. Your accounts, " +
                    "names and card limits stay. New messages are tracked again from now. " +
                    "This cannot be undone.",
            confirmText = "Clear activity",
            onDismiss = { confirmClearTxns = false },
            onConfirm = { confirmClearTxns = false; vm.clearTransactions() }
        )
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = gutter, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            ActionCard(
                icon = Icons.Default.Search,
                title = "Find my accounts",
                body = "The app reads your inbox once, only to learn which accounts and cards you have. " +
                        "It stores no old transaction. Tracking starts from the newest message."
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onScan, enabled = !scanning) {
                        if (scanning) {
                            CircularProgressIndicator(
                                Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            if (scanning) "Reading…" else "Find my accounts",
                            // Announced as it changes, so a screen-reader user learns the
                            // scan started and finished without having to swipe back onto
                            // this button to notice its label changed.
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                        )
                    }
                    TextButton(onClick = { confirmClearTxns = true }, enabled = !scanning) {
                        Text("Clear activity")
                    }
                }
            }
        }

        item { BatteryOptimizationRow(LocalContext.current) }

        item { SectionTitle("Your accounts") }
        item {
            EntryPointRow(
                icon = Icons.Default.AccountBalance,
                title = "Manage accounts",
                subtitle = "${ui.allAccounts.size} accounts and cards",
                onClick = onOpenAccounts
            )
        }
        item {
            EntryPointRow(
                icon = Icons.Default.Autorenew,
                title = "Subscriptions",
                subtitle = "Payments you've marked as recurring",
                onClick = onOpenSubscriptions
            )
        }

        item { SectionTitle("Categories") }
        item {
            EntryPointRow(
                icon = Icons.Default.Label,
                title = "Categories",
                subtitle = if (ui.categories.isEmpty()) "Add categories to group your spending"
                else "${ui.categories.size} categories, ${ui.payeeRules.size} payees sorted",
                onClick = onOpenCategories
            )
        }

        item { SectionTitle("Budgets") }
        item {
            EntryPointRow(
                icon = Icons.Default.PieChart,
                title = "Budgets",
                subtitle = "Weekly and monthly spending limits",
                onClick = onOpenBudgets
            )
        }

        item { SectionTitle("Security") }
        item {
            EntryPointRow(
                icon = Icons.Default.Lock,
                title = "Security",
                subtitle = "App lock, PIN, widget visibility",
                onClick = onOpenSecurity
            )
        }

        item { SectionTitle("Bank messages received") }
        item {
            EntryPointRow(
                icon = Icons.Default.Description,
                title = "Message log",
                subtitle = "${logCount.size} messages",
                onClick = onOpenMessageLog
            )
        }
        item {
            EntryPointRow(
                icon = Icons.Default.Block,
                title = "Ignored message types",
                subtitle = if (ignoredCount.isEmpty()) "Nothing ignored yet"
                else "${ignoredCount.size} kind(s) of message skipped",
                onClick = onOpenIgnored
            )
        }

        item { SectionTitle("Updates") }
        item {
            val ctx = LocalContext.current
            var updatesEnabled by remember { mutableStateOf(updateChecksEnabled(ctx)) }
            ActionCard(
                icon = Icons.Default.SystemUpdate,
                title = "Check for updates",
                body = "Paisa asks its download server whether a newer version exists " +
                        "when you open it. Nothing about your accounts, balances or " +
                        "messages is ever sent — only a request for the latest version number."
            ) {
                Row(
                    Modifier
                        .toggleable(
                            value = updatesEnabled,
                            role = Role.Switch,
                            onValueChange = {
                                updatesEnabled = it
                                setUpdateChecksEnabled(ctx, it)
                            }
                        )
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Check for updates", Modifier.weight(1f))
                    Switch(checked = updatesEnabled, onCheckedChange = null)
                }
            }
        }

        item {
            // No switch: without the rate, a charge in dollars would be counted as
            // rupees. Said here so the one other time Paisa goes online is not a
            // surprise to anyone reading this section.
            ActionCard(
                icon = Icons.Default.CurrencyExchange,
                title = "Exchange rates",
                body = "When a card is charged in another currency, Paisa looks up that " +
                        "day's rate from the European Central Bank's public rates to count " +
                        "it in rupees. Only the currency and the date are sent — never the " +
                        "amount, the merchant, or anything about your accounts."
            ) {}
        }

        item { SectionTitle("Feedback & support") }
        item {
            FeedbackRow(
                icon = Icons.Default.Lightbulb,
                title = "Request a feature",
                subtitle = "Something Paisa should do",
                type = "feature"
            )
        }
        item {
            FeedbackRow(
                icon = Icons.Default.AutoAwesome,
                title = "Share an idea",
                subtitle = "A problem a new tool could solve",
                type = "idea"
            )
        }
        item {
            FeedbackRow(
                icon = Icons.Default.ReportProblem,
                title = "Report a problem",
                subtitle = "Something broke or a bank SMS was missed",
                type = "complaint"
            )
        }

        item { Spacer(Modifier.height(72.dp)) }
    }
}

/** A yes/no gate in front of an action that throws data away for good. */
@Composable
fun ConfirmDialog(
    title: String,
    body: String,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    // Cancel is the reversible choice, so keyboard/switch-access focus starts there rather
    // than on the destructive action.
    val cancelFocus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.DeleteOutline, null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(title) },
        text = { Text(body, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) { Text(confirmText) }
        },
        dismissButton = {
            // The request has to live inside the dialog's own composition: an AlertDialog
            // composes into a separate window, so an effect in the caller can fire before
            // this node exists and requestFocus() then throws.
            LaunchedEffect(Unit) { runCatching { cancelFocus.requestFocus() } }
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.focusRequester(cancelFocus)
            ) { Text("Cancel") }
        }
    )
}

@Composable
fun ActionCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    body: String,
    footnote: String? = null,
    actions: @Composable () -> Unit
) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(32.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                    Alignment.Center
                ) {
                    Icon(
                        icon, null, Modifier.size(17.dp),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.heading())
            }
            Spacer(Modifier.height(10.dp))
            Text(
                body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(14.dp))
            actions()
            if (footnote != null) {
                Spacer(Modifier.height(10.dp))
                Text(
                    footnote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * Some phones kill a backgrounded app's SMS receiver before it can save a
 * transaction. This clears stock Android's Doze/App Standby restriction for
 * Paisa - it does not cover OEM-specific "autostart" toggles (MIUI, ColorOS
 * and similar), which have no shared API and are out of scope here. Hidden
 * once the exemption is granted; re-checked on resume since it's set from
 * outside the app.
 */
@Composable
private fun BatteryOptimizationRow(ctx: android.content.Context) {
    val pm = ctx.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
    var ignoring by remember { mutableStateOf(pm.isIgnoringBatteryOptimizations(ctx.packageName)) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                ignoring = pm.isIgnoringBatteryOptimizations(ctx.packageName)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    if (ignoring) return
    EntryPointRow(
        icon = Icons.Default.BatteryAlert,
        title = "Allow background activity",
        subtitle = "Some phones stop apps in the background and miss a bank SMS. " +
                "Exempt Paisa from battery optimization so it keeps listening.",
        onClick = {
            // This settings screen backgrounds the app like any other hand-off -
            // announce it, or a zero-second relock grace locks Paisa the moment
            // it opens and the user comes back to the PIN screen instead of Setup.
            AppLock.expectHandoff()
            ctx.startActivity(
                android.content.Intent(
                    android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    android.net.Uri.parse("package:${ctx.packageName}")
                )
            )
        }
    )
}

/**
 * Opens the GeassForge contact form in the browser, prefilled for Paisa. Paisa's
 * own network access is limited to UpdateChecker.kt's version check and
 * FxRates.kt's exchange-rate lookup, so
 * this flow routes through the browser instead - Paisa itself attaches nothing;
 * the person types whatever they choose to share.
 */
@Composable
private fun FeedbackRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    type: String
) {
    val ctx = LocalContext.current
    EntryPointRow(
        icon = icon,
        title = title,
        subtitle = "$subtitle. Opens in your browser.",
        onClick = {
            val uri = android.net.Uri.parse("$FEEDBACK_URL?app=paisa&type=$type&from=app")
            try {
                ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri))
            } catch (_: android.content.ActivityNotFoundException) {
                android.widget.Toast.makeText(ctx, "No browser found to open the form", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    )
}

private const val FEEDBACK_URL = "https://geassforge.com/contact"

/** A tappable row that opens a dedicated screen, with a count/summary and a chevron. */
@Composable
private fun EntryPointRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Surface(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(32.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer),
                Alignment.Center
            ) {
                Icon(
                    icon, null, Modifier.size(17.dp),
                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(2.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                Icons.Default.KeyboardArrowRight, null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun ExpanderHeader(
    title: String,
    subtitle: String,
    open: Boolean,
    onToggle: () -> Unit
) {
    val chevron by animateFloatAsState(if (open) 180f else 0f, label = "chevron")
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onToggle() }
            .semantics { stateDescription = if (open) "Expanded" else "Collapsed" }
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.heading())
            Spacer(Modifier.height(2.dp))
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            Icons.Default.ExpandMore, null,
            Modifier.rotate(chevron),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

