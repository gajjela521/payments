package io.github.gajjela521.emvreader.emv

import android.nfc.Tag
import android.nfc.tech.IsoDep
import io.github.gajjela521.emvreader.decode.EmvMetadataDecoder
import io.github.gajjela521.emvreader.util.Apdu
import io.github.gajjela521.emvreader.util.HexUtils
import java.io.IOException

/**
 * Reads open static EMV data from a contactless card via ISO-DEP.
 *
 * The APDU channel is serial by protocol (one command at a time to one card),
 * so this read is sequential by necessity. Parallelism is applied later, in
 * [EmvDecodingService], where field decoding is CPU-bound and independent.
 */
class EmvReader {

    val apduLog = mutableListOf<String>()
    val structuredLogs = mutableListOf<ApduEntry>()

    fun read(iso: IsoDep, tag: Tag? = null, preferredAidHex: String? = null): CardInfo {
        val startMs = System.currentTimeMillis()
        val info = CardInfo()
        val session = IsoSession(iso, apduLog, structuredLogs)
        if (tag != null) {
            info.rfLink = EmvFieldExtractor.extractRfLink(tag, iso)
        }

        try {
            val parsedApps = discoverApplications(session, info)
            if (parsedApps.isEmpty()) return info

            val selectedIndex = selectPreferredAppIndex(parsedApps, preferredAidHex)
            val primaryAidBytes = parsedApps[selectedIndex].first
            val primaryAppMeta = parsedApps[selectedIndex].second
            info.appPriority = primaryAppMeta.priority?.toString()

            peekSecondaryLabels(session, parsedApps, selectedIndex, info)
            val fciNodes = selectPrimaryAid(session, primaryAidBytes, primaryAppMeta, selectedIndex, info)

            val pdolNode = Tlv.find("9F38", fciNodes)
            val aflRanges = mutableListOf<IntArray>()
            runGpoAndFallbacks(session, primaryAidBytes, pdolNode, info, aflRanges)

            if (!info.interrupted) {
                EmvRecordScanner.readAllRecords(session, aflRanges, info)
                EmvRecordScanner.probeGetDataTags(session, info)
                EmvGpoProcessor.probeSecondaryAids(session, parsedApps, selectedIndex, info)
            }
        } finally {
            info.readDurationMs = System.currentTimeMillis() - startMs
        }
        return info
    }
}

internal fun selectPreferredAppIndex(
    apps: List<Pair<ByteArray, PpseApp>>,
    preferredAidHex: String?
): Int {
    val target = preferredAidHex?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
    if (target != null) {
        val matched = apps.indexOfFirst { it.second.aid.equals(target, ignoreCase = true) }
        if (matched >= 0) return matched
    }
    return apps.indices.minByOrNull { idx ->
        val p = apps[idx].second.priority
        if (p == null || p == 0) Int.MAX_VALUE else p
    } ?: 0
}

private fun discoverApplications(session: IsoSession, info: CardInfo): List<Pair<ByteArray, PpseApp>> {
    val ppseResp = session.transceive("SELECT PPSE", Apdu.select(Apdu.PPSE_NAME))
    info.ppseSw = statusWordHex(ppseResp)
    val ppseNodes = Tlv.parse(Apdu.body(ppseResp))
    if (ppseNodes.isNotEmpty()) info.tlvTrees.add("PPSE" to ppseNodes)
    EmvFieldExtractor.collectTags("PPSE", ppseNodes, info)

    val apps = parsePpseTemplates(ppseNodes, info)
    return if (apps.isNotEmpty()) apps else probeCommonAids(session, info)
}

private fun parsePpseTemplates(ppseNodes: List<Tlv>, info: CardInfo): List<Pair<ByteArray, PpseApp>> {
    val out = mutableListOf<Pair<ByteArray, PpseApp>>()
    for (tpl in findAllTlvs("61", ppseNodes)) {
        val aidTlv = Tlv.find("4F", tpl.children)
        if (aidTlv != null) {
            val label = (Tlv.find("50", tpl.children) ?: Tlv.find("9F12", tpl.children))?.let {
                String(it.value, Charsets.US_ASCII).trim()
            }
            val prio = Tlv.find("87", tpl.children)?.value?.firstOrNull()?.let { it.toInt() and 0x0F }
            val aidHex = HexUtils.toHex(aidTlv.value)
            info.allAids.add(aidHex)
            out.add(aidTlv.value to PpseApp(aid = aidHex, label = label, priority = prio))
        }
    }
    if (out.isEmpty()) {
        findAllTlvs("4F", ppseNodes).forEach { aidTlv ->
            val aidHex = HexUtils.toHex(aidTlv.value)
            info.allAids.add(aidHex)
            out.add(aidTlv.value to PpseApp(aid = aidHex))
        }
    }
    return out
}

private fun probeCommonAids(session: IsoSession, info: CardInfo): List<Pair<ByteArray, PpseApp>> {
    for ((aidHex, fallbackLabel) in EmvMetadataDecoder.COMMON_AIDS) {
        if (!session.iso.isConnected) return emptyList()
        val aidBytes = HexUtils.fromHex(aidHex)
        val probeResp = session.transceiveOrNull("PROBE $fallbackLabel", Apdu.select(aidBytes))
            ?: return emptyList()
        if (Apdu.isSuccess(probeResp)) {
            val probeNodes = Tlv.parse(Apdu.body(probeResp))
            val label = (Tlv.find("50", probeNodes) ?: Tlv.find("9F12", probeNodes))?.let {
                String(it.value, Charsets.US_ASCII).trim()
            } ?: fallbackLabel
            info.allAids.add(aidHex)
            return listOf(aidBytes to PpseApp(aid = aidHex, label = label))
        }
    }
    return emptyList()
}

private fun peekSecondaryLabels(
    session: IsoSession,
    parsedApps: List<Pair<ByteArray, PpseApp>>,
    selectedIndex: Int,
    info: CardInfo
) {
    parsedApps.forEachIndexed { idx, (aidBytes, app) ->
        var resolvedLabel = app.label
        if (idx != selectedIndex && resolvedLabel == null) {
            val altFci = session.transceiveOrNull("PEEK AID ${idx + 1}", Apdu.select(aidBytes))
            if (altFci != null && Apdu.isSuccess(altFci)) {
                val altNodes = Tlv.parse(Apdu.body(altFci))
                resolvedLabel = (Tlv.find("50", altNodes) ?: Tlv.find("9F12", altNodes))?.let {
                    String(it.value, Charsets.US_ASCII).trim()
                }
            }
        }
        info.ppseApps.add(app.copy(label = resolvedLabel, selected = idx == selectedIndex))
    }
}

private fun selectPrimaryAid(
    session: IsoSession,
    aidBytes: ByteArray,
    appMeta: PpseApp,
    selectedIndex: Int,
    info: CardInfo
): List<Tlv> {
    val fci = session.transceive("SELECT AID", Apdu.select(aidBytes))
    info.aidSw = statusWordHex(fci)
    info.aid = HexUtils.toHex(aidBytes)
    val fciNodes = Tlv.parse(Apdu.body(fci))
    if (fciNodes.isNotEmpty()) info.tlvTrees.add("FCI (${info.aid})" to fciNodes)
    EmvFieldExtractor.collectTags("FCI", fciNodes, info)

    (Tlv.find("50", fciNodes) ?: Tlv.find("9F12", fciNodes))?.let {
        info.appLabel = String(it.value, Charsets.US_ASCII).trim()
    } ?: run {
        info.appLabel = appMeta.label
    }
    if (info.ppseApps.getOrNull(selectedIndex)?.label == null && info.appLabel != null) {
        info.ppseApps[selectedIndex] = info.ppseApps[selectedIndex].copy(label = info.appLabel)
    }
    EmvFieldExtractor.extractFieldsFromNodes("FCI", fciNodes, info)
    return fciNodes
}

private fun runGpoAndFallbacks(
    session: IsoSession,
    aidBytes: ByteArray,
    pdolNode: Tlv?,
    info: CardInfo,
    aflRanges: MutableList<IntArray>
) {
    val pdolPayload = EmvMetadataDecoder.buildPdolData(pdolNode?.value)
    val gpoCmd = buildGpoApdu(pdolPayload)
    val gpoResp = try {
        session.transceive("GPO", gpoCmd)
    } catch (e: IOException) {
        info.interrupted = true
        val msg = e.message ?: e.javaClass.simpleName
        session.apduLog.add("!! GPO interrupted: $msg")
        session.structuredLogs.add(
            ApduEntry("GPO", HexUtils.toHex(gpoCmd), "", null, false, errorMessage = msg)
        )
        return
    }
    info.gpoSw = statusWordHex(gpoResp)
    if (Apdu.isSuccess(gpoResp)) {
        EmvGpoProcessor.parseGpoResponse("GPO", gpoResp, info, aflRanges)
    }

    val needMore = aflRanges.isEmpty() || info.name == null || info.isNamePlaceholder
    if (pdolNode != null && session.iso.isConnected && needMore) {
        probeAltTtqs(session, aidBytes, pdolNode, info, aflRanges)
    }
}

private fun probeAltTtqs(
    session: IsoSession,
    aidBytes: ByteArray,
    pdolNode: Tlv,
    info: CardInfo,
    aflRanges: MutableList<IntArray>
) {
    val altTtqs = listOf(
        "GPO (Offline ODA)" to byteArrayOf(0x29, 0x00, 0x00, 0x00),
        "GPO (MSD)" to byteArrayOf(0x80.toByte(), 0x00, 0x00, 0x00)
    )
    var active = true
    for ((probeLabel, ttq) in altTtqs) {
        val needMore = aflRanges.isEmpty() || info.name == null || info.isNamePlaceholder
        if (!active || !needMore) break
        val reselect = session.transceiveOrNull("RESELECT AID", Apdu.select(aidBytes))
        val altGpo = if (reselect != null && Apdu.isSuccess(reselect)) {
            val altPdol = EmvMetadataDecoder.buildPdolData(pdolNode.value, ttqOverride = ttq)
            session.transceiveOrNull(probeLabel, buildGpoApdu(altPdol))
        } else {
            null
        }
        if (altGpo == null) {
            active = false
        } else if (Apdu.isSuccess(altGpo)) {
            EmvGpoProcessor.parseGpoResponse(probeLabel, altGpo, info, aflRanges)
        }
    }
}
