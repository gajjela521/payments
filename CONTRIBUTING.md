# Contributing

## Project layout

| Path | What it is |
|------|------------|
| `docs/` | Payments architecture references (how cards, networks, settlement work) |
| `android-nfc-reader/` | Kotlin EMV contactless reader (Android) |
| `ios-nfc-reader/` | Swift EMV contactless reader (iOS, CoreNFC) |

## Standards

- **Language levels:** Kotlin (JVM 17), Swift 5. Java 17 toolchain.
- **Formatting:** `.editorconfig` governs indentation and line length (120 cols).
- **Static analysis (Android):** `./gradlew detekt` with `config/detekt/detekt.yml`.
- **Tests (Android):** `./gradlew test` (JVM unit tests, no device).
- **Commits:** imperative mood, scoped subject, body explaining the why.

## Scope boundary (important)

This repository reads and interprets the **open, static** data a payment card
exposes, on cards you own or are authorized to test. It intentionally does **not**
harvest transaction cryptograms, emulate/relay real cards, or attempt to recover
keys. Contributions that cross that boundary will not be accepted.

## Before a PR

1. `./gradlew test detekt` passes for Android changes.
2. New logic has unit tests where it is framework-agnostic.
3. No secrets, no real cardholder data, in code or fixtures.
