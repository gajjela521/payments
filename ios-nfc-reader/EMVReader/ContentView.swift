import SwiftUI

struct ContentView: View {
    @StateObject private var reader = NFCEMVReader()
    @State private var showLog = false

    var body: some View {
        NavigationView {
            VStack(spacing: 20) {
                Text(reader.status)
                    .font(.subheadline).foregroundColor(.secondary)

                if let card = reader.card {
                    VStack(alignment: .leading, spacing: 10) {
                        row("Application", card.applicationLabel ?? card.aid ?? "—")
                        row("PAN (masked)", card.maskedPan ?? "not exposed")
                        row("Expiry", card.formattedExpiry ?? "not exposed")
                        row("Name", card.cardholderName ?? "not exposed")
                        Divider()
                        Text("CVV: never transmitted over NFC")
                            .font(.caption).foregroundColor(.orange)
                        Text("Cryptogram: one-time only; not harvested here")
                            .font(.caption).foregroundColor(.orange)
                    }
                    .padding()
                    .background(RoundedRectangle(cornerRadius: 12).fill(Color(.secondarySystemBackground)))
                }

                Button(action: { reader.begin() }) {
                    Label("Scan a card", systemImage: "wave.3.right.circle.fill")
                        .font(.headline).padding()
                        .frame(maxWidth: .infinity)
                        .background(Color.accentColor).foregroundColor(.white)
                        .cornerRadius(12)
                }

                if !reader.apduLog.isEmpty {
                    Button("APDU log (\(reader.apduLog.count))") { showLog.toggle() }
                        .font(.caption)
                }

                Spacer()
            }
            .padding()
            .navigationTitle("EMV Reader")
            .sheet(isPresented: $showLog) {
                NavigationView {
                    List(reader.apduLog, id: \.self) { Text($0).font(.system(.caption, design: .monospaced)) }
                        .navigationTitle("APDU exchange")
                }
            }
        }
    }

    private func row(_ k: String, _ v: String) -> some View {
        HStack { Text(k).foregroundColor(.secondary); Spacer(); Text(v).fontWeight(.medium) }
    }
}
