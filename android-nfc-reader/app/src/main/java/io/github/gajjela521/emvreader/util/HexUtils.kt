package io.github.gajjela521.emvreader.util

/**
 * Reusable hex/byte helpers, shared across the reader and decoders so the
 * conversion logic lives in exactly one place.
 *
 * Optimised: uses a lookup table and a presized builder instead of
 * String.format("%02X"), which allocates a Formatter per byte.
 *
 * Overloaded [toHex] covers a single byte, a whole array, and a separated array.
 */
object HexUtils {

    private val HEX = "0123456789ABCDEF".toCharArray()

    /** One byte -> two hex chars. */
    fun toHex(b: Byte): String {
        val i = b.toInt() and 0xFF
        return StringBuilder(2).append(HEX[i ushr 4]).append(HEX[i and 0x0F]).toString()
    }

    /** Whole array -> contiguous hex (e.g. "9F3704AB"). */
    fun toHex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val i = b.toInt() and 0xFF
            sb.append(HEX[i ushr 4]).append(HEX[i and 0x0F])
        }
        return sb.toString()
    }

    /** Whole array -> separated hex (e.g. "9F 37 04 AB"). */
    fun toHex(bytes: ByteArray, separator: Char): String {
        if (bytes.isEmpty()) return ""
        val sb = StringBuilder(bytes.size * 3)
        for ((idx, b) in bytes.withIndex()) {
            if (idx > 0) sb.append(separator)
            val i = b.toInt() and 0xFF
            sb.append(HEX[i ushr 4]).append(HEX[i and 0x0F])
        }
        return sb.toString()
    }

    /** Parse hex (whitespace allowed) into bytes. */
    fun fromHex(hex: String): ByteArray {
        val s = hex.filterNot { it.isWhitespace() }
        require(s.length % 2 == 0) { "Hex string has odd length" }
        return ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    /** Mask all but the last four digits of a PAN. */
    fun maskPan(pan: String): String =
        if (pan.length <= 4) pan else "•".repeat(pan.length - 4) + pan.takeLast(4)
}
