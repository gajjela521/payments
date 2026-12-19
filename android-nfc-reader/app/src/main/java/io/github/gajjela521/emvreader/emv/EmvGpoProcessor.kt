package io.github.gajjela521.emvreader.emv

import io.github.gajjela521.emvreader.decode.EmvBitfieldDecoder
import io.github.gajjela521.emvreader.decode.EmvMetadataDecoder
import io.github.gajjela521.emvreader.decode.EmvTagDictionary
import io.github.gajjela521.emvreader.util.Apdu
import io.github.gajjela521.emvreader.util.HexUtils

internal object EmvGpoProcessor {

    fun parseGpoResponse(
        source: String,
        gpoResp: ByteArray,
        info: CardInfo,
        aflRanges: MutableList<IntArray>
    ) {
        val gpoNodes = Tlv.parse(Apdu.body(gpoResp))
        if (gpoNodes.isNotEmpty()) info.tlvTrees.add(source to gpoNodes)

        val fmt1 = gpoNodes.firstOrNull { it.tag.equals("80", ignoreCase = true) }
        if (fmt1 != null && fmt1.value.size >= 2) {
            parseGpoFormat1(source, fmt1.value, info, aflRanges)
            return
        }
        EmvFieldExtractor.collectTags(source, gpoNodes, info)
        EmvFieldExtractor.extractFieldsFromNodes(source, gpoNodes, info)
        Tlv.find("94", gpoNodes)?.let { addAflRanges(it.value, source, info, aflRanges, addTag = false) }
    }

    fun probeSecondaryAids(
        session: IsoSession,
        parsedApps: List<Pair<ByteArray, PpseApp>>,
        selectedIndex: Int,
        info: CardInfo
    ) {
        val needName = info.name == null || info.isNamePlaceholder
        if (!needName || parsedApps.size <= 1 || !session.iso.isConnected) return
        parsedApps.forEachIndexed { idx, (secAidBytes, _) ->
            if (idx != selectedIndex && (info.name == null || info.isNamePlaceholder)) {
                probeSingleSecondaryAid(session, idx + 1, secAidBytes, info)
            }
        }
    }
}

private fun probeSingleSecondaryAid(
    session: IsoSession,
    indexOneBased: Int,
    secAidBytes: ByteArray,
    info: CardInfo
) {
    val secSel = session.transceiveOrNull("SELECT SEC AID $indexOneBased", Apdu.select(secAidBytes))
    if (secSel == null || !Apdu.isSuccess(secSel)) return

    val secFci = Tlv.parse(Apdu.body(secSel))
    EmvFieldExtractor.extractFieldsFromNodes("SEC AID $indexOneBased", secFci, info)
    val secPdol = Tlv.find("9F38", secFci)
    val secGpo = session.transceiveOrNull(
        "SEC GPO $indexOneBased",
        buildGpoApdu(EmvMetadataDecoder.buildPdolData(secPdol?.value))
    ) ?: return

    val secAfl = mutableListOf<IntArray>()
    if (Apdu.isSuccess(secGpo)) {
        EmvGpoProcessor.parseGpoResponse("SEC GPO $indexOneBased", secGpo, info, secAfl)
    }
    for (entry in secAfl) {
        for (rec in entry[1]..entry[2]) {
            EmvRecordScanner.readSingleRecord(session, entry[0], rec, HashSet(), info)
        }
    }
}

private fun parseGpoFormat1(
    source: String,
    value: ByteArray,
    info: CardInfo,
    aflRanges: MutableList<IntArray>
) {
    val aipBytes = value.copyOfRange(0, 2)
    val aipDecoded = EmvBitfieldDecoder.decodeAip(aipBytes)
    if (info.aipFlags.isEmpty()) info.aipFlags.addAll(aipDecoded)
    if (info.tlvs.none { it.tag.equals("82", ignoreCase = true) }) {
        info.tlvs.add(Tlv("82", aipBytes))
    }
    val aipHex = HexUtils.toHex(aipBytes)
    info.discoveredTags.add(
        DiscoveredTag(
            source = source,
            tag = "82",
            description = EmvTagDictionary.name("82"),
            decodedValue = aipDecoded.joinToString(", ").ifEmpty { aipHex },
            rawHex = aipHex,
            byteLength = aipBytes.size
        )
    )
    if (value.size >= 6) {
        addAflRanges(value.copyOfRange(2, value.size), source, info, aflRanges, addTag = true)
    }
}

private fun addAflRanges(
    aflBytes: ByteArray,
    source: String,
    info: CardInfo,
    aflRanges: MutableList<IntArray>,
    addTag: Boolean
) {
    val decodedAfl = EmvMetadataDecoder.decodeAfl(aflBytes)
    decodedAfl.forEach { range ->
        if (aflRanges.none { it.contentEquals(range) }) {
            aflRanges.add(range)
            info.aflSummary.add("SFI ${range[0]} rec ${range[1]}..${range[2]} (ODA:${range[3]})")
        }
    }
    if (addTag) {
        val aflHex = HexUtils.toHex(aflBytes)
        info.discoveredTags.add(
            DiscoveredTag(
                source = source,
                tag = "94",
                description = EmvTagDictionary.name("94"),
                decodedValue = decodedAfl.joinToString(" | ") {
                    "SFI ${it[0]} rec ${it[1]}..${it[2]} (ODA:${it[3]})"
                }.ifEmpty { aflHex },
                rawHex = aflHex,
                byteLength = aflBytes.size
            )
        )
    }
}
