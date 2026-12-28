package io.github.gajjela521.emvreader

import io.github.gajjela521.emvreader.emv.Tlv
import io.github.gajjela521.emvreader.util.HexUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TlvTest {

    @Test fun parses_nested_multibyte_tags_and_skips_padding() {
        // 00 FF padding + constructed 6F containing 84 ("1234") and 9F38 ("9F6604")
        val data = HexUtils.fromHex("00FF6F0C840212349F38039F6604FF00")
        val nodes = Tlv.parse(data)
        assertEquals(1, nodes.size)
        val root = nodes[0]
        assertEquals("6F", root.tag)
        assertTrue(root.isConstructed)
        assertEquals("1234", HexUtils.toHex(Tlv.find("84", nodes)!!.value))
        assertEquals("9F6604", HexUtils.toHex(Tlv.find("9f38", nodes)!!.value))
    }

    @Test fun flattenPrimitives_returns_only_leaves() {
        val nodes = Tlv.parse(HexUtils.fromHex("6F0B84021234A5055003414243"))
        val leaves = Tlv.flattenPrimitives(nodes)
        assertEquals(listOf("84", "50"), leaves.map { it.tag })
        assertEquals("ABC", String(leaves[1].value, Charsets.US_ASCII))
    }

    @Test fun parses_long_form_length() {
        val payload = ByteArray(130) { it.toByte() }
        val bytes = byteArrayOf(0x5A, 0x81.toByte(), 130.toByte()) + payload
        val nodes = Tlv.parse(bytes)
        assertEquals(1, nodes.size)
        assertEquals("5A", nodes[0].tag)
        assertEquals(130, nodes[0].value.size)
    }

    @Test fun handles_truncated_length_and_value_gracefully() {
        assertTrue(Tlv.parse(HexUtils.fromHex("9F38")).isEmpty())
        assertTrue(Tlv.parse(HexUtils.fromHex("5A8201")).isEmpty())
        assertTrue(Tlv.parse(HexUtils.fromHex("5A051234")).isEmpty())

        val partial = Tlv.parse(HexUtils.fromHex("500241425A051234"))
        assertEquals(1, partial.size)
        assertNotNull(Tlv.find("50", partial))
        assertNull(Tlv.find("5A", partial))
    }
}
