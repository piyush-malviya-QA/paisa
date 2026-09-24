package dev.piyush.paisa

import dev.piyush.paisa.security.LockPolicy
import org.junit.Assert.*
import org.junit.Test

class LockPolicyTest {

    private fun policy() = LockPolicy(handoffWindowMs = 5_000L, handoffReturnMs = 60_000L)

    @Test
    fun leavingTheAppLocksIt() {
        val p = policy()
        assertTrue("pressing home must lock", p.onBackground(1_000))
    }

    @Test
    fun comingBackAfterAnOrdinaryDepartureAsksAgain() {
        val p = policy()
        p.onBackground(1_000)
        assertTrue(p.onForeground(2_000))
    }

    /** The dialer for a missed call balance is the app's own doing, not the user leaving. */
    @Test
    fun anAnnouncedHandoffComesBackUnlocked() {
        val p = policy()
        p.expectHandoff(1_000)
        assertFalse("the dialer is not the user leaving", p.onBackground(1_200))
        assertFalse("and coming straight back is not either", p.onForeground(9_000))
    }

    @Test
    fun aHandoffTheUserWandersAwayFromStillLocks() {
        val p = policy()
        p.expectHandoff(1_000)
        assertFalse(p.onBackground(1_200))
        assertTrue("gone for over a minute", p.onForeground(1_200 + 60_001))
    }

    /**
     * The system permission dialog (SMS on first run, notifications right
     * after) backgrounds the Activity exactly like the dialer or the share
     * sheet. Treating it as an ordinary departure - a zero-second relock
     * grace locks the app while the dialog is still up, which tears down the
     * launcher that would otherwise receive the grant result.
     */
    @Test
    fun aPermissionDialogIsAHandoffToo() {
        val p = policy()
        p.expectHandoff(1_000)
        assertFalse("granting a permission is not the user leaving", p.onBackground(1_200))
        assertFalse("and coming back once granted is not either", p.onForeground(1_500))
    }

    /** A hand-off that never turned into one must not excuse a later departure. */
    @Test
    fun aStaleHandoffIsIgnored() {
        val p = policy()
        p.expectHandoff(1_000)
        assertTrue(p.onBackground(1_000 + 5_001))
    }

    @Test
    fun withAGracePeriodAQuickTripBackStaysUnlocked() {
        val p = policy().apply { relockGraceMs = 10_000L }
        assertFalse("a short absence within the grace does not lock", p.onBackground(1_000))
        assertFalse(p.onForeground(1_000 + 9_999))
    }

    @Test
    fun withAGracePeriodALongAbsenceLocks() {
        val p = policy().apply { relockGraceMs = 10_000L }
        assertFalse(p.onBackground(1_000))
        assertTrue(p.onForeground(1_000 + 10_001))
    }

    @Test
    fun aGraceOfZeroLocksImmediately() {
        val p = policy().apply { relockGraceMs = 0L }
        assertTrue(p.onBackground(1_000))
        assertNull(p.pendingRelockAt())
    }

    @Test
    fun theExcuseIsSpentAfterOneReturn() {
        val p = policy()
        p.expectHandoff(1_000)
        assertFalse(p.onBackground(1_200))
        assertFalse(p.onForeground(2_000))
        assertTrue("the next departure is a real one", p.onBackground(3_000))
        assertTrue(p.onForeground(4_000))
    }
}
