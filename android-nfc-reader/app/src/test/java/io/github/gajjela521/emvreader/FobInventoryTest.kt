package io.github.gajjela521.emvreader

import io.github.gajjela521.emvreader.fob.FobClassifier
import io.github.gajjela521.emvreader.fob.FobExportFormatter
import io.github.gajjela521.emvreader.fob.FobInventoryStore
import io.github.gajjela521.emvreader.fob.FobRawScan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FobInventoryTest {

    @get:Rule val temp = TemporaryFolder()

    private fun report(uid: String) = FobClassifier.classify(FobRawScan(uid, listOf("NfcA"), 0x08))

    @Test fun recognises_saved_fob_after_restart_without_storing_its_id() {
        val dir = temp.newFolder()
        assertNull(FobInventoryStore(dir).recordSighting(report("A1B2C3D4"), 1L))
        FobInventoryStore(dir).save(report("A1B2C3D4"), " Front\tdoor\n🔑 ", 1_000L)

        val seen = FobInventoryStore(dir).recordSighting(report("A1B2C3D4"), 2_000L)!!
        assertEquals("Front\tdoor\n🔑", seen.label)
        assertEquals(2, seen.scanCount)
        assertEquals(1_000L, seen.firstSeenMs)
        assertEquals(2_000L, seen.lastSeenMs)
        assertNull(FobInventoryStore(dir).recordSighting(report("A1B2C3D5"), 3_000L))
        dir.listFiles()!!.forEach { assertFalse(it.readText().contains("A1B2C3D4", ignoreCase = true)) }
    }

    @Test fun rename_keeps_history_and_delete_removes() {
        val store = FobInventoryStore(temp.newFolder())
        store.save(report("A1B2C3D4"), "Old", 1L)
        store.recordSighting(report("A1B2C3D4"), 2L)
        val renamed = store.save(report("A1B2C3D4"), "New", 3L)!!
        assertEquals(2, renamed.scanCount)
        assertEquals(1, store.loadAll().size)
        store.delete(renamed.fingerprint)
        assertTrue(store.loadAll().isEmpty())
    }

    @Test fun random_id_is_not_saved() {
        val store = FobInventoryStore(temp.newFolder())
        assertNull(store.save(report("08B2C3D4"), "Phone", 1L))
        assertTrue(store.loadAll().isEmpty())
    }

    @Test fun corrupt_lines_are_skipped() {
        val dir = temp.newFolder()
        val store = FobInventoryStore(dir)
        store.save(report("A1B2C3D4"), "Good", 1L)
        File(dir, "fob_inventory_v1.tsv").appendText("junk\nx\tZZ\tZZ\tNOPE\tZZ\t1\t2\t3\n")
        assertEquals(listOf("Good"), store.loadAll().map { it.label })
    }

    @Test fun fingerprints_differ_between_installs() {
        val a = FobInventoryStore(temp.newFolder()).save(report("A1B2C3D4"), "a", 1L)!!
        val b = FobInventoryStore(temp.newFolder()).save(report("A1B2C3D4"), "a", 1L)!!
        assertNotEquals(a.fingerprint, b.fingerprint)
    }

    @Test fun exports_hide_id_and_neutralise_formulas() {
        val record = FobInventoryStore(temp.newFolder()).save(report("A1B2C3D4"), "=HYPERLINK(\"x\"),1", 0L)!!
        val csv = FobExportFormatter.inventoryCsv(listOf(record))
        assertTrue(csv.contains("\"'=HYPERLINK(\"\"x\"\"),1\""))
        assertTrue(csv.contains("1970-01-01T00:00:00Z"))
        val json = FobExportFormatter.reportJson(report("A1B2C3D4"), 0L)
        assertTrue(json.contains("\"family\": \"MIFARE Classic 1K\""))
        assertTrue(json.contains("\"manufacturer\": null"))
        listOf(csv, json).forEach {
            assertFalse(it.contains("A1B2C3D4"))
            assertFalse(it.contains(record.fingerprint))
        }
    }
}
