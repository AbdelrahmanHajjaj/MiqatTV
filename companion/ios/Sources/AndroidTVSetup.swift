import Foundation
import SwiftUI

@MainActor
final class AndroidTVSetup: ObservableObject {
    struct WirelessApproval: Identifiable {
        let id = UUID()
        let endpoint: String
        let fingerprint: String
        fileprivate let client: AndroidADB
    }

    @Published private var destination: TVSetupAddress
    var address: String {
        get { destination.value }
        set { destination.value = newValue }
    }
    @Published var port: String
    @Published var wireless: Bool {
        didSet { if !wireless { clearPairedConnectInstruction() } }
    }
    @Published var wirelessPort: String
    @Published var pairingPort: String
    @Published var pairingCode = ""
    @Published var wirelessApproval: WirelessApproval?
    @Published private var pairedHost: String?
    @Published private(set) var connected = false
    @Published private(set) var installed: UInt64?
    @Published private(set) var status: String?
    @Published private(set) var stage: String?
    @Published private(set) var fraction: Double?
    @Published private(set) var optionStatus: [AndroidTVOptions.ID: Bool] = [:]
    @Published private(set) var recoveryBackup: Data?
    @Published private(set) var cleanupReview: AndroidTVCleanup.Review?
    @Published var cleanupSelection: Set<String> = []
    @Published private(set) var cleanupResult: [String: AndroidTVCleanup.Outcome] = [:]
    @Published var personalization: AndroidTVPersonalization.Snapshot?
    private var client: AndroidADB?
    private var pairedGUID: String?
    private var rememberedPin: String?
    private let pairingPin: String?
    private let page: TVInstallerPage
    var verifiedProtocol: Int32?

    private var recordOwner: AndroidTVDebuggingRecord.Owner {
        pairingPin.map(AndroidTVDebuggingRecord.Owner.pairing) ?? .address(host)
    }
    private var task: Task<Void, Never>?

    var busy: Bool { stage != nil }
    var paired: Bool { pairedHost == host }
    private var host: String { address.trimmingCharacters(in: .whitespacesAndNewlines) }

    init(address: TVSetupAddress, port: Int = 5555, wireless: Bool = false, pairingPort: Int? = nil, pairedAction: PairedInstallerAction? = nil) {
        destination = address
        pairingPin = pairedAction?.androidPairingPin
        page = TVInstallerPage(pairedAction)
        self.port = wireless ? "5555" : String(port)
        self.wireless = wireless
        wirelessPort = wireless && port > 0 ? String(port) : ""
        self.pairingPort = pairingPort.map { String($0) } ?? ""
    }

    func reconnectRemembered() {
        guard !connected, !busy else { return }
        let record: AndroidTVDebuggingRecord?
        do { record = try recordOwner.forReconnection(at: host) }
        catch {
            TVConnection.reportFailure(error, action: "Read saved Android TV debugging connection")
            status = "tv_adb_failed"
            return
        }
        guard let saved = record else { return }
        wireless = saved.wireless
        rememberedPin = saved.pin
        if saved.wireless {
            wirelessPort = String(saved.port)
            pairedHost = host
            pairedGUID = saved.guid
        } else {
            port = String(saved.port)
        }
        connect()
    }

    private func clearPairedConnectInstruction() {
        if case .paired = destination, status == destination.wirelessPairingInstruction {
            status = nil
        }
    }

    func pairAgain() {
        clearPairedConnectInstruction()
        pairedHost = nil
        pairedGUID = nil
        rememberedPin = nil
        pairingCode = ""
    }

    func pairingInput() -> WirelessPairingInput? {
        guard wireless, !connected, !busy, wirelessApproval == nil else { return nil }
        guard TVEndpoint.isPrivateIPv4(host) else {
            status = "tv_adb_invalid_address"
            return nil
        }
        switch WirelessPairingInput.parse(port: pairingPort, code: pairingCode) {
        case let .success(input): return input
        case .failure(.port): status = "tv_adb_invalid_address"
        case .failure(.code): status = "tv_adb_pairing_failed"
        }
        return nil
    }

    func pair(_ input: WirelessPairingInput, onFailure: (@MainActor (String) -> Void)? = nil) {
        let host = self.host
        pairingCode = ""
        pairedHost = nil
        pairedGUID = nil
        rememberedPin = nil
        run("tv_adb_pairing") {
            do {
                let guid = try await AndroidADBPairing.pair(host: host, input: input)
                try Task.checkCancellation()
                self.pairedGUID = guid
                self.pairedHost = host
                self.status = self.destination.wirelessPairingInstruction
            } catch {
                guard !Task.isCancelled else { return }
                TVConnection.reportFailure(error, action: "Wireless TV pairing")
                let message = "tv_adb_pairing_failed"
                if let onFailure { onFailure(message) } else { self.status = message }
            }
        }
    }

    func connect() {
        guard !connected, !busy, wirelessApproval == nil else { return }
        let host = self.host
        let wireless = self.wireless
        let guid = pairedGUID
        guard !wireless || (paired && guid != nil) else {
            status = "tv_adb_wireless_required"
            return
        }
        guard TVEndpoint.isPrivateIPv4(host), let number = Int(wireless ? wirelessPort : port),
              (1...65535).contains(number), !wireless || number != Int(pairingPort) else {
            status = "tv_adb_invalid_address"
            return
        }
        run("tv_adb_connecting") {
            if wireless, let guid {
                let candidate = try await AndroidADB.openWireless(host: host, port: number)
                do {
                    let found = try await Self.installer(candidate.client).shell("getprop persist.adb.wifi.guid")
                    guard found == guid else { throw AndroidADB.Failure.authorization }
                    try Task.checkCancellation()
                    let pin = candidate.digest.map { String(format: "%02X", $0) }.joined(separator: ":")
                    if pin == self.rememberedPin {
                        try await self.finishConnect(candidate.client, pin: pin)
                        return
                    }
                    self.wirelessApproval = WirelessApproval(
                        endpoint: "\(host):\(number)",
                        fingerprint: pin,
                        client: candidate.client
                    )
                } catch {
                    await candidate.client.close()
                    throw error
                }
            } else {
                let opened = try await AndroidADB.open(host: host, port: number) { await self.requestApproval() }
                try await self.finishConnect(opened)
            }
        }
    }

    func approveWireless(_ candidate: WirelessApproval) {
        guard !connected, !busy, wireless, paired,
              candidate.endpoint == "\(host):\(Int(wirelessPort) ?? 0)" else { return }
        wirelessApproval = nil
        run("tv_adb_connecting") { try await self.finishConnect(candidate.client, pin: candidate.fingerprint) }
    }

    private func finishConnect(_ opened: AndroidADB, pin: String? = nil) async throws {
        do {
            let installer = Self.installer(opened)
            let version = try await installer.installedVersion()
            guard let number = Int(wireless ? wirelessPort : port) else { throw AndroidADB.Failure.authorization }
            func connection(_ device: String?) -> AndroidTVDebuggingRecord {
                .init(port: number, wireless: wireless, device: device, guid: wireless ? pairedGUID : nil, pin: pin, host: host)
            }
            if let pairingPin {
                guard version != nil else { throw AndroidTVInstallation.Failure.unconfirmed }
                if page.usesLegacyManagement(peer: verifiedProtocol) {
                    try await installer.confirmConnection(pairingPin, connection: connection(nil), legacyManagementDevice: {
                        try await Self.recovery(opened).deviceID()
                    })
                } else {
                    try await installer.confirmConnection(pairingPin, connection: connection(nil))
                }
            } else {
                let device: String?
                do { device = try await Self.recovery(opened).deviceID() }
                catch AndroidTVRecovery.Failure.unsupportedTV {
                    TVConnection.reportFailure(AndroidTVRecovery.Failure.unsupportedTV, action: "Read Android TV debugging serial")
                    device = nil
                }
                if let saved = try recordOwner.read(), saved.device == nil || device != saved.device {
                    throw AndroidADB.Failure.authorization
                }
                try Task.checkCancellation()
                if let device { try recordOwner.save(connection(device)) }
            }
            try Task.checkCancellation()
            client = opened
            installed = version
            connected = true
        } catch {
            await opened.close()
            throw error
        }
    }

    func install(_ package: TVPackageDownload.Package) {
        guard page != .manageApps, page == .setup || pairingPin != nil, let client, let version = package.version, !busy else { return }
        run("lg_sending") {
            try await Self.installer(client).install(package.url, version: version, pairedTo: self.pairingPin) { await self.report($0) }
            try Task.checkCancellation()
            self.installed = UInt64(version)
            self.optionStatus = [:]
            self.status = "lg_installed"
        }
    }

    func launch() {
        guard let client, installed != nil, !busy else { return }
        run("lg_launching") {
            try await Self.installer(client).launch()
            try Task.checkCancellation()
            self.status = "lg_launched"
        }
    }

    func configureTV() {
        guard let client, installed != nil, !busy else { return }
        run("tv_adb_configuring") {
            try await Self.recovery(client).configure()
            try Task.checkCancellation()
            self.status = "tv_adb_configured"
        }
    }

    func restoreTV() {
        guard let client, !busy else { return }
        run("tv_adb_restoring") {
            try await Self.recovery(client).restore()
            try Task.checkCancellation()
            self.resetCleanup()
            self.status = "tv_adb_restored"
        }
    }

    func reviewCleanup() {
        guard let client, installed != nil, !busy else { return }
        resetCleanup()
        run("tv_adb_cleanup_loading") {
            let review = try await Self.recovery(client).cleanupReview(catalog: AndroidTVCleanup.bundled)
            try Task.checkCancellation()
            self.cleanupReview = review
            self.cleanupSelection = Set(review.candidates.filter(\.suggested).map(\.id))
        }
    }

    func undoCleanup(_ names: [String]) {
        guard let client, !busy, !names.isEmpty else { return }
        run("tv_adb_restoring") {
            self.cleanupResult = [:]
            for name in names {
                try Task.checkCancellation()
                self.cleanupResult[name] = (try? await Self.recovery(client).restoreCleanupApp(name)) ?? .unknown
            }
            try Task.checkCancellation()
            self.cleanupReview = try? await Self.recovery(client).cleanupReview(catalog: AndroidTVCleanup.bundled)
            self.cleanupSelection = []
        }
    }

    func applyCleanup() {
        guard let client, installed != nil, !busy, !cleanupSelection.isEmpty else { return }
        let selection = cleanupSelection
        run("tv_adb_cleanup_working") {
            let outcomes = try await Self.recovery(client).clean(selection, catalog: AndroidTVCleanup.bundled)
            try Task.checkCancellation()
            self.cleanupResult = outcomes
            self.cleanupReview = try? await Self.recovery(client).cleanupReview(catalog: AndroidTVCleanup.bundled)
            try Task.checkCancellation()
            self.cleanupSelection = []
        }
    }

    func reviewPersonalization() {
        guard let client, installed != nil, !busy else { return }
        run("tv_adb_personal_loading") {
            let current = try await Self.personalizer(client).load()
            try Task.checkCancellation()
            self.personalization = current
        }
    }

    func savePersonalization(_ draft: AndroidTVPersonalization.Draft, from baseline: AndroidTVPersonalization.Snapshot) {
        guard let client, !busy, personalization?.id == baseline.id else { return }
        run("tv_adb_personal_saving") {
            try await Self.personalizer(client).save(draft, from: baseline)
            try Task.checkCancellation()
            self.personalization = nil
            self.resetCleanup()
            self.status = "tv_adb_personal_saved"
        }
    }

    func apply(_ option: AndroidTVOptions.Step) {
        guard let client, installed != nil, !busy else { return }
        run("tv_adb_applying_option") {
            let confirmed = try await option.apply(using: Self.installer(client))
            try Task.checkCancellation()
            self.optionStatus[option.id] = confirmed
        }
    }

    func prepareRecoveryBackup() {
        guard let client, !busy else { return }
        recoveryBackup = nil
        run("tv_adb_preparing_backup") {
            let data = try await Self.recovery(client).export()
            try Task.checkCancellation()
            self.recoveryBackup = data
        }
    }

    func finishRecoveryExport(failed: Bool = false) {
        recoveryBackup = nil
        if failed { status = "tv_adb_export_failed" }
    }

    func disconnect() {
        task?.cancel()
        task = nil
        verifiedProtocol = nil
        resetConnection()
        pairingCode = ""
        stage = nil
        fraction = nil
        status = "lg_reconnect"
    }

    private static func installer(_ client: AndroidADB) -> AndroidTVInstallation {
        AndroidTVInstallation { command, input, progress in
            try await client.exchange(command, input: input, progress: progress)
        }
    }

    private static func recovery(_ client: AndroidADB) -> AndroidTVRecovery {
        let installer = installer(client)
        return AndroidTVRecovery { command in try await installer.shell(command) }
    }

    private static func personalizer(_ client: AndroidADB) -> AndroidTVPersonalization {
        let installer = installer(client)
        return AndroidTVPersonalization(provider: .init { try await installer.shell($0) })
    }

    private func resetConnection() {
        if let client { Task { await client.close() } }
        if let candidate = wirelessApproval { Task { await candidate.client.close() } }
        wirelessApproval = nil
        client = nil
        connected = false
        installed = nil
        optionStatus = [:]
        recoveryBackup = nil
        resetCleanup()
        personalization = nil
    }

    private func resetCleanup() {
        cleanupReview = nil
        cleanupSelection = []
        cleanupResult = [:]
    }

    private func run(_ label: String, operation: @escaping @MainActor () async throws -> Void) {
        stage = label
        status = nil
        task = Task {
            defer {
                if !Task.isCancelled {
                    task = nil
                    stage = nil
                    fraction = nil
                }
            }
            do {
                try await operation()
            } catch AndroidADB.Failure.wirelessRequired {
                if !Task.isCancelled { status = "tv_adb_wireless_required" }
            } catch AndroidTVInstallation.Failure.downgrade {
                if !Task.isCancelled { status = "tv_adb_downgrade" }
            } catch let error as AndroidTVInstallation.Failure {
                guard !Task.isCancelled else { return }
                TVConnection.reportFailure(error, action: "Android TV installation")
                resetConnection()
                status = error.pairingMessage(peer: verifiedProtocol)
            } catch AndroidTVRecovery.Failure.noRecord {
                if !Task.isCancelled { status = "tv_adb_no_recovery" }
            } catch AndroidTVRecovery.Failure.unsupportedTV {
                if !Task.isCancelled { status = "tv_adb_setup_unsupported" }
            } catch AndroidTVRecovery.Failure.cleanupNotReady {
                if !Task.isCancelled { status = "tv_adb_cleanup_unavailable" }
            } catch AndroidTVPersonalization.Failure.changed {
                guard !Task.isCancelled else { return }
                personalization = nil
                status = "tv_adb_personal_changed"
            } catch AndroidTVPersonalization.Failure.unavailable {
                guard !Task.isCancelled else { return }
                personalization = nil
                status = "tv_adb_personal_unavailable"
            } catch AndroidTVPersonalization.Failure.unconfirmed {
                guard !Task.isCancelled else { return }
                personalization = nil
                status = "tv_adb_personal_unconfirmed"
            } catch {
                guard !Task.isCancelled else { return }
                TVConnection.reportFailure(error, action: "Android TV setup")
                resetConnection()
                status = "tv_adb_failed"
            }
        }
    }

    private func requestApproval() {
        if !Task.isCancelled { stage = "tv_adb_approval" }
    }

    private func report(_ update: AndroidTVInstallation.Stage) {
        guard !Task.isCancelled else { return }
        switch update {
        case .sending(let value): stage = "lg_sending"; fraction = value
        case .verifying: stage = "lg_verifying_install"; fraction = nil
        }
    }
}
