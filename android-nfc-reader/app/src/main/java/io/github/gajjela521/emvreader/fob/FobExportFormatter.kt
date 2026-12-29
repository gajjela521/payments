package io.github.gajjela521.emvreader.fob

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Exports for audits and support tickets. Full IDs and fingerprints are never included. */
object FobExportFormatter {

    fun reportJson(report: FobReport, scannedAtMs: Long): String {
        val fields = listOf(
            "scannedAt" to isoUtc(scannedAtMs),
            "family" to report.family,
            "rating" to report.rating.name,
            "confidence" to report.confidence.name,
            "standard" to report.standard,
            "manufacturer" to report.manufacturer,
            "memory" to report.memory,
            "idType" to report.idKind.name,
            "maskedId" to report.maskedUid
        ).map { (key, value) -> "  ${quote(key)}: ${value?.let(::quote) ?: "null"}" }
        val findings = "  \"findings\": [${report.findings.joinToString(", ", transform = ::quote)}]"
        return (fields + findings).joinToString(",\n", "{\n", "\n}\n")
    }

    fun inventoryCsv(records: List<FobRecord>): String = buildString {
        append("label,family,rating,masked_id,first_seen,last_seen,scan_count\r\n")
        records.forEach { r ->
            val row = listOf(
                r.label, r.family, r.rating.name, r.maskedUid,
                isoUtc(r.firstSeenMs), isoUtc(r.lastSeenMs), r.scanCount.toString()
            )
            append(row.joinToString(",", transform = ::csvCell)).append("\r\n")
        }
    }

    internal fun isoUtc(ms: Long): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date(ms))

    /** Quotes cells, and stops spreadsheets from running a label as a formula. */
    private fun csvCell(value: String): String {
        val safe = if (value.firstOrNull()?.let { it in "=+-@\t\r" } == true) "'$value" else value
        return if (safe.any { it in ",\"\r\n" }) "\"${safe.replace("\"", "\"\"")}\"" else safe
    }

    private fun quote(value: String): String = buildString {
        append('"')
        value.forEach { ch ->
            when {
                ch == '"' || ch == '\\' -> append('\\').append(ch)
                ch < ' ' -> append("\\u%04x".format(Locale.US, ch.code))
                else -> append(ch)
            }
        }
        append('"')
    }
}
