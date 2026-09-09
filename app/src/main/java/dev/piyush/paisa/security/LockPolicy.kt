package dev.piyush.paisa.security

/**
 * Decides when the app has to ask for the PIN again.
 *
 * By default the app locks the moment it leaves the screen. "Lock after N
 * seconds in the background" is offered as a choice, because those N seconds are
 * also the window in which someone who picked up the phone can read every
 * balance; it is off unless the user turns it on in Setup, and [relockGraceMs]
 * carries their choice.
 *
 * One case is always exempt from locking. Paisa itself opens the dialer for a
 * missed call balance and the share sheet for a diagnostics file. It announces
 * those through [expectHandoff] first, and only a return from an announced
 * hand-off comes back unlocked. A hand-off the user wanders away from still
 * locks, once [handoffReturnMs] has passed.
 *
 * The clock is passed in so this can be tested without waiting for real time.
 */
class LockPolicy(
    private val handoffWindowMs: Long = 5_000L,
    private val handoffReturnMs: Long = 60_000L
) {

    /**
     * How long a plain trip to the background may last before the app locks.
     * Zero, the default, means lock immediately. Set from the user's choice in
     * Setup.
     */
    @Volatile var relockGraceMs: Long = 0L

    private var handoffAt: Long? = null
    private var returnBy: Long? = null

    /** Called just before the app opens the dialer or the share sheet. */
    fun expectHandoff(now: Long) {
        handoffAt = now
    }

    /**
     * True when the app should lock as it leaves the screen. When it returns
     * false, [pendingRelockAt] gives the time by which the app must lock anyway
     * if it has not come back.
     */
    fun onBackground(now: Long): Boolean {
        val announced = handoffAt
        handoffAt = null
        val handingOff = announced != null && now - announced <= handoffWindowMs
        returnBy = when {
            handingOff -> now + handoffReturnMs
            relockGraceMs > 0L -> now + relockGraceMs
            else -> null
        }
        return returnBy == null
    }

    /** The moment a backgrounded app must lock by, or null if it already locked. */
    fun pendingRelockAt(): Long? = returnBy

    /** True when the app should lock as it comes back to the screen. */
    fun onForeground(now: Long): Boolean {
        val deadline = returnBy
        returnBy = null
        return deadline == null || now > deadline
    }
}
