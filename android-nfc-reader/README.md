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

Command line (if you prefer, once Android Studio or a local Gradle has created the
wrapper):
```bash
cd android-nfc-reader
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

## Interview talking points this demonstrates

- The EMV application-selection handshake (PPSE, AID, records).
- BER-TLV encoding and the standard EMV tag set.
- Android `NfcAdapter` reader mode and `IsoDep` APDU transceive.
- The security boundary: what contactless exposes vs. what's needed to transact.
