package com.dmlabs.calcyou

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale

/** Keep the entered decimal as a string. No Float/Double conversion or premature rounding. */
internal object CurrencyAmount {
    const val MAX_INTEGER = 18
    const val MAX_FRACTION = 8

    fun press(current: String, key: String): String = when (key) {
        "AC" -> "0"
        "back" -> current.dropLast(1).ifEmpty { "0" }
        "." -> if ('.' in current) current else "$current."
        in "0".."9" -> {
            if (key.length != 1) current
            else if ('.' in current) {
                if (current.substringAfter('.').length >= MAX_FRACTION) current else current + key
            } else if (current == "0") key
            else if (current.length >= MAX_INTEGER) current else current + key
        }
        else -> current
    }

    fun parse(value: String): BigDecimal? = if (value.matches(Regex("[0-9]{1,$MAX_INTEGER}(\\.[0-9]{0,$MAX_FRACTION})?"))) {
        value.toBigDecimalOrNull()
    } else null

    fun entry(value: String, locale: Locale): String {
        val number = NumberFormat.getIntegerInstance(locale)
        val integer = value.substringBefore('.').toBigDecimalOrNull() ?: BigDecimal.ZERO
        val separator = java.text.DecimalFormatSymbols.getInstance(locale).decimalSeparator
        return number.format(integer) + if ('.' in value) separator + value.substringAfter('.') else ""
    }

    /** Present the exact computed value at readable precision. Mark otherwise lost tiny values. */
    data class Display(val text: String, val belowThreshold: Boolean)

    fun result(value: BigDecimal, locale: Locale): Display {
        val minimum = BigDecimal("0.00000001")
        val format = NumberFormat.getNumberInstance(locale).apply {
            maximumFractionDigits = MAX_FRACTION
            minimumFractionDigits = 0
            roundingMode = RoundingMode.HALF_UP
        }
        val below = value.signum() != 0 && value.abs() < minimum
        val display = format.format(if (below) minimum else value)
        return Display(display, below)
    }
}
