package io.github.gajjela521.emvreader

import io.github.gajjela521.emvreader.fob.FobClassifier
import io.github.gajjela521.emvreader.fob.FobConfidence
import io.github.gajjela521.emvreader.fob.FobIdKind
import io.github.gajjela521.emvreader.fob.FobRating
import io.github.gajjela521.emvreader.fob.FobRawScan
import io.github.gajjela521.emvreader.fob.FobTagReader
import io.github.gajjela521.emvreader.util.HexUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FobClassifierTest {

    private fun typeA(uid: String, sak: Int, isoDep: Boolean = false, version: String? = null, ats: String? = null) =
        FobClassifier.classify(
            FobRawScan(uid, if (isoDep) listOf("NfcA", "IsoDep") else listOf("NfcA"), sak, "0400", ats, version)
        )

    @Test fun mifare_classic_is_weak_even_without_vendor_support_on_the_phone() {
        val r = typeA("A1B2C3D4", 0x08)
        assertEquals("MIFARE Classic 1K", r.family)
        assertEquals(FobRating.WEAK, r.rating)
        assertEquals(FobIdKind.SHORT, r.idKind)
        assertNull(r.manufacturer)
        assertEquals("ISO 14443-3 Type A", r.standard)
    }

    @Test fun desfire_generation_and_size_come_from_version() {
        fun version(major: String, storage: String) =
            "040101${major}00${storage}05" + "0401010100${storage}05" + "00".repeat(14)
        val ev1 = typeA("04112233445566", 0x20, true, version("01", "18"))
        assertEquals("MIFARE DESFire EV1", ev1.family)
        assertEquals("4 KB", ev1.memory)
        assertEquals(FobRating.STRONG, ev1.rating)
        assertEquals(FobConfidence.HIGH, ev1.confidence)
        assertEquals("NXP", ev1.manufacturer)
        assertEquals("MIFARE DESFire EV2", typeA("04112233445566", 0x20, true, version("12", "1A")).family)
        assertEquals("MIFARE DESFire EV3", typeA("04112233445566", 0x20, true, version("33", "16")).family)
        assertEquals(FobRating.WEAK, typeA("04112233445566", 0x20, true, version("00", "18")).rating)
    }

    @Test fun ntag_version_is_recognised() {
        val r = typeA("04112233445566", 0x00, version = "0004040201001103")
        assertEquals("NTAG215", r.family)
        assertEquals("504 bytes", r.memory)
        assertEquals(FobConfidence.LOW, typeA("04112233445566", 0x00).confidence)
    }

    @Test fun random_id_phone_is_not_overclaimed() {
        val r = typeA("08AABBCC", 0x20, true)
        assertEquals(FobIdKind.RANDOM, r.idKind)
        assertEquals(FobRating.UNKNOWN, r.rating)
        assertTrue(r.family.contains("phone"))
    }

    @Test fun mifare_plus_is_recognised_from_historical_bytes() {
        assertEquals("MIFARE Plus", typeA("04112233445566", 0x20, true, ats = "C1052F2F01BCD6").family)
    }

    @Test fun iso15693_maker_uses_android_byte_order() {
        val r = FobClassifier.classify(FobRawScan("66554433220104E0", listOf("NfcV")))
        assertEquals("NXP", r.manufacturer)
        assertEquals("ISO 15693", r.standard)
    }

    @Test fun malformed_version_and_empty_id_do_not_crash() {
        assertEquals(FobRating.UNKNOWN, typeA("04112233445566", 0x20, true, "0401").rating)
        assertEquals("", FobClassifier.classify(FobRawScan("", emptyList())).maskedUid)
    }

    @Test fun id_is_masked_to_last_byte() {
        assertEquals("••••••D4", typeA("A1B2C3D4", 0x08).maskedUid)
    }

    @Test fun version_exchange_joins_frames_and_sends_only_get_version() {
        val replies = ArrayDeque(listOf("0401010100180591AF", "0401010100180591AF", "00".repeat(14) + "9100"))
        val sent = mutableListOf<String>()
        val version = FobTagReader.collectVersion {
            sent += HexUtils.toHex(it)
            HexUtils.fromHex(replies.removeFirst())
        }
        assertEquals(28, version!!.length / 2)
        assertEquals(listOf("9060000000", "90AF000000", "90AF000000"), sent)
    }

    @Test fun version_exchange_rejects_errors_and_endless_cards() {
        assertNull(FobTagReader.collectVersion { HexUtils.fromHex("6D00") })
        assertNull(FobTagReader.collectVersion { ByteArray(0) })
        var calls = 0
        assertNull(FobTagReader.collectVersion { calls++; HexUtils.fromHex("0091AF") })
        assertEquals(3, calls)
    }
}
