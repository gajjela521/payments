package io.github.gajjela521.emvreader.ai

import io.github.gajjela521.emvreader.decode.CardSessionSnapshot

/**
 * Curated defensive/educational prompt presets for explaining a scanned card.
 */
enum class ExplanationPreset(val label: String, val instruction: String) {
    CAPABILITIES(
        label = "Capabilities",
        instruction = "Explain this card's EMV capabilities, CVM rules, AIP, and AUC flags in plain language."
    ),
    PRIVACY_AUDIT(
        label = "Privacy Audit",
        instruction = "Summarize the privacy posture, offline data authentication type, and key static exposure notes."
    ),
    APDU_FLOW(
        label = "APDU Flow",
        instruction = "Walk through this ISO 7816 APDU handshake (commands, status words, and latency profile)."
    )
}

/**
 * Builds privacy-safe prompts for a local Ollama model from a [CardSessionSnapshot].
 *
 * Raw PAN, Track 1, Track 2, and raw record payloads are intentionally excluded so
 * sensitive static card identifiers are never placed in LLM prompts.
 */
object EmvPromptBuilder {

    const val SYSTEM_PROMPT: String =
        "You are an offline EMV contactless protocol explainer. " +
            "Explain EMV tags, bitfields, authentication models (SDA/DDA/CDA), " +
            "privacy posture, and ISO 7816 APDU exchanges clearly and concisely. " +
            "Only discuss defensive, educational, and protocol-analysis topics. " +
            "Do not provide instructions for cloning, replaying, or bypassing payment security."

    fun buildContext(snapshot: CardSessionSnapshot): String = buildString {
        appendLine("Card Summary (redacted for local AI analysis):")
        appendLine("- App / Label: ${snapshot.label}")
        snapshot.aid?.let { appendLine("- AID: $it") }
        snapshot.maskedPan?.let { appendLine("- PAN (masked): $it") }
        snapshot.expiry?.let { appendLine("- Expiry: $it") }
        snapshot.panSourceTag?.let { appendLine("- PAN source tag: $it") }
        snapshot.serviceCodeDecoded?.let { appendLine("- Service code: $it") }
        snapshot.issuerCountryCode?.let { appendLine("- Issuer country: $it") }
        snapshot.currencyCode?.let { appendLine("- Currency: $it") }
        snapshot.formFactor?.let { appendLine("- Form factor: $it") }
        appendFlags(this, "AIP flags", snapshot.aipFlags)
        appendFlags(this, "AUC flags", snapshot.aucFlags)
        appendFlags(this, "CVM rules", snapshot.cvmRules)
        appendFlags(this, "PDOL items", snapshot.pdolItems)
        appendPkiSummary(this, snapshot)
        appendAuditSummary(this, snapshot)
        appendApduSummary(this, snapshot)
    }.trim()

    fun buildUserPrompt(snapshot: CardSessionSnapshot?, question: String): String {
        val trimmed = question.trim().ifEmpty { ExplanationPreset.CAPABILITIES.instruction }
        if (snapshot == null) return trimmed
        return "${buildContext(snapshot)}\n\nQuestion: $trimmed"
    }

    private fun appendFlags(sb: StringBuilder, title: String, items: List<String>) {
        if (items.isNotEmpty()) sb.appendLine("- $title: ${items.joinToString("; ")}")
    }

    private fun appendPkiSummary(sb: StringBuilder, s: CardSessionSnapshot) {
        s.caPublicKeyIndex?.let { sb.appendLine("- CA PKI index: $it") }
        s.issuerCertBytes?.let { sb.appendLine("- Issuer cert bytes: $it") }
        s.iccCertBytes?.let { sb.appendLine("- ICC cert bytes: $it") }
        s.ssadBytes?.let { sb.appendLine("- SSAD bytes: $it") }
        s.iacDefault?.let { sb.appendLine("- IAC Default: $it") }
        s.iacDenial?.let { sb.appendLine("- IAC Denial: $it") }
        s.iacOnline?.let { sb.appendLine("- IAC Online: $it") }
        s.atcCounter?.let { sb.appendLine("- ATC counter: $it") }
        s.pinTryCounter?.let { sb.appendLine("- PIN try counter: $it") }
    }

    private fun appendAuditSummary(sb: StringBuilder, s: CardSessionSnapshot) {
        val audit = s.audit
        sb.appendLine("- Privacy score: ${audit.privacyScore}/100 (${audit.postureLabel})")
        sb.appendLine("- Auth architecture: ${audit.authArchitecture}")
        audit.caAuthority?.let { sb.appendLine("- CA authority: $it") }
        audit.findings.forEach { (level, message) ->
            sb.appendLine("  * [$level] $message")
        }
    }

    private fun appendApduSummary(sb: StringBuilder, s: CardSessionSnapshot) {
        sb.appendLine("- Read duration: ${s.readDurationMs} ms, records: ${s.recordsCount}")
        if (s.apdus.isEmpty()) return
        sb.appendLine("- APDU sequence (command bytes omitted):")
        s.apdus.take(MAX_APDU_LINES).forEach { entry ->
            val outcome = entry.errorMessage ?: entry.sw ?: "—"
            sb.appendLine("  * ${entry.label}: SW=$outcome (${entry.durationMs} ms)")
        }
        if (s.apdus.size > MAX_APDU_LINES) {
            sb.appendLine("  * ... (${s.apdus.size - MAX_APDU_LINES} more)")
        }
    }

    private const val MAX_APDU_LINES = 24
}
