import Foundation

/// Minimal BER-TLV parser for EMV data.
/// EMV card responses are nested Tag-Length-Value structures; this walks them
/// and lets you pull a tag by its hex identifier (e.g. "5A" for the PAN).
struct TLV {
    let tag: String
    let value: Data
    var children: [TLV] = []

    /// Parse a flat/nested BER-TLV blob into a tree.
    static func parse(_ data: Data) -> [TLV] {
        var result: [TLV] = []
        var i = data.startIndex

        while i < data.endIndex {
            // Skip 0x00 / 0xFF padding between templates.
            if data[i] == 0x00 || data[i] == 0xFF { i = data.index(after: i); continue }

            // --- Tag (1 or more bytes) ---
            var tagBytes = Data([data[i]])
            let constructed = (data[i] & 0x20) != 0      // bit 6 set => constructed (has children)
            let hasMoreTagBytes = (data[i] & 0x1F) == 0x1F
            i = data.index(after: i)
            if hasMoreTagBytes {
                while i < data.endIndex {
                    tagBytes.append(data[i])
                    let more = (data[i] & 0x80) != 0
                    i = data.index(after: i)
                    if !more { break }
                }
            }
            let tag = tagBytes.map { String(format: "%02X", $0) }.joined()

            guard i < data.endIndex else { break }

            // --- Length (short or long form) ---
            var length = Int(data[i])
            i = data.index(after: i)
            if length & 0x80 != 0 {
                let numBytes = length & 0x7F
                length = 0
                for _ in 0..<numBytes {
                    guard i < data.endIndex else { break }
                    length = (length << 8) | Int(data[i])
                    i = data.index(after: i)
                }
            }

            // --- Value ---
            guard let end = data.index(i, offsetBy: length, limitedBy: data.endIndex) else { break }
            let value = data.subdata(in: i..<end)
            i = end

            var node = TLV(tag: tag, value: value)
            if constructed { node.children = parse(value) }
            result.append(node)
        }
        return result
    }

    /// Depth-first search for the first node matching a tag.
    static func find(_ tag: String, in nodes: [TLV]) -> TLV? {
        for n in nodes {
            if n.tag.caseInsensitiveCompare(tag) == .orderedSame { return n }
            if let hit = find(tag, in: n.children) { return hit }
        }
        return nil
    }
}
