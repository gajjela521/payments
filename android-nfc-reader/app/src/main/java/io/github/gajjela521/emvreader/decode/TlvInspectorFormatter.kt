package io.github.gajjela521.emvreader.decode

import io.github.gajjela521.emvreader.emv.DiscoveredTag
import io.github.gajjela521.emvreader.util.HexUtils

private const val BITS_PER_BYTE = 8
private const val ASCII_MIN = 0x20
private const val ASCII_MAX = 0x7E
private const val MAX_BINARY_BYTES = 8

/**
 * Search and byte/bit inspection formatter for discovered BER-TLV tags.
 * Pure Kotlin (no Android imports).
 */
object TlvInspectorFormatter {

    fun filter(tags: List<DiscoveredTag>, query: String): List<DiscoveredTag> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return tags
        return tags.filter { t ->
            t.tag.lowercase().contains(q) ||
                t.description.lowercase().contains(q) ||
                t.decodedValue.lowercase().contains(q) ||
                t.source.lowercase().contains(q)
        }
    }

    fun formatDetail(tag: DiscoveredTag): String = buildString {
        appendLine("Tag ${tag.tag} — ${tag.description}")
        appendLine("Source  : ${tag.source} (${tag.byteLength} bytes)")
        appendLine("Decoded : ${tag.decodedValue}")
        val cleanHex = tag.rawHex.filterNot { it.isWhitespace() }
        if (cleanHex.isNotEmpty() && cleanHex.length % 2 == 0) {
            val bytes = HexUtils.fromHex(cleanHex)
            appendLine("Hex     : ${HexUtils.toHex(bytes, ' ')}")
            appendLine("ASCII   : ${toSafeAscii(bytes)}")
            appendLine("Binary  : ${toBinaryPreview(bytes)}")
        } else {
            appendLine("Hex     : ${tag.rawHex}")
        }
    }.trim()

    private fun toSafeAscii(bytes: ByteArray): String =
        bytes.map { b ->
            val v = b.toInt() and 0xFF
            if (v in ASCII_MIN..ASCII_MAX) v.toChar() else '.'
        }.joinToString("")

    private fun toBinaryPreview(bytes: ByteArray): String {
        val shown = bytes.take(MAX_BINARY_BYTES).joinToString(" ") { b ->
            (b.toInt() and 0xFF).toString(2).padStart(BITS_PER_BYTE, '0')
        }
        return if (bytes.size > MAX_BINARY_BYTES) "$shown … (+${bytes.size - MAX_BINARY_BYTES}B)" else shown
    }
}
