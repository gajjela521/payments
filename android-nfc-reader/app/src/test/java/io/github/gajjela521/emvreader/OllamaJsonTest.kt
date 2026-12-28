package io.github.gajjela521.emvreader

import io.github.gajjela521.emvreader.ai.OllamaClient
import io.github.gajjela521.emvreader.ai.OllamaJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class OllamaJsonTest {

    @Test fun encodes_chat_request_with_escaped_special_characters() {
        val json = OllamaJson.encodeChatRequest("llama3.2", "sys \"1\"", "line1\nline2\t\\end")
        assertTrue(json.contains("\"model\":\"llama3.2\""))
        assertTrue(json.contains("\"stream\":false"))
        assertTrue(json.contains("\"sys \\\"1\\\"\""))
        assertTrue(json.contains("\"line1\\nline2\\t\\\\end\""))
    }

    @Test fun extracts_message_content_and_unicode_escapes() {
        val response = """{"model":"llama3.2","message":{"role":"assistant","content":"Hello \"EMV\"\nDone \u0021"}}"""
        assertEquals("Hello \"EMV\"\nDone !", OllamaJson.extractMessageContent(response))
    }

    @Test(expected = IOException::class)
    fun throws_io_exception_for_ollama_error_payload() {
        OllamaJson.extractMessageContent("""{"error":"model 'missing' not found"}""")
    }

    @Test fun extracts_unique_model_names_from_tags_response() {
        val tags = """{"models":[{"name":"llama3.2:latest"},{"name":"qwen2.5:7b"},{"name":"llama3.2:latest"}]}"""
        assertEquals(listOf("llama3.2:latest", "qwen2.5:7b"), OllamaJson.extractModelNames(tags))
    }

    @Test fun allows_only_local_and_private_lan_hosts() {
        assertTrue(OllamaClient.isLocalHostUrl("http://127.0.0.1:11434"))
        assertTrue(OllamaClient.isLocalHostUrl("http://localhost:11434"))
        assertTrue(OllamaClient.isLocalHostUrl("http://10.0.2.2:11434"))
        assertTrue(OllamaClient.isLocalHostUrl("http://192.168.1.42:11434"))
        assertTrue(OllamaClient.isLocalHostUrl("http://172.16.0.5:11434"))
        assertTrue(OllamaClient.isLocalHostUrl("http://macbook.local:11434"))

        assertFalse(OllamaClient.isLocalHostUrl("https://api.openai.com"))
        assertFalse(OllamaClient.isLocalHostUrl("http://8.8.8.8:11434"))
        assertFalse(OllamaClient.isLocalHostUrl("ftp://127.0.0.1:11434"))
        assertFalse(OllamaClient.isLocalHostUrl("not a url"))
    }
}
