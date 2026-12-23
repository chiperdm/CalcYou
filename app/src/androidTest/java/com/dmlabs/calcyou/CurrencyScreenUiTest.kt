package com.dmlabs.calcyou

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.dmlabs.calcyou.currency.CurrencyResult
import com.dmlabs.calcyou.currency.RateSnapshot
import com.dmlabs.calcyou.currency.RateStatus
import com.dmlabs.calcyou.ui.theme.CalcYouTheme
import java.math.BigDecimal
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Synthetic quotes are test fixtures only; no network or production cache is touched. */
class CurrencyScreenUiTest {
    @get:Rule val rule = createComposeRule()

    private fun source(hasRates: Boolean): CurrencyUiSource = object : CurrencyUiSource {
        val now = System.currentTimeMillis()
        val table = if (hasRates) RateSnapshot(now - 60_000L, now, now + 3_600_000L, mapOf(
            "USD" to BigDecimal.ONE, "KZT" to BigDecimal("500"), "EUR" to BigDecimal("0.92"),
            "RUB" to BigDecimal("80"), "GBP" to BigDecimal("0.75"), "CNY" to BigDecimal("7.5"),
            "JPY" to BigDecimal("150")
        )) else null
        override suspend fun cached() = table
        override suspend fun refresh(force: Boolean) = CurrencyResult(table, if (table != null) RateStatus.UPDATED else RateStatus.UNAVAILABLE)
    }

    private fun node(tag: String) = rule.onNodeWithTag(tag)
    private fun value(value: String): String {
        val locale = InstrumentationRegistry.getInstrumentation().targetContext.resources.configuration.locales[0]
        return CurrencyAmount.result(BigDecimal(value), locale).text
    }

    @Test fun immediateConversionSwapAndRestoration() {
        val restoration = StateRestorationTester(rule)
        val fixture = source(true)
        restoration.setContent { CalcYouTheme { CurrencyScreen({}, fixture) } }
        rule.waitUntil(5000) { runCatching { node("currency-result").fetchSemanticsNode().config.toString().contains(value("500")) }.getOrDefault(false) }
        node("currency-result").assertTextEquals(value("500"))
        node("currency-key-2").performClick()
        node("currency-result").assertTextEquals(value("6000"))
        node("currency-swap").performScrollTo().performClick()
        node("currency-result").assertTextEquals(value("0.024"))
        restoration.emulateSavedInstanceStateRestore()
        node("currency-result").assertTextEquals(value("0.024"))
    }

    @Test fun pickerSearchWithInstantRecalculation() {
        val fixture = source(true)
        rule.setContent { CalcYouTheme { CurrencyScreen({}, fixture) } }
        node("currency-to").performScrollTo().performClick()
        node("currency-search").performTextInput("JPY")
        node("currency-option-JPY").performClick()
        node("currency-result").assertTextEquals(value("150"))
    }

    @Test fun unavailableRatesDoNotInventNumbersAndRefreshWorks() {
        val calls = AtomicInteger()
        val fixture = object : CurrencyUiSource {
            override suspend fun cached(): RateSnapshot? = null
            override suspend fun refresh(force: Boolean): CurrencyResult {
                calls.incrementAndGet()
                return CurrencyResult(null, RateStatus.UNAVAILABLE)
            }
        }
        rule.setContent { CalcYouTheme { CurrencyScreen({}, fixture) } }
        rule.waitUntil(5000) { calls.get() >= 1 }
        node("currency-result").assertTextEquals("—")
        node("currency-refresh").performScrollTo().performClick()
        rule.waitUntil(5000) { calls.get() >= 2 }
        assertTrue(calls.get() >= 2)
        node("currency-result").assertTextEquals("—")
    }
}
