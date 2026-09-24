package dev.piyush.paisa

import dev.piyush.paisa.update.UpdateChecker
import org.junit.Assert.*
import org.junit.Test

/**
 * The one bit of UpdateChecker.kt that runs without Android or a network call:
 * the version comparison that decides whether the update dialog shows at all.
 */
class UpdateCheckerTest {

    @Test
    fun aHigherVersionCodeIsNewer() {
        assertTrue(UpdateChecker.isNewer(latestVersionCode = 10, currentVersionCode = 9))
    }

    @Test
    fun theSameVersionCodeIsNotNewer() {
        assertFalse(UpdateChecker.isNewer(latestVersionCode = 9, currentVersionCode = 9))
    }

    @Test
    fun aLowerVersionCodeIsNotNewer() {
        assertFalse(UpdateChecker.isNewer(latestVersionCode = 8, currentVersionCode = 9))
    }
}
