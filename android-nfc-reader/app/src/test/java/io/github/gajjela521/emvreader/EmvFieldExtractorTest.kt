package io.github.gajjela521.emvreader

import io.github.gajjela521.emvreader.emv.CardInfo
import io.github.gajjela521.emvreader.emv.EmvFieldExtractor
import io.github.gajjela521.emvreader.emv.Tlv
import io.github.gajjela521.emvreader.util.HexUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmvFieldExtractorTest {

    @Test fun collectTags_flattens_nested_nodes_and_dedupes_tlvs_case_insensitively() {
        val info = CardInfo()
        val nested = listOf(
            Tlv("6F", byteArrayOf(), mutableListOf(Tlv("82", HexUtils.fromHex("2000")))),
            Tlv("82", HexUtils.fromHex("4000")),
            Tlv("50", "VISA".toByteArray(Charsets.US_ASCII))
        )
        EmvFieldExtractor.collectTags("FCI", nested, info)
        assertEquals(3, info.discoveredTags.size)
        assertEquals(listOf("82", "50"), info.tlvs.map { it.tag })
        assertEquals("2000", HexUtils.toHex(info.tlvs.first { it.tag == "82" }.value))
    }

    @Test fun extractFieldsFromNodes_populates_identity_locale_pki_and_replaces_placeholder_name() {
        val info = CardInfo()
        val nodes = listOf(
            Tlv("5A", HexUtils.fromHex("4000000000000002")),
            Tlv("5F24", HexUtils.fromHex("291231")),
            Tlv("5F25", HexUtils.fromHex("241201")),
            Tlv("5F34", HexUtils.fromHex("01")),
            Tlv("5F20", "CARDHOLDER/VISA".toByteArray(Charsets.US_ASCII)),
            Tlv("5F28", HexUtils.fromHex("0840")),
            Tlv("9F42", HexUtils.fromHex("0840")),
            Tlv("5F2D", "en".toByteArray(Charsets.US_ASCII)),
            Tlv("9F08", HexUtils.fromHex("008C")),
            Tlv("9F38", HexUtils.fromHex("9F6604")),
            Tlv("8C", HexUtils.fromHex("9F0206")),
            Tlv("82", HexUtils.fromHex("2000")),
            Tlv("9F07", HexUtils.fromHex("FF00")),
            Tlv("9F36", HexUtils.fromHex("0010")),
            Tlv("9F17", HexUtils.fromHex("03")),
            Tlv("9F13", HexUtils.fromHex("000F")),
            Tlv("8F", HexUtils.fromHex("09")),
            Tlv("90", ByteArray(248)),
            Tlv("9F46", ByteArray(144)),
            Tlv("93", ByteArray(144)),
            Tlv("9F4A", HexUtils.fromHex("82")),
            Tlv("9F32", HexUtils.fromHex("03")),
            Tlv("9F47", HexUtils.fromHex("03")),
            Tlv("9F0D", HexUtils.fromHex("DC4000A800")),
            Tlv("9F0E", HexUtils.fromHex("0010000000")),
            Tlv("9F0F", HexUtils.fromHex("DC4004F800"))
        )
        EmvFieldExtractor.extractFieldsFromNodes("SFI 2 #1", nodes, info)

        assertEquals("4000000000000002", info.pan)
        assertEquals(true, info.luhnValid)
        assertEquals("291231", info.expiry)
        assertEquals("241201", info.effectiveDate)
        assertEquals("01", info.panSequenceNumber)
        assertTrue(info.isNamePlaceholder)
        assertEquals("United States (840)", info.issuerCountryCode)
        assertEquals("USD (840)", info.currencyCode)
        assertEquals("en", info.languagePref)
        assertEquals("008C", info.appVersion)
        assertEquals(16, info.atcCounter)
        assertEquals(3, info.pinTryCounter)
        assertEquals(15, info.lastOnlineAtc)
        assertEquals("0x09", info.caPublicKeyIndex)
        assertEquals(248, info.issuerCertBytes)
        assertEquals(144, info.iccCertBytes)
        assertEquals(144, info.ssadBytes)
        assertEquals("0x03", info.issuerExponent)
        assertEquals("0x03", info.iccExponent)

        // Real name from Track 1 replaces placeholder
        EmvFieldExtractor.extractFieldsFromNodes(
            "SFI 1 #1",
            listOf(Tlv("56", "B4000000000000002^DOE/JANE^2912201".toByteArray(Charsets.US_ASCII))),
            info
        )
        assertEquals("DOE/JANE", info.name)
        assertFalse(info.isNamePlaceholder)
    }

    @Test fun extractTrack2_populates_fallback_pan_expiry_and_synthetic_service_code() {
        val info = CardInfo()
        val nodes = listOf(Tlv("57", HexUtils.fromHex("4111222233334444D29122010000")))
        EmvFieldExtractor.extractFieldsFromNodes("SFI 2 #1", nodes, info)

        assertEquals("4111222233334444", info.pan)
        assertEquals("57 (SFI 2 #1)", info.panSourceTag)
        assertEquals("2912", info.expiry)
        assertEquals("201", info.serviceCode)
        assertNotNull(info.decodedFields.firstOrNull { it.tag == "5F30" })
    }

    @Test fun extracts_iso8859_name_standalone_5f30_extra_tags_and_track1_fallbacks() {
        val info = CardInfo()
        val nodes = listOf(
            Tlv("9F11", HexUtils.fromHex("01")),
            Tlv("5F20", "MÜLLER/HANS".toByteArray(Charsets.ISO_8859_1)),
            Tlv("5F30", HexUtils.fromHex("0221")),
            Tlv("5F50", "https://issuer.example".toByteArray(Charsets.ISO_8859_1)),
            Tlv("9F44", HexUtils.fromHex("02")),
            Tlv("8D", HexUtils.fromHex("9F0206")),
            Tlv("9F5D", HexUtils.fromHex("000000010000")),
            Tlv("9F14", HexUtils.fromHex("01")),
            Tlv("9F23", HexUtils.fromHex("05")),
            Tlv("56", "B4000000000000002^MÜLLER/HANS^3011201".toByteArray(Charsets.ISO_8859_1))
        )
        EmvFieldExtractor.extractFieldsFromNodes("SFI 1 #1", nodes, info)

        assertEquals(1, info.issuerCodeTableIndex)
        assertEquals("MÜLLER/HANS", info.name)
        assertEquals("221", info.serviceCode)
        assertEquals("https://issuer.example", info.issuerUrl)
        assertEquals(2, info.currencyExponent)
        assertEquals(1, info.cdol2Items.size)
        assertEquals("100.00", info.offlineSpendingAmount)
        assertEquals(1, info.lowerOfflineLimit)
        assertEquals(5, info.upperOfflineLimit)
        assertEquals("3011", info.expiry)
    }
}
