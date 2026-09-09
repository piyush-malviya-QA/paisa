package dev.piyush.paisa

import dev.piyush.paisa.ui.money
import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetAndFormattingTest {

    @Test
    fun moneyPreservesTwoDecimalsWithoutRounding() {
        assertEquals("₹1,234.56", money(1234.56))
        assertEquals("₹1,234.50", money(1234.50))
        assertEquals("₹1,234.00", money(1234.0))
        assertEquals("₹0.99", money(0.99))
        assertEquals("-₹50.25", money(-50.25))
        assertEquals("--", money(null))
    }
}
