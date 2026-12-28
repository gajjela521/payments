package io.github.gajjela521.emvreader.decode

import io.github.gajjela521.emvreader.emv.ApduEntry
import kotlin.math.ceil

/**
 * Distribution metrics for APDU round-trip latency across a single card read.
 */
data class ApduLatencyMetrics(
    val sampleCount: Int,
    val minMs: Long,
    val medianMs: Long,
    val avgMs: Long,
    val p95Ms: Long,
    val maxMs: Long,
    val jitterMs: Long,
    val slowestLabel: String
) {
    fun formatCompact(): String =
        "n=$sampleCount · min ${minMs}ms · med ${medianMs}ms · p95 ${p95Ms}ms · " +
            "avg ${avgMs}ms · max ${maxMs}ms · jitter ${jitterMs}ms ($slowestLabel)"
}

/**
 * Computes percentile and jitter statistics for ISO-DEP APDU timing samples.
 */
object ApduLatencyStats {

    fun compute(entries: List<ApduEntry>): ApduLatencyMetrics? {
        val valid = entries.filter { it.commandHex.isNotEmpty() }
        if (valid.isEmpty()) return null

        val sorted = valid.map { it.durationMs.coerceAtLeast(0L) }.sorted()
        val p95Idx = (ceil(sorted.size * 0.95).toInt() - 1).coerceIn(0, sorted.lastIndex)
        val medIdx = sorted.size / 2
        val median = if (sorted.size % 2 == 1) {
            sorted[medIdx]
        } else {
            (sorted[medIdx - 1] + sorted[medIdx]) / 2L
        }
        val minMs = sorted.first()
        val maxMs = sorted.last()
        val avgMs = sorted.average().toLong()
        val slowest = valid.maxByOrNull { it.durationMs }?.label ?: "—"

        return ApduLatencyMetrics(
            sampleCount = valid.size,
            minMs = minMs,
            medianMs = median,
            avgMs = avgMs,
            p95Ms = sorted[p95Idx],
            maxMs = maxMs,
            jitterMs = maxMs - minMs,
            slowestLabel = slowest
        )
    }
}
