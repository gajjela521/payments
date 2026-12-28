package io.github.gajjela521.emvreader.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

private const val CONNECT_TIMEOUT_MS = 5_000
private const val READ_TIMEOUT_MS = 90_000
private const val HTTP_OK_START = 200
private const val HTTP_OK_END = 299

/**
 * Lightweight client for a user-hosted local Ollama server (`/api/tags` and `/api/chat`).
 * Restricted to loopback, emulator, and private RFC-1918 / `.local` hosts so redacted
 * EMV analysis stays local.
 */
class OllamaClient {

    suspend fun listModels(baseUrl: String): List<String> = withContext(Dispatchers.IO) {
        val root = normalizeAndValidateBaseUrl(baseUrl)
        val conn = openConnection("$root/api/tags", method = "GET")
        try {
            val body = readResponseBody(conn, root)
            OllamaJson.extractModelNames(body)
        } finally {
            conn.disconnect()
        }
    }

    suspend fun chat(
        baseUrl: String,
        model: String,
        systemPrompt: String,
        userPrompt: String
    ): String = withContext(Dispatchers.IO) {
        val trimmedModel = model.trim()
        require(trimmedModel.isNotEmpty()) { "Enter a local Ollama model name (e.g. llama3.2)." }

        val root = normalizeAndValidateBaseUrl(baseUrl)
        val payload = OllamaJson.encodeChatRequest(trimmedModel, systemPrompt, userPrompt)
        val conn = openConnection("$root/api/chat", method = "POST")
        try {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val body = readResponseBody(conn, root)
            OllamaJson.extractMessageContent(body).trim()
        } finally {
            conn.disconnect()
        }
    }

    private fun openConnection(url: String, method: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Accept", "application/json")
        }

    private fun readResponseBody(conn: HttpURLConnection, root: String): String {
        val code = try {
            conn.responseCode
        } catch (e: ConnectException) {
            throw IOException(
                "Cannot reach Ollama at $root. On USB run: adb reverse tcp:11434 tcp:11434",
                e
            )
        }
        val stream = if (code in HTTP_OK_START..HTTP_OK_END) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        if (code !in HTTP_OK_START..HTTP_OK_END) {
            val detail = text.ifBlank { conn.responseMessage.orEmpty() }
            throw IOException("Ollama HTTP $code: ${detail.take(200)}")
        }
        return text
    }

    companion object {
        const val DEFAULT_BASE_URL = "http://127.0.0.1:11434"
        const val DEFAULT_MODEL = "llama3.2"

        fun normalizeBaseUrl(rawUrl: String): String =
            rawUrl.trim().trimEnd('/').ifEmpty { DEFAULT_BASE_URL }

        fun isLocalHostUrl(rawUrl: String): Boolean {
            val uri = try {
                URI(normalizeBaseUrl(rawUrl))
            } catch (_: Exception) {
                return false
            }
            val scheme = uri.scheme?.lowercase() ?: return false
            if (scheme != "http" && scheme != "https") return false
            val host = uri.host?.lowercase()?.trim('[', ']') ?: return false
            return isPrivateOrLoopbackHost(host)
        }

        private fun normalizeAndValidateBaseUrl(rawUrl: String): String {
            val root = normalizeBaseUrl(rawUrl)
            if (!isLocalHostUrl(root)) {
                throw IOException(
                    "Only local/LAN Ollama URLs are allowed (127.0.0.1, localhost, 10.0.2.2, or private LAN IP)."
                )
            }
            return root
        }

        private fun isPrivateOrLoopbackHost(host: String): Boolean {
            if (host == "localhost" || host == "::1" || host.endsWith(".local")) return true
            val parts = host.split('.').mapNotNull { it.toIntOrNull() }
            if (parts.size != 4 || parts.any { it !in 0..255 }) return false
            val (a, b) = parts[0] to parts[1]
            return a == 127 || a == 10 || (a == 192 && b == 168) || (a == 172 && b in 16..31)
        }
    }
}
