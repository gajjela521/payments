package io.github.gajjela521.emvreader

import io.github.gajjela521.emvreader.decode.ApduLatencyStats
import io.github.gajjela521.emvreader.decode.EmvOdaInspector
import io.github.gajjela521.emvreader.decode.EmvTxLogDecoder
import io.github.gajjela521.emvreader.emv.ApduEntry
import io.github.gajjela521.emvreader.emv.CardInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolInsightsTest {

    @Test fun decodes_transaction_log_against_9f4f_dol() {
        val logFormat = "9F02065F2A029A039C019F3602"
        val rawRecord = "000000001250084026121800002A"
        val entries = EmvTxLogDecoder.decode(logFormat, listOf(rawRecord))
        assertEquals(1, entries.size)
        val summary = entries[0].summary()
        assertTrue(summary.contains("Amount: 12.50"))
        assertTrue(summary.contains("Currency: USD (840)"))
        assertTrue(summary.contains("Date: 2026-12-18"))
        assertTrue(summary.contains("Type: Purchase"))
        assertTrue(summary.contains("ATC: 42"))
    }

    @Test fun falls_back_to_raw_tx_log_when_format_missing() {
        val entries = EmvTxLogDecoder.decode(null, listOf("DEADBEEF"))
        assertEquals(1, entries.size)
        assertEquals("Raw: DEADBEEF", entries[0].summary())
    }

    @Test fun inspects_oda_readiness_and_reports_missing_tags() {
        val complete = CardInfo(
            aipFlags = mutableListOf("DDA (dynamic data authentication) supported"),
            caPublicKeyIndex = "0x07",
            issuerCertBytes = 144,
            issuerExponent = "0x03",
            iccCertBytes = 144,
            iccExponent = "0x03"
        )
        val completeReport = EmvOdaInspector.inspect(complete)
        assertEquals(listOf("DDA"), completeReport.supportedModes)
        assertTrue(completeReport.missingTags.isEmpty())

        val incomplete = CardInfo(
            aipFlags = mutableListOf("SDA (static data authentication) supported"),
            caPublicKeyIndex = "0x01"
        )
        val incompleteReport = EmvOdaInspector.inspect(incomplete)
        assertTrue(incompleteReport.missingTags.any { it.startsWith("90 ") })
        assertTrue(incompleteReport.missingTags.any { it.startsWith("93 ") })
        assertTrue(incompleteReport.missingTags.any { it.startsWith("9F4A ") })
    }

    @Test fun computes_apdu_latency_percentiles_and_jitter() {
        assertNull(ApduLatencyStats.compute(emptyList()))
        val entries = listOf(10L, 20L, 30L, 40L, 100L).mapIndexed { i, ms ->
            ApduEntry("CMD $i", "00A4040000", "9000", "9000", true, durationMs = ms)
        }
        val stats = ApduLatencyStats.compute(entries)
        assertNotNull(stats)
        assertEquals(10L, stats!!.minMs)
        assertEquals(30L, stats.medianMs)
        assertEquals(100L, stats.p95Ms)
        assertEquals(90L, stats.jitterMs)
        assertEquals("CMD 4", stats.slowestLabel)
    }
}
