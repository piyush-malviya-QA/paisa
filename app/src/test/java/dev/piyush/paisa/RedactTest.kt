package dev.piyush.paisa

import dev.piyush.paisa.data.Redact
import org.junit.Assert.*
import org.junit.Test

class RedactTest {

    @Test
    fun everyDigitBecomesANine() {
        assertEquals(
            "Rs.9999.99 debited from a/c XX9999 on 99-99-99",
            Redact.maskDigits("Rs.1450.75 debited from a/c XX4471 on 12-03-25")
        )
    }

    /** The shape has to survive, because the shape is what the parser reads. */
    @Test
    fun maskingKeepsTheLengthAndThePunctuation() {
        val input = "INR 1,23,456.78 credited"
        val masked = Redact.maskDigits(input)
        assertEquals(input.length, masked.length)
        assertTrue(masked.contains("9,99,999.99"))
        assertTrue(masked.startsWith("INR "))
        assertTrue(masked.endsWith(" credited"))
    }

    @Test
    fun textWithoutDigitsIsLeftAlone() {
        assertEquals("no numbers here", Redact.maskDigits("no numbers here"))
        assertEquals("", Redact.maskDigits(""))
    }

    @Test
    fun anAccountIdBecomesALabelWithNoDigitsInIt() {
        val r = Redact(listOf("HDFC:4471:BANK"))
        val label = r.label("HDFC:4471:BANK")
        assertFalse(label.contains("4471"))
        assertTrue(label.startsWith("HDFC"))
        assertTrue(label.contains("BANK"))
        assertEquals("the label must survive masking", label, Redact.maskDigits(label))
    }

    @Test
    fun theSameAccountAlwaysGetsTheSameLabel() {
        val r = Redact(listOf("HDFC:4471:BANK", "HDFC:9902:CARD"))
        assertEquals(r.label("HDFC:4471:BANK"), r.label("HDFC:4471:BANK"))
        assertNotEquals(r.label("HDFC:4471:BANK"), r.label("HDFC:9902:CARD"))
    }

    @Test
    fun cleaningSwapsTheAccountThenTakesTheDigits() {
        val r = Redact(listOf("HDFC:4471:BANK"))
        val label = r.label("HDFC:4471:BANK")
        val cleaned = r.clean("balance 12500.0 saved to HDFC:4471:BANK")
        assertEquals("balance 99999.9 saved to $label", cleaned)
        assertFalse(cleaned.contains("4471"))
        assertFalse(cleaned.contains("12500"))
    }

    @Test
    fun anUnknownAccountStillLosesItsDigits() {
        val r = Redact(listOf("HDFC:4471:BANK"))
        assertEquals("saved to SBIN:9999:CARD", r.clean("saved to SBIN:3388:CARD"))
    }

    @Test
    fun labelsRunPastTheAlphabet() {
        assertEquals("a", Redact.letters(0))
        assertEquals("z", Redact.letters(25))
        assertEquals("aa", Redact.letters(26))
        assertEquals("ab", Redact.letters(27))
    }
}
