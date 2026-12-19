package io.github.gajjela521.emvreader

import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.IsoDep
import io.github.gajjela521.emvreader.emv.EmvReader
import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/**
 * Uses NFC reader mode: while this screen is in the foreground, tapping a card
 * fires onTagDiscovered on a background thread. We read it and post to the UI.
 *
 * No paid account, no provisioning profile — just the normal NFC permission.
 */
class MainActivity : AppCompatActivity(), NfcAdapter.ReaderCallback {

    private var nfcAdapter: NfcAdapter? = null
    private lateinit var statusView: TextView
    private lateinit var cardView: TextView
    private lateinit var logView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        statusView = findViewById(R.id.status)
        cardView = findViewById(R.id.card)
        logView = findViewById(R.id.log)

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
        try {
            iso.connect()
            iso.timeout = 5000
            val reader = EmvReader()
            val info = reader.read(iso)
            runOnUiThread {
                statusView.text =
                    if (info.pan != null) "Card read." else "No open PAN exposed by this card."
                cardView.text = info.display()
                logView.text = reader.apduLog.joinToString("\n")
            }
        } catch (e: Exception) {
            runOnUiThread { statusView.text = "Read error: ${e.message}" }
        } finally {
            try { iso.close() } catch (_: Exception) {}
        }
    }
}
