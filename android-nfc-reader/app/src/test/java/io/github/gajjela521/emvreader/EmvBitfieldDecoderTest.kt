package io.github.gajjela521.emvreader

import io.github.gajjela521.emvreader.decode.EmvBitfieldDecoder
import io.github.gajjela521.emvreader.decode.Importance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** JVM unit tests — no Android, no device, run with `./gradlew test`. */
class EmvBitfieldDecoderTest {

    private fun bytes(hex: String): ByteArray =
        hex.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test fun aip_decodes_expected_flags() {
        val lines = EmvBitfieldDecoder.decodeAip(bytes("7C00"))
        assertTrue(lines.any { it.contains("DDA") })
        assertTrue(lines.any { it.contains("Issuer authentication") })
        assertTrue(lines.any { it.contains("Terminal risk management") })
    }

    @Test fun auc_all_flags_set() {
        val lines = EmvBitfieldDecoder.decodeAuc(bytes("FF00"))
        assertEquals(8, lines.size)
        assertTrue(lines.any { it.contains("Valid at ATMs") })
    }

    @Test fun service_code_201() {
        val lines = EmvBitfieldDecoder.decodeServiceCode("201")
        assertTrue(lines[0].contains("International"))
        assertTrue(lines[1].contains("Normal"))
        assertTrue(lines[2].contains("No restrictions"))
    }

    @Test fun cvm_list_rules() {
        // X=0, Y=0, then rules: 1E 03 (signature if terminal supports), 1F 00 (no CVM always)
        val lines = EmvBitfieldDecoder.decodeCvmList(bytes("00000000 00000000 1E03 1F00"))
        assertTrue(lines.any { it.contains("Signature") && it.contains("terminal supports") })
        assertTrue(lines.any { it.contains("No CVM required") && it.contains("always") })
    }

    @Test fun tvr_clean_when_zero() {
        val lines = EmvBitfieldDecoder.decodeTvrLike(bytes("0000000000"))
        assertTrue(lines.any { it.contains("clean") })
    }

    @Test fun dispatch_sets_name_and_importance() {
        val f = EmvBitfieldDecoder.decode("82", bytes("7C00"))!!
        assertEquals("Application Interchange Profile (AIP)", f.name)
        // AIP is a technical field -> DETAIL (folds into expandable section)
        assertEquals(Importance.DETAIL, f.importance)
    }

    @Test fun unknown_tag_returns_null() {
        assertEquals(null, EmvBitfieldDecoder.decode("DEAD", bytes("00")))
    }
}
