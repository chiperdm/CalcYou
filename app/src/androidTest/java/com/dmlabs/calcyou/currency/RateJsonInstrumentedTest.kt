package com.dmlabs.calcyou.currency

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.math.BigDecimal

@RunWith(AndroidJUnit4::class)
class RateJsonInstrumentedTest {
    private val valid = """{"base_code":"USD","result":"success","time_last_update_unix":1704067200,"time_next_update_unix":1704153600,"rates":{"KZT":400.000000000123456789,"USD":1,"EUR":0.8,"RUB":80,"GBP":0.5,"CNY":6,"JPY":100}}"""
    private fun decode(s: String) = RateJson.decode(s, 1704067220000L)
    @Test fun androidJsonReaderPreservesEveryDecimalAndBothDates() {
        val s = decode(valid)
        assertEquals(BigDecimal("400.000000000123456789"), s.rates.getValue("KZT"))
        assertEquals(1704067200000L, s.updatedAtMillis)
        assertEquals(1704153600000L, s.nextUpdateMillis)
    }
    @Test fun malformedIncompleteOrDuplicateResponsesAreNeverCached() {
        for (s in listOf(valid.replace("\"success\"","\"error\""), valid.replace("\"USD\",","\"EUR\","),
                valid.replace("0.8","0.0"), valid.replace("0.8","\"0.8\""), valid.replace("0.8","1e9999999"),
                valid.replace("\"RUB\":80,",""),valid.replace("\"RUB\":80,","\"RUB\":1,\"RUB\":80,"),
                valid.replace("1704153600","1704067199"), valid.dropLast(2), valid + " 1", " ".repeat(66000))) {
            assertThrows(Exception::class.java) { decode(s) }
        }
    }
}
