package io.github.gajjela521.emvreader.ui

import android.content.Context
import android.content.res.Configuration
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import io.github.gajjela521.emvreader.R
import io.github.gajjela521.emvreader.decode.CardSessionSnapshot
import io.github.gajjela521.emvreader.emv.CardInfo
import io.github.gajjela521.emvreader.emv.EmvReader

private const val CARD_ANIM_MS = 320L
private const val CARD_START_SCALE = 0.94f
private const val CARD_OVERSHOOT = 0.75f
private const val INSET_H_DP = 18
private const val INSET_TOP_DP = 16
private const val INSET_BOTTOM_DP = 32
private const val PLACEHOLDER_TEXT_SIZE_SP = 12.5f

internal class ViewRefs(activity: AppCompatActivity) {
    val rootContainer: LinearLayout = activity.findViewById(R.id.rootContainer)
    val statusPill: TextView = activity.findViewById(R.id.statusPill)
    val heroCard: MaterialCardView = activity.findViewById(R.id.heroCard)
    val nfcWaveHero: NfcWaveHeroView = activity.findViewById(R.id.nfcWaveHero)
    val statusView: TextView = activity.findViewById(R.id.status)
    val statusDetailView: TextView = activity.findViewById(R.id.statusDetail)
    val btnOpenNfcSettings: MaterialButton = activity.findViewById(R.id.btnOpenNfcSettings)
    val btnOpenFobInspector: MaterialButton = activity.findViewById(R.id.btnOpenFobInspector)

    val sessionHistoryScroll: HorizontalScrollView = activity.findViewById<HorizontalScrollView>(
        R.id.sessionHistoryScroll
    ).apply { isHorizontalScrollBarEnabled = false }
    val sessionHistoryContainer: LinearLayout = activity.findViewById(R.id.sessionHistoryContainer)

    val cardStage: LinearLayout = activity.findViewById(R.id.cardStage)
    val emvCardGraphic: EmvCardGraphicView = activity.findViewById(R.id.emvCardGraphic)
    val telemetrySummary: TextView = activity.findViewById(R.id.telemetrySummary)
    val btnTogglePanMask: TextView = activity.findViewById(R.id.btnTogglePanMask)
    val btnComparePrev: TextView = activity.findViewById(R.id.btnComparePrev)
    val btnExportReport: TextView = activity.findViewById(R.id.btnExportReport)
    val btnReset: TextView = activity.findViewById(R.id.btnReset)
    val diffCard: MaterialCardView = activity.findViewById(R.id.diffCard)
    val diffDump: TextView = activity.findViewById(R.id.diffDump)

    val stepPpseBadge: TextView = activity.findViewById(R.id.stepPpseBadge)
    val stepPpseStatus: TextView = activity.findViewById(R.id.stepPpseStatus)
    val stepAidBadge: TextView = activity.findViewById(R.id.stepAidBadge)
    val stepAidStatus: TextView = activity.findViewById(R.id.stepAidStatus)
    val stepRecordsBadge: TextView = activity.findViewById(R.id.stepRecordsBadge)
    val stepRecordsStatus: TextView = activity.findViewById(R.id.stepRecordsStatus)

    val detailApp: TextView = activity.findViewById(R.id.detailApp)
    val detailAid: TextView = activity.findViewById(R.id.detailAid)
    val detailPan: TextView = activity.findViewById(R.id.detailPan)
    val detailPanTag: TextView = activity.findViewById(R.id.detailPanTag)
    val detailExpiry: TextView = activity.findViewById(R.id.detailExpiry)
    val detailName: TextView = activity.findViewById(R.id.detailName)
    val detailNameNote: TextView = activity.findViewById(R.id.detailNameNote)
    val sepExtraMeta: View = activity.findViewById(R.id.sepExtraMeta)
    val rowExtraMeta: LinearLayout = activity.findViewById(R.id.rowExtraMeta)
    val detailExtraMeta: TextView = activity.findViewById(R.id.detailExtraMeta)

    val rfLinkDump: TextView = activity.findViewById(R.id.rfLinkDump)
    val capabilitiesDump: TextView = activity.findViewById(R.id.capabilitiesDump)
    val decodedBitfieldsContainer: LinearLayout = activity.findViewById(R.id.decodedBitfieldsContainer)

    val auditScoreBadge: TextView = activity.findViewById(R.id.auditScoreBadge)
    val auditDump: TextView = activity.findViewById(R.id.auditDump)

    val apduTimingChart: ApduTimingChartView = activity.findViewById(R.id.apduTimingChart)
    val latencySummary: TextView = activity.findViewById(R.id.latencySummary)

    val tlvTreeHeaderTitle: TextView = activity.findViewById(R.id.tlvTreeHeaderTitle)
    val btnToggleTree: TextView = activity.findViewById(R.id.btnToggleTree)
    val tlvTreeCard: MaterialCardView = activity.findViewById(R.id.tlvTreeCard)
    val tlvTreeDump: TextView = activity.findViewById(R.id.tlvTreeDump)

    val tlvHeaderTitle: TextView = activity.findViewById(R.id.tlvHeaderTitle)
    val tlvDump: TextView = activity.findViewById(R.id.tlvDump)

    val apduHeaderTitle: TextView = activity.findViewById(R.id.apduHeaderTitle)
    val btnCopyLog: TextView = activity.findViewById(R.id.btnCopyLog)
    val btnToggleLog: TextView = activity.findViewById(R.id.btnToggleLog)
    val apduCard: MaterialCardView = activity.findViewById(R.id.apduCard)
    val logView: TextView = activity.findViewById(R.id.log)
}

internal class SessionUiState {
    var lastRawLog: String = ""
    var logExpanded: Boolean = true
    var treeExpanded: Boolean = true
    var diffVisible: Boolean = false
    var hasScannedCard: Boolean = false
    var showFullPan: Boolean = true
    var currentCardInfo: CardInfo? = null
    val sessionHistory = mutableListOf<Triple<CardInfo, EmvReader, CardSessionSnapshot>>()
    var activeIndex: Int = -1
}

internal fun configureEdgeToEdge(activity: AppCompatActivity) {
    WindowCompat.setDecorFitsSystemWindows(activity.window, false)
    val nightMode = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
    val isLight = nightMode != Configuration.UI_MODE_NIGHT_YES
    WindowInsetsControllerCompat(activity.window, activity.window.decorView).apply {
        isAppearanceLightStatusBars = isLight
        isAppearanceLightNavigationBars = isLight
    }
}

internal fun applySystemInsets(container: LinearLayout) {
    val dp = container.resources.displayMetrics.density
    val baseH = (INSET_H_DP * dp).toInt()
    val baseTop = (INSET_TOP_DP * dp).toInt()
    val baseBottom = (INSET_BOTTOM_DP * dp).toInt()
    ViewCompat.setOnApplyWindowInsetsListener(container) { view, insets ->
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
        view.setPadding(baseH + bars.left, baseTop + bars.top, baseH + bars.right, baseBottom + bars.bottom)
        insets
    }
}

internal fun showHeroStage(
    ctx: Context,
    ui: ViewRefs,
    heroState: NfcWaveHeroView.State,
    pillText: String,
    pillColor: Int
) {
    ui.nfcWaveHero.state = heroState
    ui.cardStage.visibility = View.GONE
    ui.heroCard.visibility = View.VISIBLE
    ui.statusPill.text = pillText
    ui.statusPill.setTextColor(ContextCompat.getColor(ctx, pillColor))
}

internal fun resetDetails(ctx: Context, ui: ViewRefs, state: SessionUiState) {
    setStep(ctx, ui.stepPpseBadge, ui.stepPpseStatus, "Waiting", R.color.text_secondary, R.color.text_tertiary)
    setStep(ctx, ui.stepAidBadge, ui.stepAidStatus, "Waiting", R.color.text_secondary, R.color.text_tertiary)
    setStep(ctx, ui.stepRecordsBadge, ui.stepRecordsStatus, "Waiting", R.color.text_secondary, R.color.text_tertiary)

    ui.detailApp.text = "—"
    ui.detailAid.text = "AID —"
    ui.detailPan.text = "—"
    ui.detailPanTag.text = "Tag 5A / 57"
    ui.detailExpiry.text = "—"
    ui.detailName.text = "—"
    ui.detailNameNote.text = "Tag 5F20 / 9F0B"
    ui.sepExtraMeta.visibility = View.GONE
    ui.rowExtraMeta.visibility = View.GONE

    ui.rfLinkDump.text = "Tap a card to inspect NFC UID, ATQA/SAK, ATS historical bytes, and ISO-DEP capabilities."
    ui.capabilitiesDump.text = "Tap a card to inspect PPSE directory, Service Code, PDOL, CVM, and PKI metadata."
    showBitfieldPlaceholder(
        ctx,
        ui,
        "Tap a card to decode AIP, AUC, CVM List, IACs, TTQ, CTQ, IAD, and Service Code."
    )

    ui.auditScoreBadge.text = "—"
    ui.auditScoreBadge.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
    ui.auditDump.text = "Tap a card to run an on-device privacy exposure, PKI, and CVM capability audit."

    ui.apduTimingChart.setEntries(emptyList())
    ui.latencySummary.text = "Per-APDU round-trip latency (ms) appears here after a tap."
    ui.tlvTreeHeaderTitle.text = "NESTED BER-TLV TREE"
    ui.tlvTreeDump.text = "Tap a card to inspect nested FCI and EMV record templates."
    ui.tlvHeaderTitle.text = "DISCOVERED TLV TAGS (0)"
    ui.tlvDump.text = "Tap a card to list all BER-TLV tags returned by the chip."

    state.lastRawLog = ""
    ui.apduHeaderTitle.text = "APDU EXCHANGE (0)"
    ui.btnCopyLog.visibility = View.GONE
    ui.logView.text = "Tap a contactless card to inspect the raw ISO 7816 APDU frames."
}

internal fun showCardStageWithPill(
    ctx: Context,
    ui: ViewRefs,
    state: SessionUiState,
    pillText: String,
    pillColor: Int,
    info: CardInfo
) {
    ui.statusPill.text = pillText
    ui.statusPill.setTextColor(ContextCompat.getColor(ctx, pillColor))
    ui.heroCard.visibility = View.GONE
    ui.emvCardGraphic.bind(info, state.showFullPan)
    ui.cardStage.visibility = View.VISIBLE
    ui.cardStage.alpha = 0f
    ui.cardStage.scaleX = CARD_START_SCALE
    ui.cardStage.scaleY = CARD_START_SCALE
    ui.cardStage.animate()
        .alpha(1f)
        .scaleX(1f)
        .scaleY(1f)
        .setDuration(CARD_ANIM_MS)
        .setInterpolator(OvershootInterpolator(CARD_OVERSHOOT))
        .start()
}

internal fun showBitfieldPlaceholder(ctx: Context, ui: ViewRefs, msg: String) {
    ui.decodedBitfieldsContainer.removeAllViews()
    ui.decodedBitfieldsContainer.addView(TextView(ctx).apply {
        text = msg
        textSize = PLACEHOLDER_TEXT_SIZE_SP
        setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
    })
}

internal fun panForDisplay(info: CardInfo, showFullPan: Boolean): String =
    if (showFullPan) info.groupedFullPan() ?: "Not exposed"
    else info.groupedMaskedPan() ?: "Not exposed"

internal fun setStep(
    ctx: Context,
    badge: TextView,
    status: TextView,
    statusText: String,
    badgeColorRes: Int,
    statusColorRes: Int
) {
    badge.setTextColor(ContextCompat.getColor(ctx, badgeColorRes))
    status.text = statusText
    status.setTextColor(ContextCompat.getColor(ctx, statusColorRes))
}
