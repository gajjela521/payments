# EMV Contactless Reader (iOS / CoreNFC)

A production-structured iOS app that reads the **open static data** from a contactless
EMV card using Apple's CoreNFC, and shows the raw APDU exchange so you can see exactly
what a point-of-sale terminal does in its opening handshake.

Use it on **cards you own or authorized test cards.** It is a learning/diagnostic tool,
not a payment-capture tool — and the UI makes clear why it couldn't be one.

## What it does

1. `SELECT PPSE` (`2PAY.SYS.DDF01`) to discover the card's payment application.
2. `SELECT` the application by its AID.
3. `READ RECORD` across the common SFI/record grid and extract:
   - **PAN** (tag `5A`)
   - **Expiry** (tag `5F24`)
   - **Cardholder name** (tag `5F20`, usually absent on modern cards)
4. Displays the data (PAN masked) plus a full APDU log.

## What it deliberately does NOT do — and why that matters

This is the part worth understanding for interviews:

- **No CVV.** The CVV2 printed on the card is *not* stored on the chip and is never
  transmitted over NFC. You cannot read it.
- **No reusable cryptogram.** The app stops at static data. It does not run
  `GET PROCESSING OPTIONS` → `GENERATE AC` to pull a transaction cryptogram. Even if it
  did, that cryptogram is a **one-time value** bound to one amount and one ATC counter;
  the issuer rejects any replay. It is worthless to capture.
- **Conclusion:** reading a card ≠ being able to charge it. PAN + expiry alone are
  insufficient on card-present rails (which require a valid cryptogram) and on
  compliant card-not-present flows (which require CVV2 and/or 3DS). This is exactly why
  tokenization + cryptograms exist, and it's the strongest version of the "you can't
  forge a code without the key" argument.

The transaction-cryptogram path is modeled on the **issuer side** in the Java simulator
(`/simulator`), where you hold both keys legitimately and can demonstrate the full
verify-and-reject logic.

## Build & run (works right after clone)

This uses [XcodeGen](https://github.com/yonaskolb/XcodeGen) so the `.xcodeproj` is
generated from `project.yml` — no fragile checked-in project file, no manual wiring.

```bash
brew install xcodegen        # one time
cd ios-nfc-reader
make open                    # == xcodegen generate && open EMVReader.xcodeproj
```

Then in Xcode:
1. Select your development team under **Signing & Capabilities** (automatic signing).
   The NFC capability, entitlements and Info.plist are already generated from
   `project.yml`.
2. **Run on a physical iPhone** (iPhone 7 or newer). The Simulator has no NFC radio.

That's it. The AID allow-list, `NFCReaderUsageDescription`, bundle id and deployment
target all live in `project.yml` as the single source of truth.

### Two schemes (free vs. paid Apple account)

NFC is a **paid Apple Developer Program ($99/yr)** entitlement — a free personal
Apple ID cannot sign an app that uses it. So there are two schemes:

| Scheme | Apple account | What it does |
|---|---|---|
| **EMVReader** | Free personal Apple ID works | Builds, installs, shows the full UI/architecture. The scan button reports that NFC needs a paid account. Use this to run and demo the code today. |
| **EMVReaderNFC** | Requires paid Developer Program | Same code + the ISO7816 entitlement. Actually reads cards. |

Pick the scheme in the toolbar (left of the device selector). On a free account,
use **EMVReader**. After you enroll, switch to **EMVReaderNFC**, add the
*Near Field Communication Tag Reading* capability if prompted, and it reads cards for
real — no code changes.


## Files

| File | Role |
|---|---|
| `EMVReaderApp.swift` | App entry point |
| `ContentView.swift` | SwiftUI UI + APDU log viewer |
| `NFCEMVReader.swift` | CoreNFC session, APDU flow (PPSE → SELECT → READ RECORD) |
| `TLV.swift` | BER-TLV parser |
| `EMVModels.swift` | Data model + hex/BCD helpers |
| `project.yml` | XcodeGen spec — generates the Xcode project |
| `Makefile` | `make open` to generate + open |

## Interview talking points this demonstrates

- The EMV application-selection handshake (PPSE, AID, AFL/records).
- BER-TLV encoding and the standard EMV tag set.
- CoreNFC's `NFCTagReaderSession` and ISO7816 APDU exchange on iOS.
- The security boundary: what contactless exposes vs. what's needed to transact, and
  why that gap is by design.
