package dev.piyush.paisa

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.piyush.paisa.ui.*

private data class Tab(val label: String, val icon: ImageVector)

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) { App() }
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
        PermissionGate {
            launcher.launch(
                arrayOf(
                    Manifest.permission.READ_SMS,
                    Manifest.permission.RECEIVE_SMS,
                    Manifest.permission.SEND_SMS,
                    Manifest.permission.CALL_PHONE
                )
            )
        }
        return
    }

    val ui by vm.ui.collectAsState()
    val msg by vm.scanMsg.collectAsState()
    var tab by remember { mutableStateOf(0) }
    val snackbar = remember { SnackbarHostState() }

    // First run: if there is nothing yet, read the inbox automatically.
    LaunchedEffect(ui.loading) {
        if (!ui.loading && ui.allAccounts.isEmpty()) vm.discover()
    }
    LaunchedEffect(msg) {
        msg?.let { snackbar.showSnackbar(it); vm.clearMsg() }
    }

    val tabs = listOf(
        Tab("Home", Icons.Default.Home),
        Tab("Accounts", Icons.Default.AccountBalance),
        Tab("Activity", Icons.Default.ReceiptLong),
        Tab("Review", Icons.Default.HelpOutline),
        Tab("Setup", Icons.Default.Settings)
    )

    Scaffold(
        topBar = { TopAppBar(title = { Text(tabs[tab].label) }) },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = {
                            if (i == 3 && ui.reviewCount > 0)
                                BadgedBox(badge = { Badge { Text(ui.reviewCount.toString()) } }) {
                                    Icon(t.icon, t.label)
                                }
                            else Icon(t.icon, t.label)
                        },
                        label = { Text(t.label, fontSize = 10.sp) }
                    )
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad)) {
            when (tab) {
                0 -> HomeScreen(vm, ui) { tab = 3 }
                1 -> AccountsScreen(vm, ui)
                2 -> TxnScreen(vm, ui)
                3 -> ReviewScreen(vm, ui)
                else -> SetupScreen(vm, ui) { vm.discover() }
            }
        }
    }
}

@Composable
fun LocalContextCompat() = androidx.compose.ui.platform.LocalContext.current

@Composable
fun PermissionGate(onAsk: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(28.dp), Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.Sms, null, Modifier.size(56.dp))
            Spacer(Modifier.height(16.dp))
            Text("Paisa reads your bank SMS", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(10.dp))
            Text(
                "It reads your inbox once to find your accounts and cards. " +
                        "After that it logs every new transaction on its own.\n\n" +
                        "It can also ask your bank for a balance, by missed call or SMS, " +
                        "but only when you tap.\n\n" +
                        "The app has no internet permission. Your data stays on this phone.",
                textAlign = TextAlign.Center, fontSize = 13.sp
            )
            Spacer(Modifier.height(20.dp))
            Button(onClick = onAsk) { Text("Allow SMS access") }
        }
    }
}
