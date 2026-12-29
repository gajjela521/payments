package io.github.gajjela521.emvreader.data

import io.github.gajjela521.emvreader.decode.ApduLatencyStats
import io.github.gajjela521.emvreader.decode.CardSessionSnapshot
import io.github.gajjela521.emvreader.decode.EmvExportFormatter
import io.github.gajjela521.emvreader.decode.EmvOdaInspector
import io.github.gajjela521.emvreader.emv.CardInfo
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Redacted, persistent record of a real card read saved across app restarts.
 * Full PAN, cardholder name, Track 1, Track 2, and raw APDU payloads are never persisted.
 */
data class ArchivedScan(
    val id: String,
    val timestampMs: Long,
    val timestampIso: String,
    val label: String,
    val aid: String,
    val maskedPan: String,
    val privacyScore: Int,
    val postureLabel: String,
    val authArchitecture: String,
    val odaModes: String,
    val readDurationMs: Long,
    val apduCount: Int,
    val recordsCount: Int,
    val latencyP95Ms: Long
) {
    fun formatRow(): String {
        val panPart = maskedPan.ifEmpty { "protected" }
        val odaPart = odaModes.ifEmpty { "—" }
        return "$timestampIso · $label ($panPart)\n" +
            "  AID $aid · Audit $privacyScore/100 ($postureLabel) · " +
            "ODA $odaPart · ${readDurationMs}ms ($apduCount APDUs, $recordsCount rec, p95 ${latencyP95Ms}ms)"
    }
}

/**
 * Atomic, corruption-tolerant local archive stored in app-private storage.
 * Uses a versioned tab-escaped format (zero Android/reflection dependencies) so it
 * is strictly unit-testable on the JVM.
 */
class ScanArchiveStore(
    private val file: File,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES
) {
    private val lock = Any()

    fun save(snapshot: CardSessionSnapshot, info: CardInfo): ArchivedScan = synchronized(lock) {
        val oda = EmvOdaInspector.inspect(info)
        val latency = ApduLatencyStats.compute(snapshot.apdus)
        val record = ArchivedScan(
            id = "${snapshot.timestampMs}-${snapshot.aid.orEmpty()}",
            timestampMs = snapshot.timestampMs,
            timestampIso = formatIsoUtc(snapshot.timestampMs),
            label = snapshot.label,
            aid = snapshot.aid.orEmpty(),
            maskedPan = snapshot.maskedPan.orEmpty(),
            privacyScore = snapshot.audit.privacyScore,
            postureLabel = snapshot.audit.postureLabel,
            authArchitecture = snapshot.audit.authArchitecture,
            odaModes = oda.supportedModes.joinToString("/"),
            readDurationMs = snapshot.readDurationMs,
            apduCount = snapshot.apdus.size,
            recordsCount = snapshot.recordsCount,
            latencyP95Ms = latency?.p95Ms ?: 0L
        )
        val updated = (listOf(record) + loadAllInternal())
            .distinctBy { it.id }
            .take(maxEntries)
        writeAtomic(updated)
        return record
    }

    fun loadAll(): List<ArchivedScan> = synchronized(lock) { loadAllInternal() }

    fun clear() = synchronized(lock) {
        if (file.exists()) file.delete()
    }

    private fun loadAllInternal(): List<ArchivedScan> {
        if (!file.exists()) return emptyList()
        return file.readLines(Charsets.UTF_8)
            .mapNotNull(::decodeLine)
            .sortedByDescending { it.timestampMs }
            .take(maxEntries)
    }

    private fun writeAtomic(items: List<ArchivedScan>) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        val content = buildString {
            items.forEach { appendLine(encodeLine(it)) }
        }
        tmp.writeText(content, Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(content, Charsets.UTF_8)
            tmp.delete()
        }
    }

    private fun encodeLine(item: ArchivedScan): String = listOf(
        SCHEMA_VERSION,
        encodeField(item.id),
        item.timestampMs.toString(),
        encodeField(item.timestampIso),
        encodeField(item.label),
        encodeField(item.aid),
        encodeField(item.maskedPan),
        item.privacyScore.toString(),
        encodeField(item.postureLabel),
        encodeField(item.authArchitecture),
        encodeField(item.odaModes),
        item.readDurationMs.toString(),
        item.apduCount.toString(),
        item.recordsCount.toString(),
        item.latencyP95Ms.toString()
    ).joinToString(FIELD_SEP)

    private fun decodeLine(line: String): ArchivedScan? {
        if (line.isBlank()) return null
        val cols = line.split(FIELD_SEP)
        if (cols.size != FIELD_COUNT || cols[0] != SCHEMA_VERSION) return null
        val ts = cols[2].toLongOrNull() ?: return null
        val score = cols[7].toIntOrNull() ?: return null
        val readMs = cols[11].toLongOrNull() ?: return null
        val apduCount = cols[12].toIntOrNull() ?: return null
        val recCount = cols[13].toIntOrNull() ?: return null
        val p95 = cols[14].toLongOrNull() ?: return null
        return ArchivedScan(
            id = decodeField(cols[1]),
            timestampMs = ts,
            timestampIso = decodeField(cols[3]),
            label = decodeField(cols[4]),
            aid = decodeField(cols[5]),
            maskedPan = decodeField(cols[6]),
            privacyScore = score,
            postureLabel = decodeField(cols[8]),
            authArchitecture = decodeField(cols[9]),
            odaModes = decodeField(cols[10]),
            readDurationMs = readMs,
            apduCount = apduCount,
            recordsCount = recCount,
            latencyP95Ms = p95
        )
    }

    private fun encodeField(value: String): String =
        EmvExportFormatter.escapeJson(value).replace("\t", "\\t")

    private fun decodeField(value: String): String = buildString(value.length) {
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            if (ch == '\\' && i + 1 < value.length) {
                val next = value[i + 1]
                append(
                    when (next) {
                        't' -> '\t'
                        'r' -> '\r'
                        'n' -> '\n'
                        '"' -> '"'
                        '\\' -> '\\'
                        else -> next
                    }
                )
                i += 2
            } else {
                append(ch)
                i++
            }
        }
    }

    companion object {
        const val DEFAULT_FILE_NAME = "scan_archive_v1.tsv"
        const val DEFAULT_MAX_ENTRIES = 50
        private const val SCHEMA_VERSION = "v1"
        private const val FIELD_SEP = "\t"
        private const val FIELD_COUNT = 15

        fun formatIsoUtc(timestampMs: Long): String {
            val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
            fmt.timeZone = TimeZone.getTimeZone("UTC")
            return fmt.format(Date(timestampMs))
        }
    }
}
