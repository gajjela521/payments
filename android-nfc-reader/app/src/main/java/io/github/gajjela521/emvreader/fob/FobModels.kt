package io.github.gajjela521.emvreader.fob

/**
 * Public identification data an access credential returns to any reader.
 * Holds no sector contents, application files, or keys.
 *
 * @property versionHex concatenated GET_VERSION payload, when the chip supports it.
 */
data class FobRawScan(
    val uidHex: String,
    val techs: List<String>,
    val sak: Int? = null,
    val atqaHex: String? = null,
    val atsHistoricalHex: String? = null,
    val versionHex: String? = null
)

enum class FobRating(val label: String) {
    STRONG("Strong chip"),
    MODERATE("Moderate chip"),
    WEAK("Weak chip"),
    UNKNOWN("Not rated")
}

enum class FobConfidence(val label: String) {
    HIGH("Confirmed by chip"),
    MEDIUM("Likely"),
    LOW("Partial identification")
}

enum class FobIdKind(val label: String) {
    RANDOM("Random (changes every tap)"),
    SHORT("Fixed 4-byte ID (may not be unique)"),
    UNIQUE("Fixed unique ID"),
    OTHER("Other")
}

/** Chip identity, before ID analysis is applied. */
internal data class FobChip(
    val family: String,
    val rating: FobRating,
    val confidence: FobConfidence,
    val reason: String,
    val memory: String? = null
)

data class FobReport(
    val scan: FobRawScan,
    val family: String,
    val rating: FobRating,
    val confidence: FobConfidence,
    val standard: String,
    val manufacturer: String?,
    val memory: String?,
    val idKind: FobIdKind,
    val findings: List<String>
) {
    val maskedUid: String get() = maskUid(scan.uidHex)
}

/** Keeps only the last byte; the ID alone can open doors on badly configured readers. */
fun maskUid(uidHex: String): String =
    if (uidHex.length <= 2) uidHex else "••".repeat(uidHex.length / 2 - 1) + uidHex.takeLast(2)
