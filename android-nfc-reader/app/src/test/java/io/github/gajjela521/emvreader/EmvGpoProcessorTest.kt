package io.github.gajjela521.emvreader

import io.github.gajjela521.emvreader.emv.CardInfo
import io.github.gajjela521.emvreader.emv.EmvGpoProcessor
import io.github.gajjela521.emvreader.util.HexUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmvGpoProcessorTest {

    @Test fun parseGpoResponse_format1_extracts_aip_and_deduped_afl() {
        val info = CardInfo()
        val aflRanges = mutableListOf<IntArray>()
        // Format 1: 80 06 [AIP=2000] [AFL=10010201] + SW=9000
        val resp = HexUtils.fromHex("80062000100102019000")
        EmvGpoProcessor.parseGpoResponse("GPO", resp, info, aflRanges)

        assertTrue(info.aipFlags.any { it.startsWith("DDA") })
        assertTrue(info.tlvs.any { it.tag == "82" })
        assertTrue(info.discoveredTags.any { it.tag == "82" })
        assertTrue(info.discoveredTags.any { it.tag == "94" })
        assertEquals(1, aflRanges.size)
        assertEquals(listOf(2, 1, 2, 1), aflRanges[0].toList())

        // Re-parsing identical response does not duplicate aflRanges
        EmvGpoProcessor.parseGpoResponse("GPO", resp, info, aflRanges)
        assertEquals(1, aflRanges.size)
    }

    @Test fun parseGpoResponse_format2_collects_nested_tags_and_afl() {
        val info = CardInfo()
        val aflRanges = mutableListOf<IntArray>()
        // Format 2: 77 0A [82 02 1980] [94 04 08010200] + SW=9000
        val resp = HexUtils.fromHex("770A820219809404080102009000")
        EmvGpoProcessor.parseGpoResponse("GPO", resp, info, aflRanges)

        assertTrue(info.aipFlags.any { it.startsWith("CDA") })
        assertEquals(1, aflRanges.size)
        assertEquals(listOf(1, 1, 2, 0), aflRanges[0].toList())
        assertEquals(1, info.discoveredTags.count { it.tag == "94" })
    }

    @Test fun parseGpoResponse_handles_empty_payload_gracefully() {
        val info = CardInfo()
        val aflRanges = mutableListOf<IntArray>()
        EmvGpoProcessor.parseGpoResponse("GPO", HexUtils.fromHex("9000"), info, aflRanges)
        assertTrue(info.aipFlags.isEmpty())
        assertTrue(aflRanges.isEmpty())
    }
}
