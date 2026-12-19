package io.github.gajjela521.emvreader.emv

import android.nfc.tech.IsoDep
import io.github.gajjela521.emvreader.util.Apdu
import io.github.gajjela521.emvreader.util.HexUtils
import java.io.IOException

internal class IsoSession(
    val iso: IsoDep,
    val apduLog: MutableList<String>,
    val structuredLogs: MutableList<ApduEntry>
) {
    fun transceive(label: String, cmd: ByteArray): ByteArray {
        val t0 = System.nanoTime()
        val resp = iso.transceive(cmd)
        val dtMs = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(0L)
        val cmdHex = HexUtils.toHex(cmd)
        val respHex = HexUtils.toHex(resp)
        apduLog.add("-> ${HexUtils.toHex(cmd, ' ')}")
        apduLog.add("<- ${HexUtils.toHex(resp, ' ')}")
        structuredLogs.add(
            ApduEntry(
                label = label,
                commandHex = cmdHex,
                responseHex = respHex,
                sw = statusWordHex(resp),
                isSuccess = Apdu.isSuccess(resp),
                durationMs = dtMs
            )
        )
        return resp
    }

    fun transceiveOrNull(label: String, cmd: ByteArray): ByteArray? =
        try {
            transceive(label, cmd)
        } catch (e: IOException) {
            apduLog.add("!! $label failed: ${e.message ?: e.javaClass.simpleName}")
            null
        }
}

internal fun findAllTlvs(tag: String, nodes: List<Tlv>): List<Tlv> {
    val out = mutableListOf<Tlv>()
    for (n in nodes) {
        if (n.tag.equals(tag, ignoreCase = true)) out.add(n)
        out.addAll(findAllTlvs(tag, n.children))
    }
    return out
}

internal fun buildGpoApdu(pdolData: ByteArray): ByteArray =
    Apdu.command(
        cla = 0x80,
        ins = 0xA8,
        p1 = 0x00,
        p2 = 0x00,
        data = byteArrayOf(0x83.toByte(), pdolData.size.toByte()) + pdolData
    )

internal fun statusWordHex(resp: ByteArray): String? =
    if (resp.size >= 2) Apdu.statusWord(resp) else null
