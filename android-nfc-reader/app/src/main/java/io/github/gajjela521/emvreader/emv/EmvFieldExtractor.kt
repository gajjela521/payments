package io.github.gajjela521.emvreader.emv

import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.nfc.tech.NfcA
import android.nfc.tech.NfcB
import io.github.gajjela521.emvreader.decode.DecodedField
import io.github.gajjela521.emvreader.decode.EmvBitfieldDecoder
import io.github.gajjela521.emvreader.decode.EmvMetadataDecoder
import io.github.gajjela521.emvreader.decode.EmvTagDictionary
import io.github.gajjela521.emvreader.decode.EmvTagPreviewer
import io.github.gajjela521.emvreader.decode.EmvTextDecoder
import io.github.gajjela521.emvreader.decode.Importance
import io.github.gajjela521.emvreader.util.HexUtils

private val PLACEHOLDER_NAMES = setOf(
    "CARDHOLDER/VISA",
    "VISA/CARDHOLDER",
    "VISA CARDHOLDER",
    "CARDHOLDER/MASTERCARD",
    "MASTERCARD/CARDHOLDER",
    "CARDHOLDER",
    "VALUED CUSTOMER",
    "PREFERRED CUSTOMER",
    "AMEX CARDMEMBER",
    "CARDMEMBER"
)

/**
 * Extracts RF link metadata, BER-TLV fields, Track 1/2 payloads, and bitfield decodings
 * into CardInfo without performing NFC I/O.
 */
internal object EmvFieldExtractor {

    fun extractRfLink(tag: Tag, iso: IsoDep): RfLinkInfo {
        val uidHex = tag.id?.let { HexUtils.toHex(it, ' ') } ?: "—"
        val techs = tag.techList.map { it.substringAfterLast('.') }
        val nfcA = NfcA.get(tag)
        val nfcB = NfcB.get(tag)
        val rfStandard = when {
            nfcA != null -> "ISO 14443-4 Type A"
            nfcB != null -> "ISO 14443-4 Type B"
            else -> "ISO-DEP"
        }
        return RfLinkInfo(
            uidHex = uidHex,
            techs = techs,
            rfStandard = rfStandard,
            atqaHex = nfcA?.atqa?.let { HexUtils.toHex(it, ' ') },
            sakHex = nfcA?.sak?.let { "0x${HexUtils.toHex(it.toByte())}" },
            protocolInfoHex = nfcB?.protocolInfo?.let { HexUtils.toHex(it, ' ') },
            appDataHex = nfcB?.applicationData?.let { HexUtils.toHex(it, ' ') },
            historicalBytes = EmvMetadataDecoder.formatBytePreview(iso.historicalBytes),
            hiLayerResponse = EmvMetadataDecoder.formatBytePreview(iso.hiLayerResponse),
            maxTransceiveBytes = iso.maxTransceiveLength,
            extendedLengthSupported = iso.isExtendedLengthApduSupported
        )
    }

    fun collectTags(source: String, nodes: List<Tlv>, info: CardInfo) {
        val seenTags = info.tlvs.mapTo(HashSet()) { it.tag.uppercase() }
        for (leaf in Tlv.flattenPrimitives(nodes)) {
            addLeafTag(source, leaf, info, seenTags)
        }
    }

    fun extractFieldsFromNodes(source: String, nodes: List<Tlv>, info: CardInfo) {
        if (info.issuerCodeTableIndex == null) {
            info.issuerCodeTableIndex = Tlv.find("9F11", nodes)?.let { EmvTagPreviewer.bytesToInt(it.value) }
        }
        extractIdentityAndDates(source, nodes, info)
        extractLocaleAndDol(nodes, info)
        extractCapabilities(nodes, info)
        extractPkiAndIac(nodes, info)
        extractTrackData(source, nodes, info)
    }
}

private fun addLeafTag(
    source: String,
    node: Tlv,
    info: CardInfo,
    seenTags: MutableSet<String>
) {
    val tagUpper = node.tag.uppercase()
    info.discoveredTags.add(
        DiscoveredTag(
            source = source,
            tag = tagUpper,
            description = EmvTagDictionary.name(tagUpper),
            decodedValue = EmvTagPreviewer.preview(tagUpper, node.value, info.issuerCodeTableIndex),
            rawHex = HexUtils.toHex(node.value),
            byteLength = node.value.size
        )
    )
    if (seenTags.add(tagUpper)) {
        info.tlvs.add(Tlv(tagUpper, node.value))
    }
}

private fun extractIdentityAndDates(source: String, nodes: List<Tlv>, info: CardInfo) {
    Tlv.find("5A", nodes)?.let {
        val pan = decodePan(it.value)
        info.pan = pan
        info.panSourceTag = "5A"
        info.panLength = pan.length
        info.luhnValid = EmvMetadataDecoder.luhnValid(pan)
    }
    if (info.expiry == null) {
        info.expiry = Tlv.find("5F24", nodes)?.let { HexUtils.toHex(it.value) }
    }
    if (info.effectiveDate == null) {
        info.effectiveDate = Tlv.find("5F25", nodes)?.let { HexUtils.toHex(it.value) }
    }
    if (info.panSequenceNumber == null) {
        info.panSequenceNumber = Tlv.find("5F34", nodes)?.let { HexUtils.toHex(it.value) }
    }

    Tlv.find("9F0B", nodes)?.let {
        updateCardholderName(
            info,
            EmvTextDecoder.decodeString(it.value, info.issuerCodeTableIndex),
            "9F0B ($source)"
        )
    }
    Tlv.find("5F20", nodes)?.let {
        updateCardholderName(
            info,
            EmvTextDecoder.decodeString(it.value, info.issuerCodeTableIndex),
            "5F20 ($source)"
        )
    }
    if (info.serviceCode == null) {
        Tlv.find("5F30", nodes)?.let { scNode ->
            val digits = HexUtils.toHex(scNode.value).filter { it.isDigit() }.takeLast(3)
            if (digits.length == 3) {
                info.serviceCode = digits
                info.serviceCodeDecoded = EmvMetadataDecoder.decodeServiceCode(digits)
            }
        }
    }
}

private fun extractLocaleAndDol(nodes: List<Tlv>, info: CardInfo) {
    if (info.issuerCountryCode == null) {
        Tlv.find("5F28", nodes)?.let {
            info.issuerCountryCode = EmvMetadataDecoder.decodeCountry(HexUtils.toHex(it.value))
        }
    }
    if (info.currencyCode == null) {
        Tlv.find("9F42", nodes)?.let {
            info.currencyCode = EmvMetadataDecoder.decodeCurrency(HexUtils.toHex(it.value))
        }
    }
    if (info.currencyExponent == null) {
        info.currencyExponent = Tlv.find("9F44", nodes)?.let { EmvTagPreviewer.bytesToInt(it.value) }
    }
    if (info.issuerUrl == null) {
        Tlv.find("5F50", nodes)?.let {
            info.issuerUrl = EmvTextDecoder.decodeString(it.value, info.issuerCodeTableIndex).ifEmpty { null }
        }
    }
    if (info.languagePref == null) {
        Tlv.find("5F2D", nodes)?.let {
            info.languagePref = EmvTextDecoder.decodeString(it.value, info.issuerCodeTableIndex)
        }
    }
    if (info.appVersion == null) {
        info.appVersion = Tlv.find("9F08", nodes)?.let { HexUtils.toHex(it.value) }
    }
    if (info.pdolItems.isEmpty()) {
        Tlv.find("9F38", nodes)?.let {
            info.pdolHex = HexUtils.toHex(it.value)
            info.pdolItems.addAll(EmvMetadataDecoder.decodeDol(it.value))
        }
    }
    if (info.cdol1Items.isEmpty()) {
        Tlv.find("8C", nodes)?.let { info.cdol1Items.addAll(EmvMetadataDecoder.decodeDol(it.value)) }
    }
    if (info.cdol2Items.isEmpty()) {
        Tlv.find("8D", nodes)?.let { info.cdol2Items.addAll(EmvMetadataDecoder.decodeDol(it.value)) }
    }
}

private fun extractCapabilities(nodes: List<Tlv>, info: CardInfo) {
    if (info.cvmRules.isEmpty()) {
        Tlv.find("8E", nodes)?.let { info.cvmRules.addAll(EmvBitfieldDecoder.decodeCvmList(it.value)) }
    }
    if (info.aucFlags.isEmpty()) {
        Tlv.find("9F07", nodes)?.let { info.aucFlags.addAll(EmvBitfieldDecoder.decodeAuc(it.value)) }
    }
    if (info.aipFlags.isEmpty()) {
        Tlv.find("82", nodes)?.let { info.aipFlags.addAll(EmvBitfieldDecoder.decodeAip(it.value)) }
    }
    extractCountersAndLimits(nodes, info)
    if (info.formFactor == null) {
        Tlv.find("9F6E", nodes)?.let { info.formFactor = EmvMetadataDecoder.decodeFormFactor(it.value) }
    }
    if (info.iadHex == null) info.iadHex = Tlv.find("9F10", nodes)?.let { HexUtils.toHex(it.value) }
    if (info.ctqHex == null) info.ctqHex = Tlv.find("9F6C", nodes)?.let { HexUtils.toHex(it.value) }
}

private fun extractCountersAndLimits(nodes: List<Tlv>, info: CardInfo) {
    if (info.atcCounter == null) {
        info.atcCounter = Tlv.find("9F36", nodes)?.let { EmvTagPreviewer.bytesToInt(it.value) }
    }
    if (info.pinTryCounter == null) {
        info.pinTryCounter = Tlv.find("9F17", nodes)?.let { EmvTagPreviewer.bytesToInt(it.value) }
    }
    if (info.lastOnlineAtc == null) {
        info.lastOnlineAtc = Tlv.find("9F13", nodes)?.let { EmvTagPreviewer.bytesToInt(it.value) }
    }
    if (info.lowerOfflineLimit == null) {
        info.lowerOfflineLimit = Tlv.find("9F14", nodes)?.let { EmvTagPreviewer.bytesToInt(it.value) }
    }
    if (info.upperOfflineLimit == null) {
        info.upperOfflineLimit = Tlv.find("9F23", nodes)?.let { EmvTagPreviewer.bytesToInt(it.value) }
    }
    if (info.offlineSpendingAmount == null) {
        Tlv.find("9F5D", nodes)?.let {
            info.offlineSpendingAmount = EmvTextDecoder.formatBcdAmount(HexUtils.toHex(it.value))
        }
    }
}

private fun extractPkiAndIac(nodes: List<Tlv>, info: CardInfo) {
    if (info.caPublicKeyIndex == null) {
        Tlv.find("8F", nodes)?.let { info.caPublicKeyIndex = "0x${HexUtils.toHex(it.value)}" }
    }
    if (info.issuerCertBytes == null) info.issuerCertBytes = Tlv.find("90", nodes)?.value?.size
    if (info.iccCertBytes == null) info.iccCertBytes = Tlv.find("9F46", nodes)?.value?.size
    if (info.ssadBytes == null) info.ssadBytes = Tlv.find("93", nodes)?.value?.size
    if (info.sdaTagList == null) {
        info.sdaTagList = Tlv.find("9F4A", nodes)?.let { HexUtils.toHex(it.value) }
    }
    if (info.issuerExponent == null) {
        Tlv.find("9F32", nodes)?.let { info.issuerExponent = "0x${HexUtils.toHex(it.value)}" }
    }
    if (info.iccExponent == null) {
        Tlv.find("9F47", nodes)?.let { info.iccExponent = "0x${HexUtils.toHex(it.value)}" }
    }
    if (info.iacDefault == null) info.iacDefault = Tlv.find("9F0D", nodes)?.let { HexUtils.toHex(it.value) }
    if (info.iacDenial == null) info.iacDenial = Tlv.find("9F0E", nodes)?.let { HexUtils.toHex(it.value) }
    if (info.iacOnline == null) info.iacOnline = Tlv.find("9F0F", nodes)?.let { HexUtils.toHex(it.value) }
    if (info.cplcSummary == null) {
        Tlv.find("9F7F", nodes)?.let { info.cplcSummary = EmvMetadataDecoder.decodeCplc(it.value) }
    }
}

private fun extractTrackData(source: String, nodes: List<Tlv>, info: CardInfo) {
    Tlv.find("56", nodes)?.let { track1 ->
        val t1Str = EmvTextDecoder.decodeString(track1.value, info.issuerCodeTableIndex)
        info.track1Ascii = t1Str
        val firstSep = t1Str.indexOf('^')
        val secondSep = if (firstSep >= 0) t1Str.indexOf('^', firstSep + 1) else -1
        if (secondSep > firstSep + 1) {
            updateCardholderName(info, t1Str.substring(firstSep + 1, secondSep).trim(), "56 ($source)")
        }
        if (secondSep >= 0 && secondSep + 5 <= t1Str.length && info.expiry == null) {
            val exp = t1Str.substring(secondSep + 1, secondSep + 5)
            if (exp.all { it.isDigit() }) info.expiry = exp
        }
        if (secondSep >= 0 && secondSep + 8 <= t1Str.length && info.serviceCode == null) {
            val sc = t1Str.substring(secondSep + 5, secondSep + 8)
            if (sc.all { it.isDigit() }) {
                info.serviceCode = sc
                info.serviceCodeDecoded = EmvMetadataDecoder.decodeServiceCode(sc)
            }
        }
    }
    Tlv.find("57", nodes)?.let { track2 ->
        val hex = HexUtils.toHex(track2.value).uppercase()
        if (info.track2Hex == null) info.track2Hex = hex
        val sep = hex.indexOf('D')
        if (sep > 0) applyTrack2Fields(source, hex, sep, info)
    }
}

private fun applyTrack2Fields(source: String, hex: String, sep: Int, info: CardInfo) {
    if (info.pan == null) {
        val pan = hex.substring(0, sep)
        info.pan = pan
        info.panSourceTag = "57 ($source)"
        info.panLength = pan.length
        info.luhnValid = EmvMetadataDecoder.luhnValid(pan)
    }
    if (info.expiry == null && sep + 5 <= hex.length) {
        info.expiry = hex.substring(sep + 1, sep + 5)
    }
    if (info.serviceCode == null && sep + 8 <= hex.length) {
        val sc = hex.substring(sep + 5, sep + 8)
        info.serviceCode = sc
        info.serviceCodeDecoded = EmvMetadataDecoder.decodeServiceCode(sc)
        if (info.decodedFields.none { it.tag == "5F30" }) {
            info.decodedFields.add(
                DecodedField(
                    tag = "5F30",
                    name = EmvTagDictionary.name("5F30"),
                    rawHex = sc,
                    lines = EmvBitfieldDecoder.decodeServiceCode(sc),
                    importance = Importance.KEY
                )
            )
        }
    }
}

private fun updateCardholderName(info: CardInfo, candidate: String, tag: String) {
    if (candidate.isBlank()) return
    val norm = candidate.trim().uppercase()
    val isPlaceholder = norm == "/" || norm in PLACEHOLDER_NAMES || norm.startsWith("CARDHOLDER/")
    if (info.name == null || (info.isNamePlaceholder && !isPlaceholder)) {
        info.name = candidate
        info.nameSourceTag = tag
        info.isNamePlaceholder = isPlaceholder
    }
}
