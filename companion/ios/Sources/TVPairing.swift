import AVFoundation
import Foundation
import MiqatKit
import Security
import SwiftUI
import VisionKit

extension PairedTV {
    var grantID: String { id + ":" + profile + ":" + TVPairQR.hexHash(Data(credential.utf8)) }
}

@MainActor
final class PairedTVs: ObservableObject {
    static let shared = PairedTVs()
    @Published private(set) var records: [PairedTV] = []
    @Published private(set) var inaccessible = false
    @Published var settingsEdits: [String: TVSettingEdit] = [:]

    fileprivate private(set) var recovering: [String: (URL?, Task<PairedTV, Error>)] = [:]

    private func current(_ saved: PairedTV) throws -> PairedTV {
        guard !inaccessible else { throw TVConnectionError.credentialStorage }
        guard let record = records.first(where: { $0.id == saved.id }),
              record.grantID == saved.grantID, record.endpoint == saved.endpoint, record.pending == saved.pending
        else { throw TVPairingError.pairingChanged }
        return record
    }

    func stage(_ grant: PairedTV, original: PairedTV?, previous: PairedTV?) throws -> PairedTV {
        guard recovering[grant.id] == nil else { throw TVPairingError.pairingChanged }
        if let original {
            _ = try current(original)
            guard try TVKeychain.replacement(for: original) == previous else { throw TVPairingError.pairingChanged }
            try TVKeychain.save(grant, to: TVKeychain.stage(original))
            return original
        }
        guard !records.contains(where: { $0.id == grant.id }) else { throw TVPairingError.pairingChanged }
        try save(grant)
        return grant
    }

    func recover(_ saved: PairedTV, scanned: TVPairQR? = nil) async throws -> PairedTV {
        _ = try current(saved)
        if let scanned, scanned.pin != saved.id { throw TVPairingError.pairingChanged }
        if let (_, task) = recovering[saved.id] { return try await task.value }
        let task = Task {
            defer { recovering[saved.id] = nil }
            return try await TVGrantRecovery.recover {
                try await self.confirm(saved, original: saved, scanned: scanned, replacement: false)
            } replacement: {
                _ = try self.current(saved)
                guard let stage = try TVKeychain.replacement(for: saved) else { return nil }
                return try await self.confirm(stage, original: saved, scanned: scanned, replacement: true)
            }
        }
        recovering[saved.id] = (scanned?.url, task)
        return try await task.value
    }

    private func confirm(_ grant: PairedTV, original: PairedTV, scanned: TVPairQR?, replacement: Bool) async throws -> PairedTV {
        let link = try TVConnection(scanned?.endpoint ?? grant.endpoint) { _ = try self.current(original) }
        defer { link.close() }
        let version = scanned?.wire
        var record = grant
        let identity = try await TVGrantRecovery.identity(local: TVProtocol.current.version, issued: grant.issued,
            scanned: version, acknowledged: grant.acknowledged == true, read: { try await link.identity(grant, scanned: version) },
            acknowledge: {
                let reply = try await link.request("pair-complete", as: [String: String].self, body: [:], credential: grant.credential)
                guard reply["state"] == "paired" else { throw TVConnectionError.unconfirmed }
            }, remember: {
                _ = try self.current(original)
                record.acknowledged = true
                if replacement { try TVKeychain.save(record, to: TVKeychain.stage(original)) } else { try self.save(record) }
            }, discard: {
                _ = try self.current(original)
                if replacement { try TVKeychain.discardReplacement(for: original) }
            })
        let current = try self.current(original)
        record.name = try identity.confirmedName(profile: current.profile, name: current.name, pending: current.pending)
        record.endpoint = scanned?.endpoint ?? grant.endpoint
        record.profile = identity.profile
        record.pending = false
        record.issued = nil
        record.acknowledged = nil
        if current != record { try save(record) }
        if replacement {
            do { try TVKeychain.discardReplacement(for: original) }
            catch { TVConnectionError.report(error, action: "Remove superseded grant metadata") }
        }
        return record
    }

    func contains(_ tv: PairedTV) -> Bool {
        !inaccessible && records.contains { !$0.pending && $0.endpoint == tv.endpoint && $0.grantID == tv.grantID }
    }

    func connection(to tv: PairedTV) throws -> TVConnection {
        try TVConnection(tv.endpoint) {
            guard self.contains(tv) else { throw TVPairingError.pairingChanged }
        }
    }

    func load() {
        do {
            records = try TVKeychain.load()
            inaccessible = false
        } catch {
            inaccessible = true
        }
    }

    private func save(_ record: PairedTV) throws {
        guard !inaccessible else { throw TVConnectionError.credentialStorage }
        let next = records.filter { $0.id != record.id } + [record]
        try TVKeychain.save(next)
        if let previous = records.first(where: { $0.id == record.id }), previous.grantID != record.grantID {
            settingsEdits[previous.grantID] = nil
        }
        records = next
    }

    func remove(_ record: PairedTV) throws {
        _ = try current(record)
        try TVKeychain.discardReplacement(for: record)
        let next = records.filter { $0.id != record.id }
        try TVKeychain.save(next)
        records = next
        settingsEdits[record.grantID] = nil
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
        guard let qr = try? TVPairQR.decode(input) else { failure = "invalid_qr"; return }
        failure = nil
        savedPhoneName = name
        code = ""
        task = Task {
            defer { task = nil; displayCode = nil }
            do {
                try await pair(qr, name: name)
                if !Task.isCancelled { dismiss() }
            } catch {
                TVConnectionError.report(error, action: "Pair TV")
                if !Task.isCancelled {
                    let fallback = error is URLError ? "tv_find_unavailable" : "pair_failed"
                    failure = TVPairingError.message(for: error, fallback: fallback)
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
        guard CompanionProtocol.shared.supportsPairedRemote(local: TVProtocol.current.version, peer: pair.wire) else {
            throw TVPairingError.protocolMismatch(pair.wire)
        }
        try await TVGrantRecovery.waitForScan(pair.url) { store.recovering[pair.pin] }
        let link = try TVConnection(pair.endpoint)
        defer { link.close() }
        let saved = store.records.first { $0.id == pair.pin }
        var previous: PairedTV?
        if let saved {
            do { _ = try await store.recover(saved, scanned: pair); return }
            catch where error as? TVPairingError == .denied || error as? TVConnectionError == .unconfirmed || error is URLError {
                TVConnectionError.report(error, action: "Rescan saved TV")
                guard pair.wire == TVProtocol.current.version || error as? TVPairingError == .denied else { throw error }
                previous = try TVKeychain.replacement(for: saved)
                guard error as? TVPairingError == .denied || saved.pending || previous != nil else { throw error }
            }
        }
        guard TVProtocol.current.version == pair.wire else {
            throw TVPairingError.protocolMismatch(pair.wire)
        }
        var bytes = Data(count: 32)
        let rngStatus = bytes.withUnsafeMutableBytes { (buffer: UnsafeMutableRawBufferPointer) in
            SecRandomCopyBytes(kSecRandomDefault, buffer.count, buffer.baseAddress!)
        }
        guard rngStatus == errSecSuccess else { throw TVConnectionError.invalid }
        let randomNonce = bytes.base64EncodedString().replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "")
        let scope = [pair.pin, pair.token, saved?.grantID ?? "", previous?.grantID ?? "", name].joined(separator: ":")
        var request = try TVKeychain.pairRequest(scope: TVPairQR.hexHash(Data(scope.utf8)), nonce: randomNonce)
        let nonce = request.nonce
        let digest = TVPairQR.hexHash(Data((pair.token + ":" + nonce).utf8))
        guard let first = UInt32(digest.prefix(8), radix: 16) else { throw TVConnectionError.invalid }
        let expected = String(format: "%06u", first % 1_000_000)
        try Task.checkCancellation()
        if !request.started {
            let started = try await link.request("pair", as: PairResponse.self,
                body: ["token": pair.token, "nonce": nonce, "name": name])
            guard started.state == "pending", started.code == expected else { throw TVConnectionError.unconfirmed }
            request.started = true
            try TVKeychain.save(request, to: TVKeychain.requestAccount)
        }
        displayCode = expected
        let deadline = ContinuousClock.now + .milliseconds(TVProtocol.current.pairWindowMillis)
        while ContinuousClock.now < deadline {
            try await Task.sleep(for: .seconds(1))
            let status = try await link.request("pair-status", as: PairResponse.self, body: ["token": pair.token, "nonce": nonce])
            if status.state == "pending" { continue }
            guard status.state == "approved", let id = status.id, let secret = status.secret,
                  TVPairQR.tokenShape(id), TVPairQR.tokenShape(secret) else { throw TVConnectionError.unconfirmed }
            let grant = PairedTV(endpoint: pair.endpoint, clientID: id, secret: secret, name: "TV", profile: "", pending: true, issued: TVProtocol.current.version)
            let original = try store.stage(grant, original: saved, previous: previous)
            _ = try await store.recover(original, scanned: pair)
            return
        }
        throw TVConnectionError.unconfirmed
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
