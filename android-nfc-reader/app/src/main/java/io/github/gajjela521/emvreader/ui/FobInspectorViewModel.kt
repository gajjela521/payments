package io.github.gajjela521.emvreader.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import io.github.gajjela521.emvreader.fob.FobInventoryStore
import io.github.gajjela521.emvreader.fob.FobRecord
import io.github.gajjela521.emvreader.fob.FobReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

data class FobUiState(
    val report: FobReport? = null,
    val scannedAtMs: Long = 0L,
    val saved: FobRecord? = null,
    val inventory: List<FobRecord> = emptyList(),
    val storageFailed: Boolean = false
)

/** Keeps the current scan across rotation and runs all inventory storage off the main thread. */
class FobInspectorViewModel(app: Application) : AndroidViewModel(app) {

    // Excluded from cloud backup and device transfer.
    private val store = FobInventoryStore(File(app.noBackupFilesDir, "fobs"))
    private val order = Mutex()
    private val mutableState = MutableLiveData(FobUiState())
    val state: LiveData<FobUiState> get() = mutableState

    init {
        updateInventory { null }
    }

    fun onScanned(report: FobReport) {
        val now = System.currentTimeMillis()
        mutableState.value = current().copy(report = report, scannedAtMs = now, saved = null)
        updateInventory { store.recordSighting(report, now) }
    }

    fun saveCurrent(label: String) {
        val report = current().report ?: return
        updateInventory { store.save(report, label, System.currentTimeMillis()) }
    }

    fun delete(record: FobRecord) = updateInventory {
        store.delete(record.fingerprint)
        null
    }

    /** Runs [change], then reloads. The result is shown only if the same scan is still on screen. */
    private fun updateInventory(change: () -> FobRecord?) {
        val scan = current().scannedAtMs
        viewModelScope.launch {
            order.withLock {
                try {
                    val (record, all) = withContext(Dispatchers.IO) { change() to store.loadAll() }
                    val latest = current()
                    val saved = if (latest.scannedAtMs == scan) record ?: latest.saved else latest.saved
                    mutableState.value = latest.copy(
                        saved = saved?.let { s -> all.firstOrNull { it.fingerprint == s.fingerprint } },
                        inventory = all,
                        storageFailed = false
                    )
                } catch (_: IOException) {
                    mutableState.value = current().copy(storageFailed = true)
                }
            }
        }
    }

    private fun current(): FobUiState = mutableState.value ?: FobUiState()
}
