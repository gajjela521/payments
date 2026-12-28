package io.github.gajjela521.emvreader

import io.github.gajjela521.emvreader.ai.EmvPromptBuilder
import io.github.gajjela521.emvreader.ai.ExplanationPreset
import io.github.gajjela521.emvreader.decode.CardSessionSnapshot
import io.github.gajjela521.emvreader.decode.SecurityAuditReport
import io.github.gajjela521.emvreader.emv.ApduEntry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmvPromptBuilderTest {

    @Test fun excludes_sensitive_identifiers_and_raw_command_hex() {
        val rawPan = "4111 2222 3333 4444"
        val rawTrack2 = "4111222233334444D291220100000000"
        val rawApduCmd = "00A404000EA000000003101000"
        val snapshot = CardSessionSnapshot(
            id = 1,
            timestampMs = 0L,
            label = "VISA CREDIT",
            fullPan = rawPan,
            maskedPan = "•••• •••• •••• 4444",
            expiry = "12/29",
            displayName = "JANE DOE",
            isNamePlaceholder = false,
            aid = "A0000000031010",
            panSourceTag = "5A",
            serviceCodeDecoded = "201 - International",
            issuerCountryCode = "US (840)",
            currencyCode = "USD (840)",
            rfLink = null,
            ppseApps = emptyList(),
            pdolItems = listOf("9F66 (4B)"),
            cvmRules = listOf("No CVM required"),
            aucFlags = listOf("Valid for domestic goods"),
            aipFlags = listOf("DDA supported"),
            aflSummary = emptyList(),
            atcCounter = 12,
            pinTryCounter = 3,
            lastOnlineAtc = null,
            formFactor = "Card",
            iadHex = null,
            ctqHex = null,
            track2Hex = rawTrack2,
            caPublicKeyIndex = "0x07",
            issuerCertBytes = 144,
            iccCertBytes = null,
            ssadBytes = null,
            issuerExponent = null,
            iccExponent = null,
            iacDefault = null,
            iacDenial = null,
            iacOnline = null,
            readDurationMs = 120L,
            recordsCount = 2,
            apdus = listOf(ApduEntry("SELECT AID", rawApduCmd, "9000", "9000", true, durationMs = 18L)),
            discoveredTags = emptyList(),
            tlvTrees = emptyList(),
            audit = SecurityAuditReport(
                privacyScore = 78,
                postureLabel = "Balanced",
                authArchitecture = "DDA",
                caAuthority = "Visa",
                findings = listOf("OK" to "No Track 1 exposed")
            )
        )

        val prompt = EmvPromptBuilder.buildUserPrompt(snapshot, ExplanationPreset.PRIVACY_AUDIT.instruction)
        assertFalse(prompt.contains(rawPan))
        assertFalse(prompt.contains("4111222233334444"))
        assertFalse(prompt.contains(rawTrack2))
        assertFalse(prompt.contains(rawApduCmd))
        assertFalse(prompt.contains("JANE DOE"))

        assertTrue(prompt.contains("•••• •••• •••• 4444"))
        assertTrue(prompt.contains("A0000000031010"))
        assertTrue(prompt.contains("DDA supported"))
        assertTrue(prompt.contains("78/100 (Balanced)"))
        assertTrue(prompt.contains("SELECT AID: SW=9000 (18 ms)"))
    }

    @Test fun supports_general_question_without_snapshot() {
        val prompt = EmvPromptBuilder.buildUserPrompt(null, "What does AIP tag 82 indicate?")
        assertTrue(prompt.contains("What does AIP tag 82 indicate?"))
    }
}
