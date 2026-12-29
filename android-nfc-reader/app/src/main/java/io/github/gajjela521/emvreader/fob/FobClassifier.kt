package io.github.gajjela521.emvreader.fob

import io.github.gajjela521.emvreader.util.HexUtils

private const val SAK_ISO_DEP_BIT = 0x20
private const val RANDOM_UID_PREFIX = "08"
private const val VERSION_L3_BYTES = 8
private const val VERSION_L4_MIN_BYTES = 14
private const val NXP_VENDOR = 0x04

private val MANUFACTURERS = mapOf(
    "02" to "STMicroelectronics",
    "04" to "NXP",
    "05" to "Infineon",
    "07" to "Texas Instruments",
    "12" to "HID",
    "16" to "EM Microelectronic"
)

private const val CLASSIC_REASON =
    "Uses the legacy CRYPTO1 cipher, which is publicly broken. Plan a move to DESFire EV2/EV3 or mobile credentials."
private const val NO_CRYPTO_REASON =
    "Basic versions of this chip have no strong authentication, so it is not suitable for door access on its own."

/**
 * Identifies an access credential from its public discovery data.
 * Pure Kotlin (no Android imports) for JVM unit testing.
 */
object FobClassifier {

    fun classify(scan: FobRawScan): FobReport {
        val chip = identify(scan)
        val idKind = idKind(scan)
        return FobReport(
            scan = scan,
            family = chip.family,
            rating = chip.rating,
            confidence = chip.confidence,
            standard = standard(scan),
            manufacturer = manufacturer(scan, idKind),
            memory = chip.memory,
            idKind = idKind,
            findings = listOf(chip.reason, idFinding(idKind))
        )
    }

    private fun identify(scan: FobRawScan): FobChip {
        val version = scan.versionHex?.let(HexUtils::fromHex)
        return version?.let(::chipFromVersion)
            ?: scan.sak?.takeIf { "NfcA" in scan.techs }?.let { chipFromSak(it, scan) }
            ?: chipFromTech(scan)
    }

    private fun idKind(scan: FobRawScan): FobIdKind {
        val bytes = scan.uidHex.length / 2
        return when {
            "NfcV" in scan.techs && bytes == 8 -> FobIdKind.UNIQUE
            "NfcA" !in scan.techs -> FobIdKind.OTHER
            bytes == 4 && scan.uidHex.startsWith(RANDOM_UID_PREFIX) -> FobIdKind.RANDOM
            bytes == 4 -> FobIdKind.SHORT
            bytes == 7 || bytes == 10 -> FobIdKind.UNIQUE
            else -> FobIdKind.OTHER
        }
    }

    private fun idFinding(kind: FobIdKind): String = when (kind) {
        FobIdKind.RANDOM -> "The ID changes on each tap, so it cannot be tracked or matched to a saved fob."
        FobIdKind.SHORT ->
            "The ID is readable by anyone and may be shared by other chips. A lock must not trust it alone."
        FobIdKind.UNIQUE, FobIdKind.OTHER ->
            "The ID is readable by anyone. A lock that checks only this ID is insecure, whatever chip is used."
    }

    private fun standard(scan: FobRawScan): String = when {
        "NfcA" in scan.techs -> if ("IsoDep" in scan.techs) "ISO 14443-4 Type A" else "ISO 14443-3 Type A"
        "NfcB" in scan.techs -> if ("IsoDep" in scan.techs) "ISO 14443-4 Type B" else "ISO 14443-3 Type B"
        "NfcV" in scan.techs -> "ISO 15693"
        "NfcF" in scan.techs -> "JIS X 6319-4 (FeliCa)"
        else -> "Unknown"
    }

    private fun manufacturer(scan: FobRawScan, kind: FobIdKind): String? {
        if (kind != FobIdKind.UNIQUE) return null
        // Android reports ISO 15693 IDs least-significant byte first: ... <maker> E0
        val code = if ("NfcV" in scan.techs) scan.uidHex.dropLast(2).takeLast(2) else scan.uidHex.take(2)
        return MANUFACTURERS[code.uppercase()]
    }
}

private fun chipFromVersion(v: ByteArray): FobChip? = when {
    v.size == VERSION_L3_BYTES && u(v, 1) == NXP_VENDOR -> chipFromLayer3Version(v)
    v.size >= VERSION_L4_MIN_BYTES && u(v, 0) == NXP_VENDOR -> chipFromLayer4Version(v)
    else -> null
}

/** NTAG / Ultralight: 00 vendor type subtype major minor storage protocol. */
private fun chipFromLayer3Version(v: ByteArray): FobChip? {
    val known = when (u(v, 2) to u(v, 6)) {
        0x04 to 0x0F -> "NTAG213" to "144 bytes"
        0x04 to 0x11 -> "NTAG215" to "504 bytes"
        0x04 to 0x13 -> "NTAG216" to "888 bytes"
        0x03 to 0x0B -> "MIFARE Ultralight EV1" to "48 bytes"
        0x03 to 0x0E -> "MIFARE Ultralight EV1" to "128 bytes"
        else -> null
    }
    val family = known?.first ?: when (u(v, 2)) {
        0x03 -> "MIFARE Ultralight family"
        0x04 -> "NTAG family"
        else -> return null
    }
    val confidence = if (known != null) FobConfidence.HIGH else FobConfidence.MEDIUM
    return FobChip(family, FobRating.WEAK, confidence, NO_CRYPTO_REASON, known?.second)
}

/** DESFire / Plus / NTAG DNA hardware block: vendor type subtype major minor storage protocol. */
private fun chipFromLayer4Version(v: ByteArray): FobChip? {
    val memory = storageSize(u(v, 5))
    val major = u(v, 3)
    return when (u(v, 1) and 0x0F) {
        0x01 -> desfire(major, memory)
        0x02 -> FobChip(
            "MIFARE Plus", FobRating.MODERATE, FobConfidence.HIGH,
            "Supports AES, but may be set up in a legacy mode. Ask your administrator which security level is used.",
            memory
        )
        0x04 -> FobChip(
            "NTAG DNA family", FobRating.STRONG, FobConfidence.MEDIUM,
            "Supports AES authentication when the system is set up to use it.", memory
        )
        0x08 -> FobChip(
            "MIFARE DESFire Light", FobRating.STRONG, FobConfidence.HIGH,
            "Supports AES mutual authentication when the system is set up to use it.", memory
        )
        else -> null
    }
}

private fun desfire(major: Int, memory: String?): FobChip {
    val generation = when {
        major == 0x00 -> "EV0"
        major == 0x01 -> "EV1"
        major and 0x0F == 0x02 -> "EV2"
        major and 0x0F == 0x03 -> "EV3"
        else -> null
    }
    val family = listOfNotNull("MIFARE DESFire", generation).joinToString(" ")
    return if (generation == "EV0") {
        FobChip(
            family, FobRating.WEAK, FobConfidence.HIGH,
            "First-generation DESFire with DES/3DES only and known key-recovery research. Plan a replacement.", memory
        )
    } else {
        FobChip(
            family, FobRating.STRONG, FobConfidence.HIGH,
            "Supports AES mutual authentication. Real security still depends on the keys your lock system uses.", memory
        )
    }
}

private fun chipFromSak(sak: Int, scan: FobRawScan): FobChip = when (sak) {
    0x08, 0x88 -> classic("MIFARE Classic 1K", "1 KB")
    0x18 -> classic("MIFARE Classic 4K", "4 KB")
    0x09 -> classic("MIFARE Classic Mini", "320 bytes")
    0x19 -> classic("MIFARE Classic 2K", "2 KB")
    0x10, 0x11 -> FobChip(
        "MIFARE Plus (security level 2)", FobRating.MODERATE, FobConfidence.MEDIUM,
        "An intermediate mode that mixes AES with legacy Classic encryption.", if (sak == 0x10) "2 KB" else "4 KB"
    )
    0x00 -> FobChip(
        "MIFARE Ultralight or NTAG", FobRating.WEAK, FobConfidence.LOW,
        NO_CRYPTO_REASON + " An Ultralight C or AES model would rate higher, but this chip did not report its version."
    )
    else -> chipFromIsoDepSak(sak, scan)
}

private fun classic(family: String, memory: String) =
    FobChip(family, FobRating.WEAK, FobConfidence.MEDIUM, CLASSIC_REASON, memory)

private fun chipFromIsoDepSak(sak: Int, scan: FobRawScan): FobChip = when {
    sak and SAK_ISO_DEP_BIT == 0 -> chipFromTech(scan)
    sak and 0x08 != 0 -> FobChip(
        "Smart card with MIFARE Classic support", FobRating.UNKNOWN, FobConfidence.LOW,
        "Offers both a modern and a legacy interface. Security depends on which one the lock uses."
    )
    scan.atsHistoricalHex.orEmpty().uppercase().startsWith("C1052F2F") -> FobChip(
        "MIFARE Plus", FobRating.MODERATE, FobConfidence.MEDIUM,
        "Supports AES, but the active security level could not be confirmed."
    )
    else -> chipFromTech(scan)
}

private fun chipFromTech(scan: FobRawScan): FobChip {
    val (family, reason) = when {
        "IsoDep" in scan.techs ->
            "ISO 14443-4 smart card or phone" to
                "The chip did not name its model. It could be a bank card, ID, or phone."
        "NfcV" in scan.techs ->
            "ISO 15693 credential" to "Several vendors use this standard, with very different security."
        "NfcF" in scan.techs -> "FeliCa credential" to "The FeliCa model, and so its security, was not identified."
        "NfcB" in scan.techs -> "Type B credential" to "The chip model was not identified."
        else -> "Unrecognised NFC credential" to "The chip model was not identified."
    }
    return FobChip(family, FobRating.UNKNOWN, FobConfidence.LOW, reason)
}

/** NXP storage byte: 2^(n/2) bytes; an odd value means "between this size and the next". */
private fun storageSize(code: Int): String? {
    val exponent = code ushr 1
    if (exponent !in 5..20) return null
    val bytes = 1 shl exponent
    val size = if (bytes >= 1024) "${bytes / 1024} KB" else "$bytes bytes"
    return if (code and 1 == 1) "Over $size" else size
}

private fun u(bytes: ByteArray, index: Int): Int = bytes[index].toInt() and 0xFF
