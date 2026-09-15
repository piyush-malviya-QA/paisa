package dev.piyush.paisa.ui

import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.piyush.paisa.security.AppLock
import dev.piyush.paisa.widget.AccountsWidgetProvider
import dev.piyush.paisa.widget.clearWidgetReveal
import dev.piyush.paisa.widget.refreshBalanceWidget
import dev.piyush.paisa.widget.setWidgetShowsRealAmounts
import dev.piyush.paisa.widget.widgetShowsRealAmounts
import kotlinx.coroutines.launch

/**
 * App lock, PIN and the widget's amount-visibility tradeoff — everything that
 * decides who can see what, without unlocking Paisa first. Pulled out of Setup
 * the same way Accounts and Message log were, so Setup stays a place to
 * configure the app rather than a place to configure everything about it.
 */
@Composable
fun SecurityScreen(vm: Vm, ui: UiState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var changePinOpen by remember { mutableStateOf(false) }
    var showRealOnWidget by remember { mutableStateOf(widgetShowsRealAmounts(ctx)) }
    var confirmWidgetWarning by remember { mutableStateOf(false) }

    if (changePinOpen) {
        ChangePin(onFinished = { changePinOpen = false })
        return
    }

    fun refreshWidgets() {
        scope.launch { refreshBalanceWidget(ctx) }
        AccountsWidgetProvider.notifyDataChanged(ctx)
    }

    if (confirmWidgetWarning) {
        ConfirmDialog(
            title = "Show real amounts on the widget?",
            body = "The widget sits on your home screen, in front of the lock. " +
                    "Anyone holding this phone unlocked, even without your PIN, " +
                    "would be able to see your real balances there.",
            confirmText = "Show real amounts",
            onDismiss = { confirmWidgetWarning = false },
            onConfirm = {
                confirmWidgetWarning = false
                showRealOnWidget = true
                setWidgetShowsRealAmounts(ctx, true)
                refreshWidgets()
            }
        )
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = gutter, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            ActionCard(
                icon = Icons.Default.Lock,
                title = "App lock",
                body = "Paisa asks for your fingerprint or your PIN each time it opens, " +
                        "and again whenever you leave it. What it stores on the phone is " +
                        "encrypted, so a copy of the file taken off this phone cannot be read.",
                footnote = "Screenshots and screen recording are blocked while Paisa is open."
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { changePinOpen = true }) { Text("Change PIN") }
                    OutlinedButton(onClick = { AppLock.lock() }) { Text("Lock now") }
                }
            }
        }
        item { RelockGraceChooser() }

        item {
            ActionCard(
                icon = Icons.Default.Widgets,
                title = "Widget amounts",
                body = "By default the home screen widget shows dots instead of figures, " +
                        "because it is visible before the phone is unlocked. Turning this on " +
                        "shows your real balances there instead.",
                footnote = if (showRealOnWidget)
                    "Currently showing real amounts on the widget."
                else "Currently showing dots on the widget."
            ) {
                val toggle: (Boolean) -> Unit = { checked ->
                    if (checked) {
                        confirmWidgetWarning = true
                    } else {
                        showRealOnWidget = false
                        setWidgetShowsRealAmounts(ctx, false)
                        // Otherwise an open tap-to-reveal window (from the widget's
                        // own eye icon) keeps showing real figures until it expires
                        // on its own, even though the switch here now reads off.
                        clearWidgetReveal(ctx)
                        refreshWidgets()
                    }
                }
                Row(
                    // The whole row toggles it, not just the 34x18dp switch thumb — this
                    // decides whether a stranger holding the phone can see real balances.
                    // toggleable rather than clickable, so a screen reader still calls it a
                    // switch and still says whether it is on.
                    Modifier
                        .toggleable(
                            value = showRealOnWidget,
                            role = Role.Switch,
                            onValueChange = toggle
                        )
                        .heightIn(min = 48.dp)
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Show real amounts on the widget",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Switch(checked = showRealOnWidget, onCheckedChange = null)
                }
            }
        }

        item { Spacer(Modifier.height(72.dp)) }
    }
}

/**
 * How long Paisa may sit in the background before it locks again. Immediate is
 * the safe default; the other choices trade a short exposure window for not
 * re-authenticating every time the user flips to another app and back.
 */
@Composable
private fun RelockGraceChooser() {
    val ctx = LocalContext.current
    var chosen by remember { mutableStateOf(AppLock.relockGraceMs(ctx)) }

    fun label(ms: Long): String = when (ms) {
        0L -> "Immediately"
        else -> "After ${ms / 1000}s"
    }

    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                "Lock when I leave the app",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.heading()
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "A delay means flipping to another app and straight back does not ask " +
                        "for your PIN again. It is also a short window in which someone " +
                        "holding the phone could reopen Paisa without it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            // An eagerly composed Row, so selectableGroup() can actually count the chips
            // and announce "2 of 3" — on a LazyRow it would only ever see what is composed.
            Row(
                Modifier.selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppLock.RELOCK_GRACE_CHOICES.forEach { ms ->
                    FilterChip(
                        selected = chosen == ms,
                        onClick = { chosen = ms; AppLock.setRelockGrace(ctx, ms) },
                        label = { Text(label(ms)) }
                    )
                }
            }
        }
    }
}
