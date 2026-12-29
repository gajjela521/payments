package io.github.gajjela521.emvreader

import io.github.gajjela521.emvreader.decode.EmvMetadataDecoder
import io.github.gajjela521.emvreader.util.HexUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmvMetadataDecoderTest {

    @Test fun decodeAfl_parses_valid_entries_and_skips_invalid() {
        // SFI 2 rec 1..3 ODA 1; invalid SFI 0; invalid last<first; trailing 2 bytes
        val afl = HexUtils.fromHex("100103010001010018030200AABB")
        val entries = EmvMetadataDecoder.decodeAfl(afl)
        assertEquals(1, entries.size)
        assertEquals(listOf(2, 1, 3, 1), entries[0].toList())
    }

    @Test fun buildPdolData_applies_ttq_country_terminal_type_and_lengths() {
        assertEquals(0, EmvMetadataDecoder.buildPdolData(null).size)
        assertEquals(0, EmvMetadataDecoder.buildPdolData(ByteArray(0)).size)

        val pdol = HexUtils.fromHex("9F66049F1A029F35019F37049A039F5502")
        val payload = EmvMetadataDecoder.buildPdolData(pdol, ttqOverride = HexUtils.fromHex("29000000"))
        assertEquals(16, payload.size)
        assertEquals("29000000", HexUtils.toHex(payload.copyOfRange(0, 4)))
        assertEquals("0840", HexUtils.toHex(payload.copyOfRange(4, 6)))
        assertEquals("22", HexUtils.toHex(payload.copyOfRange(6, 7)))
        // 9F55 unknown tag should be zero-padded
        assertEquals("0000", HexUtils.toHex(payload.copyOfRange(14, 16)))
    }

    @Test fun decodeDol_formats_single_and_multibyte_tags() {
        val dol = HexUtils.fromHex("9F66049A03")
        val items = EmvMetadataDecoder.decodeDol(dol)
        assertEquals(2, items.size)
        assertTrue(items[0].startsWith("9F66 (4B):"))
        assertTrue(items[1].startsWith("9A (3B):"))
    }

    @Test fun luhnValid_checks_valid_invalid_short_and_nondigit() {
        assertTrue(EmvMetadataDecoder.luhnValid("4000000000000002"))
        assertTrue(EmvMetadataDecoder.luhnValid("378282246310005"))
        assertFalse(EmvMetadataDecoder.luhnValid("4000000000000003"))
        assertFalse(EmvMetadataDecoder.luhnValid("1234567"))
        assertFalse(EmvMetadataDecoder.luhnValid("400000000000000A"))
    }

    @Test fun decodeCountry_currency_serviceCode_and_formFactor() {
        assertEquals("United States (840)", EmvMetadataDecoder.decodeCountry("0840"))
        assertEquals("ISO 999", EmvMetadataDecoder.decodeCountry("0999"))
        assertEquals("USD (840)", EmvMetadataDecoder.decodeCurrency("0840"))
        assertEquals("ISO 777", EmvMetadataDecoder.decodeCurrency("0777"))

        assertEquals("12", EmvMetadataDecoder.decodeServiceCode("12"))
        assertTrue(EmvMetadataDecoder.decodeServiceCode("201").startsWith("201 ("))

        assertNull(EmvMetadataDecoder.decodeFormFactor(ByteArray(0)))
        assertTrue(EmvMetadataDecoder.decodeFormFactor(HexUtils.fromHex("20700000"))!!.contains("20700000"))
    }

    @Test fun formatBytePreview_and_decodeCplc() {
        assertNull(EmvMetadataDecoder.formatBytePreview(null))
        assertNull(EmvMetadataDecoder.formatBytePreview(ByteArray(0)))
        assertEquals("41 42 (\"AB\")", EmvMetadataDecoder.formatBytePreview(HexUtils.fromHex("4142")))
        assertEquals("01 02", EmvMetadataDecoder.formatBytePreview(HexUtils.fromHex("0102")))

        assertNull(EmvMetadataDecoder.decodeCplc(ByteArray(10)))
        val cplc = HexUtils.fromHex("479000120034000000000000AABBCCDD00000000")
        val decoded = EmvMetadataDecoder.decodeCplc(cplc)!!
        assertTrue(decoded.contains("Infineon (4790)"))
        assertTrue(decoded.contains("IC 0012"))
        assertTrue(decoded.contains("OS 0034"))
        assertTrue(decoded.contains("Serial AABBCCDD"))
    }
}
