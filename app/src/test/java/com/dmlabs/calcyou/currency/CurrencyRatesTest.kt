package com.dmlabs.calcyou.currency

import java.io.IOException
import java.math.BigDecimal
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class CurrencyRatesTest {
    // Deliberately synthetic quotes; not presented to users or bundled in releases.
    private val epoch = 1704067200000L
    private val table = mapOf("USD" to "1", "KZT" to "400.001234567890123456789",
        "EUR" to "0.8000000000", "RUB" to "80", "GBP" to "0.5", "CNY" to "6", "JPY" to "120"
    ).mapValues { BigDecimal(it.value) }
    private fun snapshot(updated: Long = epoch, fetched: Long = epoch, values: Map<String,BigDecimal> = table) =
        RateSnapshot(updated, fetched, updated + DAY, values)
    private class Store : RateStore {
        var value: CacheEntry? = null
        var retry = 0L
        override fun read() = value
        override fun replace(entry: CacheEntry) { value = entry; retry = 0 }
        override fun retryAt() = retry
        override fun retryAt(time: Long) { retry = time }
    }
    private inner class Fixture {
        val store = Store()
        var time = epoch
        var requests = 0
        var response = epoch.toString()
        var failure: Exception? = null
        var delayMs = 0L
        fun engine() = RateEngine(store, {
            requests++
            delay(delayMs)
            failure?.let { throw it }
            response
        }, { raw, fetched -> snapshot(raw.toLong(), fetched) }, { time })
    }
    @Test fun crossRateUsesExactPublishedDecimals() {
        val s = snapshot()
        assertEquals(0, BigDecimal("500.00154320986265432098625").compareTo(s.convert(BigDecimal.ONE,"EUR","KZT")))
        assertEquals(0, BigDecimal("0.8").compareTo(s.convert(BigDecimal.ONE,"USD","EUR")))
        assertEquals(0, BigDecimal("0").compareTo(s.convert(BigDecimal.ZERO,"JPY","RUB")))
        assertEquals(BigDecimal("12.340"), s.convert(BigDecimal("12.340"), "USD", "USD"))
        assertNull(s.convert(BigDecimal.ONE,"JPY","ZZZ"))
        assertNull(s.convert(BigDecimal("1E+99999999"),"USD","JPY"))
    }
    @Test fun invalidTablesNotAccepted() {
        for (bad in listOf(table - "KZT", table + ("GBP" to BigDecimal.ZERO),
                table + ("USD" to BigDecimal("0.99")), table + ("EUR" to BigDecimal("1E-999999")),
                table + ("bad" to BigDecimal.ONE))) {
            assertThrows(IllegalArgumentException::class.java) { snapshot(values = bad) }
        }
    }
    @Test fun catalogueSearchMatchesLocalAndEnglishAndIso() {
        val list = table.keys + "AED"
        assertEquals("KZT", CurrencyCatalog.search("",list).first())
        assertEquals(listOf("KZT"), CurrencyCatalog.search("kzt",list))
        assertTrue("EUR" in CurrencyCatalog.search("euro",list,Locale.forLanguageTag("ru")))
        assertTrue("RUB" in CurrencyCatalog.search("руб",list,Locale.forLanguageTag("ru")))
        assertEquals(emptyList<String>(),CurrencyCatalog.search("no such currency",list))
    }
    @Test fun coldCacheNoInventedDataAndOfflineRecreation() = runBlocking {
        val f = Fixture()
        assertNull(f.engine().cached())
        f.failure = IOException()
        assertEquals(RateStatus.UNAVAILABLE, f.engine().refresh(false).status)
        assertNull(f.store.value)
        f.time += 20_000
        f.failure = null
        assertEquals(RateStatus.UPDATED, f.engine().refresh(false).status)
        val restored = f.engine().cached()!!
        assertEquals(epoch, restored.updatedAtMillis)
        assertEquals(f.time, restored.fetchedAtMillis)
        assertEquals(epoch + DAY, restored.nextUpdateMillis)
        f.time += DAY
        f.failure = IOException()
        val old = f.engine().refresh(false)
        assertEquals(RateStatus.CACHED_ERROR,old.status)
        assertEquals(restored.rates,old.snapshot!!.rates)
        assertEquals(restored.updatedAtMillis,old.snapshot!!.updatedAtMillis)
    }
    @Test fun dailyAutoManualAndConcurrentRefreshAreCoalesced() = runBlocking {
        val f = Fixture()
        f.delayMs = 5
        val engine = f.engine()
        val statuses = List(7) { async { engine.refresh(false).status } }.awaitAll()
        assertEquals(1,statuses.count { it == RateStatus.UPDATED })
        assertEquals(1,f.requests)
        assertEquals(RateStatus.THROTTLED,f.engine().refresh(true).status)
        f.time += HOUR
        assertEquals(RateStatus.FRESH,f.engine().refresh(false).status)
        assertEquals(RateStatus.UPDATED,f.engine().refresh(true).status)
        f.time = epoch+DAY
        f.response = f.time.toString()
        assertEquals(RateStatus.UPDATED,f.engine().refresh(false).status)
        assertEquals(3,f.requests)
    }
    @Test fun malformedOlderOrFutureFeedCannotOverwriteGoodRates() = runBlocking {
        val f = Fixture()
        f.engine().refresh(false)
        val baseline = f.store.value
        for (response in listOf("corrupt",(epoch-DAY).toString(),(epoch+30*DAY).toString())) {
            f.time += DAY
            f.response = response
            val result = f.engine().refresh(false)
            assertEquals(RateStatus.CACHED_ERROR,result.status)
            assertEquals(epoch,result.snapshot!!.updatedAtMillis)
            assertEquals(baseline,f.store.value)
        }
    }
    @Test fun http429BackoffSurvivesRecreationAndClockRollback() = runBlocking {
        val f = Fixture()
        f.failure = ProviderBusy()
        assertEquals(RateStatus.UNAVAILABLE,f.engine().refresh(true).status)
        f.time += 19 * 60_000
        f.engine().refresh(true)
        assertEquals(1,f.requests)
        f.time += 61_000
        f.failure = null
        assertEquals(RateStatus.UPDATED,f.engine().refresh(true).status)
        f.store.retryAt(f.time + DAY)
        f.time -= 60*60_000
        f.engine().refresh(true)
        assertEquals(3,f.requests)
    }
    @Test fun corruptCacheIgnoredAndCancellationDoesNotReplaceQuotes() = runBlocking {
        val f = Fixture()
        f.store.value = CacheEntry("corrupt",epoch)
        assertNull(f.engine().cached())
        assertEquals(RateStatus.UPDATED,f.engine().refresh(false).status)
        val before = f.store.value
        f.time += DAY
        f.failure = CancellationException("test")
        try { f.engine().refresh(false); fail("cancellation swallowed") } catch (_: CancellationException) { }
        assertEquals(before,f.store.value)
        assertEquals(0,f.store.retry)
    }
}
