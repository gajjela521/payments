package io.github.gajjela521.emvreader.ui

import android.content.Context
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import androidx.core.content.ContextCompat
import io.github.gajjela521.emvreader.R
import io.github.gajjela521.emvreader.decode.EmvBitfieldDecoder
import io.github.gajjela521.emvreader.decode.EmvForensicsEngine
import io.github.gajjela521.emvreader.decode.EmvTagDictionary
import io.github.gajjela521.emvreader.decode.EmvTextDecoder
import io.github.gajjela521.emvreader.decode.EmvTxLogDecoder
import io.github.gajjela521.emvreader.decode.SecurityAuditReport
import io.github.gajjela521.emvreader.emv.ApduEntry
import io.github.gajjela521.emvreader.emv.CardInfo
import io.github.gajjela521.emvreader.util.HexUtils

/**
 * Formats color-coded Spannable reports for RF link, card capabilities,
 * security audit, TLV tree, discovered TLV tags, and APDU trace.
 */
object InspectorRenderer {

    fun formatRfLink(ctx: Context, info: CardInfo): CharSequence {
        val rf = info.rfLink ?: return "RF link metadata unavailable."
        val primary = ContextCompat.getColor(ctx, R.color.text_primary)
        val secondary = ContextCompat.getColor(ctx, R.color.text_secondary)

        val sb = SpannableStringBuilder()
        appendKvLine(sb, "Carrier", rf.rfStandard, primary, secondary)
        appendKvLine(sb, "Technologies", rf.techs.joinToString(" · "), primary, secondary)
        appendKvLine(sb, "Tag UID", rf.uidHex, primary, secondary)
        if (rf.atqaHex != null || rf.sakHex != null) {
            val parts = listOfNotNull(rf.atqaHex?.let { "ATQA $it" }, rf.sakHex?.let { "SAK $it" })
            appendKvLine(sb, "ATQA / SAK", parts.joinToString(" · "), primary, secondary)
        }
        if (rf.protocolInfoHex != null || rf.appDataHex != null) {
            val parts = listOfNotNull(
                rf.protocolInfoHex?.let { "Proto $it" },
                rf.appDataHex?.let { "AppData $it" }
            )
            appendKvLine(sb, "Type B Info", parts.joinToString(" · "), primary, secondary)
        }
        rf.historicalBytes?.let { appendKvLine(sb, "ATS Historical", it, primary, secondary) }
        rf.hiLayerResponse?.let { appendKvLine(sb, "Hi-Layer Resp", it, primary, secondary) }
        info.cplcSummary?.let { appendKvLine(sb, "Silicon CPLC", it, primary, secondary) }
        val mode = if (rf.extendedLengthSupported) "Extended APDU supported" else "Standard APDU (short)"
        appendKvLine(sb, "ISO-DEP Buffer", "${rf.maxTransceiveBytes} bytes · $mode", primary, secondary)
        return sb
    }

    fun formatCapabilities(ctx: Context, info: CardInfo): CharSequence {
        val primary = ContextCompat.getColor(ctx, R.color.text_primary)
        val secondary = ContextCompat.getColor(ctx, R.color.text_secondary)
        val sb = SpannableStringBuilder()

        appendPpseSection(ctx, sb, info, primary, secondary)
        appendPanAndTrackSection(sb, info, primary, secondary)
        appendCountersAndFlags(sb, info, primary, secondary)
        appendPkiAndLogs(sb, info, primary, secondary)

        return if (sb.isEmpty()) "Card exposed minimal FCI/record capabilities." else sb
    }

    fun formatAudit(ctx: Context, audit: SecurityAuditReport): CharSequence {
        val primary = ContextCompat.getColor(ctx, R.color.text_primary)
        val secondary = ContextCompat.getColor(ctx, R.color.text_secondary)
        val green = ContextCompat.getColor(ctx, R.color.accent_green)
        val amber = ContextCompat.getColor(ctx, R.color.accent_amber)
        val blue = ContextCompat.getColor(ctx, R.color.accent_blue)

        val sb = SpannableStringBuilder()
        audit.findings.forEachIndexed { idx, (lvl, msg) ->
            if (idx > 0) sb.append("\n")
            val icon = when (lvl) {
                "OK" -> "✓ "
                "WARN" -> "⚠ "
                else -> "• "
            }
            val iconColor = when (lvl) {
                "OK" -> green
                "WARN" -> amber
                else -> blue
            }
            appendColoredBold(sb, icon, iconColor)
            appendColored(sb, msg, if (lvl == "WARN") primary else secondary)
        }
        return sb
    }

    fun formatTlvTree(ctx: Context, info: CardInfo): CharSequence {
        val lines = EmvForensicsEngine.formatTlvTreeLines(info.tlvTrees)
        if (lines.isEmpty()) return "No TLV templates decoded."

        val primary = ContextCompat.getColor(ctx, R.color.text_primary)
        val secondary = ContextCompat.getColor(ctx, R.color.text_secondary)
        val tertiary = ContextCompat.getColor(ctx, R.color.text_tertiary)
        val blue = ContextCompat.getColor(ctx, R.color.accent_blue)

        val sb = SpannableStringBuilder()
        lines.forEachIndexed { idx, line ->
            if (idx > 0) sb.append("\n")
            if (line.isHeader) {
                appendColoredBold(sb, "▸ ${line.tag}", primary)
            } else if (line.tag.isNotEmpty()) {
                appendColored(sb, line.prefix, tertiary)
                appendColoredBold(sb, "[${line.tag}] ", blue)
                appendColored(sb, "${line.title} ", primary)
                appendColored(sb, line.value, secondary)
            }
        }
        return sb
    }

    fun formatTlvTags(ctx: Context, info: CardInfo): CharSequence {
        val tags = info.discoveredTags
        if (tags.isEmpty()) return "No BER-TLV tags decoded."

        val primary = ContextCompat.getColor(ctx, R.color.text_primary)
        val secondary = ContextCompat.getColor(ctx, R.color.text_secondary)
        val tertiary = ContextCompat.getColor(ctx, R.color.text_tertiary)
        val blue = ContextCompat.getColor(ctx, R.color.accent_blue)

        val sb = SpannableStringBuilder()
        tags.forEachIndexed { idx, tag ->
            if (idx > 0) sb.append("\n\n")
            appendColoredBold(sb, "[${tag.tag} · ${tag.byteLength}B] ", blue)
            appendColoredBold(sb, "${tag.description} ", primary)
            appendColored(sb, "(${tag.source})\n", tertiary)
            appendColored(sb, tag.decodedValue, secondary)
        }
        return sb
    }

    fun formatApduLog(ctx: Context, entries: List<ApduEntry>): CharSequence {
        if (entries.isEmpty()) return "No APDU frames exchanged."

        val primary = ContextCompat.getColor(ctx, R.color.text_primary)
        val secondary = ContextCompat.getColor(ctx, R.color.text_secondary)
        val tertiary = ContextCompat.getColor(ctx, R.color.text_tertiary)
        val blue = ContextCompat.getColor(ctx, R.color.accent_blue)
        val green = ContextCompat.getColor(ctx, R.color.accent_green)
        val red = ContextCompat.getColor(ctx, R.color.accent_red)

        val sb = SpannableStringBuilder()
        entries.forEachIndexed { idx, entry ->
            if (idx > 0) sb.append("\n\n")
            appendColoredBold(sb, "${entry.label} [${entry.durationMs}ms]", primary)
            entry.sw?.let { sw -> appendColoredBold(sb, "  SW $sw", if (entry.isSuccess) green else tertiary) }
            if (entry.commandHex.isNotEmpty()) {
                sb.append("\n")
                appendColored(sb, "→ ", blue)
                appendColored(sb, entry.commandHex, secondary)
            }
            if (entry.responseHex.isNotEmpty()) {
                sb.append("\n")
                appendColored(sb, "← ", if (entry.isSuccess) green else tertiary)
                appendColored(sb, entry.responseHex, secondary)
            }
            entry.errorMessage?.let { msg ->
                sb.append("\n")
                appendColored(sb, "!! $msg", red)
            }
        }
        return sb
    }
}

private fun appendPpseSection(
    ctx: Context,
    sb: SpannableStringBuilder,
    info: CardInfo,
    primary: Int,
    secondary: Int
) {
    if (info.ppseApps.isEmpty()) return
    val blue = ContextCompat.getColor(ctx, R.color.accent_blue)
    val green = ContextCompat.getColor(ctx, R.color.accent_green)
    appendColoredBold(sb, "PPSE Applications (${info.ppseApps.size})", primary)

    info.ppseApps.forEach { app ->
        sb.append("\n  • ")
        appendColored(sb, app.aid, if (app.selected) blue else secondary)
        val desc = buildList {
            app.label?.let { add(it) }
            app.priority?.let { add("Priority $it") }
            if (app.selected) add("SELECTED")
        }.joinToString(" · ")
        if (desc.isNotEmpty()) {
            appendColored(sb, " ($desc)", if (app.selected) green else secondary)
        }
    }
}

private fun appendPanAndTrackSection(
    sb: SpannableStringBuilder,
    info: CardInfo,
    primary: Int,
    secondary: Int
) {
    if (info.panLength != null || info.luhnValid != null) {
        val luhnText = when (info.luhnValid) {
            true -> "Luhn Valid"
            false -> "Luhn Failed"
            null -> "—"
        }
        val psn = info.panSequenceNumber?.let { " · PSN $it" }.orEmpty()
        appendKvLine(sb, "PAN Structure", "${info.panLength ?: "—"} digits · $luhnText$psn", primary, secondary)
    }
    info.serviceCodeDecoded?.let { appendKvLine(sb, "Service Code", it, primary, secondary) }
    info.track2Hex?.let { appendKvLine(sb, "Track 2 (57)", it, primary, secondary) }
    info.track1Ascii?.let { appendKvLine(sb, "Track 1 (56)", it, primary, secondary) }
}

private fun appendCountersAndFlags(
    sb: SpannableStringBuilder,
    info: CardInfo,
    primary: Int,
    secondary: Int
) {
    val counters = buildList {
        info.atcCounter?.let { add("ATC=$it") }
        info.pinTryCounter?.let { add("PIN Tries Left=$it") }
        info.lastOnlineAtc?.let { add("Last Online ATC=$it") }
        info.lowerOfflineLimit?.let { add("LCOL=$it") }
        info.upperOfflineLimit?.let { add("UCOL=$it") }
    }
    if (counters.isNotEmpty()) appendKvLine(sb, "Chip Counters", counters.joinToString(" · "), primary, secondary)
    info.offlineSpendingAmount?.let { appendKvLine(sb, "Offline Spend Amt (9F5D)", it, primary, secondary) }
    info.issuerCodeTableIndex?.let {
        appendKvLine(sb, "Code Table (9F11)", "Table $it (${EmvTextDecoder.charsetName(it)})", primary, secondary)
    }
    info.currencyExponent?.let { appendKvLine(sb, "Currency Exp (9F44)", "$it decimal place(s)", primary, secondary) }
    info.issuerUrl?.let { appendKvLine(sb, "Issuer URL (5F50)", it, primary, secondary) }
    info.formFactor?.let { appendKvLine(sb, "Form Factor (9F6E)", it, primary, secondary) }
    if (info.aipFlags.isNotEmpty()) appendKvLine(sb, "AIP (82)", info.aipFlags.joinToString(", "), primary, secondary)
    if (info.aflSummary.isNotEmpty()) {
        appendKvLine(sb, "AFL (94)", info.aflSummary.joinToString(" · "), primary, secondary)
    }
    info.appVersion?.let { appendKvLine(sb, "App Version", "0x$it", primary, secondary) }
    if (info.pdolItems.isNotEmpty()) {
        appendKvLine(sb, "PDOL (9F38)", info.pdolItems.joinToString("\n  · ", "\n  · "), primary, secondary)
    }
    if (info.cdol1Items.isNotEmpty()) {
        appendKvLine(sb, "CDOL1 (8C)", info.cdol1Items.joinToString("\n  · ", "\n  · "), primary, secondary)
    }
    if (info.cdol2Items.isNotEmpty()) {
        appendKvLine(sb, "CDOL2 (8D)", info.cdol2Items.joinToString("\n  · ", "\n  · "), primary, secondary)
    }
    if (info.cvmRules.isNotEmpty()) {
        appendKvLine(sb, "CVM Rules (8E)", info.cvmRules.joinToString("\n  · ", "\n  · "), primary, secondary)
    }
    if (info.aucFlags.isNotEmpty()) {
        appendKvLine(sb, "Usage Control (9F07)", info.aucFlags.joinToString(", "), primary, secondary)
    }
}

private fun appendPkiAndLogs(
    sb: SpannableStringBuilder,
    info: CardInfo,
    primary: Int,
    secondary: Int
) {
    val pkiParts = buildList {
        info.caPublicKeyIndex?.let { add("CA Key $it") }
        info.issuerCertBytes?.let { add("Issuer Cert ${it}B (CA key ${it * 8}-bit)") }
        info.iccCertBytes?.let { add("ICC Cert ${it}B (Issuer key ${it * 8}-bit)") }
        info.ssadBytes?.let { add("SSAD ${it}B (Issuer key ${it * 8}-bit)") }
    }
    if (pkiParts.isNotEmpty()) appendKvLine(sb, "Offline PKI", pkiParts.joinToString(" · "), primary, secondary)
    info.sdaTagList?.takeIf { it.length % 2 == 0 }?.let { raw ->
        val names = HexUtils.fromHex(raw).joinToString(", ") { b ->
            val t = HexUtils.toHex(b)
            "$t (${EmvTagDictionary.name(t)})"
        }
        appendKvLine(sb, "SDA Tag List (9F4A)", names, primary, secondary)
    }
    info.iadHex?.takeIf { it.length % 2 == 0 }?.let { raw ->
        val decoded = EmvBitfieldDecoder.decodeIad(HexUtils.fromHex(raw)).joinToString(" · ")
        appendKvLine(sb, "IAD (9F10)", "$raw — $decoded", primary, secondary)
    }
    info.ctqHex?.takeIf { it.length % 2 == 0 }?.let { raw ->
        val decoded = EmvBitfieldDecoder.decodeCtq(HexUtils.fromHex(raw)).joinToString(", ")
        appendKvLine(sb, "CTQ (9F6C)", "$raw — $decoded", primary, secondary)
    }
    val iac = listOfNotNull(
        info.iacDefault?.let { "Def=$it" },
        info.iacDenial?.let { "Den=$it" },
        info.iacOnline?.let { "Onl=$it" }
    )
    if (iac.isNotEmpty()) appendKvLine(sb, "Issuer Action Codes", iac.joinToString(" "), primary, secondary)
    if (info.txLogRecords.isNotEmpty()) {
        val entries = EmvTxLogDecoder.decode(info.txLogFormatHex, info.txLogRecords)
        val joined = entries.joinToString("\n  · ", "\n  · ") { "#${it.index}: ${it.summary()}" }
        appendKvLine(sb, "On-Chip Tx Log (${entries.size})", joined, primary, secondary)
    }
}

private fun appendKvLine(sb: SpannableStringBuilder, key: String, value: String, keyColor: Int, valueColor: Int) {
    if (sb.isNotEmpty()) sb.append("\n")
    appendColoredBold(sb, "$key: ", keyColor)
    appendColored(sb, value, valueColor)
}

private fun appendColored(sb: SpannableStringBuilder, text: String, color: Int) {
    val start = sb.length
    sb.append(text)
    sb.setSpan(ForegroundColorSpan(color), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
}

private fun appendColoredBold(sb: SpannableStringBuilder, text: String, color: Int) {
    val start = sb.length
    sb.append(text)
    sb.setSpan(StyleSpan(Typeface.BOLD), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    sb.setSpan(ForegroundColorSpan(color), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
}
