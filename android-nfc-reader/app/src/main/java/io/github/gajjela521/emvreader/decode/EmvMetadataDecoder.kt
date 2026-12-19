package io.github.gajjela521.emvreader.decode

import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val RANDOM = SecureRandom()

private val COUNTRY_NAMES = mapOf(
    "0840" to "United States (840)",
    "0826" to "United Kingdom (826)",
    "0124" to "Canada (124)",
    "0356" to "India (356)",
    "0036" to "Australia (036)",
    "0276" to "Germany (276)",
    "0250" to "France (250)",
    "0392" to "Japan (392)",
    "0702" to "Singapore (702)"
)

private val CURRENCY_NAMES = mapOf(
    "0840" to "USD (840)",
    "0978" to "EUR (978)",
    "0826" to "GBP (826)",
    "0124" to "CAD (124)",
    "0356" to "INR (356)",
    "0036" to "AUD (036)",
    "0392" to "JPY (392)",
    "0702" to "SGD (702)"
)

private val FAB_NAMES = mapOf(
    "4790" to "Infineon",
    "4250" to "Samsung",
    "4070" to "NXP",
    "4090" to "NXP",
    "4180" to "STMicro"
)

/**
 * Decodes open EMV / ISO 7816 / ISO 14443 metadata and builds PDOL payloads.
 * Delegates shared bitfield and tag dictionary lookups to EmvBitfieldDecoder / EmvTagDictionary.
 */
object EmvMetadataDecoder {

    val COMMON_AIDS: List<Pair<String, String>> = listOf(
        "A0000000031010" to "Visa Credit / Debit",
        "A0000000032010" to "Visa Electron",
        "A0000000980840" to "US Common Debit",
        "A0000000041010" to "Mastercard",
        "A0000000043060" to "Maestro",
        "A000000025010801" to "American Express",
        "A00000002501" to "American Express",
        "A0000001523010" to "Discover",
        "A0000000651010" to "JCB",
        "A000000333010101" to "UnionPay",
        "A0000002771010" to "Interac"
    )

    fun decodeServiceCode(code: String): String {
        if (code.length != 3 || !code.all { it.isDigit() }) return code
        val parts = EmvBitfieldDecoder.decodeServiceCode(code)
            .map { it.substringAfter(": ") }
        return "$code (${parts.joinToString(" · ")})"
    }

    /** Parse Tag 94 (Application File Locator) into (SFI, firstRec, lastRec, offlineAuthRecs). */
    fun decodeAfl(data: ByteArray): List<IntArray> {
        val entries = mutableListOf<IntArray>()
        var i = 0
        while (i + 3 < data.size) {
            val sfi = (data[i].toInt() and 0xF8) ushr 3
            val first = data[i + 1].toInt() and 0xFF
            val last = data[i + 2].toInt() and 0xFF
            val authCount = data[i + 3].toInt() and 0xFF
            if (sfi in 1..30 && first >= 1 && last >= first) {
                entries.add(intArrayOf(sfi, first, last, authCount))
            }
            i += 4
        }
        return entries
    }

    /** Build a valid PDOL payload (Tag 83 value) for GET PROCESSING OPTIONS. */
    fun buildPdolData(
        pdolBytes: ByteArray?,
        ttqOverride: ByteArray = byteArrayOf(0x37, 0x00, 0x40, 0x00)
    ): ByteArray {
        val entries = parseDolEntries(pdolBytes)
        if (entries.isEmpty()) return ByteArray(0)
        val out = ArrayList<Byte>()
        for ((tagHex, len) in entries) {
            out.addAll(pdolValueFor(tagHex, len, ttqOverride).toList())
        }
        return out.toByteArray()
    }

    /** Parse DOL (PDOL 9F38 / CDOL1 8C / CDOL2 8D) tag-length pairs. */
    fun decodeDol(data: ByteArray): List<String> =
        parseDolEntries(data).map { (tagHex, len) ->
            "$tagHex (${len}B): ${EmvTagDictionary.name(tagHex)}"
        }

    fun decodeFormFactor(data: ByteArray): String? {
        if (data.isEmpty()) return null
        val summary = EmvBitfieldDecoder.decodeFormFactor(data).firstOrNull() ?: return null
        val raw = data.joinToString("") { "%02X".format(it) }
        return "$summary ($raw)"
    }

    fun luhnValid(pan: String): Boolean {
        if (pan.length < 8 || !pan.all { it.isDigit() }) return false
        var sum = 0
        var alt = false
        for (idx in pan.length - 1 downTo 0) {
            var n = pan[idx] - '0'
            if (alt) {
                n *= 2
                if (n > 9) n -= 9
            }
            sum += n
            alt = !alt
        }
        return sum % 10 == 0
    }

    fun formatBytePreview(bytes: ByteArray?): String? {
        if (bytes == null || bytes.isEmpty()) return null
        val hex = bytes.joinToString(" ") { "%02X".format(it) }
        val ascii = bytes.map { b ->
            val c = b.toInt() and 0xFF
            if (c in 0x20..0x7E) c.toChar() else '.'
        }.joinToString("")
        return if (ascii.any { it != '.' }) "$hex (\"$ascii\")" else hex
    }

    fun decodeCplc(data: ByteArray): String? {
        if (data.size < 20) return null
        val icFab = data.copyOfRange(0, 2).joinToString("") { "%02X".format(it) }
        val icType = data.copyOfRange(2, 4).joinToString("") { "%02X".format(it) }
        val osId = data.copyOfRange(4, 6).joinToString("") { "%02X".format(it) }
        val fabName = FAB_NAMES[icFab]?.let { "$it ($icFab)" } ?: "Fab $icFab"
        val serial = data.copyOfRange(12, 16).joinToString("") { "%02X".format(it) }
        return "$fabName · IC $icType · OS $osId · Serial $serial"
    }

    fun decodeCountry(hex: String): String =
        COUNTRY_NAMES[hex] ?: "ISO ${hex.trimStart('0').ifEmpty { hex }}"

    fun decodeCurrency(hex: String): String =
        CURRENCY_NAMES[hex] ?: "ISO ${hex.trimStart('0').ifEmpty { hex }}"
}

private fun parseDolEntries(data: ByteArray?): List<Pair<String, Int>> {
    if (data == null || data.isEmpty()) return emptyList()
    val entries = mutableListOf<Pair<String, Int>>()
    var i = 0
    while (i < data.size) {
        val (tagHex, nextIndex) = readDolTag(data, i)
        if (nextIndex >= data.size) break
        val len = data[nextIndex].toInt() and 0xFF
        entries.add(tagHex to len)
        i = nextIndex + 1
    }
    return entries
}

private fun readDolTag(data: ByteArray, start: Int): Pair<String, Int> {
    var i = start
    val b = data[i].toInt() and 0xFF
    val tagBytes = mutableListOf(b)
    i++
    if ((b and 0x1F) == 0x1F) {
        while (i < data.size) {
            val tb = data[i].toInt() and 0xFF
            tagBytes.add(tb)
            i++
            if ((tb and 0x80) == 0) break
        }
    }
    return tagBytes.joinToString("") { "%02X".format(it) } to i
}

private fun pdolValueFor(tag: String, len: Int, ttqOverride: ByteArray): ByteArray {
    if (len <= 0) return ByteArray(0)
    val raw = when (tag) {
        "9F66" -> ttqOverride
        "9F1A", "5F2A" -> byteArrayOf(0x08, 0x40)
        "9A" -> hexPairBytes(SimpleDateFormat("yyMMdd", Locale.US).format(Date()))
        "9F35" -> byteArrayOf(0x22)
        "9F37" -> ByteArray(len).also { RANDOM.nextBytes(it) }
        else -> ByteArray(len)
    }
    return when {
        raw.size == len -> raw
        raw.size > len -> raw.copyOfRange(0, len)
        else -> ByteArray(len - raw.size) + raw
    }
}

private fun hexPairBytes(hex: String): ByteArray =
    ByteArray(hex.length / 2) { idx ->
        hex.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
    }
