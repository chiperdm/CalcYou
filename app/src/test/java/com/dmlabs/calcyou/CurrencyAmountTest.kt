package com.dmlabs.calcyou

import java.math.BigDecimal
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class CurrencyAmountTest {
    @Test fun decimalEntryAndDeletion() {
        val raw = listOf("8", ".", "0", "5", ".", "2").fold("0", CurrencyAmount::press)
        assertEquals("8.052", raw)
        assertEquals(BigDecimal("8.052"), CurrencyAmount.parse(raw))
        assertEquals("8.05", CurrencyAmount.press(raw, "back"))
        assertEquals("0", CurrencyAmount.press(raw, "AC"))
        assertEquals("0", CurrencyAmount.press("0", "back"))
    }
    @Test fun lengthsBoundedWithNoDoubleConversion() {
        val max = List(25){"9"}.fold("0", CurrencyAmount::press)
        assertEquals(18, max.length)
        val precise = List(20){"1"}.fold("$max.", CurrencyAmount::press)
        assertEquals(26, precise.count(Char::isDigit))
        assertEquals(BigDecimal("999999999999999999.11111111"), CurrencyAmount.parse(precise))
        assertNull(CurrencyAmount.parse("1e12"))
        assertNull(CurrencyAmount.parse("NaN"))
    }
    @Test fun localeAndTinyRates() {
        assertTrue(CurrencyAmount.entry("1200.50", Locale("ru")).endsWith(",50"))
        assertEquals("1,200.50", CurrencyAmount.entry("1200.50", Locale.US))
        val tiny = CurrencyAmount.result(BigDecimal("0.0000000012"), Locale.US)
        assertTrue(tiny.belowThreshold)
        assertEquals("0.00000001", tiny.text)
        assertEquals("27,123.5", CurrencyAmount.result(BigDecimal("27123.50"), Locale.US).text)
        assertFalse(CurrencyAmount.result(BigDecimal.ZERO, Locale.US).belowThreshold)
    }
}
