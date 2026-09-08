package dev.piyush.paisa.security

/**
 * Decides when the app has to ask for the PIN again.
 *
 * The plain answer, "lock after N seconds in the background", is the wrong one
 * here. Those N seconds are exactly the window in which someone who picked up
 * the phone can read every balance.
 *
 * So the app locks the moment it leaves the screen, with one exception. Paisa
 * itself opens the dialer for a missed call balance and the share sheet for a
 * diagnostics file. It announces those through [expectHandoff] first, and only
 * a return from an announced hand-off comes back unlocked. A hand-off the user
 * wanders away from still locks, once [handoffReturnMs] has passed.
 *
 * The clock is passed in so this can be tested without waiting for real time.
 */
class LockPolicy(
    private val handoffWindowMs: Long = 5_000L,
    private val handoffReturnMs: Long = 60_000L
) {

    private var handoffAt: Long? = null
    private var returnBy: Long? = null

    /** Called just before the app opens the dialer or the share sheet. */
    fun expectHandoff(now: Long) {
        handoffAt = now
    }

    /** True when the app should lock as it leaves the screen. */
    fun onBackground(now: Long): Boolean {
        val announced = handoffAt
        handoffAt = null
        val handingOff = announced != null && now - announced <= handoffWindowMs
        returnBy = if (handingOff) now + handoffReturnMs else null
        return !handingOff
    }

    /** True when the app should lock as it comes back to the screen. */
    fun onForeground(now: Long): Boolean {
        val deadline = returnBy
        returnBy = null
        return deadline == null || now > deadline
    }
}
