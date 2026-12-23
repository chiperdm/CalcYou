package com.dmlabs.calcyou.currency

import android.util.JsonReader
import android.util.JsonToken
import java.io.StringReader
import java.math.BigDecimal

internal const val MAX_RESPONSE_BYTES = 64 * 1024

/** Stream decimal lexemes directly into BigDecimal (Android JSONObject parses many as Double). */
internal object RateJson {
    fun decode(json: String, fetchedAt: Long): RateSnapshot {
        require(json.length in 1..MAX_RESPONSE_BYTES)
        return JsonReader(StringReader(json)).use { r ->
            r.isLenient = false
            var updated = 0L
            var next = 0L
            var success = false
            var base = ""
            val seen = HashSet<String>()
            val rates = LinkedHashMap<String, BigDecimal>()
            r.beginObject()
            while (r.hasNext()) {
                val key = r.nextName()
                require(seen.size < 100 && seen.add(key))
                when (key) {
                    "result" -> success = r.nextString() == "success"
                    "base_code" -> base = r.nextString()
                    "time_last_update_unix" -> updated = seconds(r)
                    "time_next_update_unix" -> next = seconds(r)
                    "rates" -> {
                        r.beginObject()
                        while (r.hasNext()) {
                            val code = r.nextName()
                            require(CurrencyCatalog.validCode(code) && rates.size < 300 && code !in rates)
                            require(r.peek() == JsonToken.NUMBER)
                            val token = r.nextString()
                            require(token.length <= 64)
                            rates[code] = BigDecimal(token)
                        }
                        r.endObject()
                    }
                    else -> r.skipValue()
                }
            }
            r.endObject()
            require(r.peek() == JsonToken.END_DOCUMENT && success && base == "USD")
            RateSnapshot(updated, fetchedAt, next, rates)
        }
    }

    private fun seconds(r: JsonReader): Long {
        require(r.peek() == JsonToken.NUMBER)
        val value = r.nextString().toLong()
        require(value in 946684800L..16725225600L)
        return value * 1000L
    }
}
