package io.github.gajjela521.emvreader

import io.github.gajjela521.emvreader.util.HexUtils
import org.junit.Assert.assertEquals
import org.junit.Test

class HexUtilsTest {
    @Test fun toHex_byte() = assertEquals("0F", HexUtils.toHex(0x0F.toByte()))

    @Test fun toHex_array_contiguous() =
        assertEquals("9F3704", HexUtils.toHex(byteArrayOf(0x9F.toByte(), 0x37, 0x04)))

    @Test fun toHex_array_separated() =
        assertEquals("9F 37 04", HexUtils.toHex(byteArrayOf(0x9F.toByte(), 0x37, 0x04), ' '))

    @Test fun fromHex_roundtrip() {
        val b = HexUtils.fromHex("9F 37 04")
        assertEquals("9F3704", HexUtils.toHex(b))
    }

    @Test fun maskPan_keeps_last_four() {
        val masked = HexUtils.maskPan("4111111111111234")
        assertEquals("1234", masked.takeLast(4))
        assertEquals("••••••••••••", masked.dropLast(4))
        assertEquals(16, masked.length)
    }
}
