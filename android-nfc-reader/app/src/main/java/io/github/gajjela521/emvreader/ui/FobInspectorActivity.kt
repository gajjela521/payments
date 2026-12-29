package io.github.gajjela521.emvreader.ui

import android.content.Intent
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.ViewModelProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.gajjela521.emvreader.R
import io.github.gajjela521.emvreader.fob.FobClassifier
import io.github.gajjela521.emvreader.fob.FobExportFormatter
import io.github.gajjela521.emvreader.fob.FobIdKind
import io.github.gajjela521.emvreader.fob.FobRecord
import io.github.gajjela521.emvreader.fob.FobTagReader

/**
 * Identifies access fobs from public chip data and keeps a private list of named ones.
 * It does not read protected memory, copy fobs, or act as one.
 */
class FobInspectorActivity : AppCompatActivity(), NfcAdapter.ReaderCallback {

    private var nfcAdapter: NfcAdapter? = null
    private lateinit var model: FobInspectorViewModel
    private lateinit var views: FobInspectorViews
    private var showFullId = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureEdgeToEdge(this)
        setContentView(R.layout.activity_fob_inspector)
        views = FobInspectorViews(this, onDelete = ::confirmDelete)
        applySystemInsets(views.root)
        nfcAdapter = NfcAdapter.getDefaultAdapter(this)
        model = ViewModelProvider(this)[FobInspectorViewModel::class.java]
        model.state.observe(this) { views.render(it, showFullId) }
        wireActions()
    }

    override fun onResume() {
        super.onResume()
        views.renderNfcState(nfcAdapter, hasScan = model.state.value?.report != null)
        nfcAdapter?.enableReaderMode(this, this, READER_FLAGS, null)
    }

    override fun onPause() {
        super.onPause()
        nfcAdapter?.disableReaderMode(this)
    }

    /** Called by Android on a background thread, so blocking tag I/O is safe here. */
    override fun onTagDiscovered(tag: Tag) {
        val report = try {
            FobClassifier.classify(FobTagReader.read(tag))
        } catch (_: SecurityException) {
            return // The fob was removed and the tag handle has expired.
        }
        runOnUiThread {
            if (isDestroyed) return@runOnUiThread
            showFullId = false
            model.onScanned(report)
            views.renderNfcState(nfcAdapter, hasScan = true)
        }
    }

    private fun wireActions() {
        views.back.setOnClickListener { finish() }
        views.openSettings.setOnClickListener { startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
        views.save.setOnClickListener { promptForName() }
        views.toggleId.setOnClickListener {
            showFullId = !showFullId
            model.state.value?.let { views.render(it, showFullId) }
        }
        views.share.setOnClickListener {
            val state = model.state.value
            state?.report?.let { share(FobExportFormatter.reportJson(it, state.scannedAtMs)) }
        }
        views.exportCsv.setOnClickListener {
            share(FobExportFormatter.inventoryCsv(model.state.value?.inventory.orEmpty()))
        }
    }

    private fun promptForName() {
        val state = model.state.value ?: return
        val report = state.report ?: return
        if (report.idKind == FobIdKind.RANDOM) {
            Toast.makeText(this, R.string.fob_random_id, Toast.LENGTH_LONG).show()
            return
        }
        val input = EditText(this).apply {
            setHint(R.string.fob_name_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setText(state.saved?.label.orEmpty())
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(if (state.saved == null) R.string.fob_save else R.string.fob_rename)
            .setView(input)
            .setNegativeButton(R.string.fob_cancel, null)
            .setPositiveButton(R.string.fob_save) { _, _ ->
                // Another fob may have been tapped while the dialog was open.
                if (model.state.value?.report === report) model.saveCurrent(input.text.toString())
            }
            .show()
    }

    private fun confirmDelete(record: FobRecord) {
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.fob_delete_title, record.label))
            .setMessage(R.string.fob_delete_body)
            .setNegativeButton(R.string.fob_cancel, null)
            .setPositiveButton(R.string.fob_delete) { _, _ -> model.delete(record) }
            .show()
    }

    private fun share(text: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, getString(R.string.fob_title))
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(intent, getString(R.string.fob_share)))
    }

    private companion object {
        const val READER_FLAGS = NfcAdapter.FLAG_READER_NFC_A or
            NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_NFC_F or
            NfcAdapter.FLAG_READER_NFC_V or
            NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK
    }
}
