package io.github.gajjela521.emvreader.emv

import io.github.gajjela521.emvreader.decode.EmvMetadataDecoder
import io.github.gajjela521.emvreader.util.Apdu
import io.github.gajjela521.emvreader.util.HexUtils
import java.io.IOException

internal object EmvRecordScanner {

    fun readAllRecords(
        session: IsoSession,
        aflRanges: List<IntArray>,
        info: CardInfo
    ) {
        val visited = HashSet<Pair<Int, Int>>()
        aflLoop@ for (entry in aflRanges) {
            for (rec in entry[1]..entry[2]) {
                if (!readSingleRecord(session, entry[0], rec, visited, info)) break@aflLoop
            }
        }

        val missingDetails = info.pan == null || needsNameProbe(info)
        if (aflRanges.isNotEmpty() && !missingDetails) return

        val maxFallbackSfi = if (aflRanges.isEmpty()) 30 else 8
        for (sfi in 1..maxFallbackSfi) {
            if (!scanSfi(session, sfi, visited, info)) break
        }
    }

    fun readSingleRecord(
        session: IsoSession,
        sfi: Int,
        rec: Int,
        visited: MutableSet<Pair<Int, Int>>,
        info: CardInfo
    ): Boolean {
        if (!session.iso.isConnected) {
            info.interrupted = true
            return false
        }
        visited.add(sfi to rec)
        val resp = transceiveRecordWithLe(session, "AFL SFI $sfi #$rec", sfi, rec, info) ?: return false
        if (Apdu.isSuccess(resp)) {
            processRecordBody("AFL SFI $sfi #$rec", Apdu.body(resp), info)
        }
        return true
    }

    fun probeGetDataTags(session: IsoSession, info: CardInfo) {
        if (!session.iso.isConnected) return
        probeGetData(session, 0x9F, 0x36, "GET ATC (9F36)", info)
        probeGetData(session, 0x9F, 0x17, "GET PIN TRIES (9F17)", info)
        probeGetData(session, 0x9F, 0x13, "GET LAST ONLINE ATC (9F13)", info)
        probeGetData(session, 0x9F, 0x7F, "GET CPLC (9F7F)", info)
        probeGetData(session, 0x9F, 0x5D, "GET AOSA (9F5D)", info)
        probeGetData(session, 0x9F, 0x14, "GET LCOL (9F14)", info)
        probeGetData(session, 0x9F, 0x23, "GET UCOL (9F23)", info)
        if (info.issuerCodeTableIndex == null) probeGetData(session, 0x9F, 0x11, "GET CODE TABLE (9F11)", info)
        if (info.currencyExponent == null) probeGetData(session, 0x9F, 0x44, "GET CURR EXP (9F44)", info)
        if (info.issuerUrl == null) probeGetData(session, 0x5F, 0x50, "GET ISSUER URL (5F50)", info)
        if (needsNameProbe(info)) {
            probeGetData(session, 0x5F, 0x20, "GET NAME (5F20)", info)
            probeGetData(session, 0x9F, 0x0B, "GET EXT NAME (9F0B)", info)
        }
        val logEntry = probeGetData(session, 0x9F, 0x4D, "GET LOG ENTRY (9F4D)", info)
        if (logEntry != null && logEntry.size >= 2) {
            val logFormat = probeGetData(session, 0x9F, 0x4F, "GET LOG FORMAT (9F4F)", info)
            if (logFormat != null && logFormat.isNotEmpty()) {
                info.txLogFormatHex = HexUtils.toHex(logFormat)
            }
            readTransactionLog(session, logEntry[0].toInt() and 0xFF, logEntry[1].toInt() and 0xFF, info)
        }
    }
}

private fun needsNameProbe(info: CardInfo): Boolean =
    info.name == null || info.isNamePlaceholder

private fun scanSfi(
    session: IsoSession,
    sfi: Int,
    visited: MutableSet<Pair<Int, Int>>,
    info: CardInfo
): Boolean {
    var rec = 1
    while (rec <= 16) {
        val key = sfi to rec
        if (!visited.contains(key)) {
            if (!session.iso.isConnected) {
                markDisconnectedIfEmpty(session, info)
                return false
            }
            visited.add(key)
            val resp = transceiveRecordWithLe(session, "READ SFI $sfi #$rec", sfi, rec, info)
                ?: return false
            val sw1 = if (resp.size >= 2) resp[resp.size - 2].toInt() and 0xFF else 0
            val sw2 = if (resp.size >= 2) resp[resp.size - 1].toInt() and 0xFF else 0
            if (sw1 == 0x6A && (sw2 == 0x82 || sw2 == 0x83)) return true
            if (Apdu.isSuccess(resp)) {
                processRecordBody("SFI $sfi #$rec", Apdu.body(resp), info)
            }
        }
        rec++
    }
    return true
}

private fun transceiveRecordWithLe(
    session: IsoSession,
    label: String,
    sfi: Int,
    rec: Int,
    info: CardInfo
): ByteArray? {
    var cmd = Apdu.readRecord(sfi, rec)
    var resp = try {
        session.transceive(label, cmd)
    } catch (e: IOException) {
        markIoFailure(session, label, cmd, e, info)
        return null
    }

    if (resp.size >= 2 && (resp[resp.size - 2].toInt() and 0xFF) == 0x6C) {
        val p2 = (sfi shl 3) or 0x04
        cmd = Apdu.command(Apdu.CLA, Apdu.INS_READ_RECORD, rec, p2, ByteArray(0), resp[resp.size - 1].toInt() and 0xFF)
        resp = try {
            session.transceive("$label (Le)", cmd)
        } catch (e: IOException) {
            markIoFailure(session, label, cmd, e, info)
            return null
        }
    }
    return resp
}

private fun processRecordBody(source: String, body: ByteArray, info: CardInfo) {
    if (body.isEmpty()) return
    info.records.add(HexUtils.toHex(body))
    val nodes = Tlv.parse(body)
    if (nodes.isNotEmpty()) info.tlvTrees.add(source to nodes)
    EmvFieldExtractor.collectTags(source, nodes, info)
    EmvFieldExtractor.extractFieldsFromNodes(source, nodes, info)
}

private fun markDisconnectedIfEmpty(session: IsoSession, info: CardInfo) {
    if (info.pan == null && info.records.isEmpty()) info.interrupted = true
    session.apduLog.add("!! Tag disconnected")
    session.structuredLogs.add(
        ApduEntry("DISCONNECT", "", "", null, false, errorMessage = "Tag disconnected")
    )
}

private fun markIoFailure(session: IsoSession, label: String, cmd: ByteArray, e: IOException, info: CardInfo) {
    if (info.pan == null && info.records.isEmpty()) info.interrupted = true
    val msg = e.message ?: e.javaClass.simpleName
    session.apduLog.add("!! Read interrupted: $msg")
    session.structuredLogs.add(ApduEntry(label, HexUtils.toHex(cmd), "", null, false, errorMessage = msg))
}

private fun readTransactionLog(session: IsoSession, logSfi: Int, maxCount: Int, info: CardInfo) {
    val clampedMax = maxCount.coerceAtMost(10)
    if (logSfi !in 1..30 || clampedMax <= 0) return
    for (logRec in 1..clampedMax) {
        val lr = session.transceiveOrNull("TX LOG #$logRec", Apdu.readRecord(logSfi, logRec))
        val body = if (lr != null && Apdu.isSuccess(lr)) Apdu.body(lr) else ByteArray(0)
        if (body.isEmpty()) break
        info.txLogRecords.add(HexUtils.toHex(body))
    }
}

private fun probeGetData(session: IsoSession, p1: Int, p2: Int, label: String, info: CardInfo): ByteArray? {
    // EMV proprietary GET DATA uses CLA=0x80; fall back to CLA=0x00 if card returns 6E00.
    val cmd80 = Apdu.command(0x80, Apdu.INS_GET_DATA, p1, p2, ByteArray(0))
    var resp = session.transceiveOrNull(label, cmd80) ?: return null
    if (statusWordHex(resp) == "6E00") {
        resp = session.transceiveOrNull("$label (CLA=00)", Apdu.getData(p1, p2)) ?: return null
    }
    if (!Apdu.isSuccess(resp)) return null
    val body = Apdu.body(resp)
    if (body.isEmpty()) return null
    val nodes = Tlv.parse(body)
    if (nodes.isNotEmpty()) {
        info.tlvTrees.add(label to nodes)
        EmvFieldExtractor.collectTags(label, nodes, info)
        EmvFieldExtractor.extractFieldsFromNodes(label, nodes, info)
        return nodes.first().value
    }
    if (p1 == 0x9F && p2 == 0x7F && info.cplcSummary == null) {
        info.cplcSummary = EmvMetadataDecoder.decodeCplc(body)
    }
    return body
}
