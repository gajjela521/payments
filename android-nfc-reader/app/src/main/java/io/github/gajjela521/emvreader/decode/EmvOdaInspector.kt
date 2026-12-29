package io.github.gajjela521.emvreader.decode

import io.github.gajjela521.emvreader.emv.CardInfo

/**
 * Structured summary of a card's Offline Data Authentication (ODA) tags and readiness.
 *
 * In EMV Book 2, the length of a certificate equals the *signing* key's modulus size:
 * - Tag 90 (Issuer Public Key Cert) is signed by the CA -> gives the CA key size.
 * - Tag 9F46 (ICC Public Key Cert) and Tag 93 (SSAD) are signed by the Issuer -> give the Issuer key size.
 */
data class OdaReport(
    val supportedModes: List<String>,
    val caKeyIndex: String?,
    val caKeyBitsFromIssuerCert: Int?,
    val issuerKeyBitsFromIccCert: Int?,
    val ssadBytes: Int?,
    val issuerExponent: String?,
    val iccExponent: String?,
    val sdaTagList: String?,
    val presentTags: List<String>,
    val missingTags: List<String>,
    val readinessSummary: String
)

/**
 * Inspects open static PKI metadata required for SDA / DDA / CDA offline verification.
 * Pure Kotlin (no Android imports).
 */
object EmvOdaInspector {

    fun inspect(info: CardInfo): OdaReport {
        val modes = detectModes(info.aipFlags)
        val present = mutableListOf<String>()
        val missing = mutableListOf<String>()

        checkTag(info.caPublicKeyIndex != null, "8F (CA PKI Index)", present, missing)
        checkTag(info.issuerCertBytes != null, "90 (Issuer Cert)", present, missing)
        checkTag(info.issuerExponent != null, "9F32 (Issuer Exp)", present, missing)

        if ("DDA" in modes || "CDA" in modes) {
            checkTag(info.iccCertBytes != null, "9F46 (ICC Cert)", present, missing)
            checkTag(info.iccExponent != null, "9F47 (ICC Exp)", present, missing)
        }
        if ("SDA" in modes) {
            checkTag(info.ssadBytes != null, "93 (SSAD)", present, missing)
            checkTag(info.sdaTagList != null, "9F4A (SDA Tag List)", present, missing)
        }

        val readiness = when {
            modes.isEmpty() -> "No offline authentication mode advertised in AIP (82)."
            missing.isEmpty() -> "All expected certificate tags for ${modes.joinToString("/")} are present."
            else -> "Incomplete for full ${modes.joinToString("/")}: missing ${missing.size} tag(s)."
        }

        return OdaReport(
            supportedModes = modes,
            caKeyIndex = info.caPublicKeyIndex,
            caKeyBitsFromIssuerCert = info.issuerCertBytes?.times(8),
            issuerKeyBitsFromIccCert = (info.iccCertBytes ?: info.ssadBytes)?.times(8),
            ssadBytes = info.ssadBytes,
            issuerExponent = info.issuerExponent,
            iccExponent = info.iccExponent,
            sdaTagList = info.sdaTagList,
            presentTags = present,
            missingTags = missing,
            readinessSummary = readiness
        )
    }

    private fun detectModes(aipFlags: List<String>): List<String> = buildList {
        // Match leading token so "CDA (combined DDA/AC generation)" is not misclassified as DDA.
        if (aipFlags.any { it.trim().startsWith("CDA", ignoreCase = true) }) add("CDA")
        if (aipFlags.any { it.trim().startsWith("DDA", ignoreCase = true) }) add("DDA")
        if (aipFlags.any { it.trim().startsWith("SDA", ignoreCase = true) }) add("SDA")
    }

    private fun checkTag(
        isPresent: Boolean,
        label: String,
        present: MutableList<String>,
        missing: MutableList<String>
    ) {
        if (isPresent) present.add(label) else missing.add(label)
    }
}
