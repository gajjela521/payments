# Payment Systems From Scratch — A Research-Level Reference

**Goal of this document:** give you enough of the real architecture, standards,
algorithms and economics that you could reason about building any part of the payments
world — a card **network** (Visa/Mastercard), an **issuer** or **acquirer processor**,
a **payment gateway/aggregator** (Razorpay/Stripe), a **wallet / super-app**
(Apple Pay/Alipay/GPay), or a domestic **real-time rail** (UPI/FedNow/Pix).

It is organized so you can read top to bottom once, then use it as a map.

> Framing on security: cryptographic machinery is described the way a builder needs
> it — how keys are managed, how messages are authenticated, how the system verifies
> itself and resists fraud. That is the knowledge needed to *build* these systems.
> It is not a guide to defeating them.

---

# PART I — FOUNDATIONS

## 1. The money-movement taxonomy

All of payments is one of three primitives:

- **Pull** — the payee reaches into the payer's account (card payments, ACH debit,
  UPI collect). Needs strong authorization + dispute rights because the payer isn't
  the initiator.
- **Push** — the payer sends money out (bank transfer, ACH credit, UPI pay, FedNow,
  Pix). Safer, harder to reverse.
- **Stored value** — money pre-loaded into a wallet/ledger you control (Alipay
  balance, transit cards, gift cards). You become a mini-bank with float.

Every product below is a combination of these over some rail with some risk model.

## 2. The four-party model (and its cousins)

**Four-party (open loop)** — Visa, Mastercard, RuPay, most of the world:
`cardholder → merchant → acquirer → network → issuer`. The network is a switch + rule
book; it doesn't hold accounts.

**Three-party (closed loop)** — Amex (traditionally), Discover, Alipay internal:
the network *is* the issuer and acquirer. Fewer parties, more control, harder to scale
merchant acceptance.

**Decoupled / overlay** — Apple Pay, Google Pay, PayPal, Razorpay: they ride on top of
existing rails rather than being a rail. A wallet tokenizes cards; a gateway
orchestrates many rails. Understanding "am I a rail or an overlay?" tells you your
regulatory and economic position.

## 3. Account & card number anatomy

- **PAN** (Primary Account Number): 12–19 digits.
  - **IIN/BIN** — first 6–8 digits identify the network + issuer; routing is based on
    this.
  - Middle digits — account identifier.
  - Last digit — **Luhn** checksum (mod-10). Cheap client-side validity check; not
    security.
- **PSN** (PAN Sequence Number) — distinguishes multiple cards on one account.
- **Expiry, service code, CVV1/CVV2/iCVV** — the magstripe/chip/online card-present vs
  card-not-present verification values, each scoped to a channel.
- **Token (DPAN)** — a PAN-shaped surrogate with its own BIN ranges, bound to a device
  or merchant, with **domain controls** (where/how it may be used).

## 4. The standards map (memorize this)

| Layer | Standard |
|---|---|
| Contactless RF | ISO/IEC 14443 (+ ISO/IEC 18092 NFC) |
| Chip application | EMV (EMVCo Books 1–4) + network kernels |
| QR payments | EMVCo QR (merchant-presented / consumer-presented) |
| Auth message (cards) | ISO 8583 (legacy, dominant) → ISO 20022 (migration) |
| Tokenization | EMVCo Payment Tokenisation Framework |
| 3-D Secure (CNP auth) | EMV 3DS (3DS2) |
| Key management / HSM API | PCI PIN, PCI P2PE, X9 TR-31 key blocks |
| Card data security | PCI DSS (merchants/processors), PCI PTS (devices) |
| Bank messaging | ISO 20022, SWIFT MT (cross-border) |
| US batch rail | Nacha (ACH) |
| US instant rails | TCH RTP, FedNow (both ISO 20022) |
| India | UPI (NPCI), IMPS, RuPay |
| EU | SEPA (SCT, SDD), PSD2/SCA |

---

# PART II — THE CARD TRANSACTION, IN FULL

## 5. Provisioning a token (what Apple Pay does once)

1. User enters FPAN into the wallet.
2. Wallet → **Token Requestor** → network **Token Service Provider (TSP)**
   (Mastercard **MDES**, Visa **VTS**).
3. Issuer authorizes provisioning via an **ID&V** ("identification & verification")
   step — green path (auto), yellow path (OTP/app approval), red path (declined).
4. TSP mints a **DPAN**, sets **domain controls**, and provisions **keys** into the
   device **Secure Element** (SE) or, for host-based flows, uses **HCE** with
   cloud-stored limited-use keys.
5. The SE now holds a device key; the real PAN is not stored on the phone.

**Design lesson for a wallet builder:** the token vault + domain controls + ID&V
routing *is* the product. Everything else is UX.

## 6. EMV at the terminal (the tap, in detail)

The EMV contactless flow, step by step:

1. **PPSE / SELECT** — terminal picks the payment application (AID).
2. **GPO (Get Processing Options)** — card returns the **AIP** (Application Interchange
   Profile: which authentication methods it supports) and the **AFL** (where to read
   records).
3. **Read Records** — terminal reads card data, certificates (for offline auth), CVM
   list.
4. **Offline Data Authentication** — one of:
   - **SDA** (static signature — legacy, cloneable),
   - **DDA** (dynamic signature with the card's RSA/ECC key),
   - **CDA** (combined DDA + cryptogram — strongest; signature covers the transaction).
5. **Cardholder Verification (CVM)** — none / signature / online PIN / offline PIN /
   **CDCVM** (consumer device CVM = Face ID/passcode on a phone).
6. **Terminal Risk Management** — floor limits, random selection for online, velocity.
7. **Generate AC (Application Cryptogram)** — the card returns one of:
   - **ARQC** — "go online to the issuer" (the normal tap),
   - **TC** — approved offline,
   - **AAC** — declined.
   The cryptogram is a MAC over amount, currency, the terminal **Unpredictable
   Number**, the **ATC** counter, and terminal/card risk data.
8. Terminal builds the **ISO 8583** authorization with the EMV data in **DE55**.

**Key EMV data objects to know:** AIP, AFL, ATC, TVR (Terminal Verification Results),
TSI, CVR/IAD (Issuer Application Data), CID (cryptogram type), UN (unpredictable
number), CTQ (card transaction qualifiers, contactless).

## 7. The authorization switch

The network's core is a **switch**: a stateless, horizontally-scaled router that
parses ISO 8583, detokenizes via the vault, applies scheme rules, enforces SLAs, and
forwards to the issuer.

Properties a real switch must have:
- **Active-active, multi-region**, no single point of failure.
- **Sub-second** end to end; per-hop budgets measured in milliseconds.
- **Stand-In Processing (STIP):** approve/decline on the issuer's behalf using
  issuer-supplied limits when the issuer is unreachable.
- **Store-and-forward** for clearing records.
- **Deterministic routing** by BIN + scheme + token domain.
- **Idempotency** keyed on the transaction's STAN/RRN so retries never double-post.

## 8. Issuer authorization logic

On receiving an auth request the issuer:
1. Detokenizes (or the network did) and finds the account.
2. **Derives the card key** (UDK) from an **Issuer Master Key** + PAN + PSN inside an
   **HSM** (§10).
3. **Recomputes the ARQC** and compares to the one received.
4. Checks the **ATC** is strictly increasing (anti-replay) and within a window.
5. Checks **open-to-buy** (balance/credit limit, holds).
6. Runs **real-time risk**: velocity counters, geo/BIN-country mismatch, merchant
   category, device/token signals, ML fraud score.
7. Applies **SCA/3DS** results if card-not-present.
8. Returns **DE39** response (00 approve; 05 do-not-honor; 51 insufficient funds; 14
   invalid card; 54 expired; 59 suspected fraud; 91 issuer unavailable; …), optionally
   with an **ARPC** so the card can confirm the genuine issuer answered.

## 9. ISO 8583 vs ISO 20022

- **ISO 8583** — bitmap + data elements; compact, fast, battle-tested; what cards run
  on today. Message type indicators: `0100` auth request, `0110` response, `0200`
  financial, `0400` reversal, `0800` network mgmt.
- **ISO 20022** — XML/structured, richer data (remittance info, structured parties);
  used by RTP, FedNow, SEPA, and the networks' long migration. More data per message,
  heavier, future-proof.

A new network today would design for ISO 20022 internally and bridge to ISO 8583 for
legacy acceptance.

---

# PART III — CRYPTOGRAPHY & KEY MANAGEMENT

## 10. HSMs and the key hierarchy

Everything cryptographic in payments happens inside **Hardware Security Modules** —
tamper-responsive devices that perform key operations so raw keys never appear in
application memory.

Key types you must know:
- **LMK** (Local Master Key) — the HSM's root; encrypts all other keys at rest.
- **ZMK/KEK** (Zone/Key Encryption Key) — protects keys exchanged between parties.
- **ZPK** — session PIN-encryption key between zones.
- **BDK** (Base Derivation Key) — root for **DUKPT**.
- **Issuer Master Key (IMK)** — root from which each card's **UDK** is derived.
- **CVK** — derives/verifies CVV/CVC values.

**Key blocks (X9 TR-31)** bind a key to its usage so a key can't be repurposed. Keys
are introduced via **key ceremonies** with split knowledge / dual control (multiple
custodians, no one person holds a full key).

## 11. The cryptographic operations

- **Cryptogram (ARQC/ARPC)** — MAC via **3DES** (legacy) or **AES** (modern) using a
  session key derived from the card UDK + ATC.
- **PIN handling** — PINs live in **PIN blocks** (ISO 9564 formats 0–4); translated
  zone-to-zone inside HSMs; never in cleartext outside. **DUKPT** gives a unique key
  per transaction so compromise of one doesn't expose others.
- **Offline card auth** — **RSA** or **ECC** certificate chains rooted at the scheme's
  CA (SDA/DDA/CDA).
- **CVV/CVC/iCVV/CVV2** — symmetric derivations scoped per channel.
- **Token cryptograms** — network token transactions carry their own limited-use
  cryptograms.
- **Tokenization vault** — format-preserving surrogates; the mapping is the secret,
  guarded like keys.

**Why this is unforgeable without the key:** every cryptogram is recomputed by the
issuer from a key held only in its HSMs and derivable only from its master key. A code
of the right *shape* means nothing; the issuer's comparison is against a value you
cannot produce without that key. The counter check kills replays. This is why "card
cloning" attacks target legacy magstripe/SDA, never the online cryptogram path.

---

# PART IV — CLEARING, SETTLEMENT, ECONOMICS

## 12. Clearing and settlement

- **Authorization** places a hold (a promise). No funds move.
- **Capture/Clearing** — merchant submits final amounts in batches; supports partial
  capture, incremental auth, tip adjustment.
- **Network clearing** — the scheme sorts transactions by issuer/acquirer and computes
  **net positions**.
- **Settlement** — money moves bank↔bank, usually via a **settlement bank**, on a net
  basis per cycle. Issuer → network → acquirer → merchant.
- **Funding** — merchant gets paid in T+1/T+2 (faster for a fee).

## 13. The money flow (interchange & fees)

On a $100 card sale, roughly:
- Merchant receives ~**$97.50** (varies wildly by region/card/MCC).
- **Interchange** (~1.5–2.0% here) → kept by the **issuer** (funds rewards, credit
  risk).
- **Scheme fees** (small) → the **network**.
- **Acquirer markup / MDR** → the acquirer/gateway.

This is the economic engine: issuers are paid to issue, which is why cards have
rewards and why push rails (UPI/Pix) with near-zero MDR are a political/economic
disruption, not just a technical one.

## 14. Disputes & chargebacks

Lifecycle: **retrieval request → chargeback (issuer debits merchant) → representment
(merchant defends) → pre-arbitration → arbitration (scheme decides).** Reason codes
are standardized per scheme. This is a whole subsystem: evidence collection, deadlines,
liability shift (EMV/3DS move fraud liability to whoever is least secure).

---

# PART V — RISK, FRAUD, COMPLIANCE

## 15. Real-time fraud systems

- **Feature stores** with sliding-window **velocity counters** (per card, device, IP,
  merchant) in Redis/streaming.
- **Rules engine** + **ML scoring** (gradient-boosted trees / neural nets) within the
  auth latency budget.
- **Signals:** geovelocity, BIN-country vs merchant-country, MCC risk, device
  fingerprint, token vs PAN, hour-of-day, amount patterns, card-testing bursts
  (many small declines).
- **Actions:** approve / decline / step-up (3DS challenge) / hold.
- **Feedback loop:** confirmed fraud + chargebacks retrain models.

## 16. 3-D Secure & SCA

- **EMV 3DS (3DS2)** — the card-not-present authentication protocol: frictionless
  (risk-based, data shared silently) or challenge (OTP/biometric).
- **PSD2 / SCA (EU)** — mandates two of: *something you know / have / are*, with
  defined exemptions (low value, low risk, recurring). Liability shifts to the issuer
  when 3DS is used.

## 17. Compliance & licensing (the real moat)

- **PCI DSS** — anyone touching card data; scope reduction via tokenization & P2PE.
- **PCI PIN / PTS / P2PE** — PIN handling and device security.
- **EMVCo** — chip/token/QR/3DS specs & certification.
- **Scheme certification** — you must be certified by each network you touch.
- **KYC / AML / CFT** — wallets and money transmitters must verify identity, screen
  sanctions, file suspicious activity.
- **Money transmitter / PI / EMI licenses** — holding customer funds requires licenses
  (US state MTLs; EU PI/EMI; India PA/PG authorization under RBI).
- **Data residency** — e.g., India's mandate to store payment data locally.

For most "compete with Visa" dreams, **licensing + scheme certification + bank
sponsorship** is a harder wall than the code.

---

# PART VI — BUILDING EACH KIND OF COMPANY

## 18. If you build a NETWORK (Visa/Mastercard/RuPay)

Core: a global **switch**, a **rule book**, **settlement** infrastructure, a **token
service**, a **clearing** system, member onboarding/certification, dispute arbitration.
Hard parts: two-sided adoption (issuers *and* merchants), 99.999% uptime, regulatory
status, settlement risk management. Domestic schemes (RuPay, UPI by NPCI) show the
"government-backed rail" playbook.

## 19. If you build an ISSUER PROCESSOR (Marqeta-style)

Core: card management system, **HSM** key management, authorization engine (balances,
risk), **ledger**, integration to networks, program management for fintech clients,
webhook/real-time auth-stream APIs so clients can approve/decline. This is the most
code-heavy, crypto-heavy build.

## 20. If you build an ACQUIRER PROCESSOR / GATEWAY (Stripe/Razorpay/Adyen)

Core:
- **API + SDKs** for merchants; **tokenization/vault** so merchants never store PANs.
- **Payment orchestration**: route to the best acquirer/rail, **smart retries**,
  **network tokenization**, account updater.
- **3DS server**, fraud screening.
- **Ledger** + payouts + reconciliation + reporting.
- **Webhooks**: signed (HMAC + timestamp), retried with backoff, dead-letter queue,
  idempotent consumers.
- **Settlement** to merchants (T+n), fee computation, invoices.
Razorpay specifically = PA/PG under RBI + payouts + a stack of value-added money
products on top.

## 21. If you build a WALLET / SUPER-APP (Apple Pay / Alipay / GPay / Paytm)

Two distinct models:
- **Pass-through wallet (Apple Pay/GPay):** tokenize the user's existing cards; you
  never hold funds; revenue from issuer fees/partnerships. Core tech = SE/HCE +
  token requestor + ID&V + great UX.
- **Stored-value wallet (Alipay/Paytm):** you hold a **balance ledger** (you're a
  mini-bank). Core tech = KYC/AML, a rock-solid **double-entry ledger**, escrow,
  **EMVCo QR** accept/present, top-up via cards/bank, interest/float management,
  and a super-app platform (mini-programs, merchant marketplace). China's model also
  leans on **UnionPay** rails and QR rather than NFC.

## 22. If you build a REAL-TIME RAIL (UPI / FedNow / Pix)

Core: an **ISO 20022** instant push switch, a **directory** (UPI's VPA → account
mapping; Pix keys), participant banks, 24/7 **gross** settlement against central-bank
money, fraud controls, and dispute handling for irrevocable pushes. UPI's genius is
the **addressing layer** (VPA) + open participation + near-zero cost.

---

# PART VII — ENGINEERING THE CORE

## 23. The ledger (non-negotiable)

- **Double-entry**: every movement is equal debits and credits; balances are *derived*
  from immutable entries, never edited in place.
- **Idempotency keys** on every mutating API so retries are safe.
- **Exactly-once** effects via an **outbox** pattern (DB write + event emission in one
  transaction, relayed asynchronously).
- **State machines** per payment (`created→authorized→captured→settled→refunded/…`),
  with reversals modeled as new entries, never deletions.
- **Tamper-evidence** (optional but strong): hash-chain entries; Merkle roots for
  auditable proofs.

## 24. Reliability & scale

- Active-active regions; no global lock in the auth path.
- In-memory balance/limit caches with durable backing.
- Partition by account/card; keep the hot auth path tiny.
- Strict latency budgets; shed load to STIP rather than time out.
- HSM throughput planning (crypto ops/sec is a real capacity limit).
- Everything observable: trace every message by STAN/RRN/token.

## 25. Reconciliation

Daily three-way match: **your ledger ↔ network clearing files ↔ bank settlement**.
Break types: fees, FX, partial capture, refund timing, duplicates, missing. A
reconciliation engine (exact then fuzzy matching, with reason-coded breaks) is a core,
under-appreciated system fintechs spend heavily on.

---

# PART VIII — A BUILDABLE SIMULATOR (legal, end to end)

Implement **both sides** with **your own keys** to learn and demo everything:

**Services:** wallet/card → terminal → acquirer → network (token vault + switch) →
issuer (HSM-like key service + auth + ledger) → clearing/settlement batch →
reconciliation.

**Stack:** Java + Spring Boot; **jPOS** for ISO 8583; PostgreSQL (double-entry
ledger); Redis (velocity + balances); a software "HSM" module (HMAC-SHA256 / AES for
cryptograms; keep keys isolated behind an interface so it *looks* like an HSM);
Docker Compose.

**Demos:** happy-path tap; forged-card decline; replayed-ATC decline; tampered-amount
cryptogram failure; STIP during issuer outage; end-of-day settlement + reconciliation
report; a card-testing burst caught by velocity rules.

**README:** architecture diagram; message field maps (ISO 8583 DE list you use);
failure-scenario → defending-layer table; note that no real card data is handled
(PCI-DSS awareness).

---

# PART IX — GLOSSARY & STANDARDS INDEX

**Acronyms:** PAN, DPAN, FPAN, BIN/IIN, PSN, ATC, AIP, AFL, TVR, IAD, ARQC, ARPC, TC,
AAC, CVM, CDCVM, SDA/DDA/CDA, UDK, IMK, LMK, ZMK, ZPK, BDK, DUKPT, HSM, STAN, RRN,
MTI, DE, MDR, MCC, STIP, TSP, VTS, MDES, HCE, SE, SCA, 3DS, VPA.

**Specs to read next (primary sources):** EMVCo (Books 1–4, Tokenisation, 3DS, QR);
ISO 8583; ISO 20022; ISO 9564 (PIN); ANSI X9 TR-31 (key blocks), X9.24 (DUKPT);
PCI DSS / PCI PIN / PCI P2PE; Nacha Operating Rules; NPCI UPI specs; EU PSD2/SCA RTS.

---

*A from-scratch architectural and standards reference for building payment systems.
It explains how the rails, wallets and switches work and how they secure themselves —
written to build, not to break.*
