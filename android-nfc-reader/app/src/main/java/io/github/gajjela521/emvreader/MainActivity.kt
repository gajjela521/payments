package io.github.gajjela521.emvreader

import android.content.Intent
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.os.Bundle
import android.provider.Settings
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import io.github.gajjela521.emvreader.decode.DecodedField
import io.github.gajjela521.emvreader.emv.CardInfo
import io.github.gajjela521.emvreader.emv.EmvDecodingService
import io.github.gajjela521.emvreader.emv.EmvReader
import io.github.gajjela521.emvreader.ui.AdvancedToolsController
import io.github.gajjela521.emvreader.ui.FobInspectorActivity
import io.github.gajjela521.emvreader.ui.NfcWaveHeroView
import io.github.gajjela521.emvreader.ui.SessionUiState
import io.github.gajjela521.emvreader.ui.ViewRefs
import io.github.gajjela521.emvreader.ui.applySystemInsets
import io.github.gajjela521.emvreader.ui.configureEdgeToEdge
import io.github.gajjela521.emvreader.ui.copyApduLog
import io.github.gajjela521.emvreader.ui.renderReadError
import io.github.gajjela521.emvreader.ui.renderScanResult
import io.github.gajjela521.emvreader.ui.resetDetails
import io.github.gajjela521.emvreader.ui.shareActiveReport
import io.github.gajjela521.emvreader.ui.showHeroStage
import io.github.gajjela521.emvreader.ui.toggleDiffView
import io.github.gajjela521.emvreader.ui.togglePanMask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

private const val READER_TIMEOUT_MS = 1500

/**
 * NFC reader-mode screen. Tapping a card fires [onTagDiscovered] on a binder
 * thread; serial ISO-DEP reads run on [Dispatchers.IO] and bitfield decoding
 * fans out concurrently via [EmvDecodingService] on [Dispatchers.Default].
 */
class MainActivity : AppCompatActivity(), NfcAdapter.ReaderCallback {

    private var nfcAdapter: NfcAdapter? = null
    private val decodingService = EmvDecodingService()
    private var readJob: Job? = null
    private lateinit var ui: ViewRefs
    private lateinit var advancedTools: AdvancedToolsController
    private val state = SessionUiState()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureEdgeToEdge(this)
        setContentView(R.layout.activity_main)
        ui = ViewRefs(this)
        applySystemInsets(ui.rootContainer)
        wireActions()
        advancedTools = AdvancedToolsController(this, state).also { it.bind() }

        nfcAdapter = NfcAdapter.getDefaultAdapter(this)
        refreshIdleState()
    }

    override fun onResume() {
        super.onResume()
        if (!state.hasScannedCard) refreshIdleState()
        nfcAdapter?.enableReaderMode(
            this,
            this,
            NfcAdapter.FLAG_READER_NFC_A or
                NfcAdapter.FLAG_READER_NFC_B or
                NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK,
            null
        )
    }

    override fun onPause() {
        super.onPause()
        nfcAdapter?.disableReaderMode(this)
    }

    override fun onTagDiscovered(tag: Tag) {
        readJob?.cancel()
        val iso = IsoDep.get(tag)
        if (iso == null) {
            runOnUiThread {
                state.hasScannedCard = false
                showHeroStage(this, ui, NfcWaveHeroView.State.WARNING, "● Non-EMV", R.color.accent_amber)
                ui.statusView.text = "Not an EMV (ISO-DEP) Card"
                ui.statusDetailView.text = "This tag does not expose ISO 14443-4 / ISO-DEP payment APDUs."
            }
            return
        }

        readJob = lifecycleScope.launch {
            state.hasScannedCard = false
            showHeroStage(this@MainActivity, ui, NfcWaveHeroView.State.READING, "● Reading…", R.color.accent_blue)
            ui.statusView.text = getString(R.string.hero_title_reading)
            ui.statusDetailView.text = getString(R.string.hero_body_reading)
            ui.btnOpenNfcSettings.visibility = View.GONE

            val reader = EmvReader()
            val preferredAid = advancedTools.selectedAidHex()
            try {
                val info = withContext(Dispatchers.IO) {
                    try {
                        iso.connect()
                        iso.timeout = READER_TIMEOUT_MS
                        reader.read(iso, tag, preferredAid)
                    } finally {
                        closeQuietly(iso)
                    }
                }
                val decoded = decodingService.decode(info.tlvs)
                mergeDecodedFields(info, decoded)
                renderScanResult(this@MainActivity, ui, state, info, reader)
                advancedTools.onCardRead()
            } catch (e: IOException) {
                renderReadError(this@MainActivity, ui, state, e, reader)
            } catch (e: SecurityException) {
                renderReadError(this@MainActivity, ui, state, e, reader)
            }
        }
    }

    private fun wireActions() {
        ui.btnOpenNfcSettings.setOnClickListener { startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
        ui.btnOpenFobInspector.setOnClickListener { startActivity(Intent(this, FobInspectorActivity::class.java)) }
        ui.btnReset.setOnClickListener {
            readJob?.cancel()
            state.hasScannedCard = false
            state.currentCardInfo = null
            state.diffVisible = false
            ui.diffCard.visibility = View.GONE
            refreshIdleState()
            advancedTools.refresh()
        }
        ui.btnTogglePanMask.setOnClickListener { togglePanMask(ui, state) }
        ui.btnComparePrev.setOnClickListener { toggleDiffView(ui, state) }
        ui.btnExportReport.setOnClickListener { shareActiveReport(this, state) }
        ui.btnCopyLog.setOnClickListener { copyApduLog(this, state.lastRawLog) }
        ui.btnToggleTree.setOnClickListener {
            state.treeExpanded = !state.treeExpanded
            ui.tlvTreeCard.visibility = if (state.treeExpanded) View.VISIBLE else View.GONE
            ui.btnToggleTree.text = if (state.treeExpanded) "Hide" else "Show"
        }
        ui.btnToggleLog.setOnClickListener {
            state.logExpanded = !state.logExpanded
            ui.apduCard.visibility = if (state.logExpanded) View.VISIBLE else View.GONE
            ui.btnToggleLog.text = if (state.logExpanded) "Hide" else "Show"
        }
    }

    private fun refreshIdleState() {
        val adapter = nfcAdapter
        when {
            adapter == null -> {
                showHeroStage(this, ui, NfcWaveHeroView.State.ERROR, "● No NFC", R.color.accent_red)
                ui.statusView.text = getString(R.string.hero_title_no_nfc)
                ui.statusDetailView.text = getString(R.string.hero_body_no_nfc)
                ui.btnOpenNfcSettings.visibility = View.GONE
            }
            !adapter.isEnabled -> {
                showHeroStage(this, ui, NfcWaveHeroView.State.WARNING, "● NFC Off", R.color.accent_amber)
                ui.statusView.text = getString(R.string.hero_title_nfc_off)
                ui.statusDetailView.text = getString(R.string.hero_body_nfc_off)
                ui.btnOpenNfcSettings.visibility = View.VISIBLE
            }
            !state.hasScannedCard -> {
                showHeroStage(this, ui, NfcWaveHeroView.State.READY, "● Ready", R.color.accent_blue)
                ui.statusView.text = getString(R.string.hero_title_ready)
                ui.statusDetailView.text = getString(R.string.hero_body_ready)
                ui.btnOpenNfcSettings.visibility = View.GONE
                resetDetails(this, ui, state)
            }
        }
    }
}

internal fun mergeDecodedFields(info: CardInfo, decoded: List<DecodedField>) {
    val fallback = info.decodedFields.toList()
    info.decodedFields.clear()
    info.decodedFields.addAll(decoded)
    fallback.forEach { extra ->
        if (info.decodedFields.none { it.tag == extra.tag }) {
            info.decodedFields.add(extra)
        }
    }
}

private fun closeQuietly(iso: IsoDep) {
    try {
        iso.close()
    } catch (_: IOException) {
    }
}
