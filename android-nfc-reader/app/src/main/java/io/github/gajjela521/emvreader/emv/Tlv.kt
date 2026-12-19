package io.github.gajjela521.emvreader.emv

import io.github.gajjela521.emvreader.util.HexUtils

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
                if (b == 0x00 || b == 0xFF) {
                    i++
                } else {
                    val (node, nextIndex) = readNode(data, i) ?: break
                    result.add(node)
                    i = nextIndex
                }
            }
            return result
        }

        private fun readNode(data: ByteArray, start: Int): Pair<Tlv, Int>? {
            var i = start
            val b = data[i].toInt() and 0xFF
            val constructed = (b and 0x20) != 0
            val tagBytes = mutableListOf(b.toByte())
            i++
            if ((b and 0x1F) == 0x1F) {
                while (i < data.size) {
                    val tb = data[i].toInt() and 0xFF
                    tagBytes.add(tb.toByte())
                    i++
                    if ((tb and 0x80) == 0) break
                }
            }
            if (i >= data.size) return null

            val tag = HexUtils.toHex(tagBytes.toByteArray())
            val (len, valueStart) = readLength(data, i) ?: return null
            if (valueStart + len > data.size) return null

            val value = data.copyOfRange(valueStart, valueStart + len)
            val node = Tlv(tag, value)
            if (constructed) node.children.addAll(parse(value))
            return node to (valueStart + len)
        }

        private fun readLength(data: ByteArray, start: Int): Pair<Int, Int>? {
            var i = start
            var len = data[i].toInt() and 0xFF
            i++
            if ((len and 0x80) != 0) {
                val numBytes = len and 0x7F
                len = 0
                repeat(numBytes) {
                    if (i >= data.size) return null
                    len = (len shl 8) or (data[i].toInt() and 0xFF)
                    i++
                }
            }
            return len to i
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
            collectPrimitives(nodes, out)
            return out
        }
    }
}

private fun collectPrimitives(nodes: List<Tlv>, out: MutableList<Tlv>) {
    for (n in nodes) {
        if (n.isConstructed) collectPrimitives(n.children, out) else out.add(n)
    }
}
