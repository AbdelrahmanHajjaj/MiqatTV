import AVFoundation
import Foundation
import Security
import SwiftUI
import VisionKit

@MainActor
final class PairedTVs: ObservableObject {
    @Published private(set) var records: [PairedTV] = []
    @Published private(set) var inaccessible = false
    @Published var settingsEdits: [String: TVSettingEdit] = [:]

    func load(from read: () throws -> [PairedTV] = TVKeychain.load) {
        do {
            records = try read()
            inaccessible = false
        } catch {
            TVConnection.reportFailure(error, action: "Read paired TVs")
            inaccessible = true
        }
    }

    func save(_ record: PairedTV) throws {
        guard !inaccessible else { throw TVConnectionError.credentialStorage }
        let next = records.filter { $0.id != record.id } + [record]
        try TVKeychain.save(next)
        records = next
    }

    func confirm(_ verified: PairedTV, replacing saved: PairedTV) throws {
        guard let confirmed = verified.confirmed(replacing: saved, latest: records.first(where: { $0.id == saved.id }))
        else { throw TVConnectionError.unconfirmed }
        try save(confirmed)
    }

    func remove(_ record: PairedTV) throws {
        guard !inaccessible else { throw TVConnectionError.credentialStorage }
        let next = records.filter { $0.id != record.id }
        try TVKeychain.save(next)
        records = next
        settingsEdits[record.id] = nil
    }

    func rename(_ id: String, to name: String) throws {
        guard !inaccessible, let index = records.firstIndex(where: { $0.id == id && !$0.pending }) else {
            throw TVConnectionError.credentialStorage
        }
        var next = records
        next[index].name = name
        try TVKeychain.save(next)
        records = next
    }
}

struct TVPairing: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @Environment(\.scenePhase) private var scenePhase
    @EnvironmentObject private var store: PairedTVs
    let preferences: PhonePreferences
    @AppStorage("pairing-phone-name") private var savedPhoneName = "Miqat iPhone"
    @State private var phoneName = ""
    @State private var code = ""
    @State private var displayCode: String?
    @State private var scan = false
    @State private var cameraTask: Task<Void, Never>?
    @State private var task: Task<Void, Never>?
    @State private var failure: String?

    private var validName: String? {
        let name = phoneName.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !name.isEmpty, name.utf16.count <= 64,
              name.rangeOfCharacter(from: .controlCharacters) == nil else { return nil }
        return name
    }

    var body: some View {
        Form {
            if let displayCode {
                Section {
                    Text(displayCode).font(.largeTitle.monospacedDigit())
                        .environment(\.layoutDirection, .leftToRight)
                    Text(preferences.text("pair_match"))
                    ProgressView(preferences.text("pair_waiting"))
                }
            } else if task != nil {
                ProgressView(preferences.text("pair_connecting"))
            } else {
                Text(preferences.text("tv_pair_steps")).font(.footnote)
                TextField(preferences.text("phone_name"), text: $phoneName)
                if DataScannerViewController.isSupported {
                    Button(preferences.text("scan_qr"), action: startScan)
                        .disabled(cameraTask != nil || validName == nil || store.inaccessible)
                    if failure == "camera_failed", AVCaptureDevice.authorizationStatus(for: .video) == .denied {
                        Button(preferences.text("settings")) {
                            if let settings = URL(string: UIApplication.openSettingsURLString) { openURL(settings) }
                        }
                    }
                }
                TextField(preferences.text("pair_verify"), text: $code, axis: .vertical)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .privacySensitive()
                Button(preferences.text("pair")) { begin(code) }
                    .disabled(cameraTask != nil || code.isEmpty || validName == nil || store.inaccessible)
            }
            if let failure { Text(preferences.text(failure)).foregroundStyle(.secondary) }
            if store.inaccessible { Text(preferences.text("vault_failed")).foregroundStyle(.secondary) }
        }
        .navigationTitle(preferences.text("pair"))
        .toolbar {
            ToolbarItem(placement: .cancellationAction) {
                Button(preferences.text("cancel")) { task?.cancel(); dismiss() }
            }
        }
        .sheet(isPresented: $scan) {
            TVCodeScanner { result in
                scan = false
                if let result { begin(result) } else { failure = "camera_failed" }
            }
        }
        .onAppear { phoneName = savedPhoneName }
        .onDisappear { task?.cancel(); cameraTask?.cancel() }
        .onChange(of: scenePhase) { _, phase in
            if phase == .background {
                task?.cancel()
                cameraTask?.cancel()
                scan = false
            }
        }
    }

    private func startScan() {
        guard cameraTask == nil, validName != nil, !store.inaccessible else { return }
        failure = nil
        cameraTask = Task {
            defer { cameraTask = nil }
            let authorization = AVCaptureDevice.authorizationStatus(for: .video)
            var allowed = authorization == .authorized
            if authorization == .notDetermined { allowed = await AVCaptureDevice.requestAccess(for: .video) }
            guard !Task.isCancelled else { return }
            if allowed && DataScannerViewController.isAvailable { scan = true }
            else { failure = "camera_failed" }
        }
    }

    private func begin(_ input: String) {
        guard task == nil, let name = validName, !store.inaccessible else { return }
        let qr: TVPairQR
        do {
            qr = try TVPairQR.decode(input)
        } catch {
            TVConnection.reportFailure(error, action: "TV pairing QR decoding")
            failure = "invalid_qr"
            return
        }
        failure = nil
        savedPhoneName = name
        code = ""
        task = Task {
            defer { task = nil; displayCode = nil }
            do {
                try await pair(qr, name: name)
                dismiss()
            } catch {
                if !Task.isCancelled {
                    TVConnection.reportFailure(error, action: "TV pairing")
                    failure = TVConnectionError.message(for: error, fallback: "pair_failed")
                }
            }
        }
    }

    private struct PairResponse: Decodable {
        let state: String
        let code: String?
        let id: String?
        let secret: String?
    }

    private func pair(_ pair: TVPairQR, name: String) async throws {
        let link = try TVConnection(pair.endpoint)
        defer { link.close() }
        let current = pair.protocolVersion == TVProtocol.current.version
        if let saved = store.records.first(where: { $0.id == pair.pin }),
           let repaired = saved.repairingAddress(pair.endpoint) {
            let verified: PairedTV?
            do {
                verified = try await link.reconnect(repaired, scannedVersion: pair.protocolVersion)
            } catch TVConnectionError.denied {
                TVConnection.reportFailure(TVConnectionError.denied, action: "Saved TV credential")
                verified = nil
            }
            if let confirmed = verified {
                try Task.checkCancellation()
                try store.confirm(confirmed, replacing: saved)
                return
            }
        }
        guard current else { throw TVConnectionError.protocolMismatch(peer: Int32(pair.protocolVersion)) }
        var bytes = Data(count: 32)
        let rngStatus = bytes.withUnsafeMutableBytes { (buffer: UnsafeMutableRawBufferPointer) in
            SecRandomCopyBytes(kSecRandomDefault, buffer.count, buffer.baseAddress!)
        }
        guard rngStatus == errSecSuccess else { throw TVConnectionError.invalid }
        let nonce = bytes.base64EncodedString().replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "")
        let digest = TVPairQR.hexHash(Data((pair.token + ":" + nonce).utf8))
        guard let first = UInt32(digest.prefix(8), radix: 16) else { throw TVConnectionError.invalid }
        let expected = String(format: "%06u", first % 1_000_000)
        try Task.checkCancellation()
        let started = try await link.request("pair", as: PairResponse.self,
            body: ["token": pair.token, "nonce": nonce, "name": name])
        guard started.state == "pending", started.code == expected else { throw TVConnectionError.unconfirmed }
        displayCode = expected
        let deadline = ContinuousClock.now + .milliseconds(TVProtocol.current.pairWindowMillis)
        while ContinuousClock.now < deadline {
            try await Task.sleep(for: .seconds(1))
            let status = try await link.request("pair-status", as: PairResponse.self, body: ["token": pair.token, "nonce": nonce])
            if status.state == "pending" { continue }
            guard status.state == "approved", let id = status.id, let secret = status.secret,
                  TVPairQR.tokenShape(id), TVPairQR.tokenShape(secret) else { throw TVConnectionError.unconfirmed }
            let grant = PairedTV(endpoint: pair.endpoint, clientID: id, secret: secret, name: "TV", profile: "", pending: true,
                                 grantVersion: TVProtocol.current.version)
            try Task.checkCancellation()
            try store.save(grant)
            let confirmed = try await link.reconnect(grant, scannedVersion: pair.protocolVersion)
            try Task.checkCancellation()
            try store.confirm(confirmed, replacing: grant)
            return
        }
        throw TVConnectionError.unconfirmed
    }
}

struct TVPendingGrant: View {
    let preferences: PhonePreferences
    let saved: PairedTV
    @EnvironmentObject private var store: PairedTVs
    @Environment(\.scenePhase) private var scenePhase
    @State private var retry = 0
    @State private var failure: String?

    var body: some View {
        if let record = store.records.first(where: { $0.id == saved.id }) {
            if record.pending {
                VStack {
                    if let failure {
                        Text(preferences.text(failure))
                        Button(preferences.text("refresh")) { retry += 1 }
                    } else {
                        ProgressView()
                    }
                }
                .navigationTitle(record.name)
                .task(id: scenePhase == .active ? retry : -1) {
                    guard scenePhase == .active else { return }
                    failure = nil
                    do {
                        let link = try TVConnection(record.endpoint)
                        defer { link.close() }
                        let confirmed = try await link.reconnect(record)
                        try Task.checkCancellation()
                        try store.confirm(confirmed, replacing: record)
                    } catch {
                        if !Task.isCancelled {
                            TVConnection.reportFailure(error, action: "Pending TV reconnection")
                            failure = TVConnectionError.message(for: error, fallback: "pair_failed")
                        }
                    }
                }
            } else {
                TVDetails(preferences: preferences, tv: record, profile: record.profile)
            }
        }
    }
}

struct TVCodeScanner: UIViewControllerRepresentable {
    let scanned: (String?) -> Void

    func makeCoordinator() -> Coordinator { Coordinator(scanned) }

    func makeUIViewController(context: Context) -> DataScannerViewController {
        let scanner = DataScannerViewController(recognizedDataTypes: [.barcode(symbologies: [.qr])],
            qualityLevel: .balanced, recognizesMultipleItems: false, isGuidanceEnabled: true, isHighlightingEnabled: true)
        let coordinator = context.coordinator
        scanner.delegate = coordinator
        Task { @MainActor in
            coordinator.start(scanner)
        }
        return scanner
    }

    func updateUIViewController(_ uiViewController: DataScannerViewController, context: Context) {}

    static func dismantleUIViewController(_ uiViewController: DataScannerViewController, coordinator: Coordinator) {
        coordinator.dismissed()
        uiViewController.stopScanning()
    }

    @MainActor final class Coordinator: NSObject, DataScannerViewControllerDelegate {
        let receive: (String?) -> Void
        private var delivered = false
        init(_ receive: @escaping (String?) -> Void) { self.receive = receive }

        func start(_ scanner: DataScannerViewController) {
            guard !delivered else { return }
            do { try scanner.startScanning() } catch { finish(scanner, result: nil) }
        }

        func dismissed() { delivered = true }

        func dataScanner(_ dataScanner: DataScannerViewController, didAdd addedItems: [RecognizedItem], allItems: [RecognizedItem]) {
            guard !delivered else { return }
            for item in addedItems {
                if case .barcode(let barcode) = item, let code = barcode.payloadStringValue {
                    finish(dataScanner, result: code)
                    return
                }
            }
        }

        func dataScanner(_ dataScanner: DataScannerViewController,
                         becameUnavailableWithError error: DataScannerViewController.ScanningUnavailable) {
            finish(dataScanner, result: nil)
        }

        private func finish(_ scanner: DataScannerViewController, result: String?) {
            guard !delivered else { return }
            delivered = true
            scanner.stopScanning()
            receive(result)
        }
    }
}
