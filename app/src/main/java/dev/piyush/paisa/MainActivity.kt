package dev.piyush.paisa

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.piyush.paisa.data.TxnFilter
import dev.piyush.paisa.security.AppLock
import dev.piyush.paisa.ui.*
import dev.piyush.paisa.update.UpdateAvailableDialog
import dev.piyush.paisa.update.UpdateCheckResult
import dev.piyush.paisa.update.UpdateChecker
import dev.piyush.paisa.update.updateChecksEnabled

private data class Tab(val label: String, val icon: ImageVector, val selected: ImageVector)

/** A screen pushed on top of the Setup tab, reached from an entry-point row there. */
private enum class SetupSub(val title: String) {
    ACCOUNTS("Manage accounts"),
    MESSAGE_LOG("Message log"),
    IGNORED("Ignored message types"),
    SECURITY("Security"),
    SUBSCRIPTIONS("Subscriptions"),
    BUDGETS("Budgets"),
    CATEGORIES("Categories")
}

/** The category drill-down's key: null there means the uncategorised pile. */
private data class CategoryDetailKey(val id: Long?)

/**
 * A FragmentActivity rather than a ComponentActivity, because the system
 * fingerprint prompt is a fragment and refuses to attach to anything else.
 */
class MainActivity : FragmentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        // Keeps balances and bank messages out of screenshots, screen recordings
        // and the thumbnail the task switcher shows to whoever holds the phone.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)

        AppLock.watchAppLifecycle()
        // Seed the lock policy with the user's re-lock delay before the first
        // trip to the background.
        AppLock.relockGraceMs(applicationContext)

        setContent {
            PaisaTheme {
                Surface(
                    Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.surface
                ) { LockGate { App() } }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App() {
    val vm: Vm = viewModel()
    val ctx = LocalContextCompat()
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_SMS) ==
                    PackageManager.PERMISSION_GRANTED
        )
    }
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { res -> granted = res[Manifest.permission.READ_SMS] == true }

    if (!granted) {
        // The only two permissions the app needs to do its job: read the inbox
        // once, then catch each new message. Balances the inbox never states
        // are typed in by hand instead of the app asking the bank for them.
        PermissionGate {
            // The system permission dialog backgrounds this Activity like any
            // other hand-off - announce it, or a zero-second relock grace locks
            // the app while the dialog is still up and the launcher that would
            // receive its result gets torn down with it.
            AppLock.expectHandoff()
            launcher.launch(
                arrayOf(
                    Manifest.permission.READ_SMS,
                    Manifest.permission.RECEIVE_SMS
                )
            )
        }
        return
    }

    // Also used lazily as a fallback if the app-open ask below was somehow
    // skipped, but budgets no longer wait on that to fire the first alert.
    val notifPerms = rememberNotificationPermissionRequest()
    // Asked once, right after SMS access is granted, so a budget set later
    // never has its very first over-budget alert swallowed by a missing
    // permission the app only just realised it needed.
    LaunchedEffect(Unit) { notifPerms {} }

    // One of the app's two network calls (the other is FxRates, for a charge
    // made in another currency). On by default, disableable from Setup >
    // "Check for updates". Always silent on failure, since a background
    // version check must never surface an error to the user.
    var updateInfo by remember { mutableStateOf<UpdateCheckResult.UpdateAvailable?>(null) }
    LaunchedEffect(Unit) {
        if (updateChecksEnabled(ctx)) {
            (UpdateChecker.checkForUpdate(ctx) as? UpdateCheckResult.UpdateAvailable)?.let {
                updateInfo = it
            }
        }
    }
    updateInfo?.let { info -> UpdateAvailableDialog(info) { updateInfo = null } }

    val ui by vm.ui.collectAsState()
    val snackbarEvent by vm.snackbarEvent.collectAsState()
    var tab by remember { mutableStateOf(0) }
    var setupSub by remember { mutableStateOf<SetupSub?>(null) }
    // Review used to be its own bottom-nav tab; it now opens from a button in
    // the Activity screen's header instead, so it needs its own visibility
    // flag rather than a tab index.
    var showReview by remember { mutableStateOf(false) }
    // The category drill-down opens from Home's "Where it went" card, on top of it.
    var categoryDetail by remember { mutableStateOf<CategoryDetailKey?>(null) }
    val snackbar = remember { SnackbarHostState() }
    var amountsVisible by remember { mutableStateOf(AppLock.amountsVisible(ctx)) }

    // First run: if there is nothing yet, read the inbox automatically. Once
    // there are accounts, check instead for anything a lost broadcast missed.
    LaunchedEffect(ui.loading) {
        if (ui.loading) return@LaunchedEffect
        if (ui.allAccounts.isEmpty()) vm.discover() else vm.backfill()
    }
    // Some OEMs (Xiaomi/Vivo/Oppo/Realme and similar) kill a backgrounded app's
    // SMS receiver before it finishes, or drop the broadcast outright, and that
    // loss is invisible from inside the app. Re-checking the inbox whenever the
    // app comes back to the foreground - not just on the first cold start above
    // - is what actually catches it.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START && ui.allAccounts.isNotEmpty()) vm.backfill()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(snackbarEvent) {
        snackbarEvent?.let {
            val result = snackbar.showSnackbar(
                AccessibleSnackbarVisuals(
                    it.message, it.isError,
                    actionLabel = it.actionLabel,
                    // An undo the user never sees is no undo at all - a snackbar
                    // carrying one stays up long enough to be read and reached.
                    duration = if (it.actionLabel != null) SnackbarDuration.Long
                    else SnackbarDuration.Short
                )
            )
            if (result == SnackbarResult.ActionPerformed) it.onAction?.invoke()
            vm.clearMsg()
        }
    }

    val tabs = listOf(
        Tab("Home", Icons.Outlined.Home, Icons.Filled.Home),
        Tab("Accounts", Icons.Outlined.AccountBalance, Icons.Filled.AccountBalance),
        Tab("Activity", Icons.Outlined.ReceiptLong, Icons.Filled.ReceiptLong),
        Tab("Setup", Icons.Outlined.Settings, Icons.Filled.Settings)
    )

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when {
                            showReview -> "Review"
                            tab == 0 && categoryDetail != null ->
                                categoryDetail!!.id?.let { ui.categoryName(it) } ?: "Uncategorised"
                            tab == 3 && setupSub != null -> setupSub!!.title
                            tab == 0 -> "Paisa"
                            else -> tabs[tab].label
                        },
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                navigationIcon = {
                    if (showReview) {
                        IconButton(onClick = { showReview = false }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                        }
                    } else if (tab == 0 && categoryDetail != null) {
                        IconButton(onClick = { categoryDetail = null }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                        }
                    } else if (tab == 3 && setupSub != null) {
                        IconButton(onClick = { setupSub = null }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                        }
                    }
                },
                actions = {
                    if (!showReview && tab == 2) {
                        IconButton(onClick = { showReview = true }) {
                            // No contentDescription on the icon itself: the badge's own
                            // description already says how many messages need review,
                            // and the button's own label covers the plain case.
                            if (ui.reviewCount > 0) {
                                BadgedBox(badge = {
                                    Badge {
                                        Text(
                                            ui.reviewCount.toString(),
                                            modifier = Modifier.semantics {
                                                contentDescription =
                                                    if (ui.reviewCount == 1) "1 message needs review"
                                                    else "${ui.reviewCount} messages need review"
                                            }
                                        )
                                    }
                                }) {
                                    Icon(Icons.Outlined.HelpOutline, "Review")
                                }
                            } else {
                                Icon(Icons.Outlined.HelpOutline, "Review")
                            }
                        }
                    }
                    if (!showReview && (tab == 0 || tab == 1)) {
                        IconButton(onClick = {
                            amountsVisible = !amountsVisible
                            AppLock.setAmountsVisible(ctx, amountsVisible)
                        }) {
                            Icon(
                                if (amountsVisible) Icons.Default.Visibility
                                else Icons.Default.VisibilityOff,
                                if (amountsVisible) "Hide amounts" else "Show amounts"
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        },
        snackbarHost = { SnackbarHost(snackbar) { data -> AccessibleSnackbar(data) } },
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                tonalElevation = 0.dp
            ) {
                tabs.forEachIndexed { i, t ->
                    val selected = tab == i
                    NavigationBarItem(
                        selected = selected,
                        onClick = {
                            if (tab != i) { setupSub = null; categoryDetail = null }
                            showReview = false; tab = i
                        },
                        icon = {
                            // No contentDescription: the visible label below is already
                            // part of this item's semantics, and naming the icon too made
                            // a screen reader say every tab's name twice.
                            Icon(if (selected) t.selected else t.icon, null)
                        },
                        label = { Text(t.label, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }
        }
    ) { pad ->
        CompositionLocalProvider(LocalAmountsVisible provides amountsVisible) {
            Box(Modifier.padding(pad)) {
                if (showReview) {
                    ReviewScreen(vm, ui)
                } else when (tab) {
                    0 -> categoryDetail?.let { key ->
                        CategoryScreen(vm, ui, key.id) {
                            vm.setTxnFilter(
                                TxnFilter(categoryId = key.id ?: TxnFilter.UNCATEGORIZED)
                            )
                            categoryDetail = null
                            tab = 2
                        }
                    } ?: HomeScreen(
                        ui,
                        onGoReview = { showReview = true },
                        onOpenCategory = { categoryDetail = CategoryDetailKey(it) }
                    )
                    1 -> AccountsScreen(vm, ui)
                    2 -> TxnScreen(vm, ui) { setupSub = SetupSub.CATEGORIES; tab = 3 }
                    else -> when (setupSub) {
                        SetupSub.ACCOUNTS -> ManageAccountsScreen(vm, ui)
                        SetupSub.MESSAGE_LOG -> MessageLogScreen(vm)
                        SetupSub.IGNORED -> IgnoredScreen(vm)
                        SetupSub.SECURITY -> SecurityScreen(vm, ui)
                        SetupSub.SUBSCRIPTIONS -> SubscriptionsScreen(vm, ui)
                        SetupSub.BUDGETS -> BudgetScreen(vm, ui, notifPerms)
                        SetupSub.CATEGORIES -> CategoriesScreen(vm, ui)
                        null -> SetupScreen(
                            vm, ui,
                            onOpenAccounts = { setupSub = SetupSub.ACCOUNTS },
                            onOpenMessageLog = { setupSub = SetupSub.MESSAGE_LOG },
                            onOpenIgnored = { setupSub = SetupSub.IGNORED },
                            onOpenSecurity = { setupSub = SetupSub.SECURITY },
                            onOpenSubscriptions = { setupSub = SetupSub.SUBSCRIPTIONS },
                            onOpenBudgets = { setupSub = SetupSub.BUDGETS },
                            onOpenCategories = { setupSub = SetupSub.CATEGORIES }
                        ) { vm.discover() }
                    }
                }
            }
        }
    }
}

@Composable
fun LocalContextCompat() = androidx.compose.ui.platform.LocalContext.current

/**
 * Asks for POST_NOTIFICATIONS (Android 13+ only) the first time a budget is
 * set above zero, then runs [proceed] regardless of the answer — a denial
 * just means no over-budget alert later, never a blocked save.
 */
typealias NotifPermRequest = (proceed: () -> Unit) -> Unit

@Composable
fun rememberNotificationPermissionRequest(): NotifPermRequest {
    val ctx = LocalContextCompat()
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { pending?.invoke(); pending = null }

    return remember {
        { proceed ->
            val need = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
            if (!need) proceed()
            else {
                pending = proceed
                AppLock.expectHandoff()
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

@Composable
fun PermissionGate(onAsk: () -> Unit) {
    // Scrollable, not a centred box: at a large font scale the button used to sit below
    // the bottom of the screen on the one screen the app cannot get past without.
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            Modifier.size(88.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            Alignment.Center
        ) {
            Icon(
                Icons.Default.Sms, null, Modifier.size(38.dp),
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
        Spacer(Modifier.height(24.dp))
        Text(
            "Paisa reads your bank SMS",
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.heading()
        )
        Spacer(Modifier.height(14.dp))
        Text(
            "It reads your inbox once to find your accounts and cards. " +
                    "After that it logs every new transaction on its own. " +
                    "A balance the inbox never states, you can just type in.",
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(20.dp))
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.secondaryContainer
        ) {
            Row(
                Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.Lock, null, Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "Your financial data never leaves this phone. The app only goes " +
                        "online to check for updates, which you can turn off in " +
                        "Settings, and to look up an exchange rate when a card is " +
                        "charged in another currency.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        }
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onAsk,
            contentPadding = PaddingValues(horizontal = 26.dp, vertical = 14.dp),
            modifier = Modifier.fillMaxWidth()
        ) { Text("Allow SMS access") }
    }
}
