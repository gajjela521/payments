package io.github.gajjela521.emvreader.emv

import io.github.gajjela521.emvreader.decode.DecodedField
import io.github.gajjela521.emvreader.decode.EmvBitfieldDecoder
import io.github.gajjela521.emvreader.decode.EmvTagDictionary
import io.github.gajjela521.emvreader.decode.Importance
import io.github.gajjela521.emvreader.util.HexUtils

/**
 * Synthetic demo card fixtures for testing the UI, decoders, TLV search, ODA inspector,
 * transaction log parser, and exports without a physical contactless card.
 */
object DemoCardProfiles {

    enum class Profile(val label: String) {
        VISA_CREDIT("Visa"),
        MASTERCARD_DEBIT("Mastercard"),
        AMEX_CONTACTLESS("Amex")
    }

    fun build(profile: Profile): Pair<CardInfo, EmvReader> = when (profile) {
        Profile.VISA_CREDIT -> buildVisaCredit()
        Profile.MASTERCARD_DEBIT -> buildMastercardDebit()
        Profile.AMEX_CONTACTLESS -> buildAmex()
    }

    private fun buildVisaCredit(): Pair<CardInfo, EmvReader> {
        val info = CardInfo(
            pan = "4000000000000002",
            expiry = "2912",
            effectiveDate = "2412",
            name = "DEMO/CARDHOLDER",
            nameSourceTag = "5F20 (AFL SFI 2 #1)",
            isNamePlaceholder = true,
            aid = "A0000000031010",
            allAids = mutableListOf("A0000000031010", "A0000000980840"),
            ppseApps = mutableListOf(
                PpseApp("A0000000031010", "VISA CREDIT", priority = 1, selected = true),
                PpseApp("A0000000980840", "US DEBIT", priority = 2, selected = false)
            ),
            appLabel = "VISA CREDIT",
            appPriority = "1",
            appVersion = "008C",
            panSourceTag = "5A",
            panLength = 16,
            luhnValid = true,
            panSequenceNumber = "00",
            serviceCode = "201",
            serviceCodeDecoded = "201 (International · Normal auth · No restrictions)",
            issuerCountryCode = "United States (840)",
            currencyCode = "USD (840)",
            languagePref = "en",
            pdolHex = "9F66049F02069F1A02",
            pdolItems = mutableListOf("9F66 (4B): Terminal Transaction Qualifiers", "9F1A (2B): Terminal Country Code"),
            cvmRules = mutableListOf("No CVM required", "Fail CVM processing"),
            aucFlags = EmvBitfieldDecoder.decodeAuc(HexUtils.fromHex("FF00")).toMutableList(),
            aipFlags = EmvBitfieldDecoder.decodeAip(HexUtils.fromHex("2000")).toMutableList(),
            aflSummary = mutableListOf("SFI 2 rec 1..2 (ODA:1)"),
            atcCounter = 42,
            pinTryCounter = 3,
            lastOnlineAtc = 40,
            formFactor = "Card (20700000)",
            caPublicKeyIndex = "0x07",
            issuerCertBytes = 144,
            iccCertBytes = 144,
            issuerExponent = "0x03",
            iccExponent = "0x03",
            txLogFormatHex = "9F02065F2A029A039C019F3602",
            txLogRecords = mutableListOf(
                "000000001250084026121800002A",
                "0000000048990840261215000029"
            ),
            ppseSw = "9000",
            aidSw = "9000",
            gpoSw = "9000",
            readDurationMs = 148L,
            records = mutableListOf("70105A0840000000000000025F2403291231")
        )
        populateVisaTags(info)
        return info to buildVisaReader()
    }

    private fun populateVisaTags(info: CardInfo) {
        info.discoveredTags.addAll(
            listOf(
                DiscoveredTag("FCI", "84", EmvTagDictionary.name("84"), "A0000000031010", "A0000000031010", 7),
                DiscoveredTag("FCI", "50", EmvTagDictionary.name("50"), "VISA CREDIT", "5649534120435245444954", 11),
                DiscoveredTag("GPO", "82", EmvTagDictionary.name("82"), info.aipFlags.joinToString(", "), "2000", 2),
                DiscoveredTag(
                    "SFI 2 #1", "5A", EmvTagDictionary.name("5A"), "4000 0000 0000 0002", "4000000000000002", 8
                ),
                DiscoveredTag("SFI 2 #1", "9F07", EmvTagDictionary.name("9F07"), "Domestic/Intl", "FF00", 2),
                DiscoveredTag("GET DATA", "9F36", EmvTagDictionary.name("9F36"), "42 (0x002A)", "002A", 2)
            )
        )
        info.decodedFields.addAll(buildDecoded(listOf("82" to "2000", "9F07" to "FF00")))
    }

    private fun buildVisaReader(): EmvReader = buildDemoReader(
        listOf(
            ApduEntry("SELECT PPSE", "00A404000E325041592E5359532E444446303100", "6F1A9000", "9000", true, 22),
            ApduEntry("SELECT AID", "00A4040007A000000003101000", "6F209000", "9000", true, 18),
            ApduEntry("GPO", "80A8000002830000", "770E820220009000", "9000", true, 34),
            ApduEntry("AFL SFI 2 #1", "00B2011400", "70109000", "9000", true, 19),
            ApduEntry("GET ATC (9F36)", "80CA9F3600", "9F3602002A9000", "9000", true, 14),
            ApduEntry(
                "GET LOG FORMAT (9F4F)",
                "80CA9F4F00",
                "9F4F0C9F02065F2A029A039C019F36029000",
                "9000",
                true,
                16
            )
        )
    )

    private fun buildMastercardDebit(): Pair<CardInfo, EmvReader> {
        val info = CardInfo(
            pan = "5105105105105100",
            expiry = "3006",
            name = "ALEX SAMPLE",
            nameSourceTag = "5F20 (AFL SFI 1 #1)",
            aid = "A0000000041010",
            allAids = mutableListOf("A0000000041010"),
            ppseApps = mutableListOf(PpseApp("A0000000041010", "DEBIT MASTERCARD", priority = 1, selected = true)),
            appLabel = "DEBIT MASTERCARD",
            panSourceTag = "5A",
            panLength = 16,
            luhnValid = true,
            serviceCode = "221",
            serviceCodeDecoded = "221 (International · Online auth · No restrictions)",
            issuerCountryCode = "United States (840)",
            currencyCode = "USD (840)",
            aipFlags = EmvBitfieldDecoder.decodeAip(HexUtils.fromHex("1980")).toMutableList(),
            aucFlags = EmvBitfieldDecoder.decodeAuc(HexUtils.fromHex("F800")).toMutableList(),
            cvmRules = mutableListOf("Online PIN", "Signature (paper)"),
            atcCounter = 108,
            pinTryCounter = 3,
            caPublicKeyIndex = "0x05",
            issuerCertBytes = 192,
            iccCertBytes = 192,
            issuerExponent = "0x03",
            iccExponent = "0x03",
            ppseSw = "9000",
            aidSw = "9000",
            gpoSw = "9000",
            readDurationMs = 112L,
            records = mutableListOf("70125A0851051051051051005F2403300630")
        )
        info.discoveredTags.addAll(
            listOf(
                DiscoveredTag("FCI", "84", EmvTagDictionary.name("84"), "A0000000041010", "A0000000041010", 7),
                DiscoveredTag("FCI", "50", EmvTagDictionary.name("50"), "DEBIT MASTERCARD", "4445424954", 5),
                DiscoveredTag("GPO", "82", EmvTagDictionary.name("82"), info.aipFlags.joinToString(", "), "1980", 2),
                DiscoveredTag(
                    "SFI 1 #1", "5A", EmvTagDictionary.name("5A"), "5105 1051 0510 5100", "5105105105105100", 8
                )
            )
        )
        info.decodedFields.addAll(buildDecoded(listOf("82" to "1980", "9F07" to "F800")))
        val reader = buildDemoReader(
            listOf(
                ApduEntry("SELECT PPSE", "00A404000E325041592E5359532E444446303100", "6F189000", "9000", true, 19),
                ApduEntry("SELECT AID", "00A4040007A000000004101000", "6F1C9000", "9000", true, 17),
                ApduEntry("GPO", "80A8000002830000", "80061980080102009000", "9000", true, 28),
                ApduEntry("AFL SFI 1 #1", "00B2010C00", "70129000", "9000", true, 22)
            )
        )
        return info to reader
    }

    private fun buildAmex(): Pair<CardInfo, EmvReader> {
        val info = CardInfo(
            pan = "378282246310005",
            expiry = "2808",
            name = "TAYLOR TEST",
            nameSourceTag = "5F20 (AFL SFI 1 #1)",
            aid = "A000000025010801",
            allAids = mutableListOf("A000000025010801"),
            ppseApps = mutableListOf(PpseApp("A000000025010801", "AMERICAN EXPRESS", priority = 1, selected = true)),
            appLabel = "AMERICAN EXPRESS",
            panSourceTag = "5A",
            panLength = 15,
            luhnValid = true,
            issuerCountryCode = "United States (840)",
            currencyCode = "USD (840)",
            aipFlags = EmvBitfieldDecoder.decodeAip(HexUtils.fromHex("4000")).toMutableList(),
            aucFlags = EmvBitfieldDecoder.decodeAuc(HexUtils.fromHex("FC00")).toMutableList(),
            caPublicKeyIndex = "0x02",
            issuerCertBytes = 128,
            issuerExponent = "0x03",
            ppseSw = "9000",
            aidSw = "9000",
            gpoSw = "9000",
            readDurationMs = 96L,
            records = mutableListOf("70105A08378282246310005F5F2403280831")
        )
        info.discoveredTags.addAll(
            listOf(
                DiscoveredTag("FCI", "84", EmvTagDictionary.name("84"), "A000000025010801", "A000000025010801", 8),
                DiscoveredTag("GPO", "82", EmvTagDictionary.name("82"), info.aipFlags.joinToString(", "), "4000", 2),
                DiscoveredTag(
                    "SFI 1 #1", "5A", EmvTagDictionary.name("5A"), "3782 8224 6310 005", "378282246310005F", 8
                )
            )
        )
        info.decodedFields.addAll(buildDecoded(listOf("82" to "4000", "9F07" to "FC00")))
        val reader = buildDemoReader(
            listOf(
                ApduEntry("SELECT PPSE", "00A404000E325041592E5359532E444446303100", "6F1A9000", "9000", true, 21),
                ApduEntry("SELECT AID", "00A4040008A00000002501080100", "6F1C9000", "9000", true, 24),
                ApduEntry("GPO", "80A8000002830000", "80064000080101009000", "9000", true, 31)
            )
        )
        return info to reader
    }

    private fun buildDecoded(pairs: List<Pair<String, String>>): List<DecodedField> =
        pairs.mapNotNull { (tag, hex) -> EmvBitfieldDecoder.decode(tag, HexUtils.fromHex(hex)) }.ifEmpty {
            listOf(DecodedField("82", EmvTagDictionary.name("82"), "00 00", listOf("Demo"), Importance.KEY))
        }

    private fun buildDemoReader(entries: List<ApduEntry>): EmvReader = EmvReader().apply {
        structuredLogs.addAll(entries)
        entries.forEach { e ->
            apduLog.add("-> ${e.commandHex}  [${e.label}]")
            apduLog.add("<- ${e.responseHex}")
        }
    }
}
