package io.github.gajjela521.emvreader.decode

import io.github.gajjela521.emvreader.emv.decodePan
import io.github.gajjela521.emvreader.util.HexUtils

/**
 * Formats decoded primitive EMV TLV tag values into concise human-readable previews.
 */
internal object EmvTagPreviewer {

    fun preview(tag: String, value: ByteArray): String {
        val hex = HexUtils.toHex(value)
        return when (tag) {
            "50", "56", "5F20", "5F2D", "9F0B", "9F12" ->
                String(value, Charsets.US_ASCII).trim().ifEmpty { hex }
            "5A" -> decodePan(value).chunked(4).joinToString(" ")
            "57" -> decodeTrack2Preview(value)
            "5F24", "5F25" -> decodeDatePreview(value)
            "5F28" -> EmvMetadataDecoder.decodeCountry(hex)
            "9F42" -> EmvMetadataDecoder.decodeCurrency(hex)
            "82" -> EmvBitfieldDecoder.decodeAip(value).joinToString(", ").ifEmpty { hex }
            "94" -> EmvMetadataDecoder.decodeAfl(value).joinToString(" | ") {
                "SFI ${it[0]} rec ${it[1]}..${it[2]} (ODA:${it[3]})"
            }.ifEmpty { hex }
            "9F38", "8C", "8D" -> EmvMetadataDecoder.decodeDol(value).joinToString(" | ")
            "8E" -> EmvBitfieldDecoder.decodeCvmList(value).joinToString(" | ").ifEmpty { hex }
            "9F07" -> EmvBitfieldDecoder.decodeAuc(value).joinToString(", ").ifEmpty { hex }
            "9F36", "9F13", "9F17" -> "${bytesToInt(value)} (0x$hex)"
            "9F6E" -> EmvMetadataDecoder.decodeFormFactor(value) ?: hex
            "9F7F" -> EmvMetadataDecoder.decodeCplc(value) ?: hex
            else -> hex
        }
    }

    fun bytesToInt(bytes: ByteArray): Int {
        var v = 0
        for (b in bytes) {
            v = (v shl 8) or (b.toInt() and 0xFF)
        }
        return v
    }
}

private fun decodeTrack2Preview(value: ByteArray): String {
    val hex = HexUtils.toHex(value).uppercase()
    val sep = hex.indexOf('D')
    if (sep <= 0) return hex
    val pan = hex.substring(0, sep).chunked(4).joinToString(" ")
    val exp = if (sep + 5 <= hex.length) hex.substring(sep + 1, sep + 5) else ""
    val sc = if (sep + 8 <= hex.length) hex.substring(sep + 5, sep + 8) else ""
    return buildString {
        append("PAN $pan · Exp ${exp.take(4)}")
        if (sc.isNotEmpty()) append(" · SC $sc")
        append(" · Raw $hex")
    }
}

private fun decodeDatePreview(value: ByteArray): String {
    val hex = HexUtils.toHex(value)
    return if (hex.length >= 4) "${hex.substring(2, 4)}/${hex.substring(0, 2)} ($hex)" else hex
}
