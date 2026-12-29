package io.github.gajjela521.emvreader

import io.github.gajjela521.emvreader.decode.ApduLatencyStats
import io.github.gajjela521.emvreader.decode.EmvForensicsEngine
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

    @Test fun inspects_oda_signing_key_sizes_and_missing_tags() {
        // Tag 90 (248B) is signed by the CA (1984-bit); Tag 9F46 (144B) is signed by the Issuer (1152-bit).
        val complete = CardInfo(
            aipFlags = mutableListOf("DDA (dynamic data authentication) supported"),
            caPublicKeyIndex = "0x09",
            issuerCertBytes = 248,
            issuerExponent = "0x03",
            iccCertBytes = 144,
            iccExponent = "0x03"
        )
        val completeReport = EmvOdaInspector.inspect(complete)
        assertEquals(listOf("DDA"), completeReport.supportedModes)
        assertEquals(1984, completeReport.caKeyBitsFromIssuerCert)
        assertEquals(1152, completeReport.issuerKeyBitsFromIccCert)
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

    @Test fun cda_only_card_is_not_reported_as_dda() {
        val cdaOnly = CardInfo(aipFlags = mutableListOf("CDA (combined DDA/AC generation) supported"))
        assertEquals(listOf("CDA"), EmvOdaInspector.inspect(cdaOnly).supportedModes)
    }

    @Test fun empty_or_interrupted_read_does_not_score_strong_shield() {
        val emptyAudit = EmvForensicsEngine.audit(CardInfo())
        assertEquals(0, emptyAudit.privacyScore)
        assertEquals("No Data", emptyAudit.postureLabel)

        val interruptedAudit = EmvForensicsEngine.audit(CardInfo(aid = "A0000000031010", interrupted = true))
        assertEquals(0, interruptedAudit.privacyScore)
        assertEquals("No Data", interruptedAudit.postureLabel)
    }

    @Test fun track2_exposure_scores_worse_than_tag_5a_alone() {
        val only5A = EmvForensicsEngine.audit(CardInfo(aid = "A0000000031010", pan = "4111", panSourceTag = "5A"))
        val viaTrack2 = EmvForensicsEngine.audit(
            CardInfo(aid = "A0000000031010", pan = "4111", panSourceTag = "57 (SFI 2 #1)")
        )
        val both5AAndTrack2 = EmvForensicsEngine.audit(
            CardInfo(aid = "A0000000031010", pan = "4111", panSourceTag = "5A", track2Hex = "4111D2912")
        )
        assertTrue(viaTrack2.privacyScore < only5A.privacyScore)
        assertEquals(viaTrack2.privacyScore, both5AAndTrack2.privacyScore)
    }

    @Test fun visa_ca_key_table_matches_published_sizes_and_environments() {
        val rid = "A0000000031010"
        assertEquals("Visa Production CA #08 (1408-bit RSA)", EmvForensicsEngine.lookupCaAuthority(rid, "0x08"))
        assertEquals("Visa Production CA #09 (1984-bit RSA)", EmvForensicsEngine.lookupCaAuthority(rid, "0x09"))
        assertEquals("Visa Transit CA #10 (1536-bit RSA)", EmvForensicsEngine.lookupCaAuthority(rid, "0x10"))
        assertEquals("Visa Test CA #92 (1408-bit RSA)", EmvForensicsEngine.lookupCaAuthority(rid, "0x92"))
        assertEquals("Visa Test CA #94 (1984-bit RSA)", EmvForensicsEngine.lookupCaAuthority(rid, "0x94"))
        assertEquals("Visa Test CA #95 (1152-bit RSA)", EmvForensicsEngine.lookupCaAuthority(rid, "0x95"))
        assertEquals("Visa Test CA #96 (1024-bit RSA)", EmvForensicsEngine.lookupCaAuthority(rid, "0x96"))
        assertEquals("Visa Test CA #97 (768-bit RSA)", EmvForensicsEngine.lookupCaAuthority(rid, "0x97"))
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
