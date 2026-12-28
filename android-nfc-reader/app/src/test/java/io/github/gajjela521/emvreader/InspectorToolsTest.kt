package io.github.gajjela521.emvreader

import io.github.gajjela521.emvreader.decode.EmvExportFormatter
import io.github.gajjela521.emvreader.decode.EmvForensicsEngine
import io.github.gajjela521.emvreader.decode.TlvInspectorFormatter
import io.github.gajjela521.emvreader.emv.DemoCardProfiles
import io.github.gajjela521.emvreader.emv.DiscoveredTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InspectorToolsTest {

    @Test fun exports_redacted_json_and_csv_without_full_pan() {
        val (info, reader) = DemoCardProfiles.build(DemoCardProfiles.Profile.VISA_CREDIT)
        val snap = EmvForensicsEngine.snapshotFrom(1, info, reader)

        val json = EmvExportFormatter.toRedactedJson(snap, info)
        assertFalse(json.contains("4000000000000002"))
        assertFalse(json.contains("4000 0000 0000 0002"))
        assertTrue(json.contains("\"maskedPan\""))
        assertTrue(json.contains("\"odaModes\""))
        assertTrue(json.contains("\"latencyMedianMs\""))

        val csv = EmvExportFormatter.toApduCsv(snap.apdus)
        assertTrue(csv.startsWith("index,label,sw,success,duration_ms,error"))
        assertTrue(csv.contains("SELECT PPSE,9000,true"))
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

    @Test fun builds_all_synthetic_demo_profiles() {
        DemoCardProfiles.Profile.values().forEach { profile ->
            val (info, reader) = DemoCardProfiles.build(profile)
            assertTrue(info.aid != null)
            assertTrue(info.pan != null)
            assertTrue(info.discoveredTags.isNotEmpty())
            assertTrue(reader.structuredLogs.isNotEmpty())
        }
    }
}
