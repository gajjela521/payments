package io.github.gajjela521.emvreader.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.Toast
import io.github.gajjela521.emvreader.decode.EmvForensicsEngine

internal fun togglePanMask(ui: ViewRefs, state: SessionUiState) {
    state.showFullPan = !state.showFullPan
    ui.btnTogglePanMask.text = if (state.showFullPan) "Mask" else "Unmask"
    state.currentCardInfo?.let { info ->
        ui.emvCardGraphic.bind(info, state.showFullPan)
        ui.detailPan.text = panForDisplay(info, state.showFullPan)
    }
}

internal fun toggleDiffView(ui: ViewRefs, state: SessionUiState) {
    if (state.sessionHistory.size < 2 || state.activeIndex < 0) return
    state.diffVisible = !state.diffVisible
    if (state.diffVisible) {
        val otherIdx = if (state.activeIndex > 0) state.activeIndex - 1 else 1
        val diff = EmvForensicsEngine.diffSnapshots(
            state.sessionHistory[otherIdx].third,
            state.sessionHistory[state.activeIndex].third
        )
        ui.diffDump.text = diff.joinToString("\n")
        ui.diffCard.visibility = View.VISIBLE
        ui.btnComparePrev.text = "Hide Diff"
    } else {
        ui.diffCard.visibility = View.GONE
        ui.btnComparePrev.text = "Compare"
    }
}

internal fun shareActiveReport(ctx: Context, state: SessionUiState) {
    val snap = state.sessionHistory.getOrNull(state.activeIndex)?.third ?: return
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "EMV Forensic Report - ${snap.label}")
        putExtra(Intent.EXTRA_TEXT, EmvForensicsEngine.buildForensicReport(snap))
    }
    ctx.startActivity(Intent.createChooser(sendIntent, "Share EMV Forensic Report"))
}

internal fun copyApduLog(ctx: Context, rawLog: String) {
    if (rawLog.isBlank()) return
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("EMV APDU Log", rawLog))
    Toast.makeText(ctx, "APDU log copied", Toast.LENGTH_SHORT).show()
}
