# Card Payments, End to End

A technical reference for engineers building payment systems. It follows a single
contactless ("tap and pay") transaction from the moment a card is added to a phone
through to the moment the merchant's bank account is credited, names the standards
and algorithms at each step, and describes what each party does. The last sections
describe how to build a faithful simulator of the whole thing.

> Scope note: every mechanism below is described at the architectural level that a
> payments engineer is expected to know. Cryptographic steps are explained in terms
> of how the system *verifies* and *defends itself*. Nothing here is a recipe for
> defeating those defenses — and, as the "Why this is hard to attack" section
> explains, understanding the format of a code gives no ability to forge one.

---

## 1. The players

A card payment is a message passing between six or seven parties. Knowing who they
are makes every later step readable.

| Party | Who it is | Role |
|---|---|---|
| **Cardholder** | You | Taps the card/phone |
| **Card / wallet** | The chip, or the Secure Element in a phone | Holds a key, computes a cryptogram |
| **Merchant terminal (POS)** | The reader at the burger shop | Reads the card, starts the message |
| **Acquirer** | Merchant's bank/processor (Fiserv, Worldpay, Stripe, Adyen) | Packages the message, routes it to the network |
| **Card network / scheme** | Visa, Mastercard, Amex, Discover | Routes by card number, runs the token vault |
| **Issuer** | The cardholder's bank (Wells Fargo, Chase) | Owns the account, approves or declines |
| **Token Service Provider (TSP)** | Usually the network (MDES for Mastercard, VTS for Visa) | Maps the device token to the real card |

The merchant and acquirer sit on one side ("acquiring side"); the issuer sits on the
other ("issuing side"); the network bridges them. This is called the **four-party
model**.

---

## 2. Provisioning: adding a card to a phone

Nothing about the tap makes sense until you understand what happened when the card
was first added to Apple Pay / Google Wallet.

1. You enter your real card number — the **PAN** (Primary Account Number), also
   called the **FPAN** (Funding PAN).
2. The wallet sends it to the network's **Token Service Provider**.
3. The issuer approves the provisioning (sometimes with a one-time passcode step —
   "yellow path").
4. The TSP issues a **device token**, the **DPAN** (Device PAN): a card-number-shaped
   value that is *not* your real number and is bound to that one device.
5. A set of **keys** is derived for the device and injected into the phone's
   **Secure Element** — a tamper-resistant chip, physically and logically isolated
   from iOS/Android.

After this, the real PAN is *not stored on the phone.* The phone holds the DPAN and
keys inside the Secure Element. This is the single most important security property of
mobile payments: the thing worth stealing isn't there to steal.

---

## 3. The tap: NFC + EMV

When you hold the phone to the reader:

1. **Field + handshake (NFC, ISO/IEC 14443).** The reader powers the chip over a
   13.56 MHz field and they negotiate.
2. **Select application (EMV).** The terminal asks which payment app to use
   (Mastercard, Visa…). EMV is the contact/contactless chip-card standard (named for
   Europay, Mastercard, Visa).
3. **Terminal sends transaction data.** Amount, currency, date, and an
   **unpredictable number** (a random nonce the terminal generates for this tap).
4. **Chip computes the cryptogram.** The Secure Element produces an **ARQC**
   (Authorization Request Cryptogram): an 8-byte (64-bit) value computed over the
   amount, currency, the terminal's unpredictable number, and an
   **ATC** (Application Transaction Counter) that increments every tap.
5. **Chip returns:** DPAN, ARQC, ATC, and related EMV tags.
6. User presence: Face ID / Touch ID / passcode must have unlocked the Secure
   Element's ability to sign — otherwise the chip won't produce the cryptogram.

The cryptogram is the heart of it. It is a **message authentication code**: proof that
a party holding the card's secret key saw *these exact transaction details* and
*this counter value*.

---

## 4. Authorization: the request's journey

Now the message travels. The protocol on the wire is **ISO 8583** — a compact,
decades-old binary message format that every card network speaks. Fields are
addressed by number ("DE" = data element): DE2 is the PAN, DE4 the amount, DE55 the
EMV/cryptogram data, DE39 the response code, and so on.

```
Terminal
   │  (ISO 8583 auth request: DPAN, amount, ARQC, ATC, unpredictable number)
   ▼
Acquirer / processor
   │  routes by the card number's leading digits (BIN / IIN)
   ▼
Card network (Visa / Mastercard)
   │  1. Token vault: swap DPAN → real PAN, confirm token is valid for this device
   │  2. Route to the issuer that owns that PAN
   ▼
Issuer (Wells Fargo)
   │  1. Derive this card's key from its master key + PAN (see §5)
   │  2. Recompute the ARQC from the fields in the message
   │  3. Compare: does my computed value equal the ARQC that arrived?
   │  4. Check ATC is greater than the last one seen (anti-replay)
   │  5. Check funds / credit limit
   │  6. Run real-time fraud scoring (velocity, geography, device, ML model)
   │  7. Decide: approve (DE39 = 00) or decline (05, 51, 14, …)
   ▼
(response travels back up the same path; terminal beeps)
```

The whole round trip is typically **a few hundred milliseconds to ~1 second.**

### Why it's so fast
- Connections between processors, networks and banks are **persistent** — no new
  handshake per payment.
- Messages are **tiny binary**, not JSON over fresh HTTPS.
- Issuer authorization systems read account state from **in-memory stores**, not disk.
- Networks impose strict **response-time SLAs** (commonly ~2 s ceiling; banks aim far
  lower).
- **Stand-in processing (STIP):** if the issuer doesn't answer in time, the network
  can approve/decline on its behalf using limits the issuer pre-loaded. This is why a
  payment can succeed even during a bank outage.

### Authorization ≠ money
The approval is only a **promise to pay.** No funds have moved. A hold is placed
against your available credit. The actual movement happens later (§6). This is the
deepest difference between card rails and ACH.

---

## 5. The cryptography (and why format knowledge ≠ forging)

**Symmetric keys.** The card and the issuer share a secret key. The card does *not*
hold a database of valid codes; it computes a fresh one each tap. The issuer does the
same and compares. Two independent computations, one comparison.

**Key derivation.** Issuers don't store a key per card. They hold a small number of
**Issuer Master Keys** and derive each card's **Unique Derived Key (UDK)** on the fly
from `master key + PAN + sequence number`. This means the issuer can recompute any
card's key when a message arrives, without a giant key table.

**Session keys / DUKPT.** To avoid reusing a key, each transaction often uses a
*session key* derived from the card key + ATC. The PIN-entry world uses a related
scheme, **DUKPT** (Derived Unique Key Per Transaction), so a captured key never
exposes past or future transactions.

**The algorithms you'll see named:**
- **3DES (TDEA)** — the classic EMV cryptogram and key-derivation algorithm.
- **AES** — the modern replacement (EMV supports AES-based cryptograms).
- **RSA / ECC** — public-key crypto used for *offline data authentication* (SDA/DDA/CDA),
  where the terminal verifies the card is genuine without going online.
- **HMAC** — the general MAC construction; useful when you build a *simulator* and
  want cryptogram-style verification without licensed EMV key material.
- **ARQC → ARPC.** The issuer can return an **ARPC** (Authorization Response
  Cryptogram): proof to the card that the *real issuer* answered, not an impostor in
  the middle.

**Why knowing the format gives no attack.** The ARQC is 8 bytes / 16 hex characters —
that's public. But it is not a password matched against a stored value; it is a MAC
the issuer *recomputes with a key you don't have.* For a chosen account, a guessed
code matches with probability ~1 in 2⁶⁴ (≈1 in 18 quintillion), and the ATC check
rejects any replay of a real one. There is no "pool" of accounts a stray code can
land in: a cryptogram only ever travels bound to a specific PAN, and only that PAN's
issuer checks it, against that one account's key. Security here does not depend on the
format being secret; it depends on the key being unforgeable.

---

## 6. Clearing and settlement: the money actually moves

Authorization happened in real time. **Clearing** and **settlement** happen later,
usually in **end-of-day batches.**

1. **Batch submission.** The merchant's terminal/processor submits the day's captured
   authorizations to the acquirer.
2. **Clearing.** The acquirer sends clearing records to the network; the network
   sorts them by issuer and computes who owes whom.
3. **Interchange.** The network applies **interchange fees** — the issuer keeps a
   percentage (this is the economic engine of cards and funds rewards).
4. **Settlement.** Net positions are settled bank-to-bank, often across a central
   settlement bank. The issuer moves funds to the network; the network to the
   acquirer; the acquirer to the merchant.
5. **Funding.** The merchant sees money in **1–2 business days.** The cardholder sees
   the charge post and, later, a statement.

Reconciliation lives here: the merchant's own records must match the settlement files,
and fees, partial captures, refunds, and currency conversion make them disagree.

---

## 7. Card rails vs. ACH (since you've worked on both)

| | Card (tap / online auth) | ACH |
|---|---|---|
| Real-time approval | Yes (auth step) | No |
| Settlement | Batch, 1–2 days | Batch, same-day/1–2 days |
| Message format | ISO 8583 (and ISO 20022 moving in) | Nacha file format |
| Governed by | Card networks + EMVCo + PCI | Nacha + the Federal Reserve / clearing houses |
| Pull vs push | Pull (merchant pulls from issuer) | Both (debit pulls, credit pushes) |
| Reversibility | Chargebacks | Returns (R-codes), tight windows |
| Identifier | PAN / token | Routing + account number |

The mental model: **cards authorize instantly and settle later; ACH doesn't authorize
at all, it just moves files on a schedule.** That single difference explains most of
how the two feel to a user.

---

## 8. Why the system is hard to attack (defense by layer)

- **No real PAN on device.** Stealing the phone's token yields a device-bound DPAN,
  not your card number.
- **Cryptogram binds the details.** Amount, currency, nonce and counter are inside the
  MAC; change any of them and verification fails.
- **Counter (ATC) must advance.** A replayed real cryptogram is stale and rejected.
- **Token is device-bound.** A DPAN lifted from one device won't produce valid
  cryptograms elsewhere — no key.
- **Keys live in secure hardware.** The Secure Element resists physical and logical
  extraction; signing requires user authentication.
- **Issuer fraud models.** Velocity, geolocation, device fingerprint and ML scoring
  run in the same sub-second window.
- **ARPC.** Lets the card confirm it's talking to the genuine issuer.
- **Full traceability.** Every authorization is logged with device, merchant, terminal
  and token identifiers; there is no anonymous path.

Published research attacks exist but are narrow (e.g., relay attacks against specific
transit "express" modes); networks mitigate them with distance/timing bounds and
backend rules. They are not a general way to charge arbitrary accounts.

---

## 9. Build your own: a faithful simulator

You can reproduce this entire flow legally by implementing *both sides* yourself with
your own keys. This is the portfolio project.

**Services (microservices or modules):**
1. **Card / wallet service** — holds a key, increments an ATC, computes a cryptogram
   (use HMAC-SHA256 over `amount|currency|nonce|ATC` for a license-free stand-in, or
   3DES/AES if you want to mirror EMV exactly).
2. **Terminal service** — generates the unpredictable number, builds the request.
3. **Acquirer service** — wraps the request in ISO 8583 and routes by BIN.
4. **Network service** — a token vault (DPAN ↔ PAN map) + routing to the issuer.
5. **Issuer service** — derives the card key from a master key + PAN, recomputes the
   cryptogram, checks the ATC, checks balance, runs simple fraud rules, returns a
   response code.
6. **Clearing/settlement batch job** — end-of-day, moves "promises" into ledger
   postings; produces a settlement file to reconcile.

**Tech:**
- **Java + Spring Boot** (you know it; it's what banks use).
- **jPOS** — the standard open-source ISO 8583 library.
- **PostgreSQL** for the ledger (double-entry: every movement is a debit + a credit).
- **Redis** for velocity counters and in-memory balances.
- **Docker Compose** to stand the services up together.

**The demos that get you hired:**
- A normal happy-path tap, approved end to end.
- A **forged card** (no key) → issuer declines, logs *why*.
- A **replayed cryptogram** (stale ATC) → declined.
- A **tampered amount** (auth for $10, clear for $1,000) → cryptogram check fails.
- **Stand-in processing** when the issuer service is down.
- An **end-of-day settlement** run + a reconciliation report.

**README musts:** an architecture diagram, a "failure scenarios" section mapping each
attack to the layer that stops it, and a short screen recording of the chaos/attack
tests. Also state plainly that no real card data is ever handled (that's a PCI-DSS
awareness signal interviewers look for).

---

## 10. Standards & algorithms quick reference

| Concern | Standard / algorithm |
|---|---|
| Contactless radio link | ISO/IEC 14443 (NFC) |
| Chip card application | EMV (EMVCo specs, Books 1–4) |
| On-wire auth message | ISO 8583 (ISO 20022 emerging) |
| Tokenization | EMVCo Payment Tokenisation; Mastercard MDES, Visa VTS |
| Transaction cryptogram | ARQC/ARPC via 3DES or AES |
| Key per transaction (PIN) | DUKPT |
| Offline card authentication | RSA / ECC (SDA, DDA, CDA) |
| Data security / handling | PCI-DSS |
| ACH files | Nacha format |
| Simulator-friendly MAC | HMAC-SHA256 |

---

*Written as a learning/reference document and a build spec for a payment-authorization
simulator. It describes how the rails work and how they defend themselves; it is not a
guide to defeating them.*
