package io.github.gajjela521.emvreader

import io.github.gajjela521.emvreader.emv.Tlv
import io.github.gajjela521.emvreader.emv.buildGpoApdu
import io.github.gajjela521.emvreader.emv.findAllTlvs
import io.github.gajjela521.emvreader.emv.statusWordHex
import io.github.gajjela521.emvreader.util.HexUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IsoSessionTest {

    @Test fun findAllTlvs_finds_all_nested_matches_case_insensitively() {
        val tree = listOf(
            Tlv("61", byteArrayOf(), mutableListOf(Tlv("4F", byteArrayOf(0x01)))),
            Tlv("61", byteArrayOf(), mutableListOf(Tlv("4F", byteArrayOf(0x02))))
        )
        assertEquals(2, findAllTlvs("4f", tree).size)
        assertEquals(2, findAllTlvs("61", tree).size)
        assertEquals(0, findAllTlvs("5A", tree).size)
    }

    @Test fun buildGpoApdu_wraps_pdol_in_tag_83() {
        assertEquals("80A8000002830000", HexUtils.toHex(buildGpoApdu(ByteArray(0))))
        assertEquals("80A80000048302AABB00", HexUtils.toHex(buildGpoApdu(HexUtils.fromHex("AABB"))))
    }

    @Test fun statusWordHex_handles_normal_and_short_responses() {
        assertEquals("9000", statusWordHex(HexUtils.fromHex("12349000")))
        assertEquals("6A82", statusWordHex(HexUtils.fromHex("6A82")))
        assertNull(statusWordHex(byteArrayOf(0x90.toByte())))
        assertNull(statusWordHex(ByteArray(0)))
    }
}
