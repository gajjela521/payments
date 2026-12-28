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
import io.github.gajjela521.emvreader.R
import io.github.gajjela521.emvreader.decode.ApduLatencyStats
import io.github.gajjela521.emvreader.decode.EmvExportFormatter
import io.github.gajjela521.emvreader.decode.EmvOdaInspector
import io.github.gajjela521.emvreader.decode.EmvTxLogDecoder
import io.github.gajjela521.emvreader.decode.TlvInspectorFormatter
import io.github.gajjela521.emvreader.emv.DemoCardProfiles
import io.github.gajjela521.emvreader.emv.DiscoveredTag

private const val TAG_ROW_TEXT_SIZE_SP = 12f
private const val TAG_ROW_PAD_V_DP = 5
private const val TAG_DETAIL_TOP_DP = 6

/**
 * Self-contained controller for the additive "Advanced Inspector Lab" card:
 * synthetic demo card profiles, redacted JSON/CSV export, protocol insights
 * (decoded transaction log, ODA readiness, APDU percentile stats), and
 * searchable interactive BER-TLV tag inspection.
 */
internal class AdvancedToolsController(
    private val activity: AppCompatActivity,
    private val ui: ViewRefs,
    private val state: SessionUiState
) {
    private val btnDemoVisa: TextView = activity.findViewById(R.id.btnDemoVisa)
    private val btnDemoMastercard: TextView = activity.findViewById(R.id.btnDemoMastercard)
    private val btnDemoAmex: TextView = activity.findViewById(R.id.btnDemoAmex)
    private val btnExportJson: TextView = activity.findViewById(R.id.btnExportJson)
    private val btnExportCsv: TextView = activity.findViewById(R.id.btnExportCsv)
    private val insightsView: TextView = activity.findViewById(R.id.protocolInsightsDump)
    private val tlvSearchInput: EditText = activity.findViewById(R.id.tlvSearchInput)
    private val tlvResultsContainer: LinearLayout = activity.findViewById(R.id.tlvSearchResults)
    private val tlvDetailView: TextView = activity.findViewById(R.id.tlvSelectedDetail)

    fun bind() {
        btnDemoVisa.setOnClickListener { loadDemo(DemoCardProfiles.Profile.VISA_CREDIT) }
        btnDemoMastercard.setOnClickListener { loadDemo(DemoCardProfiles.Profile.MASTERCARD_DEBIT) }
        btnDemoAmex.setOnClickListener { loadDemo(DemoCardProfiles.Profile.AMEX_CONTACTLESS) }
        btnExportJson.setOnClickListener { shareExport(asJson = true) }
        btnExportCsv.setOnClickListener { shareExport(asJson = false) }
        tlvSearchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                renderSearchResults(s?.toString().orEmpty())
            }
        })
        refresh()
    }

    fun refresh() {
        val activeTriple = state.sessionHistory.getOrNull(state.activeIndex)
        val info = activeTriple?.first ?: state.currentCardInfo
        if (info == null) {
            insightsView.text =
                "Tap a card or load a synthetic demo profile above to inspect ODA readiness, " +
                    "decoded transaction logs (9F4D/9F4F), and APDU latency percentiles."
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

    private fun loadDemo(profile: DemoCardProfiles.Profile) {
        val (info, reader) = DemoCardProfiles.build(profile)
        renderScanResult(activity, ui, state, info, reader)
        refresh()
        Toast.makeText(activity, "Loaded synthetic ${profile.label} demo card", Toast.LENGTH_SHORT).show()
    }

    private fun shareExport(asJson: Boolean) {
        val activeTriple = state.sessionHistory.getOrNull(state.activeIndex)
        if (activeTriple == null) {
            Toast.makeText(activity, "Scan a card or load a demo profile first", Toast.LENGTH_SHORT).show()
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
                setOnClickListener { showTagDetail(tag) }
            }
            tlvResultsContainer.addView(row)
        }
        if (matches.size > MAX_VISIBLE_TAGS) {
            tlvResultsContainer.addView(TextView(activity).apply {
                text = "… and ${matches.size - MAX_VISIBLE_TAGS} more (narrow your search)"
                textSize = TAG_ROW_TEXT_SIZE_SP
                setPadding(0, (TAG_DETAIL_TOP_DP * dp).toInt(), 0, 0)
                setTextColor(ContextCompat.getColor(activity, R.color.text_tertiary))
            })
        }
    }

    private fun showTagDetail(tag: DiscoveredTag) {
        tlvDetailView.text = TlvInspectorFormatter.formatDetail(tag)
        tlvDetailView.visibility = View.VISIBLE
    }

    private companion object {
        const val MAX_VISIBLE_TAGS = 20
    }
}
