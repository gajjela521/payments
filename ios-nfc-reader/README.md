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

## Setup in Xcode

1. New iOS App (SwiftUI) target, then add the four files in `EMVReader/`.
2. **Signing & Capabilities → + Near Field Communication Tag Reading.**
3. `Info.plist`: add
   - `NFCReaderUsageDescription` = "Reads EMV card data for diagnostics."
4. Entitlements (`.entitlements`): add the ISO7816 AIDs you want to allow, e.g.
   ```xml
   <key>com.apple.developer.nfc.readersession.iso7816.select-identifiers</key>
   <array>
     <string>325041592E5359532E4444463031</string> <!-- 2PAY.SYS.DDF01 (PPSE) -->
     <string>A0000000031010</string> <!-- Visa -->
     <string>A0000000041010</string> <!-- Mastercard -->
     <string>A0000000250000</string> <!-- Amex -->
   </array>
   ```
5. **Run on a physical iPhone** (iPhone 7 or newer). The Simulator has no NFC radio.

## Files

| File | Role |
|---|---|
| `EMVReaderApp.swift` | App entry point |
| `ContentView.swift` | SwiftUI UI + APDU log viewer |
| `NFCEMVReader.swift` | CoreNFC session, APDU flow (PPSE → SELECT → READ RECORD) |
| `TLV.swift` | BER-TLV parser |
| `EMVModels.swift` | Data model + hex/BCD helpers |

## Interview talking points this demonstrates

- The EMV application-selection handshake (PPSE, AID, AFL/records).
- BER-TLV encoding and the standard EMV tag set.
- CoreNFC's `NFCTagReaderSession` and ISO7816 APDU exchange on iOS.
- The security boundary: what contactless exposes vs. what's needed to transact, and
  why that gap is by design.
