package dev.piyush.paisa.security

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The lock in front of the app.
 *
 * Everything Paisa knows sits behind this: balances, card numbers and the bank
 * messages themselves. The phone's own lock screen is not enough, because a
 * phone is often handed over already unlocked.
 *
 * The state lives in the process, not on disk, so the app always starts locked.
 */
object AppLock {

    private const val PIN_RECORD = "pin_record"
    private const val ATTEMPTS = "pin_attempts"

    private const val LOCK_PREFS = "paisa_lock"
    private const val KEY_RELOCK_GRACE = "relockGraceMs"
    private const val KEY_AMOUNTS_VISIBLE = "amountsVisible"

    /** The re-lock delays offered in Setup. Immediate is the default. */
    val RELOCK_GRACE_CHOICES = listOf(0L, 10_000L, 30_000L)

    private val _locked = MutableStateFlow(true)
    val locked: StateFlow<Boolean> = _locked

    private val policy = LockPolicy()
    private var watching = false

    private val mainHandler = Handler(Looper.getMainLooper())
    private val relockRunnable = Runnable { lock() }

    /** What came of one PIN entry. */
    sealed class Attempt {
        object Ok : Attempt()
        data class Wrong(val waitMs: Long) : Attempt()
        data class TooSoon(val waitMs: Long) : Attempt()
    }

    /**
     * Follows the app in and out of the foreground. Safe to call more than once;
     * only the first call attaches the watcher.
     */
    @Synchronized
    fun watchAppLifecycle() {
        if (watching) return
        watching = true
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                mainHandler.removeCallbacks(relockRunnable)
                if (policy.onForeground(now())) lock()
            }

            override fun onStop(owner: LifecycleOwner) {
                if (policy.onBackground(now())) {
                    lock()
                } else {
                    // A grace period or an announced hand-off: lock anyway if the
                    // app is still in the background when it runs out.
                    policy.pendingRelockAt()?.let { at ->
                        mainHandler.postDelayed(relockRunnable, (at - now()).coerceAtLeast(0L))
                    }
                }
            }
        })
    }

    /**
     * How long the app may sit in the background before it locks. Set by the
     * user in Setup; zero means lock the moment it leaves the screen.
     */
    fun relockGraceMs(ctx: Context): Long {
        val stored = lockPrefs(ctx).getLong(KEY_RELOCK_GRACE, 0L)
        policy.relockGraceMs = stored
        return stored
    }

    fun setRelockGrace(ctx: Context, ms: Long) {
        lockPrefs(ctx).edit().putLong(KEY_RELOCK_GRACE, ms).apply()
        policy.relockGraceMs = ms
    }

    /**
     * Whether Home/Accounts show real figures or the dot mask. Behind the PIN
     * lock already, so this is a convenience toggle, not a security boundary.
     */
    fun amountsVisible(ctx: Context): Boolean =
        lockPrefs(ctx).getBoolean(KEY_AMOUNTS_VISIBLE, true)

    fun setAmountsVisible(ctx: Context, visible: Boolean) {
        lockPrefs(ctx).edit().putBoolean(KEY_AMOUNTS_VISIBLE, visible).apply()
    }

    private fun lockPrefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(LOCK_PREFS, Context.MODE_PRIVATE)

    fun lock() {
        _locked.value = true
    }

    fun unlock() {
        _locked.value = false
    }

    /**
     * Says that the app is about to open the dialer or the share sheet, so
     * coming straight back does not ask for the PIN again. See [LockPolicy].
     */
    fun expectHandoff() = policy.expectHandoff(now())

    fun hasPin(ctx: Context): Boolean = storedPin(ctx) != null

    fun setPin(ctx: Context, pin: String) {
        require(PinHash.isAcceptable(pin)) { "A PIN is 4 to 12 digits" }
        SecureStore.write(ctx.applicationContext, PIN_RECORD, PinHash.record(pin))
        saveAttempts(ctx, AttemptLimiter.onRightPin())
    }

    /** Milliseconds left on a lockout, or zero when the user may try now. */
    fun waitBeforeNextTry(ctx: Context): Long =
        AttemptLimiter.waitFor(loadAttempts(ctx), now())

    fun tryPin(ctx: Context, pin: String): Attempt {
        val now = now()
        val state = loadAttempts(ctx)
        val wait = AttemptLimiter.waitFor(state, now)
        if (wait > 0) return Attempt.TooSoon(wait)

        val record = storedPin(ctx)
        if (record != null && PinHash.matches(pin, record)) {
            saveAttempts(ctx, AttemptLimiter.onRightPin())
            unlock()
            return Attempt.Ok
        }
        val next = AttemptLimiter.onWrongPin(state, now)
        saveAttempts(ctx, next)
        return Attempt.Wrong(AttemptLimiter.waitFor(next, now))
    }

    /** Biometric hardware answered for the user, so the lockout resets too. */
    fun unlockByBiometric(ctx: Context) {
        unlock()
        // The prompt calls back on the main thread and clearing the count writes
        // to disk, so that part steps aside.
        val app = ctx.applicationContext
        Thread { runCatching { saveAttempts(app, AttemptLimiter.onRightPin()) } }.start()
    }

    /**
     * A PIN record the Keystore can no longer open is treated as no PIN at all.
     * The user is asked to set one again, which is the only way forward.
     */
    private fun storedPin(ctx: Context): String? =
        runCatching { SecureStore.read(ctx.applicationContext, PIN_RECORD) }.getOrNull()

    private fun loadAttempts(ctx: Context): AttemptLimiter.State =
        AttemptLimiter.decode(
            runCatching { SecureStore.read(ctx.applicationContext, ATTEMPTS) }.getOrNull()
        )

    private fun saveAttempts(ctx: Context, state: AttemptLimiter.State) {
        SecureStore.write(ctx.applicationContext, ATTEMPTS, AttemptLimiter.encode(state))
    }

    private fun now() = System.currentTimeMillis()
}
