package io.github.gajjela521.emvreader

import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import io.github.gajjela521.emvreader.emv.EmvDecodingService
import io.github.gajjela521.emvreader.emv.EmvReader
import io.github.gajjela521.emvreader.ui.DecodedFieldRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * NFC reader-mode screen. Tapping a card fires [onTagDiscovered] on a binder
 * thread; the read runs on [Dispatchers.IO] and decoding fans out via
 * [EmvDecodingService], keeping the UI thread free.
 */
class MainActivity : AppCompatActivity(), NfcAdapter.ReaderCallback {

    private var nfcAdapter: NfcAdapter? = null
    private val decodingService = EmvDecodingService()

    private lateinit var statusView: TextView
    private lateinit var cardView: TextView
    private lateinit var logView: TextView
    private lateinit var decodedContainer: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        statusView = findViewById(R.id.status)
        cardView = findViewById(R.id.card)
        logView = findViewById(R.id.log)
        decodedContainer = findViewById(R.id.decoded)

        nfcAdapter = NfcAdapter.getDefaultAdapter(this)
        statusView.text = when {
            nfcAdapter == null -> "This device has no NFC."
            nfcAdapter?.isEnabled == false -> "NFC is off. Enable it in Settings, then return here."
            else -> "Hold a card to the back of the phone."
        }
    }

    override fun onResume() {
        super.onResume()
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
        val iso = IsoDep.get(tag)
        if (iso == null) {
            runOnUiThread { statusView.text = "Not an EMV (ISO-DEP) card." }
            return
        }
        // lifecycleScope defaults to Main; the serial card I/O is pushed to IO.
        lifecycleScope.launch {
            try {
                val (info, log) = withContext(Dispatchers.IO) {
                    iso.connect()
                    iso.timeout = 5000
                    val reader = EmvReader()
                    val result = reader.read(iso)
                    try { iso.close() } catch (_: Exception) {}
                    result to reader.apduLog
                }

                statusView.text =
                    if (info.pan != null) "Card read." else "No open PAN exposed by this card."
                cardView.text = info.display()
                logView.text = log.joinToString("\n")

                // Decoding fans out across threads, then renders.
                val fields = decodingService.decode(info.tlvs)
                DecodedFieldRenderer.render(decodedContainer, fields)
            } catch (e: Exception) {
                statusView.text = "Read error: ${e.message}"
            }
        }
    }
}
