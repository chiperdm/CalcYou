package com.dmlabs.calcyou.currency

import android.content.Context
import android.content.SharedPreferences
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

private class PreferencesRateStore(private val prefs: SharedPreferences) : RateStore {
    override fun read(): CacheEntry? {
        // One immutable view of the pair, even if a second screen completes a refresh.
        val state = prefs.all
        val raw = state["table"] as? String ?: return null
        val fetched = state["fetched"] as? Long ?: return null
        return CacheEntry(raw, fetched)
    }

    override fun replace(entry: CacheEntry) {
        if (!prefs.edit().putString("table", entry.json).putLong("fetched", entry.fetchedAt)
                .remove("retry").commit()) throw IOException("Unable to persist currency data")
    }

    override fun retryAt() = prefs.getLong("retry", 0)
    override fun retryAt(time: Long) { prefs.edit().putLong("retry", time).apply() }
}

class CurrencyRepository(context: Context) {
    private val app = context.applicationContext
    // Lazy on purpose: constructing the UI or the calculator should never block on preference I/O.
    private val engine by lazy {
        RateEngine(
            PreferencesRateStore(app.getSharedPreferences("calcyou_rates_v1", Context.MODE_PRIVATE)),
            { runInterruptible { fetchDailyTable() } }, RateJson::decode, System::currentTimeMillis, processLock
        )
    }

    suspend fun cached(): RateSnapshot? = withContext(Dispatchers.IO) { engine.cached() }
    suspend fun refresh(force: Boolean = false): CurrencyResult =
        withContext(Dispatchers.IO) { engine.refresh(force) }

    private companion object {
        // Screen recreations and quick repeated taps cannot launch overlapping provider requests.
        val processLock = Mutex()
        const val ENDPOINT = "https://open.er-api.com/v6/latest/USD"

        fun fetchDailyTable(): String {
            val conn = URL(ENDPOINT).openConnection() as HttpsURLConnection
            return try {
                conn.connectTimeout = 7_000
                conn.readTimeout = 8_000
                conn.instanceFollowRedirects = false
                conn.useCaches = false
                conn.setRequestProperty("Accept", "application/json")
                when (conn.responseCode) {
                    200 -> Unit
                    429 -> throw ProviderBusy()
                    else -> throw IOException("Currency feed unavailable")
                }
                if (conn.contentLengthLong > MAX_RESPONSE_BYTES) throw IOException("Oversized currency feed")
                conn.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(4096)
                    val started = System.nanoTime()
                    while (true) {
                        if (System.nanoTime() - started > 12_000_000_000L) throw IOException("Currency request timed out")
                        if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
                        val n = input.read(buf)
                        if (n < 0) break
                        if (out.size() + n > MAX_RESPONSE_BYTES) throw IOException("Oversized currency feed")
                        out.write(buf, 0, n)
                    }
                    out.toString("UTF-8")
                }
            } finally { conn.disconnect() }
        }
    }
}
