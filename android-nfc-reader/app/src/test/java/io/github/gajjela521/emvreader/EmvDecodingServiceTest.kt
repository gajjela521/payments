package io.github.gajjela521.emvreader

import io.github.gajjela521.emvreader.emv.EmvDecodingService
import io.github.gajjela521.emvreader.emv.Tlv
import io.github.gajjela521.emvreader.util.HexUtils
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmvDecodingServiceTest {
    @Test fun decodes_known_fields_and_drops_unknown() = runBlocking {
        val tlvs = listOf(
            Tlv("82", HexUtils.fromHex("7C00")),      // AIP -> decodes
            Tlv("9F07", HexUtils.fromHex("FF00")),    // AUC -> decodes
            Tlv("DEAD", HexUtils.fromHex("00"))       // unknown -> dropped
        )
        val fields = EmvDecodingService().decode(tlvs)
        assertEquals(2, fields.size)
        assertTrue(fields.any { it.tag == "82" })
        assertTrue(fields.any { it.tag == "9F07" })
    }
}
