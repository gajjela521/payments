package io.github.gajjela521.emvreader.decode

import io.github.gajjela521.emvreader.util.HexUtils

/**
 * Decodes EMV bitfields and coded values into human-readable statements.
 *
 * This is pure interpretation of data the card already returned to the reader —
 * no card interaction, no secrets, no cryptography. It turns raw hex (e.g. AIP
 * "7C 00") into "DDA supported", "Issuer authentication supported", etc.
 *
 * Framework-agnostic: no Android imports, so it unit-tests on the JVM.
 */

enum class Importance { KEY, DETAIL }

data class DecodedField(
    val tag: String,
    val name: String,
    val rawHex: String,
    val lines: List<String>,
    val importance: Importance
)

@Suppress("TooManyFunctions")
object EmvBitfieldDecoder {

    /** Returns a decoded view of a tag, or null if there's no decoder for it. */
    fun decode(tagRaw: String, value: ByteArray): DecodedField? {
        val tag = tagRaw.uppercase()
        val lines: List<String> = when (tag) {
            "82" -> decodeAip(value)
            "9F07" -> decodeAuc(value)
            "95" -> decodeTvrLike(value)
            "9F0D", "9F0E", "9F0F" -> decodeTvrLike(value)   // IACs share the TVR layout
            "8E" -> decodeCvmList(value)
            "9F6C" -> decodeCtq(value)
            "9F66" -> decodeTtq(value)
            "9F10" -> decodeIad(value)
            "5F30" -> decodeServiceCodeBytes(value)
            "9F6E" -> decodeFormFactor(value)
            else -> return null
        }
        return DecodedField(
            tag = tag,
            name = EmvTagDictionary.name(tag),
            rawHex = HexUtils.toHex(value, ' '),
            lines = lines,
            importance = EmvTagDictionary.importance(tag)
        )
    }

    // ---- Application Interchange Profile (tag 82, 2 bytes) ----
    fun decodeAip(v: ByteArray): List<String> {
        if (v.size < 2) return listOf("(too short)")
        val b1 = v[0].toInt() and 0xFF
        val b2 = v[1].toInt() and 0xFF
        val out = flags(b1, listOf(
            0x40 to "SDA (static data authentication) supported",
            0x20 to "DDA (dynamic data authentication) supported",
            0x10 to "Cardholder verification supported",
            0x08 to "Terminal risk management to be performed",
            0x04 to "Issuer authentication supported",
            0x02 to "On-device cardholder verification (CDCVM) supported",
            0x01 to "CDA (combined DDA/AC generation) supported"
        )).toMutableList()
        out += flags(b2, listOf(
            0x80 to "Contactless EMV mode supported",
            0x01 to "Relay resistance protocol supported"
        ))
        return out.ifEmpty { listOf("No flags set") }
    }

    // ---- Application Usage Control (tag 9F07, 2 bytes) ----
    fun decodeAuc(v: ByteArray): List<String> {
        if (v.size < 2) return listOf("(too short)")
        val b1 = v[0].toInt() and 0xFF
        val b2 = v[1].toInt() and 0xFF
        val out = flags(b1, listOf(
            0x80 to "Valid for domestic cash",
            0x40 to "Valid for international cash",
            0x20 to "Valid for domestic goods",
            0x10 to "Valid for international goods",
            0x08 to "Valid for domestic services",
            0x04 to "Valid for international services",
            0x02 to "Valid at ATMs",
            0x01 to "Valid at terminals other than ATMs"
        )).toMutableList()
        out += flags(b2, listOf(
            0x80 to "Domestic cashback allowed",
            0x40 to "International cashback allowed"
        ))
        return out.ifEmpty { listOf("No flags set") }
    }

    // ---- TVR / IAC (5 bytes, shared layout) ----
    fun decodeTvrLike(v: ByteArray): List<String> {
        if (v.size < 5) return listOf("(expected 5 bytes)")
        val out = mutableListOf<String>()
        out += flags(v[0].toInt() and 0xFF, listOf(
            0x80 to "Offline data authentication not performed",
            0x40 to "SDA failed",
            0x20 to "ICC data missing",
            0x10 to "Card on terminal exception file",
            0x08 to "DDA failed",
            0x04 to "CDA failed",
            0x02 to "SDA selected"
        ))
        out += flags(v[1].toInt() and 0xFF, listOf(
            0x80 to "App versions differ (card vs terminal)",
            0x40 to "Expired application",
            0x20 to "Application not yet effective",
            0x10 to "Requested service not allowed for card",
            0x08 to "New card"
        ))
        out += flags(v[2].toInt() and 0xFF, listOf(
            0x80 to "Cardholder verification not successful",
            0x40 to "Unrecognised CVM",
            0x20 to "PIN try limit exceeded",
            0x10 to "PIN required but no PIN pad",
            0x08 to "PIN required, pad present, PIN not entered",
            0x04 to "Online PIN entered"
        ))
        out += flags(v[3].toInt() and 0xFF, listOf(
            0x80 to "Transaction exceeds floor limit",
            0x40 to "Lower consecutive offline limit exceeded",
            0x20 to "Upper consecutive offline limit exceeded",
            0x10 to "Selected randomly for online processing",
            0x08 to "Merchant forced transaction online"
        ))
        out += flags(v[4].toInt() and 0xFF, listOf(
            0x80 to "Default TDOL used",
            0x40 to "Issuer authentication failed",
            0x20 to "Script processing failed before final GENERATE AC",
            0x10 to "Script processing failed after final GENERATE AC"
        ))
        return out.ifEmpty { listOf("No conditions set (clean)") }
    }

    // ---- CVM List (tag 8E) ----
    fun decodeCvmList(v: ByteArray): List<String> {
        if (v.size < 8) return listOf("(too short)")
        val out = mutableListOf<String>()
        val x = beInt(v, 0, 4)
        val y = beInt(v, 4, 4)
        out += "Amount X = $x, Amount Y = $y (minor units)"
        var i = 8
        var rule = 1
        while (i + 1 < v.size) {
            val code = v[i].toInt() and 0xFF
            val cond = v[i + 1].toInt() and 0xFF
            val method = when (code and 0x3F) {
                0x00 -> "Fail CVM processing"
                0x01 -> "Plaintext PIN verified by ICC"
                0x02 -> "Enciphered PIN verified online"
                0x03 -> "Plaintext PIN by ICC + signature"
                0x04 -> "Enciphered PIN verified by ICC"
                0x05 -> "Enciphered PIN by ICC + signature"
                0x1E -> "Signature"
                0x1F -> "No CVM required"
                else -> "Unknown (0x%02X)".format(code and 0x3F)
            }
            val next = if (code and 0x40 != 0) "; try next rule if unsuccessful" else ""
            val condition = when (cond) {
                0x00 -> "always"
                0x01 -> "if unattended cash"
                0x02 -> "if not cash/manual/cashback"
                0x03 -> "if terminal supports the CVM"
                0x04 -> "if manual cash"
                0x05 -> "if purchase with cashback"
                0x06 -> "if in app currency and under X"
                0x07 -> "if in app currency and over X"
                0x08 -> "if in app currency and under Y"
                0x09 -> "if in app currency and over Y"
                else -> "condition 0x%02X".format(cond)
            }
            out += "Rule $rule: $method — $condition$next"
            i += 2; rule++
        }
        return out
    }

    // ---- Card Transaction Qualifiers (tag 9F6C, 2 bytes) ----
    fun decodeCtq(v: ByteArray): List<String> {
        if (v.size < 2) return listOf("(too short)")
        val out = flags(v[0].toInt() and 0xFF, listOf(
            0x80 to "Online PIN required",
            0x40 to "Signature required",
            0x20 to "Go online if ODA failed",
            0x10 to "Switch interface if ODA failed",
            0x08 to "Go online if application expired",
            0x04 to "Switch interface for cash",
            0x02 to "Switch interface for cashback"
        )).toMutableList()
        out += flags(v[1].toInt() and 0xFF, listOf(
            0x80 to "Consumer device CVM performed",
            0x40 to "Card supports issuer update processing"
        ))
        return out.ifEmpty { listOf("No flags set") }
    }

    // ---- Terminal Transaction Qualifiers (tag 9F66, 4 bytes) ----
    fun decodeTtq(v: ByteArray): List<String> {
        if (v.size < 4) return listOf("(too short)")
        val out = flags(v[0].toInt() and 0xFF, listOf(
            0x80 to "MSD supported",
            0x20 to "qVSDC supported",
            0x10 to "EMV contact supported",
            0x08 to "Offline-only reader",
            0x04 to "Online PIN supported",
            0x02 to "Signature supported",
            0x01 to "ODA for online authorizations supported"
        )).toMutableList()
        out += flags(v[1].toInt() and 0xFF, listOf(
            0x80 to "Online cryptogram required",
            0x40 to "CVM required",
            0x20 to "Offline PIN (contact) supported"
        ))
        out += flags(v[2].toInt() and 0xFF, listOf(
            0x80 to "Issuer update processing supported",
            0x40 to "Consumer device CVM supported"
        ))
        return out.ifEmpty { listOf("No flags set") }
    }

    // ---- Issuer Application Data (tag 9F10) — issuer/scheme specific detail ----
    fun decodeIad(v: ByteArray): List<String> {
        if (v.isEmpty()) return listOf("(empty)")
        val out = mutableListOf("Length: ${v.size} bytes")
        val b0 = v[0].toInt() and 0xFF
        val b1 = if (v.size >= 2) v[1].toInt() and 0xFF else -1
        when {
            b0 == 0x06 && v.size >= 3 -> {
                out += "Format: Visa (Format 1)"
                out += "DKI (key index): 0x%02X".format(b1)
                out += "CVN (cryptogram version): 0x%02X".format(v[2].toInt() and 0xFF)
                if (v.size >= 7) {
                    out += "CVR: ${HexUtils.toHex(v.copyOfRange(3, 7), ' ')}"
                }
            }
            (b0 == 0x0F || b0 == 0x1F) && v.size >= 2 -> {
                out += "Format: Visa (Format 2)"
                out += "CVN: 0x%02X".format(b1)
            }
            b0 == 0x01 && b1 == 0x10 && v.size >= 2 -> {
                out += "Format: Mastercard (0110)"
                if (v.size >= 4) {
                    out += "DKI: 0x%02X · CVN: 0x%02X".format(v[2].toInt() and 0xFF, v[3].toInt() and 0xFF)
                }
            }
            v.size == 18 || v.size == 26 || v.size == 32 -> {
                out += "Scheme-specific IAD (possible Mastercard M/Chip)"
                out += "Lead bytes: ${HexUtils.toHex(v.copyOfRange(0, minOf(4, v.size)), ' ')}"
            }
            else -> out += "Raw: ${HexUtils.toHex(v, ' ')}"
        }
        return out
    }

    // ---- Service Code (tag 5F30: 2 bytes BCD, 3 significant digits) ----
    fun decodeServiceCodeBytes(v: ByteArray): List<String> {
        val hex = HexUtils.toHex(v)
        val digits = hex.filter { it.isDigit() }.takeLast(3)
        if (digits.length < 3) return listOf("(unreadable service code)")
        return decodeServiceCode(digits)
    }

    /** Decode a 3-digit service code string (also usable on the value after the
     *  Track 2 separator). Pure value interpretation. */
    fun decodeServiceCode(code: String): List<String> {
        if (code.length < 3) return listOf("(need 3 digits)")
        val d1 = when (code[0]) {
            '1' -> "International interchange"
            '2' -> "International, IC should be used where feasible"
            '5' -> "National interchange"
            '6' -> "National, IC should be used where feasible"
            '7' -> "Private / no interchange"
            '9' -> "Test"
            else -> "Interchange digit ${code[0]}"
        }
        val d2 = when (code[1]) {
            '0' -> "Normal authorization"
            '2' -> "Authorize by issuer (online)"
            '4' -> "Authorize by issuer unless bilateral agreement"
            else -> "Authorization digit ${code[1]}"
        }
        val d3 = when (code[2]) {
            '0' -> "No restrictions, PIN required"
            '1' -> "No restrictions"
            '2' -> "Goods and services only"
            '3' -> "ATM only, PIN required"
            '4' -> "Cash only"
            '5' -> "Goods and services only, PIN required"
            '6' -> "No restrictions, prompt for PIN if PED present"
            '7' -> "Goods and services only, prompt for PIN if PED present"
            else -> "Services digit ${code[2]}"
        }
        return listOf("Interchange: $d1", "Authorization: $d2", "Allowed services: $d3")
    }

    // ---- Form Factor Indicator (tag 9F6E) — scheme-specific detail ----
    fun decodeFormFactor(v: ByteArray): List<String> {
        if (v.isEmpty()) return listOf("(empty)")
        val b0 = v[0].toInt() and 0xFF
        val version = (b0 and 0xE0) ushr 5
        val ff = b0 and 0x1F
        val factor = when {
            (b0 and 0xF0) ushr 4 == 0x0 -> "Card"
            (b0 and 0xF0) ushr 4 == 0x1 -> "Mini card"
            (b0 and 0xF0) ushr 4 == 0x2 -> "Non-card form factor (fob, wearable)"
            (b0 and 0xF0) ushr 4 == 0x3 -> "Mobile phone/device"
            else -> "Form factor code 0x%02X (v%d, type 0x%X)".format(b0, version, ff)
        }
        val out = mutableListOf(factor)
        if (v.size >= 2) {
            val b1 = v[1].toInt() and 0xFF
            if ((b1 and 0x80) != 0) out += "Passcode / CDCVM capable device"
            if ((b1 and 0x40) != 0) out += "Signature / alternative CVM supported"
            if ((b1 and 0x20) != 0) out += "Express / transit-capable"
        }
        out += "Raw: ${HexUtils.toHex(v, ' ')}"
        return out
    }
}

private fun flags(b: Int, defs: List<Pair<Int, String>>): List<String> =
    defs.filter { (b and it.first) != 0 }.map { it.second }

private fun beInt(v: ByteArray, off: Int, len: Int): Long {
    var r = 0L
    for (k in 0 until len) if (off + k < v.size) r = (r shl 8) or (v[off + k].toLong() and 0xFF)
    return r
}

