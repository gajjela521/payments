package io.github.gajjela521.emvreader.fob

import io.github.gajjela521.emvreader.util.HexUtils
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

data class FobRecord(
    val fingerprint: String,
    val label: String,
    val family: String,
    val rating: FobRating,
    val maskedUid: String,
    val firstSeenMs: Long,
    val lastSeenMs: Long,
    val scanCount: Int
)

/**
 * Named fobs, stored on this device only. The full ID is never written: a fob is recognised
 * by an HMAC of its ID under a random key created per install.
 *
 * Pass a directory that is excluded from backup. Methods throw [IOException] if storage fails.
 */
class FobInventoryStore(private val dir: File) {

    private val lock = Any()
    private val dataFile = File(dir, "fob_inventory_v1.tsv")
    private val keyFile = File(dir, "fob_inventory.key")

    fun loadAll(): List<FobRecord> = synchronized(lock) { readRecords() }

    /** Records a sighting of an already saved fob. Returns null if the fob is not saved. */
    fun recordSighting(report: FobReport, nowMs: Long): FobRecord? = synchronized(lock) {
        val fingerprint = fingerprint(report) ?: return null
        val records = readRecords()
        val known = records.firstOrNull { it.fingerprint == fingerprint } ?: return null
        val updated = known.copy(
            family = report.family,
            rating = report.rating,
            lastSeenMs = nowMs,
            scanCount = known.scanCount + 1
        )
        writeRecords(records.filterNot { it.fingerprint == fingerprint } + updated)
        return updated
    }

    /** Saves or relabels a fob. Returns null when its ID is random and cannot be recognised again. */
    fun save(report: FobReport, label: String, nowMs: Long): FobRecord? = synchronized(lock) {
        val fingerprint = fingerprint(report) ?: return null
        val records = readRecords()
        val known = records.firstOrNull { it.fingerprint == fingerprint }
        val record = FobRecord(
            fingerprint = fingerprint,
            label = label.trim().take(MAX_LABEL).ifEmpty { report.family },
            family = report.family,
            rating = report.rating,
            maskedUid = report.maskedUid,
            firstSeenMs = known?.firstSeenMs ?: nowMs,
            lastSeenMs = nowMs,
            scanCount = known?.scanCount ?: 1
        )
        writeRecords(records.filterNot { it.fingerprint == fingerprint } + record)
        return record
    }

    fun delete(fingerprint: String) = synchronized(lock) {
        writeRecords(readRecords().filterNot { it.fingerprint == fingerprint })
    }

    private fun fingerprint(report: FobReport): String? {
        val uid = report.scan.uidHex
        if (report.idKind == FobIdKind.RANDOM || uid.isEmpty()) return null
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(loadOrCreateKey(), "HmacSHA256"))
        return HexUtils.toHex(mac.doFinal(HexUtils.fromHex(uid)))
    }

    private fun loadOrCreateKey(): ByteArray {
        if (keyFile.exists()) {
            val existing = keyFile.readBytes()
            if (existing.size == KEY_BYTES) return existing
        }
        val key = ByteArray(KEY_BYTES).also { SecureRandom().nextBytes(it) }
        replaceFile(keyFile, key)
        return key
    }

    private fun readRecords(): List<FobRecord> {
        if (!dataFile.exists()) return emptyList()
        return dataFile.readLines().mapNotNull(::decode).sortedByDescending { it.lastSeenMs }
    }

    private fun writeRecords(records: List<FobRecord>) =
        replaceFile(dataFile, records.joinToString("") { encode(it) + "\n" }.toByteArray())

    private fun replaceFile(target: File, content: ByteArray) {
        dir.mkdirs()
        val tmp = File(dir, "${target.name}.tmp")
        tmp.outputStream().use {
            it.write(content)
            it.fd.sync()
        }
        if (!tmp.renameTo(target)) throw IOException("Could not replace ${target.name}")
    }

    private companion object {
        const val KEY_BYTES = 32
        const val MAX_LABEL = 60
    }
}

private const val FIELD_COUNT = 8

/** Text is hex-encoded, so no label can break the line format. */
private fun encode(r: FobRecord): String = listOf(
    r.fingerprint, hexText(r.label), hexText(r.family), r.rating.name, hexText(r.maskedUid),
    r.firstSeenMs.toString(), r.lastSeenMs.toString(), r.scanCount.toString()
).joinToString("\t")

private fun decode(line: String): FobRecord? {
    val c = line.split("\t")
    if (c.size != FIELD_COUNT) return null
    return try {
        FobRecord(
            fingerprint = c[0],
            label = unhexText(c[1]),
            family = unhexText(c[2]),
            rating = FobRating.valueOf(c[3]),
            maskedUid = unhexText(c[4]),
            firstSeenMs = c[5].toLong(),
            lastSeenMs = c[6].toLong(),
            scanCount = c[7].toInt()
        )
    } catch (_: IllegalArgumentException) {
        null
    }
}

private fun hexText(s: String) = HexUtils.toHex(s.toByteArray())

private fun unhexText(hex: String) = String(HexUtils.fromHex(hex))
