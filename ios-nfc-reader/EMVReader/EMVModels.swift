import Foundation

/// The open, static data an EMV contactless card returns to any reader.
/// Note what is NOT here: no CVV, and no reusable cryptogram. That absence is
/// the whole security story (see README).
struct EMVCardInfo: Identifiable {
    let id = UUID()
    var pan: String?            // tag 5A  - Primary Account Number
    var expiry: String?         // tag 5F24 - YYMM
    var cardholderName: String? // tag 5F20 - often absent on modern cards
    var applicationLabel: String?
    var aid: String?
    var rawRecords: [String] = []   // hex dumps of each record read, for learning/debug

    var maskedPan: String? {
        guard let pan = pan, pan.count >= 4 else { return pan }
        let last4 = String(pan.suffix(4))
        return String(repeating: "•", count: pan.count - 4) + last4
    }

    var formattedExpiry: String? {
        guard let e = expiry, e.count >= 4 else { return expiry }
        let yy = e.prefix(2); let mm = e.dropFirst(2).prefix(2)
        return "\(mm)/\(yy)"
    }
}

extension Data {
    var hex: String { map { String(format: "%02X", $0) }.joined() }
    init?(hex: String) {
        let chars = Array(hex)
        guard chars.count % 2 == 0 else { return nil }
        var d = Data()
        var i = 0
        while i < chars.count {
            guard let b = UInt8(String(chars[i...i+1]), radix: 16) else { return nil }
            d.append(b); i += 2
        }
        self = d
    }
}

/// Decode EMV BCD-ish fields. PAN (tag 5A) is packed BCD, right-padded with 'F'.
func decodePAN(_ data: Data) -> String {
    let digits = data.hex
    return digits.replacingOccurrences(of: "F", with: "")
                 .replacingOccurrences(of: "f", with: "")
}
