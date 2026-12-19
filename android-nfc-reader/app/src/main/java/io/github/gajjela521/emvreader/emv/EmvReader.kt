package io.github.gajjela521.emvreader.emv

import android.nfc.tech.IsoDep
import io.github.gajjela521.emvreader.util.Apdu
import io.github.gajjela521.emvreader.util.HexUtils

/**
 * The open, static data an EMV contactless card returns to any reader.
 * No CVV and no reusable cryptogram are present here — by design.
 */
data class CardInfo(
    var pan: String? = null,
    var expiry: String? = null,     // YYMM
    var name: String? = null,
    var aid: String? = null,
    var appLabel: String? = null,
    val records: MutableList<String> = mutableListOf(),
    /** All primitive TLV nodes seen, deduped by tag — fed to the decoders. */
    val tlvs: MutableList<Tlv> = mutableListOf()
) {
    fun maskedPan(): String? = pan?.let { HexUtils.maskPan(it) }

    fun formattedExpiry(): String? {
        val e = expiry ?: return null
        if (e.length < 4) return e
        return "${e.substring(2, 4)}/${e.substring(0, 2)}" // MM/YY
    }

    fun display(): String = buildString {
        appendLine("Application : ${appLabel ?: aid ?: "—"}")
        appendLine("PAN (masked): ${maskedPan() ?: "not exposed"}")
        appendLine("Expiry      : ${formattedExpiry() ?: "not exposed"}")
        appendLine("Name        : ${name ?: "not exposed"}")
        appendLine()
        appendLine("CVV: never transmitted over NFC")
        append("Cryptogram: one-time only; not harvested here")
    }
}

/**
 * Reads open static EMV data from a contactless card via ISO-DEP.
 *
 * The APDU channel is serial by protocol (one command at a time to one card),
 * so this read is sequential by necessity. Parallelism is applied later, in
 * [EmvDecodingService], where field decoding is CPU-bound and independent.
 */
class EmvReader {

    val apduLog = mutableListOf<String>()

    fun read(iso: IsoDep): CardInfo {
        val info = CardInfo()

        // 1. SELECT PPSE
        val ppseResp = transceive(iso, Apdu.select(Apdu.PPSE_NAME))
        val aidNode = Tlv.find("4F", Tlv.parse(Apdu.body(ppseResp))) ?: return info

        // 2. SELECT AID
        val fci = transceive(iso, Apdu.select(aidNode.value))
        info.aid = HexUtils.toHex(aidNode.value)
        val fciNodes = Tlv.parse(Apdu.body(fci))
        Tlv.find("50", fciNodes)?.let { info.appLabel = String(it.value, Charsets.US_ASCII) }
        collectTlvs(info, fciNodes)

        // 3. READ RECORD across the common SFI/record grid
        for (sfi in 1..10) {
            for (rec in 1..16) {
                val resp = try { transceive(iso, Apdu.readRecord(sfi, rec)) } catch (e: Exception) { continue }
                if (!Apdu.isSuccess(resp)) continue
                val body = Apdu.body(resp)
                if (body.isEmpty()) continue
                info.records.add(HexUtils.toHex(body))

                val nodes = Tlv.parse(body)
                collectTlvs(info, nodes)
                if (info.pan == null) Tlv.find("5A", nodes)?.let { info.pan = decodePan(it.value) }
                if (info.expiry == null) Tlv.find("5F24", nodes)?.let { info.expiry = HexUtils.toHex(it.value) }
                if (info.name == null) Tlv.find("5F20", nodes)?.let {
                    info.name = String(it.value, Charsets.US_ASCII).trim()
                }
            }
        }
        return info
    }

    private fun collectTlvs(info: CardInfo, nodes: List<Tlv>) {
        val seen = info.tlvs.map { it.tag }.toHashSet()
        for (leaf in Tlv.flattenPrimitives(nodes)) {
            if (seen.add(leaf.tag)) info.tlvs.add(leaf)
        }
    }

    private fun transceive(iso: IsoDep, cmd: ByteArray): ByteArray {
        val resp = iso.transceive(cmd)
        apduLog.add("-> ${HexUtils.toHex(cmd, ' ')}")
        apduLog.add("<- ${HexUtils.toHex(resp, ' ')}")
        return resp
    }

    /** PAN (tag 5A) is packed BCD, right-padded with 'F'. */
    private fun decodePan(data: ByteArray): String =
        HexUtils.toHex(data).replace("F", "").replace("f", "")
}
