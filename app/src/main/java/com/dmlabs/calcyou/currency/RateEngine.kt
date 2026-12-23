package com.dmlabs.calcyou.currency

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class CacheEntry(val json: String, val fetchedAt: Long)
internal interface RateStore {
    fun read(): CacheEntry?
    fun replace(entry: CacheEntry)
    fun retryAt(): Long
    fun retryAt(time: Long)
}
internal class ProviderBusy : IOException()

/** The only app entry point that can request rates is CurrencyRepository.refresh().
 * Amounts, selected currencies and calculator history never reach the transport. */
internal class RateEngine(
    private val store: RateStore,
    private val fetch: suspend () -> String,
    private val decode: (String, Long) -> RateSnapshot,
    private val now: () -> Long,
    private val lock: Mutex = Mutex(),
) {
    fun cached(): RateSnapshot? = try {
        store.read()?.let { decode(it.json, it.fetchedAt) }
    } catch (e: CancellationException) { throw e }
      catch (_: Exception) { null }

    suspend fun refresh(force: Boolean): CurrencyResult = lock.withLock {
        val previous = cached()
        val time = now()
        val age = previous?.let { time - it.fetchedAtMillis }
        if (previous != null && age != null && age >= 0) {
            if (!force && age < DAY && time < previous.nextUpdateMillis)
                return@withLock CurrencyResult(previous, RateStatus.FRESH)
            // The feed publishes daily, and asks even manual users to poll at most hourly.
            if (age < HOUR) return@withLock CurrencyResult(previous, RateStatus.THROTTLED)
        }
        val retry = try { store.retryAt() } catch (_: ClassCastException) { 0L }
        // Ignore far-future lockouts if the device's clock was moved backwards.
        if (retry > time && retry - time <= BUSY_BACKOFF) {
            val status = when { previous == null -> RateStatus.UNAVAILABLE; force -> RateStatus.THROTTLED; else -> RateStatus.CACHED_ERROR }
            return@withLock CurrencyResult(previous, status)
        }
        try {
            currentCoroutineContext().ensureActive()
            val raw = fetch()
            currentCoroutineContext().ensureActive()
            val received = now()
            val updated = decode(raw, received)
            require(updated.updatedAtMillis <= received + 10 * 60_000L) { "Invalid quote date" }
            require(previous == null || updated.updatedAtMillis >= previous.updatedAtMillis) { "Regressing quote date" }
            store.replace(CacheEntry(raw, received)) // one transaction, includes clearing last failure
            CurrencyResult(updated, RateStatus.UPDATED)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Never evict the last good snapshot merely because we went offline.
            try { store.retryAt(now() + if (e is ProviderBusy) BUSY_BACKOFF else ERROR_BACKOFF) }
            catch (_: Exception) { /* A disk error must not discard the in-memory result either. */ }
            CurrencyResult(previous, if (previous == null) RateStatus.UNAVAILABLE else RateStatus.CACHED_ERROR)
        }
    }

    private companion object {
        const val BUSY_BACKOFF = 20L * 60_000L
        const val ERROR_BACKOFF = 15_000L
    }
}
