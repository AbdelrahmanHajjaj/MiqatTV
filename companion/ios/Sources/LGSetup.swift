import CryptoKit
import Foundation
import MiqatKit
import SwiftUI

@MainActor
final class LGSetup: ObservableObject {
    struct Candidate: Identifiable {
        let address: String
        let hostKey: Data
        var id: String { address }
        var fingerprint: String {
            "SHA256:" + Data(SHA256.hash(data: hostKey)).base64EncodedString().replacingOccurrences(of: "=", with: "")
        }
    }

    private static let lastAddress = "lg-installation-address"
    @Published private var destination: TVSetupAddress
    var address: String {
        get { destination.value }
        set { destination.value = newValue }
    }
    @Published private(set) var passphrase = ""
    @Published var remember = false
    @Published var approval: Candidate?
    @Published private(set) var savedPassphrase = false
    @Published private(set) var hasIdentity = false
    @Published private(set) var connected = false
    @Published private(set) var installed: String?
    @Published private(set) var status: String?
    @Published private(set) var rejectedConnection = false
    @Published private(set) var storageError = false
    @Published private(set) var stage: String?
    @Published private(set) var fraction: Double?
    private var client: LGSSH?
    private var task: Task<Void, Never>?
    private let retryPassphrase = LgGuidePassphrase()

    init(address: TVSetupAddress) {
        destination = address.restoring(UserDefaults.standard.string(forKey: Self.lastAddress))
    }

    var busy: Bool { stage != nil }
    var updateConnection: LGSSH? { connected ? client : nil }

    func refreshInstalled(on connection: LGSSH) async throws -> String? {
        let current = try await LGInstallation(transport: connection).refreshInstalledVersion(
            isCurrent: { self.updateConnection === connection }, disconnect: { self.closeConnection() })
        try Task.checkCancellation()
        guard updateConnection === connection else { throw CancellationError() }
        installed = current
        return current
    }

    func refreshIdentity() {
        let record: LGInstallCredentials.Record?
        do {
            if let host = LGSSH.privateAddress(address) { record = try LGInstallCredentials.load(host) }
            else { record = nil }
            storageError = false
        } catch {
            record = nil
            storageError = true
        }
        hasIdentity = record != nil
        savedPassphrase = record?.passphrase != nil
        remember = savedPassphrase
    }

    func connect(for tv: PairedTV?) {
        guard !connected, !busy else { return }
        guard let host = LGSSH.privateAddress(address) else { status = "lg_invalid_host"; return }
        let record: LGInstallCredentials.Record?
        do { record = try LGInstallCredentials.load(host) }
        catch { storageError = true; return }

        let pairing = tv.map { TVPairQR.hexHash(Data(($0.endpoint.url.absoluteString + "/" + $0.id + "/" + $0.credential).utf8)) }
        let hostKey = record?.hostKey.base64EncodedString()
        let phrase = retryPassphrase.forConnection(pairing: pairing, hostKey: hostKey, entered: passphrase, saved: record?.passphrase)
        guard !phrase.isEmpty else { status = "lg_passphrase_required"; return }
        let keep = remember
        rejectedConnection = false
        run("lg_connecting") {
            let opened = try await LGDeveloperMode.connect(address: host, approvedKey: record?.hostKey, passphrase: phrase)
            var accepted = false
            defer { if !accepted { opened.close() } }
            let version = try await LGInstallation(transport: opened).confirmConnection(self.retryPassphrase,
                pairing: pairing, hostKey: hostKey, phrase: phrase, remember: keep)
            try Task.checkCancellation()
            self.passphrase = ""
            var saved = record
            if saved?.passphrase != (keep ? phrase : nil) {
                saved?.passphrase = keep ? phrase : nil
                if let saved {
                    do {
                        try LGInstallCredentials.save(saved, for: host)
                        self.savedPassphrase = saved.passphrase != nil
                        self.storageError = false
                    } catch {
                        self.storageError = true
                    }
                }
            }
            if keep && self.savedPassphrase { UserDefaults.standard.set(host, forKey: Self.lastAddress) }
            else if UserDefaults.standard.string(forKey: Self.lastAddress) == host {
                UserDefaults.standard.removeObject(forKey: Self.lastAddress)
            }
            self.client = opened
            accepted = true
            self.connected = true
            self.installed = version
            self.status = "lg_connected"
        }
    }

    func approve(_ candidate: Candidate, for tv: PairedTV?) {
        guard !busy, !connected, LGSSH.privateAddress(address) == candidate.address else { return }
        do {
            guard try LGInstallCredentials.load(candidate.address) == nil else { return }
            try LGInstallCredentials.save(.init(hostKey: candidate.hostKey, passphrase: nil), for: candidate.address)
            hasIdentity = true
            storageError = false
            connect(for: tv)
        } catch {
            storageError = true
        }
    }

    func forgetIdentity() {
        guard !busy, !connected, let host = LGSSH.privateAddress(address) else { return }
        do {
            try LGInstallCredentials.forget(host)
            if UserDefaults.standard.string(forKey: Self.lastAddress) == host {
                UserDefaults.standard.removeObject(forKey: Self.lastAddress)
            }
            approval = nil
            clearPassphrase()
            status = nil
            refreshIdentity()
        } catch {
            storageError = true
        }
    }

    func install(_ package: TVPackageDownload.Package, verifyUpdate: LGInstallation.UpdateCheck?, invalidated: @escaping @MainActor () -> Void) {
        guard let client, let version = package.version, !busy else { return }
        run("lg_sending") {
            try await package.install(on: LGInstallation(transport: client), verifyUpdate: verifyUpdate, invalidated: invalidated) { update in
                await self.report(update)
            }
            try Task.checkCancellation()
            self.installed = version
            self.status = "lg_installed"
        }
    }

    func launch(ifAuthorized authorize: @escaping @MainActor () async -> Bool) {
        guard let client, installed != nil, !busy else { return }
        run("lg_launching") {
            guard try await LGInstallation(transport: client).launch(ifAuthorized: authorize) else { return }
            try Task.checkCancellation()
            self.status = "lg_launched"
        }
    }

    func disconnect() {
        clearPassphrase()
        closeConnection()
    }

    func clearPassphrase() {
        passphrase = ""
        retryPassphrase.clear()
    }

    func editPassphrase(_ value: String) {
        retryPassphrase.clear()
        passphrase = value
    }

    func closeConnection() {
        task?.cancel()
        task = nil
        approval = nil
        resetConnection()
        stage = nil
        fraction = nil
        status = "lg_reconnect"
    }

    private func resetConnection() {
        client?.close()
        client = nil
        connected = false
        installed = nil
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
            } catch LGSSH.Failure.approveHostKey(let key) {
                guard !Task.isCancelled, let host = LGSSH.privateAddress(address) else { return }
                approval = Candidate(address: host, hostKey: key)
            } catch LGSSH.Failure.changedHostKey {
                guard !Task.isCancelled else { return }
                TVConnectionError.report(LGSSH.Failure.changedHostKey, action: "Checking the LG SSH host key")
                if case .paired = destination { clearPassphrase() }
                status = "lg_changed_key"
            } catch LGSSH.Failure.authentication {
                guard !Task.isCancelled else { return }
                TVConnectionError.report(LGSSH.Failure.authentication, action: "Authenticating LG Developer Mode")
                if case .paired = destination { clearPassphrase() }
                resetConnection()
                status = "lg_failed"
            } catch LGInstallation.Failure.downgrade {
                if !Task.isCancelled { status = "lg_downgrade" }
            } catch {
                guard !Task.isCancelled else { return }
                TVConnectionError.report(error, action: "LG Developer Mode operation")
                if label == "lg_connecting" {
                    rejectedConnection = (error as? LGInstallation.Failure).map { $0 != .disconnected } ?? (error is DecodingError)
                }
                resetConnection()
                status = (error as? LGInstallation.Failure) == .installBusy ? "lg_install_pending" : "lg_failed"
            }
        }
    }

    private func report(_ update: LGInstallation.Stage) {
        guard !Task.isCancelled else { return }
        fraction = nil
        switch update {
        case .sending(let value): stage = "lg_sending"; fraction = value
        case .checkingTransfer: stage = "lg_checking_transfer"
        case .installing: stage = "lg_installing"
        case .verifyingVersion: stage = "lg_verifying_install"
        }
    }
}
