package io.github.gajjela521.emvreader.emv

import io.github.gajjela521.emvreader.decode.DecodedField
import io.github.gajjela521.emvreader.util.HexUtils

/**
 * Single APDU command/response exchange for display in the inspector.
 */
data class ApduEntry(
    val label: String,
    val commandHex: String,
    val responseHex: String,
    val sw: String?,
    val isSuccess: Boolean,
    val durationMs: Long = 0L,
    val errorMessage: String? = null
)

/**
 * A parsed primitive BER-TLV tag discovered during PPSE, SELECT AID, GPO, GET DATA, or READ RECORD.
 */
data class DiscoveredTag(
    val source: String,
    val tag: String,
    val description: String,
    val decodedValue: String,
    val rawHex: String,
    val byteLength: Int
)

/**
 * Application entry announced in the PPSE directory (tag 61 template) or fallback probe.
 */
data class PpseApp(
    val aid: String,
    val label: String? = null,
    val priority: Int? = null,
    val selected: Boolean = false
)

/**
 * Physical RF / ISO-DEP carrier metadata reported by Android's NFC stack (no APDUs required).
 */
data class RfLinkInfo(
    val uidHex: String,
    val techs: List<String>,
    val rfStandard: String,
    val atqaHex: String? = null,
    val sakHex: String? = null,
    val protocolInfoHex: String? = null,
    val appDataHex: String? = null,
    val historicalBytes: String? = null,
    val hiLayerResponse: String? = null,
    val maxTransceiveBytes: Int,
    val extendedLengthSupported: Boolean
)

/**
 * All data read from a contactless EMV card via ISO-DEP (ISO 7816 APDUs).
 */
data class CardInfo(
    var pan: String? = null,
    var expiry: String? = null,
    var effectiveDate: String? = null,
    var name: String? = null,
    var nameSourceTag: String? = null,
    var isNamePlaceholder: Boolean = false,
    var aid: String? = null,
    var allAids: MutableList<String> = mutableListOf(),
    var ppseApps: MutableList<PpseApp> = mutableListOf(),
    var appLabel: String? = null,
    var appPriority: String? = null,
    var appVersion: String? = null,
    var panSourceTag: String? = null,
    var panLength: Int? = null,
    var luhnValid: Boolean? = null,
    var panSequenceNumber: String? = null,
    var serviceCode: String? = null,
    var serviceCodeDecoded: String? = null,
    var track2Hex: String? = null,
    var track1Ascii: String? = null,
    var issuerCountryCode: String? = null,
    var currencyCode: String? = null,
    var currencyExponent: Int? = null,
    var issuerCodeTableIndex: Int? = null,
    var issuerUrl: String? = null,
    var languagePref: String? = null,
    var pdolHex: String? = null,
    var pdolItems: MutableList<String> = mutableListOf(),
    var cdol1Items: MutableList<String> = mutableListOf(),
    var cdol2Items: MutableList<String> = mutableListOf(),
    var cvmRules: MutableList<String> = mutableListOf(),
    var aucFlags: MutableList<String> = mutableListOf(),
    var aipFlags: MutableList<String> = mutableListOf(),
    var aflSummary: MutableList<String> = mutableListOf(),
    var atcCounter: Int? = null,
    var pinTryCounter: Int? = null,
    var lastOnlineAtc: Int? = null,
    var lowerOfflineLimit: Int? = null,
    var upperOfflineLimit: Int? = null,
    var offlineSpendingAmount: String? = null,
    var formFactor: String? = null,
    var iadHex: String? = null,
    var ctqHex: String? = null,
    var txLogFormatHex: String? = null,
    var txLogRecords: MutableList<String> = mutableListOf(),
    var caPublicKeyIndex: String? = null,
    var issuerCertBytes: Int? = null,
    var iccCertBytes: Int? = null,
    var ssadBytes: Int? = null,
    var sdaTagList: String? = null,
    var issuerExponent: String? = null,
    var iccExponent: String? = null,
    var iacDefault: String? = null,
    var iacDenial: String? = null,
    var iacOnline: String? = null,
    var cplcSummary: String? = null,
    var rfLink: RfLinkInfo? = null,
    var ppseSw: String? = null,
    var aidSw: String? = null,
    var gpoSw: String? = null,
    var interrupted: Boolean = false,
    var readDurationMs: Long = 0L,
    val records: MutableList<String> = mutableListOf(),
    val discoveredTags: MutableList<DiscoveredTag> = mutableListOf(),
    val tlvTrees: MutableList<Pair<String, List<Tlv>>> = mutableListOf(),
    val tlvs: MutableList<Tlv> = mutableListOf(),
    val decodedFields: MutableList<DecodedField> = mutableListOf()
) {
    fun maskedPan(): String? = pan?.let(HexUtils::maskPan)

    fun groupedMaskedPan(): String? = pan?.let { HexUtils.maskPan(it).chunked(4).joinToString(" ") }

    fun groupedFullPan(): String? = pan?.chunked(4)?.joinToString(" ")

    fun binPrefix(): String? {
        val p = pan ?: return null
        return if (p.length >= 6) p.take(6) else null
    }

    fun formattedExpiry(): String? {
        val e = expiry ?: return null
        if (e.length < 4) return e
        return "${e.substring(2, 4)}/${e.substring(0, 2)}"
    }

    fun formattedEffectiveDate(): String? {
        val d = effectiveDate ?: return null
        if (d.length < 4) return d
        return "${d.substring(2, 4)}/${d.substring(0, 2)}"
    }

    fun formattedDisplayName(): String? {
        val raw = name?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val slash = raw.indexOf('/')
        return if (slash in 1 until raw.length - 1 && !isNamePlaceholder) {
            val last = raw.substring(0, slash).trim()
            val first = raw.substring(slash + 1).trim()
            "$first $last"
        } else {
            raw
        }
    }

    fun display(): String = buildString {
        appendLine("Application : ${appLabel ?: aid ?: "—"}")
        appendLine("PAN         : ${groupedFullPan() ?: "not exposed"}")
        appendLine("Expiry      : ${formattedExpiry() ?: "not exposed"}")
        appendLine("Name        : ${formattedDisplayName() ?: "not exposed"}")
        appendLine()
        appendLine("CVV: never transmitted over NFC")
    }
}

/** PAN (tag 5A) is packed BCD, right-padded with 'F'. */
fun decodePan(data: ByteArray): String =
    HexUtils.toHex(data).replace("F", "").replace("f", "")
