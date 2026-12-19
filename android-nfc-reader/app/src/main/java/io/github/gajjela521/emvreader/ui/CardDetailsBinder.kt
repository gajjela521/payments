package io.github.gajjela521.emvreader.ui

import android.content.Context
import android.graphics.Typeface
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import io.github.gajjela521.emvreader.R
import io.github.gajjela521.emvreader.decode.CardSessionSnapshot
import io.github.gajjela521.emvreader.decode.EmvForensicsEngine
import io.github.gajjela521.emvreader.emv.CardInfo
import io.github.gajjela521.emvreader.emv.EmvReader

private const val AUDIT_STRONG_THRESHOLD = 80
private const val AUDIT_BALANCED_THRESHOLD = 55
private const val CHIP_TEXT_SIZE_SP = 11.5f
private const val CHIP_PAD_H_DP = 12
private const val CHIP_PAD_V_DP = 6
private const val CHIP_MARGIN_END_DP = 8
private const val CHIP_INACTIVE_ALPHA = 0.72f

internal fun renderReadError(
    ctx: Context,
    ui: ViewRefs,
    state: SessionUiState,
    e: Exception,
    reader: EmvReader
) {
    state.hasScannedCard = false
    showHeroStage(ctx, ui, NfcWaveHeroView.State.ERROR, "● Error", R.color.accent_red)
    ui.statusView.text = "Read Error"
    ui.statusDetailView.text = e.message ?: e.javaClass.simpleName
    renderApduSection(ctx, ui, state, reader)
}

internal fun renderScanResult(
    ctx: Context,
    ui: ViewRefs,
    state: SessionUiState,
    info: CardInfo,
    reader: EmvReader
) {
    val apduCount = reader.structuredLogs.size
    when {
        info.pan != null -> {
            state.hasScannedCard = true
            showCardStageWithPill(ctx, ui, state, "● Card Read", R.color.accent_green, info)
            ui.telemetrySummary.text = "${info.readDurationMs} ms · $apduCount APDUs · ${info.records.size} rec"
        }
        info.interrupted -> {
            state.hasScannedCard = false
            showHeroStage(ctx, ui, NfcWaveHeroView.State.WARNING, "● Moved", R.color.accent_amber)
            ui.statusView.text = "Card Moved Too Soon"
            ui.statusDetailView.text = "Hold the card steady against the back NFC antenna for ~1 second."
        }
        else -> {
            state.hasScannedCard = true
            showCardStageWithPill(ctx, ui, state, "● Protected", R.color.accent_amber, info)
            ui.telemetrySummary.text = "No open PAN exposed · ${info.readDurationMs} ms · $apduCount APDUs"
        }
    }

    val snap = recordSessionIfValid(ctx, ui, state, info, reader)
    renderHandshakeSteps(ctx, ui, info)
    populateCardDetails(ui, state, info)
    renderForensicSections(ctx, ui, state, info, reader, snap)
}

private fun recordSessionIfValid(
    ctx: Context,
    ui: ViewRefs,
    state: SessionUiState,
    info: CardInfo,
    reader: EmvReader
): CardSessionSnapshot {
    val snap = EmvForensicsEngine.snapshotFrom(state.sessionHistory.size + 1, info, reader)
    if (info.aid != null || info.records.isNotEmpty() || info.pan != null) {
        state.sessionHistory.add(Triple(info, reader, snap))
        state.activeIndex = state.sessionHistory.lastIndex
        refreshSessionHistoryBar(ctx, ui, state)
    }
    return snap
}

private fun renderHandshakeSteps(ctx: Context, ui: ViewRefs, info: CardInfo) {
    val ppseOk = info.ppseSw == "9000"
    setStep(
        ctx,
        ui.stepPpseBadge,
        ui.stepPpseStatus,
        info.ppseSw?.let { "SW $it" } ?: "Failed",
        if (ppseOk) R.color.accent_green else R.color.accent_amber,
        if (ppseOk) R.color.accent_green else R.color.accent_amber
    )

    val aidOk = info.aidSw == "9000"
    val gpoHint = info.gpoSw?.let { " · GPO $it" }.orEmpty()
    setStep(
        ctx,
        ui.stepAidBadge,
        ui.stepAidStatus,
        (info.aidSw?.let { "SW $it" } ?: if (ppseOk) "Skipped" else "—") + gpoHint,
        if (aidOk) R.color.accent_green else R.color.text_secondary,
        if (aidOk) R.color.accent_green else R.color.text_tertiary
    )

    val recCount = info.records.size
    val recColor = when {
        recCount > 0 -> R.color.accent_green
        info.interrupted -> R.color.accent_amber
        else -> R.color.text_secondary
    }
    val recText = if (recCount > 0) "$recCount read" else if (info.interrupted) "Interrupted" else "0 read"
    setStep(ctx, ui.stepRecordsBadge, ui.stepRecordsStatus, recText, recColor, recColor)
}

private fun populateCardDetails(ui: ViewRefs, state: SessionUiState, info: CardInfo) {
    state.currentCardInfo = info
    ui.detailApp.text = info.appLabel ?: "Unknown EMV App"
    ui.detailAid.text = info.aid?.let { "AID $it" } ?: "AID —"
    ui.detailPan.text = panForDisplay(info, state.showFullPan)
    val binSuffix = info.binPrefix()?.let { " · BIN $it" }.orEmpty()
    ui.detailPanTag.text = (info.panSourceTag?.let { "Tag $it" } ?: "Tag 5A / 57") + binSuffix
    ui.detailExpiry.text = info.formattedExpiry()?.let { "$it (${info.expiry})" } ?: "Not exposed"

    val displayName = info.formattedDisplayName()
    ui.detailName.text = displayName ?: "Not exposed"
    ui.detailNameNote.text = when {
        displayName == null -> "Omitted by card (Tags 5F20 / 9F0B / 56 absent)"
        info.isNamePlaceholder ->
            "Tag ${info.nameSourceTag ?: "5F20"} · Issuer placeholder (name omitted on NFC)"
        else -> "Tag ${info.nameSourceTag ?: "5F20"}"
    }

    val metaParts = buildList {
        info.issuerCountryCode?.let { add(it) }
        info.currencyCode?.let { add(it) }
        info.languagePref?.let { add("Lang: $it") }
        info.panSequenceNumber?.let { add("PSN: $it") }
        info.formattedEffectiveDate()?.let { add("From $it") }
    }
    val showMeta = metaParts.isNotEmpty()
    ui.sepExtraMeta.visibility = if (showMeta) View.VISIBLE else View.GONE
    ui.rowExtraMeta.visibility = if (showMeta) View.VISIBLE else View.GONE
    if (showMeta) ui.detailExtraMeta.text = metaParts.joinToString(" · ")
}

private fun renderForensicSections(
    ctx: Context,
    ui: ViewRefs,
    state: SessionUiState,
    info: CardInfo,
    reader: EmvReader,
    snap: CardSessionSnapshot
) {
    ui.rfLinkDump.text = InspectorRenderer.formatRfLink(ctx, info)
    ui.capabilitiesDump.text = InspectorRenderer.formatCapabilities(ctx, info)

    if (info.decodedFields.isEmpty()) {
        showBitfieldPlaceholder(ctx, ui, "No standard EMV bitfield tags returned by this card.")
    } else {
        DecodedFieldRenderer.render(ui.decodedBitfieldsContainer, info.decodedFields)
    }

    val score = snap.audit.privacyScore
    val auditColor = when {
        score >= AUDIT_STRONG_THRESHOLD -> R.color.accent_green
        score >= AUDIT_BALANCED_THRESHOLD -> R.color.accent_blue
        else -> R.color.accent_amber
    }
    ui.auditScoreBadge.text = "$score/100 · ${snap.audit.postureLabel}"
    ui.auditScoreBadge.setTextColor(ContextCompat.getColor(ctx, auditColor))
    ui.auditDump.text = InspectorRenderer.formatAudit(ctx, snap.audit)

    renderLatencySection(ui, info, reader)
    ui.tlvTreeHeaderTitle.text = if (info.tlvTrees.isEmpty()) {
        "NESTED BER-TLV TREE"
    } else {
        "NESTED BER-TLV TREE (${info.tlvTrees.size} frames)"
    }
    ui.tlvTreeDump.text = InspectorRenderer.formatTlvTree(ctx, info)
    ui.tlvHeaderTitle.text = "DISCOVERED TLV TAGS (${info.discoveredTags.size})"
    ui.tlvDump.text = InspectorRenderer.formatTlvTags(ctx, info)
    renderApduSection(ctx, ui, state, reader)
}

private fun renderLatencySection(ui: ViewRefs, info: CardInfo, reader: EmvReader) {
    val apdus = reader.structuredLogs.filter { it.commandHex.isNotEmpty() }
    ui.apduTimingChart.setEntries(apdus)
    if (apdus.isEmpty()) {
        ui.latencySummary.text = "No APDU timing samples recorded."
        return
    }
    val minMs = apdus.minOf { it.durationMs }
    val maxMs = apdus.maxOf { it.durationMs }
    val avgMs = apdus.map { it.durationMs }.average().toInt()
    val slowest = apdus.maxByOrNull { it.durationMs }?.label ?: "—"
    ui.latencySummary.text =
        "Total ${info.readDurationMs} ms · Min $minMs ms · Avg $avgMs ms · Max $maxMs ms ($slowest)"
}

private fun renderApduSection(ctx: Context, ui: ViewRefs, state: SessionUiState, reader: EmvReader) {
    val entries = reader.structuredLogs
    ui.apduHeaderTitle.text = "APDU EXCHANGE (${entries.size})"
    state.lastRawLog = reader.apduLog.joinToString("\n")
    ui.btnCopyLog.visibility = if (entries.isEmpty()) View.GONE else View.VISIBLE
    ui.logView.text = InspectorRenderer.formatApduLog(ctx, entries)
}

private fun refreshSessionHistoryBar(ctx: Context, ui: ViewRefs, state: SessionUiState) {
    if (state.sessionHistory.isEmpty()) {
        ui.sessionHistoryScroll.visibility = View.GONE
        ui.btnComparePrev.visibility = View.GONE
        return
    }
    ui.sessionHistoryScroll.visibility = View.VISIBLE
    ui.btnComparePrev.visibility = if (state.sessionHistory.size >= 2) View.VISIBLE else View.GONE
    state.diffVisible = false
    ui.diffCard.visibility = View.GONE
    ui.btnComparePrev.text = "Compare"

    ui.sessionHistoryContainer.removeAllViews()
    val dp = ctx.resources.displayMetrics.density
    val blue = ContextCompat.getColor(ctx, R.color.accent_blue)
    val secondary = ContextCompat.getColor(ctx, R.color.text_secondary)

    state.sessionHistory.forEachIndexed { idx, (histInfo, histReader, snap) ->
        val chip = TextView(ctx).apply {
            text = snap.shortTitle()
            textSize = CHIP_TEXT_SIZE_SP
            setTypeface(null, Typeface.BOLD)
            setBackgroundResource(R.drawable.bg_pill_rounded)
            setPadding(
                (CHIP_PAD_H_DP * dp).toInt(),
                (CHIP_PAD_V_DP * dp).toInt(),
                (CHIP_PAD_H_DP * dp).toInt(),
                (CHIP_PAD_V_DP * dp).toInt()
            )
            setTextColor(if (idx == state.activeIndex) blue else secondary)
            alpha = if (idx == state.activeIndex) 1f else CHIP_INACTIVE_ALPHA
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = (CHIP_MARGIN_END_DP * dp).toInt() }
            setOnClickListener {
                state.activeIndex = idx
                displaySnapshot(ctx, ui, state, histInfo, histReader, snap)
                refreshSessionHistoryBar(ctx, ui, state)
            }
        }
        ui.sessionHistoryContainer.addView(chip)
    }
}

private fun displaySnapshot(
    ctx: Context,
    ui: ViewRefs,
    state: SessionUiState,
    info: CardInfo,
    reader: EmvReader,
    snap: CardSessionSnapshot
) {
    state.hasScannedCard = true
    val pillText = if (info.pan != null) "● Card Read" else "● Protected"
    val pillColor = if (info.pan != null) R.color.accent_green else R.color.accent_amber
    showCardStageWithPill(ctx, ui, state, pillText, pillColor, info)
    ui.telemetrySummary.text =
        "${info.readDurationMs} ms · ${reader.structuredLogs.size} APDUs · ${info.records.size} rec"
    renderHandshakeSteps(ctx, ui, info)
    populateCardDetails(ui, state, info)
    renderForensicSections(ctx, ui, state, info, reader, snap)
}
