package io.github.gajjela521.emvreader.fob

import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.nfc.tech.NfcA
import io.github.gajjela521.emvreader.util.HexUtils
import java.io.IOException

private const val TIMEOUT_MS = 800
private const val SAK_LAYER3_ONLY = 0x00
private const val DESFIRE_CLA = 0x90.toByte()
private const val DESFIRE_SW1 = 0x91.toByte()
private const val STATUS_MORE = 0xAF.toByte()
private const val STATUS_OK = 0x00.toByte()
private const val CMD_GET_VERSION = 0x60.toByte()
private const val MAX_FRAMES = 3

/**
 * Reads public identification data only: discovery bytes plus the unauthenticated
 * GET_VERSION command. Never authenticates, tries keys, or reads or writes memory.
 *
 * Must be called off the main thread.
 */
object FobTagReader {

    fun read(tag: Tag): FobRawScan {
        val nfcA = NfcA.get(tag)
        val isoDep = IsoDep.get(tag)
        val sak = nfcA?.sak?.toInt()?.and(0xFF)
        val base = FobRawScan(
            uidHex = HexUtils.toHex(tag.id ?: ByteArray(0)),
            techs = tag.techList.map { it.substringAfterLast('.') },
            sak = sak,
            atqaHex = nfcA?.atqa?.let(HexUtils::toHex)
        )
        return when {
            isoDep != null -> readIsoDep(isoDep, base)
            // 0x60 is an authentication command on MIFARE Classic, so only send it when SAK rules that out.
            nfcA != null && sak == SAK_LAYER3_ONLY -> base.copy(versionHex = readLayer3Version(nfcA))
            else -> base
        }
    }

    private fun readIsoDep(iso: IsoDep, base: FobRawScan): FobRawScan {
        val historical = iso.historicalBytes?.let(HexUtils::toHex)
        val version = try {
            iso.connect()
            iso.timeout = TIMEOUT_MS
            collectVersion(iso::transceive)
        } catch (_: IOException) {
            null
        } finally {
            closeQuietly(iso::close)
        }
        return base.copy(atsHistoricalHex = historical, versionHex = version)
    }

    private fun readLayer3Version(nfcA: NfcA): String? = try {
        nfcA.connect()
        nfcA.timeout = TIMEOUT_MS
        nfcA.transceive(byteArrayOf(CMD_GET_VERSION)).takeIf { it.size == 8 }?.let(HexUtils::toHex)
    } catch (_: IOException) {
        null
    } finally {
        closeQuietly(nfcA::close)
    }

    /** Runs the wrapped GET_VERSION exchange; returns null unless it completes normally. */
    internal fun collectVersion(transceive: (ByteArray) -> ByteArray): String? {
        val payload = StringBuilder()
        var command = CMD_GET_VERSION
        repeat(MAX_FRAMES) {
            val response = transceive(byteArrayOf(DESFIRE_CLA, command, 0x00, 0x00, 0x00))
            if (response.size < 2 || response[response.size - 2] != DESFIRE_SW1) return null
            payload.append(HexUtils.toHex(response.copyOfRange(0, response.size - 2)))
            when (response.last()) {
                STATUS_OK -> return payload.toString()
                STATUS_MORE -> command = STATUS_MORE
                else -> return null
            }
        }
        return null
    }
}

private fun closeQuietly(close: () -> Unit) {
    try {
        close()
    } catch (_: IOException) {
        // The fob has already left the field.
    }
}
