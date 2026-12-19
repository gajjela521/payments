package io.github.gajjela521.emvreader.util

/**
 * Builds EMV ISO 7816 command APDUs and interprets status words.
 * Pure bytes (no Android), so it is unit-testable on the JVM and reusable.
 */
object Apdu {

    const val CLA = 0x00
    const val INS_SELECT = 0xA4
    const val INS_READ_RECORD = 0xB2
    const val INS_GET_DATA = 0xCA
    private const val SW1_OK = 0x90

    /** PPSE directory name used to discover a card's payment applications. */
    val PPSE_NAME: ByteArray = "2PAY.SYS.DDF01".toByteArray(Charsets.US_ASCII)

    /** SELECT by name (used for PPSE and for an AID). */
    fun select(name: ByteArray): ByteArray =
        command(CLA, INS_SELECT, p1 = 0x04, p2 = 0x00, data = name)

    /** READ RECORD for a given SFI/record. */
    fun readRecord(sfi: Int, record: Int): ByteArray =
        command(CLA, INS_READ_RECORD, p1 = record, p2 = (sfi shl 3) or 0x04, data = ByteArray(0))

    /** GET DATA for a 2-byte tag (e.g. 9F36 ATC). */
    fun getData(tagHigh: Int, tagLow: Int): ByteArray =
        command(CLA, INS_GET_DATA, p1 = tagHigh, p2 = tagLow, data = ByteArray(0))

    /** General APDU builder: CLA INS P1 P2 [Lc data] Le. */
    fun command(cla: Int, ins: Int, p1: Int, p2: Int, data: ByteArray, le: Int = 0x00): ByteArray {
        val out = ArrayList<Byte>(5 + data.size + 1)
        out += cla.toByte(); out += ins.toByte(); out += p1.toByte(); out += p2.toByte()
        if (data.isNotEmpty()) {
            out += data.size.toByte()
            out += data.toList()
        }
        out += le.toByte()
        return out.toByteArray()
    }

    fun isSuccess(response: ByteArray): Boolean =
        response.size >= 2 &&
            (response[response.size - 2].toInt() and 0xFF) == SW1_OK &&
            (response[response.size - 1].toInt() and 0xFF) == 0x00

    /** Response payload with the 2-byte status word stripped. */
    fun body(response: ByteArray): ByteArray =
        if (response.size >= 2) response.copyOfRange(0, response.size - 2) else ByteArray(0)

    /** The trailing status word as hex, for logging. */
    fun statusWord(response: ByteArray): String =
        if (response.size >= 2) HexUtils.toHex(response.copyOfRange(response.size - 2, response.size)) else "----"
}
