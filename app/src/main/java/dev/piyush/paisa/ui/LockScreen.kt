package dev.piyush.paisa.ui

import android.content.Context
import android.content.ContextWrapper
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import dev.piyush.paisa.security.AppLock
import dev.piyush.paisa.security.PinHash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Stands in front of the app.
 *
 * On the very first run it asks the user to pick a PIN, because there is nothing
 * to unlock with yet. After that it asks the fingerprint reader first and keeps
 * the PIN as the way in when the reader is missing, not set up, or refuses.
 */
@Composable
fun LockGate(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val locked by AppLock.locked.collectAsState()
    var hasPin by remember { mutableStateOf(AppLock.hasPin(ctx)) }

    when {
        !hasPin -> PinSetup(
            title = "Set a PIN for Paisa",
            body = "Paisa holds your balances and your bank messages. The PIN keeps " +
                    "them shut even when the phone is already unlocked.",
            onCancel = null,
            onChosen = { pin ->
                AppLock.setPin(ctx, pin)
                hasPin = true
                AppLock.unlock()
            }
        )

        locked -> UnlockScreen()
        else -> content()
    }
}

@Composable
private fun UnlockScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val activity = remember(ctx) { ctx.findFragmentActivity() }
    val canUseBiometric = remember(activity) { activity != null && biometricReady(ctx) }

    var showPin by remember(canUseBiometric) { mutableStateOf(!canUseBiometric) }
    var pin by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var waitMs by remember { mutableStateOf(AppLock.waitBeforeNextTry(ctx)) }
    var promptActive by remember { mutableStateOf(false) }

    val triggerBiometric: () -> Unit = {
        if (canUseBiometric && activity != null && !promptActive) {
            promptActive = true
            askBiometric(
                activity = activity,
                onSuccess = {
                    promptActive = false
                    AppLock.unlockByBiometric(ctx)
                },
                onUsePin = {
                    promptActive = false
                    showPin = true
                    message = null
                },
                onUnavailable = { err ->
                    promptActive = false
                    if (err != null) message = err
                }
            )
        }
    }

    // Every time the user opens the app or returns to foreground, prompt fingerprint by default
    DisposableEffect(activity, canUseBiometric) {
        val currentActivity = activity
        if (currentActivity == null || !canUseBiometric) {
            onDispose { }
        } else {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    showPin = false
                    message = null
                    triggerBiometric()
                }
            }
            currentActivity.lifecycle.addObserver(observer)
            onDispose {
                currentActivity.lifecycle.removeObserver(observer)
            }
        }
    }

    // Initial prompt if activity is already in resumed state
    LaunchedEffect(canUseBiometric) {
        if (canUseBiometric && activity != null &&
            activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        ) {
            triggerBiometric()
        }
    }

    // Counts a lockout down on screen, so the wait does not look like a freeze.
    LaunchedEffect(waitMs) {
        if (waitMs <= 0) return@LaunchedEffect
        while (true) {
            delay(1000)
            val left = AppLock.waitBeforeNextTry(ctx)
            waitMs = left
            if (left <= 0) break
        }
    }

    val submit: () -> Unit = {
        if (!checking) {
            checking = true
            scope.launch {
                val outcome = withContext(Dispatchers.Default) { AppLock.tryPin(ctx, pin) }
                checking = false
                when (outcome) {
                    is AppLock.Attempt.Ok -> {
                        pin = ""; message = null; waitMs = 0
                    }

                    is AppLock.Attempt.Wrong -> {
                        pin = ""
                        waitMs = outcome.waitMs
                        message = if (outcome.waitMs > 0) waitMessage(outcome.waitMs)
                        else "That PIN is not right."
                    }

                    is AppLock.Attempt.TooSoon -> {
                        pin = ""
                        waitMs = outcome.waitMs
                        message = waitMessage(outcome.waitMs)
                    }
                }
            }
        }
    }

    if (!showPin && canUseBiometric) {
        LockLayout(
            icon = { LockBadge(Icons.Default.Fingerprint) },
            title = "Unlock Paisa",
            body = "Touch the fingerprint sensor to see your accounts."
        ) {
            message?.let {
                LockErrorNote(it)
                Spacer(Modifier.height(14.dp))
            }

            Button(
                onClick = triggerBiometric,
                contentPadding = PaddingValues(horizontal = 28.dp, vertical = 14.dp)
            ) {
                Icon(Icons.Default.Fingerprint, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Scan fingerprint")
            }

            Spacer(Modifier.height(12.dp))

            OutlinedButton(
                onClick = { showPin = true; message = null },
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp)
            ) {
                Icon(Icons.Default.Lock, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Use PIN instead")
            }
        }
    } else {
        LockLayout(
            icon = { LockBadge(Icons.Default.Lock) },
            title = "Paisa is locked",
            body = "Enter your PIN to see your accounts."
        ) {
            PinField(
                value = pin,
                onValueChange = { pin = it.filter { c -> c in '0'..'9' }.take(PinHash.MAX_LENGTH) },
                label = "PIN",
                enabled = !checking && waitMs <= 0,
                onDone = submit
            )
            message?.let {
                Spacer(Modifier.height(10.dp))
                LockErrorNote(it)
            }
            Spacer(Modifier.height(18.dp))
            Button(
                onClick = submit,
                enabled = !checking && waitMs <= 0 && pin.length >= PinHash.MIN_LENGTH,
                contentPadding = PaddingValues(horizontal = 26.dp, vertical = 14.dp)
            ) { Text(if (checking) "Checking" else "Unlock") }

            if (canUseBiometric && activity != null) {
                Spacer(Modifier.height(10.dp))
                TextButton(onClick = {
                    showPin = false
                    message = null
                    triggerBiometric()
                }) {
                    Icon(Icons.Default.Fingerprint, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Use fingerprint")
                }
            }
        }
    }
}

/**
 * Picks a PIN and confirms it. Used for the first run and for a later change.
 * [onCancel] is null on the first run, where there is nothing to go back to.
 */
@Composable
private fun PinSetup(
    title: String,
    body: String,
    onCancel: (() -> Unit)?,
    onChosen: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

    val save: () -> Unit = {
        when {
            !PinHash.isAcceptable(first) ->
                message = "Use ${PinHash.MIN_LENGTH} to ${PinHash.MAX_LENGTH} digits."

            first != second -> message = "The two PINs are different."
            else -> {
                saving = true
                message = null
                scope.launch {
                    // Hashing a PIN is slow on purpose, so it stays off the main thread.
                    withContext(Dispatchers.Default) { onChosen(first) }
                    saving = false
                }
            }
        }
    }

    LockLayout(
        icon = { LockBadge(Icons.Default.Lock) },
        title = title,
        body = body
    ) {
        PinField(
            value = first,
            onValueChange = { first = it.filter { c -> c in '0'..'9' }.take(PinHash.MAX_LENGTH) },
            label = "New PIN",
            enabled = !saving,
            onDone = {}
        )
        Spacer(Modifier.height(12.dp))
        PinField(
            value = second,
            onValueChange = { second = it.filter { c -> c in '0'..'9' }.take(PinHash.MAX_LENGTH) },
            label = "Repeat the PIN",
            enabled = !saving,
            onDone = save
        )
        message?.let {
            Spacer(Modifier.height(10.dp))
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center
            )
        }
        Spacer(Modifier.height(18.dp))
        Button(
            onClick = save,
            enabled = !saving,
            contentPadding = PaddingValues(horizontal = 26.dp, vertical = 14.dp)
        ) { Text(if (saving) "Saving" else "Save PIN") }
        if (onCancel != null) {
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = onCancel, enabled = !saving) { Text("Cancel") }
        }
    }
}

/** Asks for the current PIN before letting the user pick a new one. */
@Composable
fun ChangePin(onFinished: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var current by remember { mutableStateOf("") }
    var confirmed by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }

    if (confirmed) {
        PinSetup(
            title = "Pick a new PIN",
            body = "The old PIN stops working as soon as this one is saved.",
            onCancel = onFinished,
            onChosen = { pin ->
                AppLock.setPin(ctx, pin)
                onFinished()
            }
        )
        return
    }

    LockLayout(
        icon = { LockBadge(Icons.Default.Lock) },
        title = "Change your PIN",
        body = "Enter the PIN you use now."
    ) {
        val submit: () -> Unit = {
            if (!checking) {
                checking = true
                scope.launch {
                    val outcome = withContext(Dispatchers.Default) { AppLock.tryPin(ctx, current) }
                    checking = false
                    current = ""
                    when (outcome) {
                        is AppLock.Attempt.Ok -> confirmed = true
                        is AppLock.Attempt.Wrong ->
                            message = if (outcome.waitMs > 0) waitMessage(outcome.waitMs)
                            else "That PIN is not right."

                        is AppLock.Attempt.TooSoon -> message = waitMessage(outcome.waitMs)
                    }
                }
            }
        }
        PinField(
            value = current,
            onValueChange = { current = it.filter { c -> c in '0'..'9' }.take(PinHash.MAX_LENGTH) },
            label = "Current PIN",
            enabled = !checking,
            onDone = submit
        )
        message?.let {
            Spacer(Modifier.height(10.dp))
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center
            )
        }
        Spacer(Modifier.height(18.dp))
        Button(
            onClick = submit,
            enabled = !checking && current.length >= PinHash.MIN_LENGTH,
            contentPadding = PaddingValues(horizontal = 26.dp, vertical = 14.dp)
        ) { Text("Continue") }
        Spacer(Modifier.height(4.dp))
        TextButton(onClick = onFinished, enabled = !checking) { Text("Cancel") }
    }
}

/**
 * A wrong-PIN or cooldown message, in a container rather than bare red text so it's not
 * colour-only, and announced immediately (an assertive live region) so a screen-reader user
 * doesn't have to swipe back onto it after a failed try.
 */
@Composable
private fun LockErrorNote(text: String) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive }
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.ErrorOutline, null, Modifier.size(15.dp),
                tint = MaterialTheme.colorScheme.onErrorContainer
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun LockLayout(
    icon: @Composable () -> Unit,
    title: String,
    body: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        // Scrollable rather than a centred box: at a large font scale the PIN field and
        // Unlock button used to fall off the bottom of the only screen that lets you in.
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            icon()
            Spacer(Modifier.height(24.dp))
            Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.heading())
            Spacer(Modifier.height(14.dp))
            Text(
                body,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
            content()
        }
    }
}

@Composable
private fun LockBadge(icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Box(
        Modifier.size(88.dp).clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer),
        Alignment.Center
    ) {
        Icon(
            icon, null, Modifier.size(38.dp),
            tint = MaterialTheme.colorScheme.onPrimaryContainer
        )
    }
}

@Composable
private fun PinField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    enabled: Boolean,
    onDone: () -> Unit
) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        enabled = enabled,
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { onDone() }),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                    if (visible) "Hide PIN" else "Show PIN"
                )
            }
        },
        modifier = Modifier.widthIn(max = 240.dp)
    )
}

private fun waitMessage(waitMs: Long): String {
    val seconds = ((waitMs + 999) / 1000).toInt()
    if (seconds < 60) return "Too many wrong tries. Wait $seconds seconds."
    val minutes = (seconds + 59) / 60
    return "Too many wrong tries. Wait $minutes minutes."
}

/**
 * Only the sensors Android rates as strong. A weak sensor, such as plain camera
 * face matching, is not a good enough gate for someone's bank balances. Phones
 * without a strong sensor simply use the PIN, which is no worse off.
 */
private val BIOMETRIC_KINDS = BiometricManager.Authenticators.BIOMETRIC_STRONG

private fun biometricReady(ctx: Context): Boolean =
    BiometricManager.from(ctx).canAuthenticate(BIOMETRIC_KINDS) ==
            BiometricManager.BIOMETRIC_SUCCESS

/**
 * Shows the system fingerprint or face prompt. Anything other than success, a
 * cancel included, simply leaves the PIN as the way in.
 */
private fun askBiometric(
    activity: FragmentActivity,
    onSuccess: () -> Unit,
    onUsePin: () -> Unit,
    onUnavailable: (String?) -> Unit
) {
    val prompt = BiometricPrompt(
        activity,
        ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                when (errorCode) {
                    BiometricPrompt.ERROR_NEGATIVE_BUTTON -> onUsePin()
                    BiometricPrompt.ERROR_USER_CANCELED,
                    BiometricPrompt.ERROR_CANCELED -> onUnavailable(null)
                    else -> onUnavailable(errString.toString())
                }
            }
        }
    )
    prompt.authenticate(
        BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Paisa")
            .setSubtitle("Your balances and bank messages are locked")
            .setNegativeButtonText("Use PIN")
            .setAllowedAuthenticators(BIOMETRIC_KINDS)
            .setConfirmationRequired(false)
            .build()
    )
}

private fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
}
