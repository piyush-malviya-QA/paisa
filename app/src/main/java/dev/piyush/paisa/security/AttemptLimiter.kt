package dev.piyush.paisa.security

/**
 * Slows down someone guessing at the PIN.
 *
 * A few wrong tries cost nothing, because people mistype. After that every
 * further wrong try doubles the wait, up to a cap. Ten thousand guesses at four
 * digits stops being an afternoon's work.
 *
 * The state is passed in and handed back rather than held here, so the caller
 * can keep it on disk. An attacker who force stops the app must not get a fresh
 * set of free guesses.
 */
object AttemptLimiter {

    private const val FREE_ATTEMPTS = 5
    private const val FIRST_PENALTY_MS = 30_000L
    private const val MAX_PENALTY_MS = 15 * 60_000L
    private const val MAX_DOUBLINGS = 20
    private const val SEP = ":"

    data class State(val failures: Int = 0, val lockedUntil: Long = 0L)

    /** Milliseconds the user still has to wait. Zero means they may try now. */
    fun waitFor(state: State, now: Long): Long = (state.lockedUntil - now).coerceAtLeast(0L)

    fun onWrongPin(state: State, now: Long): State {
        val failures = state.failures + 1
        if (failures <= FREE_ATTEMPTS) return State(failures, state.lockedUntil)
        val doublings = (failures - FREE_ATTEMPTS - 1).coerceAtMost(MAX_DOUBLINGS)
        val penalty = minOf(FIRST_PENALTY_MS shl doublings, MAX_PENALTY_MS)
        return State(failures, now + penalty)
    }

    fun onRightPin(): State = State()

    fun encode(state: State): String = "${state.failures}$SEP${state.lockedUntil}"

    fun decode(text: String?): State {
        val parts = text?.split(SEP) ?: return State()
        if (parts.size != 2) return State()
        val failures = parts[0].toIntOrNull() ?: return State()
        val lockedUntil = parts[1].toLongOrNull() ?: return State()
        return State(failures, lockedUntil)
    }
}
