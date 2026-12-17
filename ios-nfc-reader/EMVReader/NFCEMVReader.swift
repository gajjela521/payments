import Foundation
import CoreNFC

/// Reads the open static EMV data from a contactless card using CoreNFC.
///
/// Flow implemented (the same opening handshake a POS uses):
///   1. SELECT PPSE ("2PAY.SYS.DDF01") -> discover the card's application(s)
///   2. SELECT the application by AID
///   3. READ RECORD across the common SFIs/records and extract tags 5A / 5F24 / 5F20
///
/// Deliberately NOT implemented: GPO -> Generate AC (the transaction cryptogram).
/// The reader stops at static data. The cryptogram path is modeled on the issuer
/// side in the Java simulator instead, because a cryptogram read here would be a
/// one-time value useless for replay anyway (the issuer's ATC check rejects it).
final class NFCEMVReader: NSObject, ObservableObject, NFCTagReaderSessionDelegate {

    @Published var status: String = "Ready"
    @Published var card: EMVCardInfo?
    @Published var apduLog: [String] = []   // every command/response, for learning

    private var session: NFCTagReaderSession?

    func begin() {
        guard NFCTagReaderSession.readingAvailable else {
            status = "NFC not available on this device"
            return
        }
        apduLog.removeAll()
        card = nil
        session = NFCTagReaderSession(pollingOption: .iso14443, delegate: self, queue: nil)
        session?.alertMessage = "Hold your card to the top of the phone."
        session?.begin()
    }

    // MARK: - Delegate

    func tagReaderSessionDidBecomeActive(_ session: NFCTagReaderSession) {
        DispatchQueue.main.async { self.status = "Scanning…" }
    }

    func tagReaderSession(_ session: NFCTagReaderSession, didInvalidateWithError error: Error) {
        DispatchQueue.main.async {
            let msg = error.localizedDescription.lowercased()
            if msg.contains("entitlement") || msg.contains("not been granted") {
                // Happens on the free-account build (EMVReader scheme). Expected.
                self.status = "NFC reading needs a paid Apple Developer account. "
                    + "Switch to the EMVReaderNFC scheme once enrolled."
            } else if (error as NSError).code == 200 {
                self.status = "Scan canceled."
            } else {
                self.status = "Session ended: \(error.localizedDescription)"
            }
        }
    }

    func tagReaderSession(_ session: NFCTagReaderSession, didDetect tags: [NFCTag]) {
        guard let first = tags.first, case let .iso7816(tag) = first else {
            session.invalidate(errorMessage: "Not an EMV (ISO 7816) card.")
            return
        }
        session.connect(to: first) { [weak self] error in
            guard let self = self else { return }
            if let error = error {
                session.invalidate(errorMessage: error.localizedDescription); return
            }
            self.readCard(tag: tag, session: session)
        }
    }

    // MARK: - APDU exchange

    private func log(_ s: String) { DispatchQueue.main.async { self.apduLog.append(s) } }

    private func send(_ apdu: NFCISO7816APDU, to tag: NFCISO7816Tag,
                      completion: @escaping (Data, UInt8, UInt8) -> Void) {
        tag.sendCommand(apdu: apdu) { data, sw1, sw2, error in
            let cmd = (apdu.data ?? Data()).hex
            self.log("→ \(String(format:"%02X%02X%02X%02X", apdu.instructionClass, apdu.instructionCode, apdu.p1Parameter, apdu.p2Parameter)) \(cmd)")
            self.log("← \(data.hex) SW=\(String(format:"%02X%02X", sw1, sw2))")
            completion(data, sw1, sw2)
        }
    }

    private func readCard(tag: NFCISO7816Tag, session: NFCTagReaderSession) {
        // 1. SELECT PPSE
        let ppse = "2PAY.SYS.DDF01".data(using: .ascii)!
        let selectPPSE = NFCISO7816APDU(instructionClass: 0x00, instructionCode: 0xA4,
                                        p1Parameter: 0x04, p2Parameter: 0x00,
                                        data: ppse, expectedResponseLength: 256)
        send(selectPPSE, to: tag) { data, sw1, _ in
            guard sw1 == 0x90 else {
                session.invalidate(errorMessage: "No payment application found."); return
            }
            let nodes = TLV.parse(data)
            // tag 4F = Application Identifier (AID)
            guard let aidNode = TLV.find("4F", in: nodes) else {
                session.invalidate(errorMessage: "No AID in PPSE response."); return
            }
            let aid = aidNode.value
            // 2. SELECT AID
            let selectAID = NFCISO7816APDU(instructionClass: 0x00, instructionCode: 0xA4,
                                           p1Parameter: 0x04, p2Parameter: 0x00,
                                           data: aid, expectedResponseLength: 256)
            self.send(selectAID, to: tag) { fci, sw1b, _ in
                guard sw1b == 0x90 else {
                    session.invalidate(errorMessage: "Application select failed."); return
                }
                var info = EMVCardInfo()
                info.aid = aid.hex
                if let label = TLV.find("50", in: TLV.parse(fci)) {
                    info.applicationLabel = String(data: label.value, encoding: .ascii)
                }
                self.readRecords(tag: tag, session: session, info: info)
            }
        }
    }

    /// Brute-read the common SFI/record grid and extract open tags.
    private func readRecords(tag: NFCISO7816Tag, session: NFCTagReaderSession, info: EMVCardInfo) {
        var info = info
        let group = DispatchGroup()

        for sfi in 1...10 {
            for rec in 1...16 {
                group.enter()
                let p2 = UInt8((sfi << 3) | 0x04)
                let readRecord = NFCISO7816APDU(instructionClass: 0x00, instructionCode: 0xB2,
                                                p1Parameter: UInt8(rec), p2Parameter: p2,
                                                data: Data(), expectedResponseLength: 256)
                tag.sendCommand(apdu: readRecord) { data, sw1, sw2, _ in
                    if sw1 == 0x90, !data.isEmpty {
                        info.rawRecords.append(data.hex)
                        let nodes = TLV.parse(data)
                        if info.pan == nil, let pan = TLV.find("5A", in: nodes) {
                            info.pan = decodePAN(pan.value)
                        }
                        if info.expiry == nil, let exp = TLV.find("5F24", in: nodes) {
                            info.expiry = exp.value.hex
                        }
                        if info.cardholderName == nil, let nm = TLV.find("5F20", in: nodes) {
                            info.cardholderName = String(data: nm.value, encoding: .ascii)?
                                .trimmingCharacters(in: .whitespaces)
                        }
                    }
                    group.leave()
                }
            }
        }

        group.notify(queue: .main) {
            self.card = info
            self.status = info.pan != nil ? "Card read." : "No open PAN exposed by this card."
            session.alertMessage = "Done."
            session.invalidate()
        }
    }
}
