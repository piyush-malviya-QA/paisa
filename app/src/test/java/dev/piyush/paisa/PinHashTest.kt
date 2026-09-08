package dev.piyush.paisa

import dev.piyush.paisa.security.PinHash
import org.junit.Assert.*
import org.junit.Test

class PinHashTest {

    @Test
    fun theRightPinMatchesItsOwnRecord() {
        val record = PinHash.record("246810")
        assertTrue(PinHash.matches("246810", record))
    }

    @Test
    fun aWrongPinDoesNotMatch() {
        val record = PinHash.record("246810")
        assertFalse(PinHash.matches("246811", record))
        assertFalse(PinHash.matches("", record))
        assertFalse(PinHash.matches("2468100", record))
    }

    /** The whole point: what is stored must not give the PIN back. */
    @Test
    fun theRecordDoesNotContainThePin() {
        val record = PinHash.record("135790")
        assertFalse(record.contains("135790"))
    }

    /** Two people with the same PIN must not end up with the same record. */
    @Test
    fun theSamePinGivesADifferentRecordEachTime() {
        val first = PinHash.record("4321")
        val second = PinHash.record("4321")
        assertNotEquals(first, second)
        assertTrue(PinHash.matches("4321", first))
        assertTrue(PinHash.matches("4321", second))
    }

    @Test
    fun aDamagedRecordSimplyFails() {
        assertFalse(PinHash.matches("1234", ""))
        assertFalse(PinHash.matches("1234", "nonsense"))
        assertFalse(PinHash.matches("1234", "1:2"))
        assertFalse(PinHash.matches("1234", "notanumber:c2FsdA==:aGFzaA=="))
    }

    @Test
    fun onlyDigitsOfTheRightLengthAreAccepted() {
        assertTrue(PinHash.isAcceptable("1234"))
        assertTrue(PinHash.isAcceptable("123456789012"))
        assertFalse(PinHash.isAcceptable("123"))
        assertFalse(PinHash.isAcceptable("1234567890123"))
        assertFalse(PinHash.isAcceptable("12a4"))
        assertFalse(PinHash.isAcceptable(""))
    }
}
