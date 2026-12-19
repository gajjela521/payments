package io.github.gajjela521.emvreader.emv

/**
 * Minimal BER-TLV parser for EMV data.
 * EMV card responses are nested Tag-Length-Value structures; this walks them
 * and lets you pull a tag by its hex identifier (e.g. "5A" for the PAN).
 */
class Tlv(
    val tag: String,
    val value: ByteArray,
    val children: MutableList<Tlv> = mutableListOf()
) {
    val isConstructed: Boolean get() = children.isNotEmpty()

    companion object {

        fun parse(data: ByteArray): List<Tlv> {
            val result = mutableListOf<Tlv>()
            var i = 0
            while (i < data.size) {
                val b = data[i].toInt() and 0xFF
                if (b == 0x00 || b == 0xFF) { i++; continue }           // padding

                // --- Tag (1 or more bytes) ---
                val tagBytes = mutableListOf(b)
                val constructed = (b and 0x20) != 0
                i++
                if ((b and 0x1F) == 0x1F) {
                    while (i < data.size) {
                        val tb = data[i].toInt() and 0xFF
                        tagBytes.add(tb); i++
                        if ((tb and 0x80) == 0) break
                    }
                }
                val tag = tagBytes.joinToString("") { "%02X".format(it) }
                if (i >= data.size) break

                // --- Length (short or long form) ---
                var len = data[i].toInt() and 0xFF; i++
                if (len and 0x80 != 0) {
                    val n = len and 0x7F
                    len = 0
                    for (k in 0 until n) {
                        if (i >= data.size) break
                        len = (len shl 8) or (data[i].toInt() and 0xFF); i++
                    }
                }

                // --- Value ---
                if (i + len > data.size) break
                val value = data.copyOfRange(i, i + len)
                i += len

                val node = Tlv(tag, value)
                if (constructed) node.children.addAll(parse(value))
                result.add(node)
            }
            return result
        }

        /** Depth-first search for the first node matching a tag. */
        fun find(tag: String, nodes: List<Tlv>): Tlv? {
            for (n in nodes) {
                if (n.tag.equals(tag, ignoreCase = true)) return n
                find(tag, n.children)?.let { return it }
            }
            return null
        }

        /** Flatten a TLV tree to its primitive (leaf) nodes. */
        fun flattenPrimitives(nodes: List<Tlv>): List<Tlv> {
            val out = mutableListOf<Tlv>()
            fun walk(ns: List<Tlv>) {
                for (n in ns) if (n.isConstructed) walk(n.children) else out.add(n)
            }
            walk(nodes)
            return out
        }
    }
}
