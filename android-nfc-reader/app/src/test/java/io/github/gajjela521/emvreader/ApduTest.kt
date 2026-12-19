package io.github.gajjela521.emvreader

import io.github.gajjela521.emvreader.util.Apdu
import io.github.gajjela521.emvreader.util.HexUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApduTest {
    @Test fun select_ppse_bytes() {
        val apdu = Apdu.select(Apdu.PPSE_NAME)
        // 00 A4 04 00 Lc 2PAY.SYS.DDF01 00
        assertEquals("00A40400", HexUtils.toHex(apdu).substring(0, 8))
        assertEquals(0x0E, apdu[4].toInt())        // Lc = 14
        assertEquals(0x00, apdu.last().toInt())    // Le
    }

    @Test fun read_record_p2_encodes_sfi() {
        val apdu = Apdu.readRecord(sfi = 2, record = 1)
        // 00 B2 01 (2<<3|4)=0x14 00
        assertEquals("00B2011400", HexUtils.toHex(apdu))
    }

    @Test fun status_word_checks() {
        assertTrue(Apdu.isSuccess(byteArrayOf(0x12, 0x90.toByte(), 0x00)))
        assertFalse(Apdu.isSuccess(byteArrayOf(0x12, 0x6A.toByte(), 0x82.toByte())))
        assertEquals("6A82", Apdu.statusWord(byteArrayOf(0x12, 0x6A.toByte(), 0x82.toByte())))
        assertEquals("12", HexUtils.toHex(Apdu.body(byteArrayOf(0x12, 0x90.toByte(), 0x00))))
    }
}
