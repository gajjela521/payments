package io.github.gajjela521.emvreader.decode

import io.github.gajjela521.emvreader.emv.ApduEntry
import io.github.gajjela521.emvreader.emv.CardInfo
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Exports redacted session snapshots as structured JSON or CSV APDU traces.
 * Full PAN, cardholder name, Track 1, and Track 2 values are excluded by default.
 */
object EmvExportFormatter {

    fun toRedactedJson(snapshot: CardSessionSnapshot, info: CardInfo? = null): String = buildString {
        val latency = ApduLatencyStats.compute(snapshot.apdus)
        appendLine("{")
        appendField(this, "exportedAt", formatIsoUtc(System.currentTimeMillis()))
        appendField(this, "label", snapshot.label)
        appendField(this, "aid", snapshot.aid)
        appendField(this, "maskedPan", snapshot.maskedPan)
        appendField(this, "expiry", snapshot.expiry)
        appendField(this, "issuerCountry", snapshot.issuerCountryCode)
        appendField(this, "currency", snapshot.currencyCode)
        appendField(this, "privacyScore", snapshot.audit.privacyScore)
        appendField(this, "authArchitecture", snapshot.audit.authArchitecture)
        appendField(this, "readDurationMs", snapshot.readDurationMs)
        appendField(this, "recordsCount", snapshot.recordsCount)
        appendStringArray(this, "aipFlags", snapshot.aipFlags)
        appendStringArray(this, "aucFlags", snapshot.aucFlags)
        appendStringArray(this, "cvmRules", snapshot.cvmRules)
        if (info != null) {
            val oda = EmvOdaInspector.inspect(info)
            appendStringArray(this, "odaModes", oda.supportedModes)
            appendStringArray(this, "odaMissingTags", oda.missingTags)
            val txLogs = EmvTxLogDecoder.decode(info.txLogFormatHex, info.txLogRecords).map { it.summary() }
            appendStringArray(this, "txLogEntries", txLogs)
        }
        if (latency != null) {
            appendField(this, "latencyMedianMs", latency.medianMs)
            appendField(this, "latencyP95Ms", latency.p95Ms)
            appendField(this, "latencyJitterMs", latency.jitterMs)
        }
        appendApdusJson(this, snapshot.apdus)
        appendLine("}")
    }

    fun toApduCsv(apdus: List<ApduEntry>): String = buildString {
        appendLine("index,label,sw,success,duration_ms,error")
        apdus.forEachIndexed { idx, entry ->
            val cols = listOf(
                (idx + 1).toString(),
                csvEscape(entry.label),
                csvEscape(entry.sw.orEmpty()),
                entry.isSuccess.toString(),
                entry.durationMs.toString(),
                csvEscape(entry.errorMessage.orEmpty())
            )
            appendLine(cols.joinToString(","))
        }
    }

    private fun appendField(sb: StringBuilder, key: String, value: String?) {
        val encoded = if (value == null) "null" else "\"${escapeJson(value)}\""
        sb.appendLine("  \"$key\": $encoded,")
    }

    private fun appendField(sb: StringBuilder, key: String, value: Number) {
        sb.appendLine("  \"$key\": $value,")
    }

    private fun appendStringArray(sb: StringBuilder, key: String, items: List<String>) {
        val inner = items.joinToString(", ") { "\"${escapeJson(it)}\"" }
        sb.appendLine("  \"$key\": [$inner],")
    }

    private fun appendApdusJson(sb: StringBuilder, apdus: List<ApduEntry>) {
        sb.appendLine("  \"apdus\": [")
        apdus.forEachIndexed { idx, entry ->
            val comma = if (idx < apdus.lastIndex) "," else ""
            val sw = entry.sw?.let { "\"${escapeJson(it)}\"" } ?: "null"
            val err = entry.errorMessage?.let { "\"${escapeJson(it)}\"" } ?: "null"
            sb.appendLine(
                "    {\"label\": \"${escapeJson(entry.label)}\", " +
                    "\"sw\": $sw, \"success\": ${entry.isSuccess}, " +
                    "\"durationMs\": ${entry.durationMs}, \"error\": $err}$comma"
            )
        }
        sb.appendLine("  ]")
    }

    private fun csvEscape(value: String): String =
        if (value.any { it == ',' || it == '"' || it == '\n' }) {
            "\"${value.replace("\"", "\"\"")}\""
        } else {
            value
        }

    internal fun escapeJson(value: String): String = buildString(value.length + 8) {
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }

    private fun formatIsoUtc(timestampMs: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date(timestampMs))
    }
}
