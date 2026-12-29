package io.github.gajjela521.emvreader

import io.github.gajjela521.emvreader.decode.EmvForensicsEngine
import io.github.gajjela521.emvreader.emv.ApduEntry
import io.github.gajjela521.emvreader.emv.CardInfo
import io.github.gajjela521.emvreader.emv.DiscoveredTag
import io.github.gajjela521.emvreader.emv.EmvReader
import io.github.gajjela521.emvreader.emv.RfLinkInfo
import io.github.gajjela521.emvreader.emv.Tlv
import io.github.gajjela521.emvreader.util.HexUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmvForensicsEngineTest {

    @Test fun lookupCaAuthority_covers_all_networks_and_null_inputs() {
        assertNull(EmvForensicsEngine.lookupCaAuthority(null, "0x01"))
        assertNull(EmvForensicsEngine.lookupCaAuthority("A0000000031010", null))
        assertEquals(
            "Mastercard Live CA #04 (1152-bit RSA)",
            EmvForensicsEngine.lookupCaAuthority("A0000000041010", "04")
        )
        assertEquals("Mastercard Test/Dev CA #EF", EmvForensicsEngine.lookupCaAuthority("A0000000041010", "0xef"))
        assertEquals("American Express CA Index 0x05", EmvForensicsEngine.lookupCaAuthority("A000000025010801", "0x05"))
        assertEquals("Discover / Diners CA Index 0x02", EmvForensicsEngine.lookupCaAuthority("A0000001523010", "0x02"))
        assertEquals("RID A000000999 · CAPKI 0x0A", EmvForensicsEngine.lookupCaAuthority("A0000009991010", "0x0A"))
    }

    @Test fun audit_evaluates_name_exposure_and_auth_architecture() {
        val noName = CardInfo(
            aid = "A0000000031010",
            issuerCertBytes = 248,
            iccCertBytes = 144,
            atcCounter = 7,
            cvmRules = mutableListOf("CDCVM", "Online PIN")
        )
        val noNameAudit = EmvForensicsEngine.audit(noName)
        assertTrue(noNameAudit.authArchitecture.contains("1984-bit CA"))
        assertTrue(noNameAudit.authArchitecture.contains("1152-bit Issuer RSA"))
        assertTrue(noNameAudit.findings.any { it.second.contains("ATC=7") })
        assertTrue(noNameAudit.findings.any { it.second.contains("CDCVM") })

        val placeholder = EmvForensicsEngine.audit(
            CardInfo(
                aid = "A0000000031010",
                name = "CARDHOLDER/VISA",
                isNamePlaceholder = true,
                ssadBytes = 128,
                issuerCertBytes = 144
            )
        )
        assertTrue(placeholder.authArchitecture.contains("SDA Capable"))
        assertTrue(placeholder.authArchitecture.contains("1152-bit CA"))
        assertTrue(placeholder.authArchitecture.contains("1024-bit Issuer RSA"))

        val personal = EmvForensicsEngine.audit(
            CardInfo(aid = "A0000000031010", name = "JANE DOE", isNamePlaceholder = false)
        )
        assertTrue(personal.privacyScore < placeholder.privacyScore)
        assertTrue(placeholder.privacyScore < noNameAudit.privacyScore)
    }

    @Test fun formatTlvTreeLines_renders_headers_and_branch_prefixes() {
        val fci = Tlv.parse(HexUtils.fromHex("6F088402123450024142"))
        val ppse = Tlv.parse(HexUtils.fromHex("5A024111"))
        val lines = EmvForensicsEngine.formatTlvTreeLines(listOf("FCI" to fci, "PPSE" to ppse))

        assertTrue(lines.any { it.isHeader && it.tag == "FCI" })
        assertTrue(lines.any { it.isHeader && it.tag == "PPSE" })
        assertTrue(lines.any { it.tag == "84" && it.prefix.contains("├─ ") })
        assertTrue(lines.any { it.tag == "50" && it.value.contains("\"AB\"") })
        assertTrue(lines.any { it.tag == "5A" && it.value.contains("4111") })
    }

    @Test fun snapshot_diff_and_forensic_report_work_end_to_end() {
        val info1 = CardInfo(
            aid = "A0000000031010",
            appLabel = "VISA",
            pan = "4000000000000002",
            panSourceTag = "5A",
            rfLink = RfLinkInfo(
                uidHex = "01 02 03 04",
                techs = listOf("IsoDep", "NfcA"),
                rfStandard = "ISO 14443-A",
                atqaHex = "00 04",
                sakHex = "0x20",
                protocolInfoHex = null,
                appDataHex = null,
                historicalBytes = null,
                hiLayerResponse = null,
                maxTransceiveBytes = 253,
                extendedLengthSupported = false
            ),
            readDurationMs = 95L
        ).apply {
            discoveredTags.add(DiscoveredTag("FCI", "84", "DF", "A0", "A0", 1))
        }
        val info2 = CardInfo(
            aid = "A0000000041010",
            appLabel = "MC",
            readDurationMs = 110L
        ).apply {
            discoveredTags.add(DiscoveredTag("GPO", "82", "AIP", "CDA", "0100", 2))
        }
        val reader1 = EmvReader().apply {
            structuredLogs.add(ApduEntry("SELECT PPSE", "00A4040000", "9000", "9000", true, durationMs = 15L))
        }
        val reader2 = EmvReader()

        val snap1 = EmvForensicsEngine.snapshotFrom(1, info1, reader1)
        val snap2 = EmvForensicsEngine.snapshotFrom(2, info2, reader2)
        val diff = EmvForensicsEngine.diffSnapshots(snap1, snap2).joinToString("\n")
        assertTrue(diff.contains("• Only in #1: 84"))
        assertTrue(diff.contains("• Only in #2: 82"))

        val report = EmvForensicsEngine.buildForensicReport(snap1)
        assertTrue(report.contains("# EMV Contactless Forensic Report"))
        assertTrue(report.contains("## RF & Hardware Link"))
        assertTrue(report.contains("## APDU Trace"))
        assertTrue(report.contains("SELECT PPSE [15ms] SW=9000"))
    }
}
