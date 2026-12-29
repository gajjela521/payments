package io.github.gajjela521.emvreader.ui

import android.nfc.NfcAdapter
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import io.github.gajjela521.emvreader.R
import io.github.gajjela521.emvreader.fob.FobRating
import io.github.gajjela521.emvreader.fob.FobRecord
import io.github.gajjela521.emvreader.fob.FobReport
import io.github.gajjela521.emvreader.util.HexUtils
import java.text.DateFormat
import java.util.Date

private const val ROW_TEXT_SP = 14f
private const val ROW_MIN_HEIGHT_DP = 48
private const val ROW_PAD_DP = 8

/** View lookups and rendering for the Fob Inspector screen. */
internal class FobInspectorViews(
    private val activity: AppCompatActivity,
    private val onDelete: (FobRecord) -> Unit
) {
    val root: LinearLayout = activity.findViewById(R.id.fobRoot)
    val back: View = activity.findViewById(R.id.btnFobBack)
    val openSettings: View = activity.findViewById(R.id.btnFobNfcSettings)
    val save: TextView = activity.findViewById(R.id.btnFobSave)
    val toggleId: TextView = activity.findViewById(R.id.btnFobToggleId)
    val share: View = activity.findViewById(R.id.btnFobShare)
    val exportCsv: View = activity.findViewById(R.id.btnFobExportCsv)

    private val hero: NfcWaveHeroView = activity.findViewById(R.id.fobHero)
    private val statusTitle: TextView = activity.findViewById(R.id.fobStatusTitle)
    private val statusBody: TextView = activity.findViewById(R.id.fobStatusBody)
    private val resultCard: View = activity.findViewById(R.id.fobResultCard)
    private val savedLabel: TextView = activity.findViewById(R.id.fobSavedLabel)
    private val family: TextView = activity.findViewById(R.id.fobFamily)
    private val rating: TextView = activity.findViewById(R.id.fobRating)
    private val findings: TextView = activity.findViewById(R.id.fobFindings)
    private val details: TextView = activity.findViewById(R.id.fobDetails)
    private val inventoryTitle: TextView = activity.findViewById(R.id.fobInventoryTitle)
    private val inventoryEmpty: TextView = activity.findViewById(R.id.fobInventoryEmpty)
    private val inventoryList: LinearLayout = activity.findViewById(R.id.fobInventoryList)

    fun renderNfcState(adapter: NfcAdapter?, hasScan: Boolean) {
        openSettings.visibility = visibleIf(adapter != null && !adapter.isEnabled)
        when {
            adapter == null ->
                showStatus(NfcWaveHeroView.State.ERROR, R.string.hero_title_no_nfc, R.string.hero_body_no_nfc)
            !adapter.isEnabled ->
                showStatus(NfcWaveHeroView.State.WARNING, R.string.hero_title_nfc_off, R.string.fob_nfc_off_body)
            hasScan ->
                showStatus(NfcWaveHeroView.State.SUCCESS, R.string.fob_scanned_title, R.string.fob_scanned_body)
            else -> showStatus(NfcWaveHeroView.State.READY, R.string.fob_ready_title, R.string.fob_ready_body)
        }
    }

    fun render(state: FobUiState, showFullId: Boolean) {
        resultCard.visibility = visibleIf(state.report != null)
        state.report?.let { renderReport(it, state.saved, showFullId) }
        renderInventory(state)
    }

    private fun renderReport(report: FobReport, saved: FobRecord?, showFullId: Boolean) {
        savedLabel.visibility = visibleIf(saved != null)
        saved?.let { savedLabel.text = activity.getString(R.string.fob_saved_as, it.label, it.scanCount) }
        save.setText(if (saved == null) R.string.fob_save else R.string.fob_rename)
        toggleId.setText(if (showFullId) R.string.fob_hide_id else R.string.fob_show_id)

        family.text = report.family
        rating.text = activity.getString(R.string.fob_rating_line, report.rating.label, report.confidence.label)
        rating.setTextColor(color(ratingColor(report.rating)))
        findings.text = report.findings.joinToString("\n\n")
        details.text = detailLines(report, showFullId).joinToString("\n")
    }

    private fun detailLines(report: FobReport, showFullId: Boolean): List<String> = listOfNotNull(
        "ID: " + if (showFullId) report.scan.uidHex.chunked(2).joinToString(" ") else report.maskedUid,
        "ID type: ${report.idKind.label}",
        "Standard: ${report.standard}",
        report.manufacturer?.let { "Chip maker: $it" },
        report.memory?.let { "Memory: $it" },
        report.scan.sak?.let { "SAK: 0x${HexUtils.toHex(it.toByte())}" },
        report.scan.atqaHex?.let { "ATQA: $it" },
        "Phone support: ${report.scan.techs.joinToString(", ")}"
    )

    private fun renderInventory(state: FobUiState) {
        inventoryTitle.text = activity.getString(R.string.fob_inventory_title, state.inventory.size)
        inventoryEmpty.setText(if (state.storageFailed) R.string.fob_storage_error else R.string.fob_inventory_empty)
        inventoryEmpty.visibility = visibleIf(state.storageFailed || state.inventory.isEmpty())
        exportCsv.visibility = visibleIf(state.inventory.isNotEmpty())
        inventoryList.removeAllViews()
        state.inventory.forEach { inventoryList.addView(inventoryRow(it)) }
    }

    private fun inventoryRow(record: FobRecord): View {
        val dp = activity.resources.displayMetrics.density
        val pad = (ROW_PAD_DP * dp).toInt()
        val lastSeen = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
            .format(Date(record.lastSeenMs))
        val description = TextView(activity).apply {
            text = "${record.label}\n${record.family} · ${record.rating.label}\nLast seen $lastSeen"
            textSize = ROW_TEXT_SP
            setTextColor(color(R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val delete = TextView(activity).apply {
            setText(R.string.fob_delete)
            contentDescription = activity.getString(R.string.fob_delete) + " " + record.label
            textSize = ROW_TEXT_SP
            setTextColor(color(R.color.accent_red))
            gravity = Gravity.CENTER
            minHeight = (ROW_MIN_HEIGHT_DP * dp).toInt()
            setPadding(pad * 2, 0, pad, 0)
            setOnClickListener { onDelete(record) }
        }
        return LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, pad, 0, pad)
            addView(description)
            addView(delete)
        }
    }

    private fun showStatus(state: NfcWaveHeroView.State, title: Int, body: Int) {
        hero.state = state
        statusTitle.setText(title)
        statusBody.setText(body)
    }

    private fun color(id: Int): Int = ContextCompat.getColor(activity, id)
}

private fun visibleIf(condition: Boolean): Int = if (condition) View.VISIBLE else View.GONE

private fun ratingColor(rating: FobRating): Int = when (rating) {
    FobRating.STRONG -> R.color.accent_green
    FobRating.MODERATE -> R.color.accent_amber
    FobRating.WEAK -> R.color.accent_red
    FobRating.UNKNOWN -> R.color.text_secondary
}
