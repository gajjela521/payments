package io.github.gajjela521.emvreader.ui

import android.content.Intent
import android.graphics.Typeface
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import io.github.gajjela521.emvreader.R
import io.github.gajjela521.emvreader.data.ArchivedScan
import io.github.gajjela521.emvreader.data.ScanArchiveStore
import io.github.gajjela521.emvreader.decode.ApduLatencyStats
import io.github.gajjela521.emvreader.decode.EmvExportFormatter
import io.github.gajjela521.emvreader.decode.EmvOdaInspector
import io.github.gajjela521.emvreader.decode.EmvTxLogDecoder
import io.github.gajjela521.emvreader.decode.TlvInspectorFormatter
import io.github.gajjela521.emvreader.emv.CardInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val TAG_ROW_TEXT_SIZE_SP = 12f
private const val TAG_ROW_PAD_V_DP = 6
private const val CHIP_TEXT_SIZE_SP = 11.5f
private const val CHIP_PAD_H_DP = 12
private const val CHIP_PAD_V_DP = 6
private const val CHIP_MARGIN_END_DP = 8
private const val CHIP_INACTIVE_ALPHA = 0.72f
private const val ARCHIVE_ROW_TEXT_SIZE_SP = 11.5f
private const val ARCHIVE_ROW_PAD_V_DP = 6

/**
 * Production controller for the Advanced Inspector Lab card:
 * - Manual PPSE AID override for subsequent physical taps
 * - Redacted persistent scan archive stored atomically on device
 * - Structured redacted JSON / CSV APDU trace exports
 * - ODA/PKI readiness, APDU percentile stats, and decoded 9F4D/9F4F transaction logs
 * - Live BER-TLV search with byte/ASCII/binary detail view
 */
internal class AdvancedToolsController(
    private val activity: AppCompatActivity,
    private val state: SessionUiState
) {
    private val archiveStore = ScanArchiveStore(File(activity.filesDir, ScanArchiveStore.DEFAULT_FILE_NAME))
    private var preferredAidHex: String? = null

    private val aidChipsContainer: LinearLayout = activity.findViewById(R.id.aidOverrideContainer)
    private val btnExportJson: TextView = activity.findViewById(R.id.btnExportJson)
    private val btnExportCsv: TextView = activity.findViewById(R.id.btnExportCsv)
    private val insightsView: TextView = activity.findViewById(R.id.protocolInsightsDump)
    private val tlvSearchInput: EditText = activity.findViewById(R.id.tlvSearchInput)
    private val tlvResultsContainer: LinearLayout = activity.findViewById(R.id.tlvSearchResults)
    private val tlvDetailView: TextView = activity.findViewById(R.id.tlvSelectedDetail)
    private val archiveHeaderTitle: TextView = activity.findViewById(R.id.archiveHeaderTitle)
    private val btnClearArchive: TextView = activity.findViewById(R.id.btnClearArchive)
    private val archiveListContainer: LinearLayout = activity.findViewById(R.id.archiveListContainer)

    fun selectedAidHex(): String? = preferredAidHex

    fun bind() {
        btnExportJson.setOnClickListener { shareExport(asJson = true) }
        btnExportCsv.setOnClickListener { shareExport(asJson = false) }
        btnClearArchive.setOnClickListener { clearArchive() }
        tlvSearchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                renderSearchResults(s?.toString().orEmpty())
            }
        })
        refresh()
        activity.lifecycleScope.launch {
            renderArchive(withContext(Dispatchers.IO) { archiveStore.loadAll() })
        }
    }

    fun onCardRead() {
        val activeTriple = state.sessionHistory.getOrNull(state.activeIndex)
        refresh()
        if (activeTriple != null) {
            val (info, _, snap) = activeTriple
            if (info.aid != null || info.records.isNotEmpty() || info.pan != null) {
                activity.lifecycleScope.launch {
                    val items = withContext(Dispatchers.IO) {
                        archiveStore.save(snap, info)
                        archiveStore.loadAll()
                    }
                    renderArchive(items)
                }
            }
        }
    }

    fun refresh() {
        val activeTriple = state.sessionHistory.getOrNull(state.activeIndex)
        val info = activeTriple?.first ?: state.currentCardInfo
        renderAidChips(info)

        if (info == null) {
            insightsView.text =
                "Tap a contactless EMV card to inspect ODA readiness, " +
                    "APDU latency percentiles, and decoded transaction logs (9F4D/9F4F)."
            tlvResultsContainer.removeAllViews()
            tlvDetailView.visibility = View.GONE
            return
        }

        val apdus = activeTriple?.second?.structuredLogs.orEmpty()
        val oda = EmvOdaInspector.inspect(info)
        val txEntries = EmvTxLogDecoder.decode(info.txLogFormatHex, info.txLogRecords)
        val latency = ApduLatencyStats.compute(apdus)

        insightsView.text = buildString {
            appendLine("ODA / PKI Readiness")
            appendLine("  • ${oda.readinessSummary}")
            if (oda.supportedModes.isNotEmpty()) {
                appendLine("  • Modes: ${oda.supportedModes.joinToString(", ")}")
            }
            if (oda.missingTags.isNotEmpty()) {
                appendLine("  • Missing: ${oda.missingTags.joinToString(", ")}")
            }
            appendLine()
            appendLine("APDU Latency Distribution")
            appendLine("  • ${latency?.formatCompact() ?: "No APDU samples recorded."}")
            appendLine()
            appendLine("Transaction Log (${txEntries.size})")
            if (txEntries.isEmpty()) {
                append("  • No 9F4D transaction log entries returned by this card.")
            } else {
                txEntries.forEach { entry ->
                    appendLine("  • #${entry.index}: ${entry.summary()}")
                }
            }
        }.trim()

        renderSearchResults(tlvSearchInput.text?.toString().orEmpty())
    }

    private fun renderAidChips(info: CardInfo?) {
        aidChipsContainer.removeAllViews()
        aidChipsContainer.addView(buildAidChip("Auto (Priority)", aid = null))
        info?.ppseApps.orEmpty().forEach { app ->
            val shortLabel = app.label?.takeIf { it.isNotBlank() } ?: app.aid.takeLast(6)
            val prio = app.priority?.let { " P$it" }.orEmpty()
            aidChipsContainer.addView(buildAidChip("$shortLabel$prio", app.aid))
        }
    }

    private fun buildAidChip(label: String, aid: String?): TextView {
        val dp = activity.resources.displayMetrics.density
        val isSelected = if (aid == null) {
            preferredAidHex == null
        } else {
            preferredAidHex.equals(aid, ignoreCase = true)
        }
        val activeColor = ContextCompat.getColor(activity, R.color.accent_blue)
        val inactiveColor = ContextCompat.getColor(activity, R.color.text_secondary)
        return TextView(activity).apply {
            text = label
            textSize = CHIP_TEXT_SIZE_SP
            setTypeface(null, Typeface.BOLD)
            setBackgroundResource(R.drawable.bg_pill_rounded)
            setTextColor(if (isSelected) activeColor else inactiveColor)
            alpha = if (isSelected) 1f else CHIP_INACTIVE_ALPHA
            setPadding(
                (CHIP_PAD_H_DP * dp).toInt(),
                (CHIP_PAD_V_DP * dp).toInt(),
                (CHIP_PAD_H_DP * dp).toInt(),
                (CHIP_PAD_V_DP * dp).toInt()
            )
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = (CHIP_MARGIN_END_DP * dp).toInt() }
            setOnClickListener {
                preferredAidHex = aid
                renderAidChips(state.sessionHistory.getOrNull(state.activeIndex)?.first ?: state.currentCardInfo)
                val msg = if (aid == null) "Next tap: Auto priority AID" else "Next tap: SELECT $aid"
                Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun shareExport(asJson: Boolean) {
        val activeTriple = state.sessionHistory.getOrNull(state.activeIndex)
        if (activeTriple == null) {
            Toast.makeText(activity, "Tap a card first to export diagnostics", Toast.LENGTH_SHORT).show()
            return
        }
        val (info, _, snap) = activeTriple
        val body = if (asJson) {
            EmvExportFormatter.toRedactedJson(snap, info)
        } else {
            EmvExportFormatter.toApduCsv(snap.apdus)
        }
        val label = if (asJson) "JSON" else "CSV APDU Trace"
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "EMV $label - ${snap.label}")
            putExtra(Intent.EXTRA_TEXT, body)
        }
        activity.startActivity(Intent.createChooser(intent, "Export Redacted $label"))
    }

    private fun clearArchive() {
        activity.lifecycleScope.launch {
            withContext(Dispatchers.IO) { archiveStore.clear() }
            renderArchive(emptyList())
            Toast.makeText(activity, "Scan archive cleared", Toast.LENGTH_SHORT).show()
        }
    }

    private fun renderArchive(items: List<ArchivedScan>) {
        archiveHeaderTitle.text = "Persisted Scan Archive (${items.size})"
        btnClearArchive.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
        archiveListContainer.removeAllViews()
        if (items.isEmpty()) {
            archiveListContainer.addView(TextView(activity).apply {
                text = "No archived reads yet. Real taps are saved locally in redacted form."
                textSize = ARCHIVE_ROW_TEXT_SIZE_SP
                setTextColor(ContextCompat.getColor(activity, R.color.text_secondary))
            })
            return
        }
        val dp = activity.resources.displayMetrics.density
        val padV = (ARCHIVE_ROW_PAD_V_DP * dp).toInt()
        val secondary = ContextCompat.getColor(activity, R.color.text_secondary)
        items.take(MAX_VISIBLE_ARCHIVE).forEach { scan ->
            archiveListContainer.addView(TextView(activity).apply {
                text = scan.formatRow()
                textSize = ARCHIVE_ROW_TEXT_SIZE_SP
                setTypeface(Typeface.MONOSPACE, Typeface.NORMAL)
                setTextColor(secondary)
                setPadding(0, padV, 0, padV)
            })
        }
    }

    private fun renderSearchResults(query: String) {
        tlvResultsContainer.removeAllViews()
        val info = state.sessionHistory.getOrNull(state.activeIndex)?.first ?: state.currentCardInfo
        if (info == null || info.discoveredTags.isEmpty()) {
            tlvDetailView.visibility = View.GONE
            return
        }

        val matches = TlvInspectorFormatter.filter(info.discoveredTags, query)
        if (matches.isEmpty()) {
            tlvResultsContainer.addView(TextView(activity).apply {
                text = "No tags match \"$query\"."
                textSize = TAG_ROW_TEXT_SIZE_SP
                setTextColor(ContextCompat.getColor(activity, R.color.text_secondary))
            })
            tlvDetailView.visibility = View.GONE
            return
        }

        val dp = activity.resources.displayMetrics.density
        val padV = (TAG_ROW_PAD_V_DP * dp).toInt()
        val blue = ContextCompat.getColor(activity, R.color.accent_blue)
        matches.take(MAX_VISIBLE_TAGS).forEach { tag ->
            val row = TextView(activity).apply {
                text = "[${tag.tag}] ${tag.description} (${tag.byteLength}B)"
                textSize = TAG_ROW_TEXT_SIZE_SP
                setTypeface(Typeface.MONOSPACE, Typeface.NORMAL)
                setTextColor(blue)
                setPadding(0, padV, 0, padV)
                setOnClickListener {
                    tlvDetailView.text = TlvInspectorFormatter.formatDetail(tag)
                    tlvDetailView.visibility = View.VISIBLE
                }
            }
            tlvResultsContainer.addView(row)
        }
        if (matches.size > MAX_VISIBLE_TAGS) {
            tlvResultsContainer.addView(TextView(activity).apply {
                text = "… and ${matches.size - MAX_VISIBLE_TAGS} more (narrow your search)"
                textSize = TAG_ROW_TEXT_SIZE_SP
                setPadding(0, padV, 0, 0)
                setTextColor(ContextCompat.getColor(activity, R.color.text_tertiary))
            })
        }
    }

    private companion object {
        const val MAX_VISIBLE_TAGS = 20
        const val MAX_VISIBLE_ARCHIVE = 10
    }
}
