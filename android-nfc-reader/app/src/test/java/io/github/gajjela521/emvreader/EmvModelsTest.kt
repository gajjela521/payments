package io.github.gajjela521.emvreader

import io.github.gajjela521.emvreader.emv.CardInfo
import io.github.gajjela521.emvreader.emv.decodePan
import io.github.gajjela521.emvreader.util.HexUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmvModelsTest {

    @Test fun decodePan_strips_bcd_padding() {
        assertEquals("378282246310005", decodePan(HexUtils.fromHex("378282246310005F")))
        assertEquals("4000000000000002", decodePan(HexUtils.fromHex("4000000000000002")))
    }

    @Test fun cardInfo_formats_pan_dates_bin_and_display_name() {
        val info = CardInfo(
            appLabel = "VISA",
            pan = "4000000000000002",
            expiry = "2912",
            effectiveDate = "2412",
            name = "DOE/JANE",
            isNamePlaceholder = false
        )
        assertEquals("••••••••••••0002", info.maskedPan())
        assertEquals("•••• •••• •••• 0002", info.groupedMaskedPan())
        assertEquals("4000 0000 0000 0002", info.groupedFullPan())
        assertEquals("400000", info.binPrefix())
        assertEquals("12/29", info.formattedExpiry())
        assertEquals("12/24", info.formattedEffectiveDate())
        assertEquals("JANE DOE", info.formattedDisplayName())

        val display = info.display()
        assertTrue(display.contains("VISA"))
        assertTrue(display.contains("4000 0000 0000 0002"))
        assertTrue(display.contains("12/29"))
        assertTrue(display.contains("JANE DOE"))
        assertTrue(display.contains("CVV: never transmitted over NFC"))
    }

    @Test fun cardInfo_handles_placeholders_and_short_or_null_values() {
        val placeholder = CardInfo(name = "CARDHOLDER/VISA", isNamePlaceholder = true, pan = "1234", expiry = "29")
        assertEquals("CARDHOLDER/VISA", placeholder.formattedDisplayName())
        assertEquals("1234", placeholder.maskedPan())
        assertNull(placeholder.binPrefix())
        assertEquals("29", placeholder.formattedExpiry())

        val empty = CardInfo(name = "   ")
        assertNull(empty.maskedPan())
        assertNull(empty.groupedMaskedPan())
        assertNull(empty.groupedFullPan())
        assertNull(empty.formattedExpiry())
        assertNull(empty.formattedEffectiveDate())
        assertNull(empty.formattedDisplayName())
    }
}
