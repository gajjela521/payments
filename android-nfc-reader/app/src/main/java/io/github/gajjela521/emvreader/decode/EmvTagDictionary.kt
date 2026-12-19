package io.github.gajjela521.emvreader.decode

/**
 * Names for common EMV tags and whether each is a "key" field (shown up front)
 * or a "detail" field (folded into an expandable section so the page isn't a
 * wall of low-value tokens).
 */
object EmvTagDictionary {

    private val NAMES: Map<String, String> = mapOf(
        "4F" to "Application Identifier (AID)",
        "50" to "Application Label",
        "56" to "Track 1 Equivalent Data",
        "57" to "Track 2 Equivalent Data",
        "5A" to "Application PAN",
        "5F20" to "Cardholder Name",
        "5F24" to "Application Expiry Date",
        "5F25" to "Application Effective Date",
        "5F28" to "Issuer Country Code",
        "5F2D" to "Language Preference",
        "5F30" to "Service Code",
        "5F34" to "PAN Sequence Number",
        "5F50" to "Issuer URL",
        "61" to "Application Template",
        "6F" to "FCI Template",
        "70" to "EMV Proprietary Template",
        "77" to "Response Message Template Format 2",
        "80" to "Response Message Template Format 1",
        "82" to "Application Interchange Profile (AIP)",
        "84" to "Dedicated File Name",
        "87" to "Application Priority Indicator",
        "8C" to "CDOL1",
        "8D" to "CDOL2",
        "8E" to "CVM List",
        "8F" to "Certification Authority Public Key Index",
        "90" to "Issuer Public Key Certificate",
        "92" to "Issuer Public Key Remainder",
        "93" to "Signed Static Application Data",
        "94" to "Application File Locator (AFL)",
        "95" to "Terminal Verification Results (TVR)",
        "9A" to "Transaction Date",
        "9C" to "Transaction Type",
        "9F02" to "Amount, Authorised",
        "9F03" to "Amount, Other",
        "9F07" to "Application Usage Control (AUC)",
        "9F08" to "Application Version Number",
        "9F0B" to "Cardholder Name Extended",
        "9F0D" to "Issuer Action Code — Default",
        "9F0E" to "Issuer Action Code — Denial",
        "9F0F" to "Issuer Action Code — Online",
        "9F10" to "Issuer Application Data (IAD)",
        "9F11" to "Issuer Code Table Index",
        "9F12" to "Application Preferred Name",
        "9F13" to "Last Online ATC",
        "9F17" to "PIN Try Counter",
        "9F1A" to "Terminal Country Code",
        "9F1C" to "Terminal Identification",
        "9F1F" to "Track 1 Discretionary Data",
        "9F20" to "Track 2 Discretionary Data",
        "9F26" to "Application Cryptogram",
        "9F27" to "Cryptogram Information Data",
        "9F32" to "Issuer Public Key Exponent",
        "9F35" to "Terminal Type",
        "9F36" to "Application Transaction Counter (ATC)",
        "9F37" to "Unpredictable Number",
        "9F38" to "PDOL",
        "9F42" to "Application Currency Code",
        "9F44" to "Application Currency Exponent",
        "9F46" to "ICC Public Key Certificate",
        "9F47" to "ICC Public Key Exponent",
        "9F48" to "ICC Public Key Remainder",
        "9F4A" to "Static Data Authentication Tag List",
        "9F4D" to "Log Entry",
        "9F4E" to "Merchant Name and Location",
        "9F4F" to "Log Format",
        "9F5D" to "Available Offline Spending Amount",
        "9F66" to "Terminal Transaction Qualifiers (TTQ)",
        "9F6C" to "Card Transaction Qualifiers (CTQ)",
        "9F6E" to "Form Factor Indicator",
        "9F7F" to "Card Production Life Cycle (CPLC)",
        "A5" to "FCI Proprietary Template",
        "BF0C" to "FCI Issuer Discretionary Data"
    )

    // Human-meaningful fields a person actually wants to see first.
    private val KEY_TAGS: Set<String> = setOf(
        "5A", "57", "5F24", "5F25", "5F20", "9F0B", "5F34",
        "5F28", "9F42", "50", "9F12", "5F30", "9F36"
    )

    fun name(tag: String): String =
        NAMES[tag.uppercase()] ?: "Tag ${tag.uppercase()}"

    fun importance(tag: String): Importance =
        if (tag.uppercase() in KEY_TAGS) Importance.KEY else Importance.DETAIL
}
