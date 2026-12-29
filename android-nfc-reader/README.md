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

## Fob Inspector

The app opens on a choice of **Card Reader** or **Fob Inspector**. Choose Fob Inspector and tap an access fob or card to see:

- its chip family (MIFARE Classic, DESFire EV0-EV3, Plus, Ultralight, NTAG, ISO 15693, FeliCa)
  and how certain the identification is;
- a chip-strength rating with the reason, plus ID type, maker, and memory size where available;
- whether you have saved it before. Exports: one report as JSON, or the saved list as CSV.

It uses only public discovery data and the unauthenticated `GET_VERSION` command. It never
tries keys, reads protected memory, writes, copies, or emulates a fob. IDs are masked by
default; saved fobs are matched by a keyed hash, and full IDs are never stored or exported.

Limits: phones cannot read 125 kHz fobs, and the rating describes the chip, not how the lock
is configured.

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

## Architecture

Layered, single-responsibility modules under `io.github.gajjela521.emvreader`:

| Package | Responsibility |
|---------|----------------|
| `util` | Reusable helpers: `HexUtils` (overloaded `toHex`, `fromHex`, `maskPan`), `Apdu` (command builder + status-word parsing) |
| `emv` | `EmvReader` (serial APDU read), `Tlv` (BER-TLV parse + flatten), `EmvDecodingService` (concurrent field decode) |
| `decode` | `EmvBitfieldDecoder` (AIP, AUC, TVR/IAC, CVM, CTQ/TTQ, service code) + `EmvTagDictionary` |
| `fob` | Access-fob identification, private inventory, and exports |
| `ui` | `ExpandableSection`, `DecodedFieldRenderer` |

### Concurrency model

- **Card I/O is serial by protocol.** ISO 7816 allows one command to one card at a
  time, so `EmvReader` reads sequentially — parallelising it would corrupt the
  exchange.
- **Decoding is parallel.** `EmvDecodingService` fans field decoding out across
  `Dispatchers.Default` (CPU-bound, independent per field) and joins the results.
- **UI stays responsive.** The read runs on `Dispatchers.IO` via `lifecycleScope`;
  results post back to the main thread.

### Testing & quality

```bash
./gradlew test     # JVM unit tests: HexUtils, Apdu, decoder, decoding service
./gradlew detekt   # static analysis
```

Dependencies are pinned in `gradle/libs.versions.toml`; CI runs all of the above.

## Interview talking points this demonstrates

- The EMV application-selection handshake (PPSE, AID, records).
- BER-TLV encoding and the standard EMV tag set.
- Android `NfcAdapter` reader mode and `IsoDep` APDU transceive.
- The security boundary: what contactless exposes vs. what's needed to transact.
