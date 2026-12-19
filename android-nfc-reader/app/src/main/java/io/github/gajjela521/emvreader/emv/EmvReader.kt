package io.github.gajjela521.emvreader.emv

import android.nfc.tech.IsoDep

/**
 * The open, static data an EMV contactless card returns to any reader.
 * Note what is NOT here: no CVV, and no reusable cryptogram.
 */
data class CardInfo(
    var pan: String? = null,
    var expiry: String? = null,     // YYMM
    var name: String? = null,
    var aid: String? = null,
    var appLabel: String? = null,
    val records: MutableList<String> = mutableListOf()
) {
    fun maskedPan(): String? {
        val p = pan ?: return null
        if (p.length < 4) return p
        return "•".repeat(p.length - 4) + p.takeLast(4)
    }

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
 * Reads open static EMV data from a contactless card via ISO-DEP (ISO 7816 APDUs).
 *
 * Flow (the same opening handshake a POS uses):
 *   1. SELECT PPSE ("2PAY.SYS.DDF01") -> discover the application
 *   2. SELECT the application by AID
 *   3. READ RECORD across the common SFIs/records, extract tags 5A / 5F24 / 5F20
 *
 * Deliberately NOT implemented: GPO -> GENERATE AC (the transaction cryptogram).
 * A cryptogram read here is a one-time value, rejected on replay by the issuer's
 * ATC check. The cryptogram lifecycle belongs in the issuer simulator.
 */
class EmvReader {

    val apduLog = mutableListOf<String>()

    fun read(iso: IsoDep): CardInfo {
        val info = CardInfo()

        // 1. SELECT PPSE
        val ppse = "2PAY.SYS.DDF01".toByteArray(Charsets.US_ASCII)
        val ppseResp = transceive(iso, buildSelect(ppse))
        val aidNode = Tlv.find("4F", Tlv.parse(stripSw(ppseResp))) ?: return info

        // 2. SELECT AID
        val fci = transceive(iso, buildSelect(aidNode.value))
        info.aid = aidNode.value.toHex()
        Tlv.find("50", Tlv.parse(stripSw(fci)))?.let {
            info.appLabel = String(it.value, Charsets.US_ASCII)
        }

        // 3. READ RECORD across the common SFI/record grid
        for (sfi in 1..10) {
            for (rec in 1..16) {
                val p2 = (sfi shl 3) or 0x04
                val cmd = byteArrayOf(0x00, 0xB2.toByte(), rec.toByte(), p2.toByte(), 0x00)
                val resp = try { transceive(iso, cmd) } catch (e: Exception) { continue }
                if (!endsWith9000(resp)) continue
                val body = stripSw(resp)
                if (body.isEmpty()) continue
                info.records.add(body.toHex())

                val nodes = Tlv.parse(body)
                if (info.pan == null) Tlv.find("5A", nodes)?.let { info.pan = decodePan(it.value) }
                if (info.expiry == null) Tlv.find("5F24", nodes)?.let { info.expiry = it.value.toHex() }
                if (info.name == null) Tlv.find("5F20", nodes)?.let {
                    info.name = String(it.value, Charsets.US_ASCII).trim()
                }
            }
        }
        return info
    }

    // --- APDU helpers ---

    private fun buildSelect(data: ByteArray): ByteArray {
        val out = ArrayList<Byte>()
        out.add(0x00); out.add(0xA4.toByte()); out.add(0x04); out.add(0x00) // SELECT by name
        out.add(data.size.toByte())                                          // Lc
        out.addAll(data.toList())
        out.add(0x00)                                                        // Le
        return out.toByteArray()
    }

    private fun transceive(iso: IsoDep, cmd: ByteArray): ByteArray {
        val resp = iso.transceive(cmd)
        apduLog.add("-> ${cmd.toHex()}")
        apduLog.add("<- ${resp.toHex()}")
        return resp
    }

    private fun stripSw(resp: ByteArray): ByteArray =
        if (resp.size >= 2) resp.copyOfRange(0, resp.size - 2) else ByteArray(0)

    private fun endsWith9000(resp: ByteArray): Boolean =
        resp.size >= 2 &&
        resp[resp.size - 2] == 0x90.toByte() &&
        resp[resp.size - 1] == 0x00.toByte()
}

fun ByteArray.toHex(): String = joinToString("") { "%02X".format(it) }

/** PAN (tag 5A) is packed BCD, right-padded with 'F'. */
fun decodePan(data: ByteArray): String =
    data.toHex().replace("F", "").replace("f", "")
