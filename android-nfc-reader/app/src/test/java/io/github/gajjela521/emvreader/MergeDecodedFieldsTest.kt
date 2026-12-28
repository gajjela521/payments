package io.github.gajjela521.emvreader

import io.github.gajjela521.emvreader.decode.DecodedField
import io.github.gajjela521.emvreader.decode.Importance
import io.github.gajjela521.emvreader.emv.CardInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class MergeDecodedFieldsTest {

    @Test fun preserves_fallback_fields_not_present_in_concurrent_decode() {
        val info = CardInfo()
        val syntheticServiceCode = DecodedField(
            tag = "5F30",
            name = "Service Code",
            rawHex = "201",
            lines = listOf("Interchange: International"),
            importance = Importance.KEY
        )
        val staleAip = DecodedField(
            tag = "82",
            name = "Application Interchange Profile",
            rawHex = "00 00",
            lines = listOf("stale"),
            importance = Importance.KEY
        )
        info.decodedFields.addAll(listOf(staleAip, syntheticServiceCode))

        val concurrentAip = staleAip.copy(rawHex = "7C 00", lines = listOf("fresh"))
        mergeDecodedFields(info, listOf(concurrentAip))

        assertEquals(listOf("82", "5F30"), info.decodedFields.map { it.tag })
        assertEquals("7C 00", info.decodedFields.first { it.tag == "82" }.rawHex)
        assertEquals("201", info.decodedFields.first { it.tag == "5F30" }.rawHex)
    }
}
