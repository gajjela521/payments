package io.github.gajjela521.emvreader.ai

import java.io.IOException

private const val HEX_BASE = 16
private const val UNICODE_ESCAPE_LEN = 4
private const val MIN_PRINTABLE_CHAR = 0x20

/**
 * Pure-Kotlin JSON helpers for Ollama's `/api/chat` and `/api/tags` payloads.
 * Avoids Android's `org.json` stubs so request/response handling unit-tests on the JVM.
 */
object OllamaJson {

    fun encodeChatRequest(model: String, systemPrompt: String, userPrompt: String): String = buildString {
        append("{\"model\":\"")
        append(escapeJson(model))
        append("\",\"stream\":false,\"messages\":[")
        append("{\"role\":\"system\",\"content\":\"")
        append(escapeJson(systemPrompt))
        append("\"},{\"role\":\"user\",\"content\":\"")
        append(escapeJson(userPrompt))
        append("\"}]}")
    }

    fun extractMessageContent(responseJson: String): String {
        val msgKey = responseJson.indexOf("\"message\"")
        val searchFrom = if (msgKey >= 0) msgKey else 0
        val contentKey = responseJson.indexOf("\"content\"", searchFrom)
        val content = if (contentKey >= 0) findStringValue(responseJson, "\"content\"", contentKey) else null
        if (content != null) return content

        val errorMsg = findStringValue(responseJson, "\"error\"", 0)
        val reason = if (errorMsg != null) {
            "Ollama error: $errorMsg"
        } else {
            "Unexpected Ollama response (missing valid message.content)."
        }
        throw IOException(reason)
    }

    fun extractModelNames(tagsJson: String): List<String> {
        val names = mutableListOf<String>()
        var cursor = 0
        var active = true
        while (active && cursor < tagsJson.length) {
            val keyIdx = tagsJson.indexOf("\"name\"", cursor)
            val parsed = if (keyIdx >= 0) readValueAfterKey(tagsJson, keyIdx + "\"name\"".length) else null
            if (parsed == null) {
                active = false
            } else {
                if (parsed.first.isNotBlank() && parsed.first !in names) {
                    names.add(parsed.first)
                }
                cursor = parsed.second
            }
        }
        return names
    }

    fun escapeJson(value: String): String = buildString(value.length + 16) {
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < MIN_PRINTABLE_CHAR) {
                    append("\\u%04x".format(ch.code))
                } else {
                    append(ch)
                }
            }
        }
    }

    private fun findStringValue(json: String, key: String, startIndex: Int): String? {
        val keyIdx = json.indexOf(key, startIndex)
        if (keyIdx < 0) return null
        return readValueAfterKey(json, keyIdx + key.length)?.first
    }

    private fun readValueAfterKey(json: String, afterKeyIndex: Int): Pair<String, Int>? {
        var i = afterKeyIndex
        while (i < json.length && json[i].isWhitespace()) i++
        if (i >= json.length || json[i] != ':') return null
        i++
        while (i < json.length && json[i].isWhitespace()) i++
        if (i >= json.length || json[i] != '"') return null
        return readJsonString(json, i)
    }

    private fun readJsonString(json: String, openQuoteIdx: Int): Pair<String, Int>? {
        val sb = StringBuilder()
        var i = openQuoteIdx + 1
        while (i < json.length) {
            val ch = json[i]
            if (ch == '"') return sb.toString() to (i + 1)
            if (ch == '\\') {
                val (decoded, next) = readEscapedChar(json, i + 1) ?: return null
                sb.append(decoded)
                i = next
            } else {
                sb.append(ch)
                i++
            }
        }
        return null
    }

    private fun readEscapedChar(json: String, index: Int): Pair<Char, Int>? {
        if (index >= json.length) return null
        val esc = json[index]
        return when (esc) {
            '"', '\\', '/' -> esc to (index + 1)
            'b' -> '\b' to (index + 1)
            'f' -> '\u000C' to (index + 1)
            'n' -> '\n' to (index + 1)
            'r' -> '\r' to (index + 1)
            't' -> '\t' to (index + 1)
            'u' -> readUnicodeEscape(json, index + 1)
            else -> esc to (index + 1)
        }
    }

    private fun readUnicodeEscape(json: String, start: Int): Pair<Char, Int>? {
        if (start + UNICODE_ESCAPE_LEN > json.length) return null
        val code = json.substring(start, start + UNICODE_ESCAPE_LEN).toIntOrNull(HEX_BASE) ?: return null
        return code.toChar() to (start + UNICODE_ESCAPE_LEN)
    }
}
