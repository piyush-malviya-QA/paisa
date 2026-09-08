package dev.piyush.paisa.security

import android.content.Context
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

    private val _locked = MutableStateFlow(true)
    val locked: StateFlow<Boolean> = _locked

    private val policy = LockPolicy()
    private var watching = false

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
                if (policy.onForeground(now())) lock()
            }

            override fun onStop(owner: LifecycleOwner) {
                if (policy.onBackground(now())) lock()
            }
        })
    }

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
