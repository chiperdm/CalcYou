package com.dmlabs.calcyou.currency

import java.math.BigDecimal
import java.math.MathContext
import java.util.Collections
import java.util.Currency
import java.util.Locale

object CurrencyCatalog {
    val majors = listOf("KZT", "USD", "EUR", "RUB", "GBP", "CNY", "JPY", "CHF", "CAD", "AUD", "TRY", "AED", "KRW", "INR")
    internal val required = majors.take(7)
    private val codePattern = Regex("[A-Z]{3}")
    internal fun validCode(code: String) = codePattern.matches(code)

    fun label(code: String, locale: Locale = Locale.getDefault()): String =
        try { Currency.getInstance(code).getDisplayName(locale) } catch (_: IllegalArgumentException) { code }

    /** Search ISO codes and local/English names. Unknown but valid provider codes remain selectable. */
    fun search(query: String, codes: Collection<String>, locale: Locale = Locale.getDefault()): List<String> {
        val q = query.trim()
        return codes.asSequence().filter(::validCode).distinct().filter {
            q.isEmpty() || it.contains(q, ignoreCase = true) ||
                label(it, locale).contains(q, ignoreCase = true) || label(it, Locale.ENGLISH).contains(q, ignoreCase = true)
        }.sortedWith(compareBy<String> { majors.indexOf(it).takeIf { index -> index >= 0 } ?: Int.MAX_VALUE }.thenBy { it }).toList()
    }
}

class RateSnapshot internal constructor(
    val updatedAtMillis: Long,
    val fetchedAtMillis: Long,
    val nextUpdateMillis: Long,
    rates: Map<String, BigDecimal>,
) {
    val rates: Map<String, BigDecimal> = Collections.unmodifiableMap(LinkedHashMap(rates))
    init {
        require(updatedAtMillis in 946684800000L..16725225600000L)
        require(nextUpdateMillis > updatedAtMillis && nextUpdateMillis - updatedAtMillis <= 8 * DAY)
        require(fetchedAtMillis > 0 && rates.size in CurrencyCatalog.required.size..300)
        require(CurrencyCatalog.required.all(rates::containsKey))
        require(rates.getValue("USD").compareTo(BigDecimal.ONE) == 0)
        require(rates.all { (code, rate) ->
            CurrencyCatalog.validCode(code) && rate.signum() > 0 && rate.precision() <= 48 &&
                rate.scale() in -24..32 && rate.compareTo(MAX_RATE) <= 0
        })
    }

    /** All quotes use one common USD base. Never pass through Double, or round the intermediate leg. */
    fun convert(amount: BigDecimal, from: String, to: String): BigDecimal? {
        val source = rates[from] ?: return null
        val target = rates[to] ?: return null
        if (amount.precision() > 128 || amount.scale() !in -128..128) return null
        return if (from == to) amount else amount.multiply(target).divide(source, MathContext.DECIMAL128)
    }

    private companion object { val MAX_RATE = BigDecimal("1E+14") }
}

internal const val HOUR = 3_600_000L
internal const val DAY = 24L * HOUR

enum class RateStatus { FRESH, UPDATED, THROTTLED, UNAVAILABLE, CACHED_ERROR }
data class CurrencyResult(val snapshot: RateSnapshot?, val status: RateStatus)
