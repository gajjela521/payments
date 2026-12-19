# payments

A payments-engineering workspace: reference material on how card payments work
end to end, plus working EMV contactless readers for Android and iOS. Built as a
learning and portfolio project for payments/backend engineering.

## Components

| Path | What it is | Stack |
|------|------------|-------|
| [`docs/`](docs/) | How card payments work — tap to settlement, and how to build networks, processors, wallets and rails | Markdown |
| [`android-nfc-reader/`](android-nfc-reader/) | EMV contactless reader: reads and decodes open card data over NFC | Kotlin, Android |
| [`ios-nfc-reader/`](ios-nfc-reader/) | EMV contactless reader for iOS | Swift, CoreNFC |

### Docs
- `docs/card-payment-end-to-end.md` — a single tap followed from phone to settlement, with the algorithms and standards at each step.
- `docs/payment-systems-from-scratch.md` — a research-level reference for building any part of the payments stack.

### Android reader
Reads the open static EMV data a card exposes (PAN, expiry, name), decodes the
bitfields (AIP, AUC, TVR/IAC, CVM list, CTQ/TTQ, service code) into plain English,
and shows a full APDU trace. Runs on any NFC phone with a free Apple-free toolchain.

```bash
cd android-nfc-reader
./gradlew test          # JVM unit tests
./gradlew detekt        # static analysis
./gradlew assembleDebug # build the APK
```

### iOS reader
Same reading flow in Swift/CoreNFC. Build with XcodeGen (`make open`). NFC on iOS
requires a paid Apple Developer account; a free-account build scheme is included.

## Scope boundary

Everything here reads and **interprets** the open data a payment card returns, on
cards you own or are authorized to test. It intentionally does not harvest
transaction cryptograms, emulate or relay real cards, or attempt to recover keys —
those are the fraud patterns, and they also don't work (a cryptogram is unforgeable
without the issuer's key). The interesting, legitimate depth is on the
verification/decoding side, which is what these tools demonstrate.

## Standards

Package namespace `io.github.gajjela521.*`. Kotlin on JVM 17, Swift 5.
Formatting via `.editorconfig`; Android static analysis via detekt; CI in
`.github/workflows/`. See [`CONTRIBUTING.md`](CONTRIBUTING.md).

## License

MIT — see [`LICENSE`](LICENSE).
