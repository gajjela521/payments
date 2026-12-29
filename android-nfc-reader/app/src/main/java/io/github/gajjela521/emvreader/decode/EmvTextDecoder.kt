package io.github.gajjela521.emvreader.decode

import java.nio.charset.Charset
import java.nio.charset.UnsupportedCharsetException

/**
 * Decodes EMV alphanumeric/special strings respecting Issuer Code Table Index (Tag 9F11).
 * Per EMV Book 3 Annex B, 9F11 values 1..10 select ISO/IEC 8859-1 through 8859-10.
 */
object EmvTextDecoder {

    private const val MIN_PRINTABLE = 0x20
    private const val DEL = 0x7F

    fun charsetName(codeTableIndex: Int?): String = when (codeTableIndex) {
        in 1..10 -> "ISO-8859-$codeTableIndex"
        else -> "ISO-8859-1"
    }

    fun charsetForCodeTable(codeTableIndex: Int?): Charset {
        val name = charsetName(codeTableIndex)
        return try {
            Charset.forName(name)
        } catch (_: UnsupportedCharsetException) {
            Charsets.ISO_8859_1
        }
    }

    fun decodeString(bytes: ByteArray, codeTableIndex: Int? = null): String {
        val raw = String(bytes, charsetForCodeTable(codeTableIndex))
        val cleaned = buildString(raw.length) {
            for (ch in raw) {
                if (ch.code >= MIN_PRINTABLE && ch.code != DEL) append(ch)
            }
        }
        return cleaned.trim().replace(Regex("\\s{2,}"), " ")
    }

    fun formatBcdAmount(hex: String): String {
        val digits = hex.filter { it.isDigit() }.trimStart('0').ifEmpty { "0" }
        return when {
            digits.length == 1 -> "0.0$digits"
            digits.length == 2 -> "0.$digits"
            else -> "${digits.dropLast(2)}.${digits.takeLast(2)}"
        }
    }
}
