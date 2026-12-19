# EMV Contactless Reader (Android / Kotlin)

An Android app that reads the **open static data** from a contactless EMV card over
NFC and shows the raw APDU exchange — the same opening handshake a POS terminal uses.

Android port of the iOS reader in `../ios-nfc-reader`. Same scope, same security
boundary — but **no paid account and no provisioning profile needed.** The `NFC`
permission is free, so this runs on your own phone straight away.

Use it on **cards you own or are authorized to test.**

## What it does

1. `SELECT PPSE` (`2PAY.SYS.DDF01`) to discover the card's payment application.
2. `SELECT` the application by AID.
3. `READ RECORD` across the common SFI/record grid; extracts:
   - **PAN** (tag `5A`), **Expiry** (tag `5F24`), **Cardholder name** (tag `5F20`).
4. Displays the data (PAN masked) + a full APDU log.

## What it does NOT do — and why that matters

- **No CVV.** It is not on the chip and is never transmitted over NFC.
- **No cryptogram harvesting.** The reader stops at static data; it does not run
  `GPO -> GENERATE AC`. A cryptogram is a one-time value bound to one amount and ATC
  counter; the issuer rejects any replay, so capturing it is pointless.
- **Conclusion:** reading a card != being able to charge it. That gap is exactly why
  tokenization + cryptograms exist, and it's the strongest version of the
  "you can't forge a code without the key" argument. The cryptogram lifecycle
  (generate + verify + reject forgeries) lives in the issuer simulator, where you hold
  the keys legitimately.

## Build & run

Easiest path:
1. Open the `android-nfc-reader` folder in **Android Studio** (Giraffe or newer).
2. Let it sync Gradle (it downloads Gradle 8.6 per `gradle/wrapper`).
3. Enable **Developer options + USB debugging** on your phone, plug it in.
4. Select your device and press **Run** (Shift+F10).

No signing setup required for debug builds — Android signs debug APKs with an
auto-generated debug key.

Command line (the Gradle wrapper is committed, so this works right after clone):
```bash
cd android-nfc-reader
./gradlew test              # JVM unit tests
./gradlew detekt            # static analysis
./gradlew installDebug      # builds + installs on the connected phone
```

Requirements: an Android phone with NFC (your Moto X Play / G series qualify),
NFC turned on in Settings, Android 5.0+ (minSdk 21).

## Files

| File | Role |
|---|---|
| `MainActivity.kt` | NFC reader-mode lifecycle + UI updates |
| `EmvReader.kt` | ISO-DEP APDU flow (PPSE -> SELECT -> READ RECORD) + models |
| `Tlv.kt` | BER-TLV parser |
| `app/src/main/AndroidManifest.xml` | NFC permission + feature |
| `app/build.gradle.kts` | Module build config |

## Field decoders (expandable)

`decode/EmvBitfieldDecoder.kt` turns raw EMV hex into human-readable statements —
pure interpretation of data already read, no card interaction. It decodes AIP (82),
AUC (9F07), TVR/IAC (95 / 9F0D-0F), CVM List (8E), CTQ (9F6C), TTQ (9F66), IAD (9F10),
Service Code, and Form Factor. `decode/EmvTagDictionary.kt` names tags and marks each
KEY (shown up front) or DETAIL (folded).

`ui/ExpandableSection.kt` + `ui/DecodedFieldRenderer.kt` render them so low-value
tags stay collapsed — KEY fields show directly, DETAIL fields fold into a
"Technical fields (N)" section, and any field with many values folds on its own.

Wiring (feed each TLV you parsed into the decoder, then render into any container):

```kotlin
val decoded = parsedTlvs.mapNotNull { tlv ->
    EmvBitfieldDecoder.decode(tlv.tag, tlv.value)
}
DecodedFieldRenderer.render(myLinearLayoutContainer, decoded)
```

Unit tests: `./gradlew test` (JVM, no device) — see
`app/src/test/.../EmvBitfieldDecoderTest.kt`.

Change the `package io.github.gajjela521.emvreader...` line at the top of each file to match
your app's package if it differs.

## Interview talking points this demonstrates

- The EMV application-selection handshake (PPSE, AID, records).
- BER-TLV encoding and the standard EMV tag set.
- Android `NfcAdapter` reader mode and `IsoDep` APDU transceive.
- The security boundary: what contactless exposes vs. what's needed to transact.
