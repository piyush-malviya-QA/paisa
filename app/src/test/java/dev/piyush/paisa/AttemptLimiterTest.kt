package dev.piyush.paisa

import dev.piyush.paisa.security.AttemptLimiter
import org.junit.Assert.*
import org.junit.Test

class AttemptLimiterTest {

    private val now = 1_000_000L

    private fun after(wrongTries: Int): AttemptLimiter.State {
        var state = AttemptLimiter.State()
        repeat(wrongTries) { state = AttemptLimiter.onWrongPin(state, now) }
        return state
    }

    @Test
    fun aFewMistypesCostNothing() {
        val state = after(5)
        assertEquals(0L, AttemptLimiter.waitFor(state, now))
    }

    @Test
    fun theSixthWrongTryStartsTheWait() {
        val state = after(6)
        assertEquals(30_000L, AttemptLimiter.waitFor(state, now))
    }

    @Test
    fun everyFurtherTryDoublesTheWait() {
        assertEquals(60_000L, AttemptLimiter.waitFor(after(7), now))
        assertEquals(120_000L, AttemptLimiter.waitFor(after(8), now))
        assertEquals(240_000L, AttemptLimiter.waitFor(after(9), now))
    }

    @Test
    fun theWaitStopsGrowingAtFifteenMinutes() {
        assertEquals(900_000L, AttemptLimiter.waitFor(after(20), now))
        assertEquals(900_000L, AttemptLimiter.waitFor(after(60), now))
    }

    @Test
    fun theWaitRunsDownWithTheClock() {
        val state = after(6)
        assertEquals(10_000L, AttemptLimiter.waitFor(state, now + 20_000))
        assertEquals(0L, AttemptLimiter.waitFor(state, now + 30_000))
        assertEquals(0L, AttemptLimiter.waitFor(state, now + 99_000))
    }

    @Test
    fun theRightPinClearsEverything() {
        val state = AttemptLimiter.onRightPin()
        assertEquals(0, state.failures)
        assertEquals(0L, AttemptLimiter.waitFor(state, now))
    }

    /** The count is kept on disk, so force stopping the app must not reset it. */
    @Test
    fun theStateSurvivesBeingWrittenDown() {
        val state = after(7)
        val restored = AttemptLimiter.decode(AttemptLimiter.encode(state))
        assertEquals(state, restored)
        assertEquals(60_000L, AttemptLimiter.waitFor(restored, now))
    }

    @Test
    fun unreadableStateStartsFromZero() {
        assertEquals(AttemptLimiter.State(), AttemptLimiter.decode(null))
        assertEquals(AttemptLimiter.State(), AttemptLimiter.decode(""))
        assertEquals(AttemptLimiter.State(), AttemptLimiter.decode("rubbish"))
        assertEquals(AttemptLimiter.State(), AttemptLimiter.decode("a:b"))
    }
}
