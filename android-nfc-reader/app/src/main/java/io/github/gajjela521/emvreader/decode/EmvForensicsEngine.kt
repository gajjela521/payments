package io.github.gajjela521.emvreader.decode

import io.github.gajjela521.emvreader.emv.ApduEntry
import io.github.gajjela521.emvreader.emv.CardInfo
import io.github.gajjela521.emvreader.emv.DiscoveredTag
import io.github.gajjela521.emvreader.emv.EmvReader
import io.github.gajjela521.emvreader.emv.PpseApp
import io.github.gajjela521.emvreader.emv.RfLinkInfo
import io.github.gajjela521.emvreader.emv.Tlv
import io.github.gajjela521.emvreader.emv.decodePan
import io.github.gajjela521.emvreader.util.HexUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Privacy & security posture audit derived from static EMV chip exposure.
 */
data class SecurityAuditReport(
    val privacyScore: Int,
    val postureLabel: String,
    val authArchitecture: String,
    val caAuthority: String?,
    val findings: List<Pair<String, String>> // (status: OK/WARN/INFO, message)
)

/**
 * Session record of a single card tap for history, diffing, and forensic report export.
 */
data class CardSessionSnapshot(
    val id: Int,
    val timestampMs: Long,
    val label: String,
    val fullPan: String?,
    val maskedPan: String?,
    val expiry: String?,
    val displayName: String?,
    val isNamePlaceholder: Boolean,
    val aid: String?,
    val panSourceTag: String?,
    val serviceCodeDecoded: String?,
    val issuerCountryCode: String?,
    val currencyCode: String?,
    val rfLink: RfLinkInfo?,
    val ppseApps: List<PpseApp>,
    val pdolItems: List<String>,
    val cvmRules: List<String>,
    val aucFlags: List<String>,
    val aipFlags: List<String>,
    val aflSummary: List<String>,
    val atcCounter: Int?,
    val pinTryCounter: Int?,
    val lastOnlineAtc: Int?,
    val formFactor: String?,
    val iadHex: String?,
    val ctqHex: String?,
    val track2Hex: String?,
    val caPublicKeyIndex: String?,
    val issuerCertBytes: Int?,
    val iccCertBytes: Int?,
    val ssadBytes: Int?,
    val issuerExponent: String?,
    val iccExponent: String?,
    val iacDefault: String?,
    val iacDenial: String?,
    val iacOnline: String?,
    val readDurationMs: Long,
    val recordsCount: Int,
    val apdus: List<ApduEntry>,
    val discoveredTags: List<DiscoveredTag>,
    val tlvTrees: List<Pair<String, List<Tlv>>>,
    val audit: SecurityAuditReport
) {
    fun shortTitle(): String {
        val last4 = (fullPan ?: maskedPan)?.takeLast(4)
        val app = label.take(14)
        return if (last4 != null) "#$id · $app •$last4" else "#$id · $app"
    }
}

object EmvForensicsEngine {

    fun snapshotFrom(id: Int, info: CardInfo, reader: EmvReader): CardSessionSnapshot {
        val audit = audit(info)
        return CardSessionSnapshot(
            id = id,
            timestampMs = System.currentTimeMillis(),
            label = info.appLabel ?: info.aid ?: "EMV Card",
            fullPan = info.groupedFullPan(),
            maskedPan = info.groupedMaskedPan(),
            expiry = info.formattedExpiry(),
            displayName = info.formattedDisplayName(),
            isNamePlaceholder = info.isNamePlaceholder,
            aid = info.aid,
            panSourceTag = info.panSourceTag,
            serviceCodeDecoded = info.serviceCodeDecoded,
            issuerCountryCode = info.issuerCountryCode,
            currencyCode = info.currencyCode,
            rfLink = info.rfLink,
            ppseApps = info.ppseApps.toList(),
            pdolItems = info.pdolItems.toList(),
            cvmRules = info.cvmRules.toList(),
            aucFlags = info.aucFlags.toList(),
            aipFlags = info.aipFlags.toList(),
            aflSummary = info.aflSummary.toList(),
            atcCounter = info.atcCounter,
            pinTryCounter = info.pinTryCounter,
            lastOnlineAtc = info.lastOnlineAtc,
            formFactor = info.formFactor,
            iadHex = info.iadHex,
            ctqHex = info.ctqHex,
            track2Hex = info.track2Hex,
            caPublicKeyIndex = info.caPublicKeyIndex,
            issuerCertBytes = info.issuerCertBytes,
            iccCertBytes = info.iccCertBytes,
            ssadBytes = info.ssadBytes,
            issuerExponent = info.issuerExponent,
            iccExponent = info.iccExponent,
            iacDefault = info.iacDefault,
            iacDenial = info.iacDenial,
            iacOnline = info.iacOnline,
            readDurationMs = info.readDurationMs,
            recordsCount = info.records.size,
            apdus = reader.structuredLogs.toList(),
            discoveredTags = info.discoveredTags.toList(),
            tlvTrees = info.tlvTrees.toList(),
            audit = audit
        )
    }

    fun audit(info: CardInfo): SecurityAuditReport {
        val findings = mutableListOf<Pair<String, String>>()
        val hasCardData = info.aid != null ||
            info.records.isNotEmpty() ||
            info.discoveredTags.isNotEmpty() ||
            info.pan != null
        if (info.interrupted || !hasCardData) {
            val reason = if (info.interrupted) {
                "Read was interrupted before card exposure could be evaluated"
            } else {
                "No EMV application or record data returned"
            }
            findings.add("WARN" to reason)
            return SecurityAuditReport(
                privacyScore = 0,
                postureLabel = "No Data",
                authArchitecture = "Unknown (incomplete read)",
                caAuthority = null,
                findings = findings
            )
        }

        val score = 55 + evaluatePanExposure(info, findings) + evaluateNameExposure(info, findings)
        val authArch = inferAuthArchitecture(info)
        findings.add("INFO" to "Auth architecture: $authArch")

        val caAuthority = lookupCaAuthority(info.aid, info.caPublicKeyIndex)
        caAuthority?.let { findings.add("INFO" to "Root CA: $it") }
        appendChipFindings(info, findings)

        val clamped = score.coerceIn(10, 98)
        val posture = when {
            clamped >= 80 -> "Strong Shield"
            clamped >= 55 -> "Balanced"
            else -> "Open Exposure"
        }
        return SecurityAuditReport(
            privacyScore = clamped,
            postureLabel = posture,
            authArchitecture = authArch,
            caAuthority = caAuthority,
            findings = findings
        )
    }

    fun lookupCaAuthority(aid: String?, capki: String?): String? {
        if (aid == null || capki == null) return null
        val rid = aid.uppercase().take(10)
        val idx = capki.removePrefix("0x").uppercase().padStart(2, '0')
        return when (rid) {
            "A000000003" -> when (idx) {
                "01" -> "Visa Legacy CA #01 (1024-bit RSA)"
                "07" -> "Visa Production CA #07 (1152-bit RSA)"
                "08" -> "Visa Production CA #08 (1408-bit RSA)"
                "09" -> "Visa Production CA #09 (1984-bit RSA)"
                "10" -> "Visa Transit CA #10 (1536-bit RSA)"
                "92" -> "Visa Test CA #92 (1408-bit RSA)"
                "94" -> "Visa Test CA #94 (1984-bit RSA)"
                "95" -> "Visa Test CA #95 (1152-bit RSA)"
                "96" -> "Visa Test CA #96 (1024-bit RSA)"
                "97" -> "Visa Test CA #97 (768-bit RSA)"
                else -> "Visa CA Index 0x$idx"
            }
            "A000000004" -> when (idx) {
                "04" -> "Mastercard Live CA #04 (1152-bit RSA)"
                "05" -> "Mastercard Live CA #05 (1408-bit RSA)"
                "06" -> "Mastercard Live CA #06 (1984-bit RSA)"
                "EF" -> "Mastercard Test/Dev CA #EF"
                else -> "Mastercard CA Index 0x$idx"
            }
            "A000000025" -> "American Express CA Index 0x$idx"
            "A000000152" -> "Discover / Diners CA Index 0x$idx"
            else -> "RID $rid · CAPKI 0x$idx"
        }
    }

    data class TreeLine(
        val isHeader: Boolean,
        val prefix: String,
        val tag: String,
        val title: String,
        val value: String
    )

    fun formatTlvTreeLines(trees: List<Pair<String, List<Tlv>>>): List<TreeLine> {
        val out = mutableListOf<TreeLine>()
        trees.forEachIndexed { idx, (source, nodes) ->
            if (idx > 0) out.add(TreeLine(isHeader = false, prefix = "", tag = "", title = "", value = ""))
            out.add(TreeLine(isHeader = true, prefix = "", tag = source, title = "", value = ""))
            nodes.forEachIndexed { nIdx, node ->
                appendNodeLines(node, indent = "", isLast = nIdx == nodes.lastIndex, out = out)
            }
        }
        return out
    }

    fun diffSnapshots(prev: CardSessionSnapshot, curr: CardSessionSnapshot): List<String> {
        val lines = mutableListOf<String>()
        lines.add("Comparing ${prev.shortTitle()}  vs  ${curr.shortTitle()}")
        lines.add("• App / AID: ${prev.label} (${prev.aid ?: "—"})  vs  ${curr.label} (${curr.aid ?: "—"})")
        lines.add(
            "• RF Carrier: ${prev.rfLink?.rfStandard ?: "—"} (${prev.rfLink?.sakHex ?: "—"})" +
                "  vs  ${curr.rfLink?.rfStandard ?: "—"} (${curr.rfLink?.sakHex ?: "—"})"
        )
        lines.add("• UID: ${prev.rfLink?.uidHex ?: "—"}  vs  ${curr.rfLink?.uidHex ?: "—"}")
        lines.add(
            "• Privacy Score: ${prev.audit.privacyScore}/100 (${prev.audit.postureLabel})" +
                "  vs  ${curr.audit.privacyScore}/100 (${curr.audit.postureLabel})"
        )
        lines.add(
            "• Speed & Depth: ${prev.readDurationMs}ms / ${prev.recordsCount} rec / ${prev.discoveredTags.size} tags" +
                "  vs  ${curr.readDurationMs}ms / ${curr.recordsCount} rec / ${curr.discoveredTags.size} tags"
        )

        val prevTagSet = prev.discoveredTags.map { it.tag }.toSet()
        val currTagSet = curr.discoveredTags.map { it.tag }.toSet()
        val onlyPrev = (prevTagSet - currTagSet).sorted()
        val onlyCurr = (currTagSet - prevTagSet).sorted()
        if (onlyPrev.isNotEmpty()) lines.add("• Only in #${prev.id}: ${onlyPrev.joinToString(", ")}")
        if (onlyCurr.isNotEmpty()) lines.add("• Only in #${curr.id}: ${onlyCurr.joinToString(", ")}")
        if (onlyPrev.isEmpty() && onlyCurr.isEmpty()) lines.add("• Tag Set: Identical TLV tags exposed")

        return lines
    }

    fun buildForensicReport(snap: CardSessionSnapshot): String = buildString {
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(snap.timestampMs))
        appendLine("# EMV Contactless Forensic Report")
        appendLine("Timestamp: $ts")
        appendLine("Application: ${snap.label} (AID ${snap.aid ?: "—"})")
        appendLine("PAN: ${snap.fullPan ?: "not exposed"} (Source: Tag ${snap.panSourceTag ?: "—"})")
        appendLine("Expiry: ${snap.expiry ?: "not exposed"}")
        appendLine("Cardholder: ${snap.displayName ?: "not exposed"}")
        snap.serviceCodeDecoded?.let { appendLine("Service Code: $it") }
        snap.track2Hex?.let { appendLine("Track 2 Raw: $it") }
        snap.atcCounter?.let { appendLine("ATC Counter: $it") }
        snap.pinTryCounter?.let { appendLine("PIN Try Counter: $it") }
        snap.formFactor?.let { appendLine("Form Factor: $it") }
        appendLine()
        appendLine("## Security Audit")
        appendLine("- Privacy Score: ${snap.audit.privacyScore}/100 (${snap.audit.postureLabel})")
        appendLine("- Auth Architecture: ${snap.audit.authArchitecture}")
        snap.audit.caAuthority?.let { appendLine("- Root CA: $it") }
        snap.audit.findings.forEach { (lvl, msg) -> appendLine("- [$lvl] $msg") }
        appendLine()
        snap.rfLink?.let { rf ->
            appendLine("## RF & Hardware Link")
            appendLine("- Standard: ${rf.rfStandard}")
            appendLine("- Technologies: ${rf.techs.joinToString(", ")}")
            appendLine("- UID: ${rf.uidHex}")
            rf.atqaHex?.let { appendLine("- ATQA: $it · SAK: ${rf.sakHex}") }
            rf.historicalBytes?.let { appendLine("- ATS Historical: $it") }
            appendLine("- Max APDU: ${rf.maxTransceiveBytes} B (Extended: ${rf.extendedLengthSupported})")
            appendLine()
        }
        appendLine("## Performance")
        appendLine("- Total Read Time: ${snap.readDurationMs} ms")
        appendLine("- APDUs: ${snap.apdus.size} · Records: ${snap.recordsCount} · Tags: ${snap.discoveredTags.size}")
        appendLine()
        appendLine("## APDU Trace")
        snap.apdus.forEach { a ->
            appendLine("- ${a.label} [${a.durationMs}ms] SW=${a.sw ?: "ERR"}")
            if (a.commandHex.isNotEmpty()) appendLine("  -> ${a.commandHex}")
            if (a.responseHex.isNotEmpty()) appendLine("  <- ${a.responseHex}")
            a.errorMessage?.let { appendLine("  !! $it") }
        }
    }
}

private fun evaluatePanExposure(info: CardInfo, findings: MutableList<Pair<String, String>>): Int =
    when {
        info.panSourceTag == null -> {
            findings.add("OK" to "No unauthenticated PAN exposed")
            25
        }
        info.panSourceTag?.startsWith("57") == true -> {
            findings.add("WARN" to "PAN, expiry, and service code exposed via Track 2 (${info.panSourceTag})")
            -18
        }
        info.track2Hex != null -> {
            findings.add("WARN" to "Application PAN (${info.panSourceTag}) and Track 2 (57) readable over NFC")
            -18
        }
        else -> {
            findings.add("WARN" to "Application PAN readable via Tag ${info.panSourceTag}")
            -10
        }
    }

private fun evaluateNameExposure(info: CardInfo, findings: MutableList<Pair<String, String>>): Int =
    when {
        info.name == null -> {
            findings.add("OK" to "Cardholder name omitted from contactless records")
            15
        }
        info.isNamePlaceholder -> {
            findings.add("OK" to "Name masked with issuer placeholder (\"${info.name}\")")
            12
        }
        else -> {
            findings.add("WARN" to "Personal cardholder name readable over NFC (${info.nameSourceTag})")
            -12
        }
    }

private fun inferAuthArchitecture(info: CardInfo): String = when {
    info.iccCertBytes != null && info.issuerCertBytes != null ->
        "DDA / CDA Capable (${info.issuerCertBytes!! * 8}-bit CA · ${info.iccCertBytes!! * 8}-bit Issuer RSA)"
    info.ssadBytes != null && info.issuerCertBytes != null ->
        "SDA Capable (${info.issuerCertBytes!! * 8}-bit CA · ${info.ssadBytes!! * 8}-bit Issuer RSA)"
    info.aipFlags.isNotEmpty() -> info.aipFlags.joinToString(" · ")
    info.pdolItems.isNotEmpty() ->
        "Online / qVSDC / M/Chip Dynamic Flow (PDOL ${info.pdolItems.size} fields)"
    else -> "Static / Minimal Open Profile"
}

private fun appendChipFindings(info: CardInfo, findings: MutableList<Pair<String, String>>) {
    val counters = buildList {
        info.atcCounter?.let { add("ATC=$it txns") }
        info.pinTryCounter?.let { add("PIN tries left=$it") }
        info.lastOnlineAtc?.let { add("Last Online ATC=$it") }
    }
    if (counters.isNotEmpty()) {
        findings.add("INFO" to "Chip counters: ${counters.joinToString(" · ")}")
    }
    if (info.cvmRules.isNotEmpty()) {
        val parts = buildList {
            if (info.cvmRules.any { it.contains("CDCVM", ignoreCase = true) }) add("CDCVM")
            if (info.cvmRules.any { it.contains("PIN", ignoreCase = true) }) add("PIN")
            add("${info.cvmRules.size} rule(s)")
        }
        findings.add("INFO" to "CVM policy: ${parts.joinToString(" · ")}")
    }
}

private fun appendNodeLines(
    node: Tlv,
    indent: String,
    isLast: Boolean,
    out: MutableList<EmvForensicsEngine.TreeLine>
) {
    val branch = if (isLast) "└─ " else "├─ "
    val tag = node.tag.uppercase()
    val desc = EmvTagDictionary.name(tag)
    val preview = if (node.children.isNotEmpty()) {
        "(${node.children.size} child, ${node.value.size}B)"
    } else {
        "(${node.value.size}B) = ${decodeLeafFull(tag, node.value)}"
    }
    out.add(
        EmvForensicsEngine.TreeLine(
            isHeader = false,
            prefix = "$indent$branch",
            tag = tag,
            title = desc,
            value = preview
        )
    )
    val childIndent = indent + if (isLast) "   " else "│  "
    node.children.forEachIndexed { cIdx, child ->
        appendNodeLines(child, childIndent, cIdx == node.children.lastIndex, out)
    }
}

private fun decodeLeafFull(tag: String, value: ByteArray): String = when (tag) {
    "50", "56", "5F20", "5F2D", "9F0B", "9F12" ->
        "\"${String(value, Charsets.US_ASCII).trim()}\""
    "5A" -> decodePan(value).chunked(4).joinToString(" ")
    "57" -> HexUtils.toHex(value).uppercase()
    else -> HexUtils.toHex(value)
}
