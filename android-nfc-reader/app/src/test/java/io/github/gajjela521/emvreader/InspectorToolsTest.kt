package io.github.gajjela521.emvreader

import io.github.gajjela521.emvreader.data.ScanArchiveStore
import io.github.gajjela521.emvreader.decode.CardSessionSnapshot
import io.github.gajjela521.emvreader.decode.EmvExportFormatter
import io.github.gajjela521.emvreader.decode.SecurityAuditReport
import io.github.gajjela521.emvreader.decode.TlvInspectorFormatter
import io.github.gajjela521.emvreader.emv.ApduEntry
import io.github.gajjela521.emvreader.emv.CardInfo
import io.github.gajjela521.emvreader.emv.DiscoveredTag
import io.github.gajjela521.emvreader.emv.PpseApp
import io.github.gajjela521.emvreader.emv.selectPreferredAppIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class InspectorToolsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test fun exports_redacted_json_and_csv_without_sensitive_fields() {
        val (info, snap) = buildFixture(label = "VISA CREDIT")

        val json = EmvExportFormatter.toRedactedJson(snap, info)
        assertFalse(json.contains("4111222233334444"))
        assertFalse(json.contains("4111 2222 3333 4444"))
        assertFalse(json.contains("JANE DOE"))
        assertTrue(json.contains("\"exportedAt\""))
        assertTrue(json.contains("\"maskedPan\""))
        assertTrue(json.contains("\"odaModes\""))
        assertTrue(json.contains("\"txLogEntries\""))
        assertTrue(json.contains("Amount: 12.50"))
        assertTrue(json.contains("\"latencyMedianMs\""))

        val csv = EmvExportFormatter.toApduCsv(snap.apdus)
        assertTrue(csv.startsWith("index,label,sw,success,duration_ms,error"))
        assertTrue(csv.contains("SELECT PPSE,9000,true"))
    }

    @Test fun archives_persist_redacted_records_atomically_and_prune_corrupt_lines() {
        val file = tempFolder.newFile("archive.tsv")
        file.writeText("corrupt_line_without_tabs\nv99\tbad\n", Charsets.UTF_8)

        val store = ScanArchiveStore(file, maxEntries = 2)
        val (info1, snap1) = buildFixture(label = "APP\\nONE\t\"A\"", timestampMs = 1_700_000_001_000L)
        val (info2, snap2) = buildFixture(label = "APP TWO", timestampMs = 1_700_000_002_000L)
        val (info3, snap3) = buildFixture(label = "APP THREE", timestampMs = 1_700_000_003_000L)

        store.save(snap1, info1)
        store.save(snap2, info2)
        store.save(snap3, info3)

        val rawDisk = file.readText(Charsets.UTF_8)
        assertFalse(rawDisk.contains("4111222233334444"))
        assertFalse(rawDisk.contains("JANE DOE"))

        val loaded = ScanArchiveStore(file, maxEntries = 2).loadAll()
        assertEquals(2, loaded.size)
        assertEquals("APP THREE", loaded[0].label)
        assertEquals("APP TWO", loaded[1].label)

        // Verify literal backslash-n and tabs round-trip safely
        val escapedStore = ScanArchiveStore(tempFolder.newFile("escape.tsv"))
        escapedStore.save(snap1, info1)
        assertEquals("APP\\nONE\t\"A\"", escapedStore.loadAll().single().label)

        escapedStore.clear()
        assertTrue(escapedStore.loadAll().isEmpty())
    }

    @Test fun selects_preferred_aid_with_priority_fallback() {
        val apps = listOf(
            byteArrayOf(0x01) to PpseApp("A0000000980840", "US DEBIT", priority = 2),
            byteArrayOf(0x02) to PpseApp("A0000000031010", "VISA CREDIT", priority = 1),
            byteArrayOf(0x03) to PpseApp("A0000000041010", "MASTERCARD", priority = 0)
        )
        assertEquals(1, selectPreferredAppIndex(apps, preferredAidHex = null))
        assertEquals(0, selectPreferredAppIndex(apps, preferredAidHex = "a0000000980840"))
        assertEquals(1, selectPreferredAppIndex(apps, preferredAidHex = "DEADBEEF"))
    }

    @Test fun filters_and_formats_discovered_tlv_tags() {
        val tags = listOf(
            DiscoveredTag("FCI", "50", "Application Label", "VISA", "56495341", 4),
            DiscoveredTag("GPO", "82", "AIP", "DDA supported", "2000", 2)
        )
        assertEquals(1, TlvInspectorFormatter.filter(tags, "visa").size)
        assertEquals(1, TlvInspectorFormatter.filter(tags, "82").size)
        assertEquals(2, TlvInspectorFormatter.filter(tags, "").size)

        val detail = TlvInspectorFormatter.formatDetail(tags[0])
        assertTrue(detail.contains("56 49 53 41"))
        assertTrue(detail.contains("ASCII   : VISA"))
        assertTrue(detail.contains("Binary  : 01010110"))
    }

    private fun buildFixture(
        label: String,
        timestampMs: Long = 1_700_000_000_000L
    ): Pair<CardInfo, CardSessionSnapshot> {
        val info = CardInfo(
            pan = "4111222233334444",
            expiry = "2912",
            name = "JANE DOE",
            aid = "A0000000031010",
            appLabel = label,
            aipFlags = mutableListOf("DDA (dynamic data authentication) supported"),
            caPublicKeyIndex = "0x07",
            issuerCertBytes = 144,
            issuerExponent = "0x03",
            iccCertBytes = 144,
            iccExponent = "0x03",
            txLogFormatHex = "9F02065F2A029A039C019F3602",
            txLogRecords = mutableListOf("000000001250084026121800002A")
        )
        val snap = CardSessionSnapshot(
            id = 1,
            timestampMs = timestampMs,
            label = label,
            fullPan = "4111 2222 3333 4444",
            maskedPan = "•••• •••• •••• 4444",
            expiry = "12/29",
            displayName = "JANE DOE",
            isNamePlaceholder = false,
            aid = "A0000000031010",
            panSourceTag = "5A",
            serviceCodeDecoded = "201",
            issuerCountryCode = "United States (840)",
            currencyCode = "USD (840)",
            rfLink = null,
            ppseApps = emptyList(),
            pdolItems = emptyList(),
            cvmRules = emptyList(),
            aucFlags = emptyList(),
            aipFlags = info.aipFlags,
            aflSummary = emptyList(),
            atcCounter = 42,
            pinTryCounter = 3,
            lastOnlineAtc = null,
            formFactor = "Card",
            iadHex = null,
            ctqHex = null,
            track2Hex = "4111222233334444D2912201",
            caPublicKeyIndex = "0x07",
            issuerCertBytes = 144,
            iccCertBytes = 144,
            ssadBytes = null,
            issuerExponent = "0x03",
            iccExponent = "0x03",
            iacDefault = null,
            iacDenial = null,
            iacOnline = null,
            readDurationMs = 120L,
            recordsCount = 2,
            apdus = listOf(ApduEntry("SELECT PPSE", "00A4040000", "9000", "9000", true, durationMs = 20L)),
            discoveredTags = emptyList(),
            tlvTrees = emptyList(),
            audit = SecurityAuditReport(80, "Strong", "DDA", "Visa", emptyList())
        )
        return info to snap
    }
}
