package io.github.gajjela521.emvreader

import io.github.gajjela521.emvreader.decode.EmvTagDictionary
import io.github.gajjela521.emvreader.decode.EmvTagPreviewer
import io.github.gajjela521.emvreader.decode.Importance
import io.github.gajjela521.emvreader.util.HexUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmvTagDictionaryAndPreviewerTest {

    @Test fun dictionary_resolves_case_insensitively_and_classifies_importance() {
        assertEquals("Application PAN", EmvTagDictionary.name("5a"))
        assertEquals(Importance.KEY, EmvTagDictionary.importance("5a"))
        assertEquals("Application Interchange Profile (AIP)", EmvTagDictionary.name("82"))
        assertEquals(Importance.DETAIL, EmvTagDictionary.importance("82"))
        assertEquals("Tag DF99", EmvTagDictionary.name("df99"))
        assertEquals(Importance.DETAIL, EmvTagDictionary.importance("df99"))
    }

    @Test fun previewer_formats_common_emv_tags() {
        assertEquals("VISA", EmvTagPreviewer.preview("50", "VISA  ".toByteArray(Charsets.US_ASCII)))
        assertEquals("4000 0000 0000 0002", EmvTagPreviewer.preview("5A", HexUtils.fromHex("4000000000000002")))
        assertEquals("12/29 (291231)", EmvTagPreviewer.preview("5F24", HexUtils.fromHex("291231")))
        assertEquals("United States (840)", EmvTagPreviewer.preview("5F28", HexUtils.fromHex("0840")))
        assertEquals("USD (840)", EmvTagPreviewer.preview("9F42", HexUtils.fromHex("0840")))
        assertEquals("42 (0x002A)", EmvTagPreviewer.preview("9F36", HexUtils.fromHex("002A")))
        assertTrue(EmvTagPreviewer.preview("82", HexUtils.fromHex("2000")).contains("DDA"))
        assertTrue(EmvTagPreviewer.preview("94", HexUtils.fromHex("10010201")).contains("SFI 2 rec 1..2 (ODA:1)"))
        assertTrue(EmvTagPreviewer.preview("9F38", HexUtils.fromHex("9F6604")).contains("9F66 (4B)"))
        assertEquals("AABB", EmvTagPreviewer.preview("DEAD", HexUtils.fromHex("AABB")))
    }

    @Test fun previewer_decodes_track2_and_handles_bytesToInt() {
        val track2 = EmvTagPreviewer.preview("57", HexUtils.fromHex("4111222233334444D2912201"))
        assertTrue(track2.contains("PAN 4111 2222 3333 4444"))
        assertTrue(track2.contains("Exp 2912"))
        assertTrue(track2.contains("SC 201"))
        assertEquals("1234", EmvTagPreviewer.preview("57", HexUtils.fromHex("1234")))
        assertEquals(0x0102, EmvTagPreviewer.bytesToInt(byteArrayOf(0x01, 0x02)))
    }
}
