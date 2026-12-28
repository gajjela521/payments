package io.github.gajjela521.emvreader.ui

import android.content.Context
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import io.github.gajjela521.emvreader.R
import io.github.gajjela521.emvreader.ai.EmvPromptBuilder
import io.github.gajjela521.emvreader.ai.ExplanationPreset
import io.github.gajjela521.emvreader.ai.OllamaClient
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.IOException

private const val PREFS_NAME = "ollama_prefs"
private const val KEY_BASE_URL = "base_url"
private const val KEY_MODEL = "model"

/**
 * Wires the Local AI Explainer (Ollama) card to [OllamaClient] and [EmvPromptBuilder].
 * Persists the server URL and model name locally in SharedPreferences.
 */
internal class OllamaUiController(
    private val activity: AppCompatActivity,
    private val state: SessionUiState
) {
    private val client = OllamaClient()
    private val prefs = activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private var activeJob: Job? = null

    private val statusPill: TextView = activity.findViewById(R.id.ollamaStatusPill)
    private val urlInput: EditText = activity.findViewById(R.id.ollamaUrlInput)
    private val modelInput: EditText = activity.findViewById(R.id.ollamaModelInput)
    private val questionInput: EditText = activity.findViewById(R.id.ollamaQuestionInput)
    private val outputView: TextView = activity.findViewById(R.id.ollamaOutput)

    private val btnCheck: TextView = activity.findViewById(R.id.btnOllamaCheck)
    private val btnCapabilities: TextView = activity.findViewById(R.id.btnOllamaCapabilities)
    private val btnPrivacy: TextView = activity.findViewById(R.id.btnOllamaPrivacy)
    private val btnApdu: TextView = activity.findViewById(R.id.btnOllamaApdu)
    private val btnAsk: TextView = activity.findViewById(R.id.btnOllamaAsk)

    fun bind() {
        urlInput.setText(prefs.getString(KEY_BASE_URL, OllamaClient.DEFAULT_BASE_URL))
        modelInput.setText(prefs.getString(KEY_MODEL, OllamaClient.DEFAULT_MODEL))

        btnCheck.setOnClickListener { checkModels() }
        btnCapabilities.setOnClickListener { ask(ExplanationPreset.CAPABILITIES.instruction) }
        btnPrivacy.setOnClickListener { ask(ExplanationPreset.PRIVACY_AUDIT.instruction) }
        btnApdu.setOnClickListener { ask(ExplanationPreset.APDU_FLOW.instruction) }
        btnAsk.setOnClickListener { ask(questionInput.text?.toString().orEmpty()) }
    }

    private fun checkModels() {
        val baseUrl = saveAndReadBaseUrl()
        activeJob?.cancel()
        setStatus("Checking…", R.color.accent_blue)
        outputView.text = "Querying $baseUrl/api/tags …"
        activeJob = activity.lifecycleScope.launch {
            try {
                val models = client.listModels(baseUrl)
                if (models.isEmpty()) {
                    setStatus("No Models", R.color.accent_amber)
                    outputView.text = "Connected to Ollama, but no models are installed. Run: ollama pull llama3.2"
                } else {
                    if (modelInput.text?.toString().isNullOrBlank()) {
                        modelInput.setText(models.first())
                        saveModel(models.first())
                    }
                    setStatus("Connected", R.color.accent_green)
                    outputView.text = "Available local models:\n• ${models.joinToString("\n• ")}"
                }
            } catch (e: IOException) {
                setStatus("Offline", R.color.accent_red)
                outputView.text = e.message ?: "Unable to reach local Ollama server."
            }
        }
    }

    private fun ask(question: String) {
        val baseUrl = saveAndReadBaseUrl()
        val model = saveAndReadModel()
        val snapshot = state.sessionHistory.getOrNull(state.activeIndex)?.third
        val userPrompt = EmvPromptBuilder.buildUserPrompt(snapshot, question)

        activeJob?.cancel()
        setStatus("Thinking…", R.color.accent_blue)
        outputView.text = if (snapshot == null) {
            "Asking $model (no card scanned — general EMV question)…"
        } else {
            "Analyzing redacted summary for ${snapshot.label} with $model…"
        }

        activeJob = activity.lifecycleScope.launch {
            try {
                val reply = client.chat(baseUrl, model, EmvPromptBuilder.SYSTEM_PROMPT, userPrompt)
                setStatus("Ready", R.color.accent_green)
                outputView.text = reply.ifBlank { "(Empty response from model)" }
            } catch (e: IllegalArgumentException) {
                setStatus("Setup Needed", R.color.accent_amber)
                outputView.text = e.message ?: "Invalid Ollama configuration."
            } catch (e: IOException) {
                setStatus("Error", R.color.accent_red)
                outputView.text = e.message ?: "Ollama request failed."
            }
        }
    }

    private fun saveAndReadBaseUrl(): String {
        val normalized = OllamaClient.normalizeBaseUrl(urlInput.text?.toString().orEmpty())
        prefs.edit().putString(KEY_BASE_URL, normalized).apply()
        return normalized
    }

    private fun saveAndReadModel(): String {
        val model = modelInput.text?.toString()?.trim().orEmpty().ifEmpty { OllamaClient.DEFAULT_MODEL }
        saveModel(model)
        return model
    }

    private fun saveModel(model: String) {
        prefs.edit().putString(KEY_MODEL, model).apply()
    }

    private fun setStatus(text: String, colorRes: Int) {
        statusPill.text = text
        statusPill.setTextColor(ContextCompat.getColor(activity, colorRes))
    }
}
