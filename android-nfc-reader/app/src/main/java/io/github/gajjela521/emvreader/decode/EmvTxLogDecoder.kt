package io.github.gajjela521.emvreader.decode

import io.github.gajjela521.emvreader.util.HexUtils

/**
 * Decoded single entry from an EMV on-chip transaction log (tags 9F4D + 9F4F).
 */
data class TxLogEntry(
    val index: Int,
    val rawHex: String,
    val fields: List<Pair<String, String>>
) {
    fun summary(): String = fields.joinToString(" · ") { (k, v) -> "$k: $v" }
}

/**
 * Parses raw EMV transaction log records against the Log Format DOL (tag 9F4F).
 * Pure Kotlin (no Android imports) for JVM unit testing.
 */
object EmvTxLogDecoder {

    private val TX_TYPES = mapOf(
        "00" to "Purchase",
        "01" to "Cash Advance",
        "09" to "Purchase w/ Cashback",
        "20" to "Refund"
    )

    fun decode(logFormatHex: String?, rawRecords: List<String>): List<TxLogEntry> {
        if (rawRecords.isEmpty()) return emptyList()
        val layout = parseDolLayout(logFormatHex)
        return rawRecords.mapIndexed { idx, recordHex ->
            val fields = if (layout.isEmpty()) {
                listOf("Raw" to recordHex)
            } else {
                parseRecordWithLayout(recordHex, layout)
            }
            TxLogEntry(index = idx + 1, rawHex = recordHex, fields = fields)
        }
    }

    private fun parseDolLayout(logFormatHex: String?): List<Pair<String, Int>> {
        val clean = logFormatHex?.filterNot { it.isWhitespace() }.orEmpty()
        if (clean.isEmpty() || clean.length % 2 != 0) return emptyList()
        val bytes = HexUtils.fromHex(clean)
        val out = mutableListOf<Pair<String, Int>>()
        var i = 0
        while (i < bytes.size) {
            val (tag, next) = readTag(bytes, i)
            if (next >= bytes.size) return out
            val len = bytes[next].toInt() and 0xFF
            if (len > 0) out.add(tag to len)
            i = next + 1
        }
        return out
    }

    private fun readTag(bytes: ByteArray, start: Int): Pair<String, Int> {
        var i = start
        val first = bytes[i].toInt() and 0xFF
        val tagBytes = mutableListOf(first.toByte())
        i++
        if ((first and 0x1F) == 0x1F) {
            var more = true
            while (more && i < bytes.size) {
                val tb = bytes[i].toInt() and 0xFF
                tagBytes.add(tb.toByte())
                i++
                more = (tb and 0x80) != 0
            }
        }
        return HexUtils.toHex(tagBytes.toByteArray()) to i
    }

    private fun parseRecordWithLayout(recordHex: String, layout: List<Pair<String, Int>>): List<Pair<String, String>> {
        val clean = recordHex.filterNot { it.isWhitespace() }
        if (clean.length % 2 != 0) return listOf("Raw" to recordHex)
        val bytes = HexUtils.fromHex(clean)
        val fields = mutableListOf<Pair<String, String>>()
        var offset = 0
        for ((tag, len) in layout) {
            if (offset + len <= bytes.size) {
                val slice = bytes.copyOfRange(offset, offset + len)
                fields.add(formatField(tag, slice))
                offset += len
            }
        }
        return if (fields.isEmpty()) listOf("Raw" to recordHex) else fields
    }

    private fun formatField(tag: String, value: ByteArray): Pair<String, String> {
        val hex = HexUtils.toHex(value)
        return when (tag) {
            "9F02" -> "Amount" to formatBcdAmount(hex)
            "9F03" -> "Other Amt" to formatBcdAmount(hex)
            "5F2A" -> "Currency" to EmvMetadataDecoder.decodeCurrency(hex)
            "9F1A" -> "Country" to EmvMetadataDecoder.decodeCountry(hex)
            "9A" -> "Date" to formatDate(hex)
            "9F21" -> "Time" to formatTime(hex)
            "9C" -> "Type" to (TX_TYPES[hex] ?: "0x$hex")
            "9F36" -> "ATC" to bytesToInt(value).toString()
            "9F4E" -> "Merchant" to String(value, Charsets.US_ASCII).trim().ifEmpty { hex }
            else -> EmvTagDictionary.name(tag) to hex
        }
    }

    private fun formatBcdAmount(hex: String): String {
        val digits = hex.trimStart('0').ifEmpty { "0" }
        return when {
            digits.length == 1 -> "0.0$digits"
            digits.length == 2 -> "0.$digits"
            else -> "${digits.dropLast(2)}.${digits.takeLast(2)}"
        }
    }

    private fun formatDate(hex: String): String =
        if (hex.length == 6) "20${hex.substring(0, 2)}-${hex.substring(2, 4)}-${hex.substring(4, 6)}" else hex

    private fun formatTime(hex: String): String =
        if (hex.length == 6) "${hex.substring(0, 2)}:${hex.substring(2, 4)}:${hex.substring(4, 6)}" else hex

    private fun bytesToInt(bytes: ByteArray): Int {
        var acc = 0
        for (b in bytes) acc = (acc shl 8) or (b.toInt() and 0xFF)
        return acc
    }
}
