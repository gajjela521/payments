package io.github.gajjela521.emvreader

import io.github.gajjela521.emvreader.decode.EmvBitfieldDecoder
import io.github.gajjela521.emvreader.decode.EmvTextDecoder
import io.github.gajjela521.emvreader.util.HexUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmvTextDecoderTest {

    @Test fun decodes_iso_8859_cardholder_names_and_cleans_control_chars() {
        val raw = "MÜLLER/JOSÉ\u0000   ".toByteArray(Charsets.ISO_8859_1)
        assertEquals("MÜLLER/JOSÉ", EmvTextDecoder.decodeString(raw, codeTableIndex = 1))
        assertEquals("ISO-8859-2", EmvTextDecoder.charsetName(2))
        assertEquals("ISO-8859-1", EmvTextDecoder.charsetName(null))
        assertEquals("ISO-8859-1", EmvTextDecoder.charsetName(99))
    }

    @Test fun formats_bcd_amounts() {
        assertEquals("0.00", EmvTextDecoder.formatBcdAmount("000000000000"))
        assertEquals("0.05", EmvTextDecoder.formatBcdAmount("000000000005"))
        assertEquals("0.50", EmvTextDecoder.formatBcdAmount("000000000050"))
        assertEquals("123.45", EmvTextDecoder.formatBcdAmount("000000012345"))
    }

    @Test fun decodes_visa_and_mastercard_iad_and_form_factor_details() {
        val visaIad = EmvBitfieldDecoder.decodeIad(HexUtils.fromHex("06010A03A00000"))
        assertTrue(visaIad.any { it.contains("Visa (Format 1)") })
        assertTrue(visaIad.any { it.contains("DKI (key index): 0x01") })
        assertTrue(visaIad.any { it.contains("CVN (cryptogram version): 0x0A") })
        assertTrue(visaIad.any { it.contains("CVR: 03 A0 00 00") })

        val mcIad = EmvBitfieldDecoder.decodeIad(HexUtils.fromHex("0110A040"))
        assertTrue(mcIad.any { it.contains("Mastercard (0110)") })

        val ff = EmvBitfieldDecoder.decodeFormFactor(HexUtils.fromHex("30800000"))
        assertTrue(ff.any { it.contains("Mobile phone/device") })
        assertTrue(ff.any { it.contains("CDCVM capable") })
    }
}
