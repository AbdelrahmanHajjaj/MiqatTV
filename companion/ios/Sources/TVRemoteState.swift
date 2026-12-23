import Combine
import Foundation
import MiqatKit
import OSLog

enum TVPairingError: Error, Equatable {
    case denied, pairingChanged, protocolMismatch(Int32)
}

struct WirelessPairingInput {
    enum Failure: Error { case port, code }
    let port: UInt16
    let code: String

    init(port: String, code: String) throws {
        guard let number = UInt16(port), number > 0 else { throw Failure.port }
        let wire = AdbPairingWire.shared
        guard wire.password(code: code, exporter: KotlinByteArray(size: wire.exporterSize)) != nil else {
            throw Failure.code
        }
        self.port = number
        self.code = code
    }
}

@MainActor final class TVAppGrant {
    let current: @MainActor () -> Bool
    private let read: @MainActor () async throws -> TVIdentity
    private let local: Int32
    private let profile: String
    private var verifiedAt: TimeInterval?

    init(local: Int32, profile: String = "android", current: @escaping @MainActor () -> Bool, read: @escaping @MainActor () async throws -> TVIdentity) {
        self.local = local
        self.profile = profile
        self.current = current
        self.read = read
    }

    func needsScan(_ error: Error) -> Bool {
        guard current() else { return true }
        if let failure = error as? TVPairingError { return failure == .denied || failure == .pairingChanged }
        guard let failure = error as? URLError else { return false }
        switch failure.code {
        case .serverCertificateUntrusted, .serverCertificateHasBadDate, .serverCertificateHasUnknownRoot,
             .serverCertificateNotYetValid, .secureConnectionFailed, .userCancelledAuthentication,
             .clientCertificateRejected, .clientCertificateRequired: return true
        case .cancelled: return !Task.isCancelled
        default: return false
        }
    }

    @discardableResult
    func verify() async throws -> TVIdentity {
        verifiedAt = nil
        try Task.checkCancellation()
        guard current() else { throw TVPairingError.pairingChanged }
        let identity = try await read()
        try Task.checkCancellation()
        guard current(), identity.profile == profile else { throw TVPairingError.pairingChanged }
        _ = try identity.pairedVersion(profile: profile, local: local, remote: profile == "lg")
        if profile == "android" { verifiedAt = ProcessInfo.processInfo.systemUptime }
        return identity
    }

    func submit(port: String, code: String, window: TimeInterval) throws -> WirelessPairingInput {
        let input = try WirelessPairingInput(port: port, code: code)
        defer { verifiedAt = nil }
        guard current() else { throw TVPairingError.pairingChanged }
        guard let verifiedAt, ProcessInfo.processInfo.systemUptime - verifiedAt < window else {
            throw TVConnectionError.unconfirmed
        }
        return input
    }
}

enum TVGrantRecovery: Error {
    case forbidden, unauthorized

    @MainActor static func waitForScan<T: Sendable>(_ url: URL, active: () -> (URL?, Task<T, Error>)?) async throws {
        while let (endpoint, task) = active(), endpoint != url {
            let (completion, signal) = AsyncStream<Void>.makeStream()
            Task {
                _ = await task.result
                signal.finish()
            }
            var iterator = completion.makeAsyncIterator()
            _ = await iterator.next()
            try Task.checkCancellation()
        }
    }

    @MainActor static func recover<T>(original: () async throws -> T, replacement: () async throws -> T?) async throws -> T {
        do { return try await original() }
        catch where error as? TVPairingError == .denied || error is URLError || error as? TVConnectionError == .unconfirmed {
            TVConnectionError.report(error, action: "Recover original TV grant")
            let originalError = error
            do { if let confirmed = try await replacement() { return confirmed } }
            catch TVPairingError.denied { TVConnectionError.report(TVPairingError.denied, action: "Recover replacement") }
            throw originalError
        }
    }

    @MainActor static func identity(local: Int32, issued: Int32?, scanned: Int32?, acknowledged: Bool,
                                    read: () async throws -> TVIdentity, acknowledge: () async throws -> Void,
                                    remember: () throws -> Void, discard: () throws -> Void) async throws -> TVIdentity {
        do { return try await read() }
        catch let refusal as TVGrantRecovery {
            TVConnectionError.report(refusal, action: "Read pending grant")
            if acknowledged { try discard(); throw TVPairingError.denied }
            guard case .forbidden = refusal,
                  CompanionProtocol.shared.canCompletePendingGrant(local: local, pending: true, issued: issued ?? 0,
                                                                    scanned: scanned ?? 0) else { throw TVPairingError.denied }
        }
        var paired = false
        do { try await acknowledge(); paired = true }
        catch let error as TVPairingError where error != .denied { throw error }
        catch {
            TVConnectionError.report(error, action: "Acknowledge pending grant")
            try Task.checkCancellation()
        }
        if paired { try remember() }
        do { return try await read() }
        catch let error as TVGrantRecovery {
            TVConnectionError.report(error, action: "Confirm pending grant")
            if paired { try discard() }
            throw TVPairingError.denied
        }
    }
}

enum TVConnectionError: Error, Equatable {
    case invalid, unconfirmed, credentialStorage, remoteUnavailable, temporaryInventory

    static func report(_ error: Error, action: String) {
        Logger(subsystem: "tv.miqat.ios", category: "Companion LAN").warning("\(action, privacy: .public) failed (\((error as NSError).code))")
    }
}

struct TVIdentity: Decodable {
    let protocolVersion: Int32
    let profile: String
    let name: String
    var version: String?
    private enum CodingKeys: String, CodingKey { case protocolVersion = "protocol", profile, name, version }

    func verify(profile saved: String) throws {
        guard saved == profile else { throw TVConnectionError.unconfirmed }
    }

    func confirmedName(profile savedProfile: String, name savedName: String, pending: Bool) throws -> String {
        if pending && savedProfile.isEmpty { return savedName == "TV" ? name : savedName }
        try verify(profile: savedProfile)
        return savedName
    }

    func pairedVersion(profile: String, local: Int32, remote: Bool) throws -> Int32 {
        if remote {
            guard profile == self.profile else { throw TVPairingError.pairingChanged }
        } else { try verify(profile: profile) }
        guard remote ? CompanionProtocol.shared.supportsPairedRemote(local: local, peer: protocolVersion) : local == protocolVersion
        else { throw TVPairingError.protocolMismatch(protocolVersion) }
        return protocolVersion
    }
}

func jsonFieldCount(_ data: Data) -> Int {
    var fields = 0, quoted = false, escaped = false
    for byte in data {
        if escaped { escaped = false }
        else if byte == 92 && quoted { escaped = true }
        else if byte == 34 { quoted.toggle() }
        else if byte == 58 && !quoted { fields += 1 }
    }
    return fields
}

enum TVPeerResponse {
    static func validate(_ http: HTTPURLResponse, path: String, limit: Int) throws {
        let refused = [401, 403].contains(http.statusCode)
        if refused && path != "info" { throw TVPairingError.denied }
        if path == "command" && http.statusCode == 404 { throw TVConnectionError.remoteUnavailable }
        guard http.expectedContentLength <= Int64(limit) else { throw TVConnectionError.unconfirmed }
        if path == "remote" {
            if let length = http.value(forHTTPHeaderField: "Content-Length") {
                guard length.utf8.allSatisfy({ (48...57).contains($0) }), Int64(length) == http.expectedContentLength,
                      http.value(forHTTPHeaderField: "Transfer-Encoding") == nil else { throw TVConnectionError.invalid }
            }
            if (500..<600).contains(http.statusCode) { return }
        }
        guard refused || [200, 409].contains(http.statusCode) || (http.statusCode == 404 && path == "remote") else { throw TVConnectionError.unconfirmed }
        guard http.mimeType == "application/json" else { throw TVConnectionError.unconfirmed }
    }

    static func read<Bytes: AsyncSequence>(_ bytes: Bytes, http: HTTPURLResponse, path: String, limit: Int) async throws -> Data
        where Bytes.Element == UInt8 {
        try validate(http, path: path, limit: limit)
        var data = Data()
        for try await byte in bytes {
            guard data.count < limit else { throw TVConnectionError.invalid }
            data.append(byte)
        }
        return data
    }

    static func decode<Result: Decodable>(_ data: Data, http: HTTPURLResponse, path: String, local: Int32,
                                          expected: Int32?, pending: Bool = false, as type: Result.Type) throws -> Result {
        let complete = http.expectedContentLength == Int64(data.count)
        guard complete || http.expectedContentLength < 0 else { throw TVConnectionError.unconfirmed }
        let rules = CompanionProtocol.shared
        let header = http.value(forHTTPHeaderField: rules.HEADER)
        let peer = header == nil ? rules.LEGACY_VERSION : rules.advertisedVersion(header: header)
        if path == "remote" && (500..<600).contains(http.statusCode) {
            guard peer > 0 else { throw TVConnectionError.unconfirmed }
            if header != nil && peer != expected { throw TVPairingError.protocolMismatch(peer) }
            throw TVConnectionError.temporaryInventory
        }
        guard !data.contains(0), let object = try JSONSerialization.jsonObject(with: data) as? [String: Any],
              jsonFieldCount(data) == jsonFieldCount(try JSONSerialization.data(withJSONObject: object))
        else { throw TVConnectionError.unconfirmed }
        let decoder = JSONDecoder()
        if http.statusCode == 409 {
            guard object as? [String: String] == ["error": "protocol-mismatch"], complete, header != nil,
                  peer > 0, peer != local, peer != expected else { throw TVConnectionError.unconfirmed }
            throw TVPairingError.protocolMismatch(peer)
        }
        guard peer > 0, header != nil || complete else { throw TVConnectionError.unconfirmed }
        if path == "info" {
            guard complete else { throw TVConnectionError.unconfirmed }
            if [401, 403].contains(http.statusCode) {
                guard pending && peer == local else { throw TVPairingError.denied }
                throw http.statusCode == 403 ? TVGrantRecovery.forbidden : TVGrantRecovery.unauthorized
            }
            let result = try decoder.decode(type, from: data)
            guard let identity = result as? TVIdentity, identity.protocolVersion == peer,
                  ["android", "lg"].contains(identity.profile), identity.name.utf8.count <= 256,
                  !identity.name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            else { throw TVConnectionError.unconfirmed }
            if let expected, expected != peer { throw TVPairingError.protocolMismatch(peer) }
            return result
        }
        guard peer == expected else {
            if path == "remote" || path == "command" { throw TVPairingError.protocolMismatch(peer) }
            throw TVConnectionError.unconfirmed
        }
        if http.statusCode == 404 { throw TVConnectionError.remoteUnavailable }
        return try decoder.decode(type, from: data)
    }
}

struct TVRemoteClient {
    let grant: String
    let local: Int32
    let allowed: [String]
    let identity: @MainActor () async throws -> Int32
    let inventory: @MainActor (Int32) async throws -> TVRemoteState
    let post: @MainActor (Int32, String, String) async throws -> TVRemoteState.Result
}

@MainActor final class TVRemoteSession: ObservableObject {
    @Published private(set) var state: TVRemoteState?
    private var offer: (grant: String, version: Int32)?

    func failed(_ error: Error) {
        if error as? TVConnectionError == .temporaryInventory { return }
        offer = nil
        if error is TVPairingError || error as? TVConnectionError == .remoteUnavailable {
            state = nil
        } else if let error = error as? URLError {
            switch error.code {
            case .serverCertificateUntrusted, .serverCertificateHasBadDate, .serverCertificateHasUnknownRoot,
                 .serverCertificateNotYetValid, .secureConnectionFailed, .userCancelledAuthentication,
                 .clientCertificateRejected, .clientCertificateRequired:
                state = nil
            case .cancelled where !Task.isCancelled: state = nil
            default: break
            }
        }
    }

    @discardableResult
    func refresh(_ client: TVRemoteClient, stopping: Bool = false) async throws -> Int32 {
        do {
            try Task.checkCancellation()
            if let offer, offer.grant != client.grant { failed(TVPairingError.pairingChanged) }
            let version = try await client.identity()
            try Task.checkCancellation()
            let inventory: TVRemoteState
            do {
                inventory = try await client.inventory(version)
            } catch TVConnectionError.temporaryInventory {
                try Task.checkCancellation()
                let stops = (state?.commands ?? []).filter {
                    guard let offer, offer.grant == client.grant else { return false }
                    return CompanionProtocol.shared.canUseAdvertisedStop(command: $0, local: client.local,
                        authenticated: version, advertised: offer.version)
                }
                state = TVRemoteState(commands: stops, inputs: [], media: nil)
                if stops.isEmpty { offer = nil }
                guard stopping, !stops.isEmpty else { throw TVConnectionError.temporaryInventory }
                TVConnectionError.report(TVConnectionError.temporaryInventory, action: "Refresh advertised TV stops")
                return version
            } catch TVConnectionError.remoteUnavailable {
                TVConnectionError.report(TVConnectionError.remoteUnavailable, action: "Read remote inventory")
                inventory = .unavailable
            }
            try Task.checkCancellation()
            guard let supported = inventory.supported(allowed: client.allowed) else { throw TVConnectionError.invalid }
            state = supported
            offer = supported.commands.isEmpty ? nil : (client.grant, version)
            return version
        } catch {
            failed(error)
            throw error
        }
    }

    func command(_ id: String, value: String, on client: TVRemoteClient) async throws
        -> (status: TVRemoteState.Result.Status, readbackError: Error?) {
        let version = try await refresh(client, stopping: CompanionProtocol.shared.isStopCommand(command: id))
        try Task.checkCancellation()
        let status: TVRemoteState.Result.Status
        if state?.permits(id, value: value, fresh: true, allowed: client.allowed) == true {
            do { status = try await client.post(version, id, value).status }
            catch {
                failed(error)
                throw error
            }
            if status == .unavailable { offer = nil }
        } else {
            status = .unavailable
        }
        try Task.checkCancellation()
        if CompanionProtocol.shared.refreshAfterCommand(status: status.rawValue) {
            do { try await refresh(client) }
            catch {
                TVConnectionError.report(error, action: "TV remote readback")
                return (status, error)
            }
        }
        return (status, nil)
    }
}

struct TVRemoteState: Decodable {
    struct Input: Decodable { let value: String; let label: String }
    struct Media: Decodable { let kind: String?; let state: String }
    struct Update: Decodable { let installed: Int64; let state: String; let percent: Int }
    struct Result: Decodable {
        enum Status: String, Decodable { case accepted, busy, unavailable, uncertain }
        let status: Status
    }

    static let unavailable = Self(commands: [], inputs: [], media: nil)
    let commands: [String]
    let inputs: [Input]
    var media: Media?
    var input: String?
    var update: Update?

    func supported(allowed: [String]) -> Self? {
        guard Set(commands).count == commands.count,
              commands.allSatisfy({ $0.range(of: #"\A[a-z]+\.[a-z-]+\z"#, options: .regularExpression) != nil }),
              inputs.count <= 128, Set(inputs.map(\.value)).count == inputs.count,
              inputs.allSatisfy({ (1...2048).contains($0.value.utf16.count) && (1...255).contains($0.label.utf16.count) })
        else { return nil }
        return Self(commands: commands.filter(allowed.contains), inputs: inputs, media: media, input: input, update: update)
    }

    func permits(_ command: String, value: String = "", fresh: Bool, allowed: [String]) -> Bool {
        guard allowed.contains(command), commands.contains(command), value.utf16.count <= 2048 else { return false }
        if !value.isEmpty {
            guard command == "device.inputs", inputs.contains(where: { $0.value == value }) else { return false }
        }
        return fresh || CompanionProtocol.shared.isStopCommand(command: command)
    }

    func statusKey(for kind: String) -> String? {
        guard let media, media.kind == kind else { return nil }
        switch media.state {
        case "loading": return "loading_controls"
        case "playing": return "phone_playing"
        case "paused": return kind == "radio" ? "phone_radio_paused" : "phone_paused"
        default: return nil
        }
    }
}
