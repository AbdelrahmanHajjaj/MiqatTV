import Foundation
import MiqatKit

enum TVConnectionError: Error, Equatable {
    case invalid, unconfirmed, credentialStorage, remoteUnavailable, inventoryTemporarilyUnavailable, uncertainCommand, denied, unconfirmedProtocol
    case protocolMismatch(peer: Int32)

    static func isTemporaryNetwork(_ error: Error) -> Bool {
        guard let network = error as? URLError else { return false }
        switch network.code {
        case .notConnectedToInternet, .cannotConnectToHost, .networkConnectionLost,
             .timedOut, .cannotFindHost, .dnsLookupFailed: return true
        default: return false
        }
    }

    var mismatchedPeer: Int32? {
        if case let .protocolMismatch(peer) = self { return peer }
        return nil
    }

    static func httpFailure<Bytes: AsyncSequence>(status: Int, path: String, bytes: Bytes,
                                                  expectedLength: Int64, limit: Int) async throws -> Self?
        where Bytes.Element == UInt8 {
        switch status {
        case 200, Int(CompanionProtocol.shared.MISMATCH_STATUS): return nil
        case 403: return .denied
        case 404 where path == "remote": return .remoteUnavailable
        case 500..<600 where path == "remote": break
        default: return .unconfirmed
        }
        do {
            let body = try await readBody(bytes, expectedLength: expectedLength, limit: limit)
            guard expectedLength < 0 || expectedLength == Int64(body.count) else { throw Self.invalid }
        } catch let error as URLError where isTemporaryNetwork(error) {
            try Task.checkCancellation()
            throw URLError(.cannotParseResponse, userInfo: [NSUnderlyingErrorKey: error])
        }
        return .inventoryTemporarilyUnavailable
    }

    static func readBody<Bytes: AsyncSequence>(_ bytes: Bytes, expectedLength: Int64, limit: Int) async throws -> Data
        where Bytes.Element == UInt8 {
        guard expectedLength <= Int64(limit) else { throw Self.invalid }
        var body = Data()
        for try await byte in bytes {
            guard body.count < limit else { throw Self.invalid }
            body.append(byte)
        }
        try Task.checkCancellation()
        return body
    }

    static func invalidatesAccess(_ error: Error) -> Bool {
        let failure = error as? Self
        return failure?.mismatchedPeer != nil || failure == .unconfirmedProtocol || failure == .denied
    }

    static func requireCompleteReply(_ count: Int, expected: Int64, command: Bool) throws {
        guard expected > 0, Int64(count) == expected else {
            throw command ? Self.uncertainCommand : Self.unconfirmedProtocol
        }
    }
}

struct TVEndpoint: Codable, Equatable {
    let url: URL
    let pin: String
}

struct PairedTV: Codable, Equatable, Identifiable {
    var endpoint: TVEndpoint
    let clientID: String
    let secret: String
    var name: String
    var profile: String
    var pending: Bool
    var grantVersion: Int? = nil
    var id: String { endpoint.pin }
    var credential: String { clientID + "." + secret }

    func repairingAddress(_ endpoint: TVEndpoint) -> Self? {
        guard id == endpoint.pin else { return nil }
        var record = self
        record.endpoint = endpoint
        return record
    }

    @MainActor func reconnect(scannedVersion: Int?, localVersion: Int,
                              readIdentity: () async throws -> TVIdentity?,
                              complete: () async throws -> Bool) async throws -> Self {
        var expected = scannedVersion
        let identity: TVIdentity
        if let active = try await readIdentity() {
            identity = active
        } else {
            let rules = CompanionProtocol.shared
            let absent = Int(rules.NO_VERSION)
            guard let local = Int32(exactly: localVersion), let scanned = Int32(exactly: scannedVersion ?? absent),
                  let issued = Int32(exactly: grantVersion ?? absent),
                  rules.canCompletePendingGrant(local: local, pending: pending, scannedVersion: scanned, issuedVersion: issued)
            else { throw TVConnectionError.denied }
            let denied = try await complete()
            guard let active = try await readIdentity() else {
                throw denied ? TVConnectionError.denied : TVConnectionError.unconfirmed
            }
            expected = localVersion
            identity = active
        }
        let expectedProfile = pending && profile.isEmpty ? identity.profile : profile
        guard identity.verifiedVersion(savedProfile: expectedProfile, scannedVersion: expected) != nil
        else { throw TVConnectionError.unconfirmedProtocol }
        var record = self
        if pending {
            record.name = identity.name
            record.profile = identity.profile
            record.pending = false
            record.grantVersion = nil
        }
        return record
    }

    func samePairing(as other: Self) -> Bool {
        endpoint == other.endpoint && profile == other.profile && clientID == other.clientID
            && secret == other.secret && pending == other.pending && grantVersion == other.grantVersion
    }

    func confirmed(replacing saved: Self, latest: Self?) -> Self? {
        guard id == saved.id, let latest, latest.samePairing(as: saved) else { return nil }
        var confirmed = self
        if !latest.pending { confirmed.name = latest.name }
        return confirmed
    }
}

struct WirelessPairingInput {
    enum Failure: Error { case port, code }

    let port: UInt16
    let code: String

    private init(port: UInt16, code: String) {
        self.port = port
        self.code = code
    }

    static func parse(port: String, code: String) -> Result<Self, Failure> {
        guard let number = Int(port), let port = UInt16(exactly: number), port > 0 else { return .failure(.port) }
        let wire = AdbPairingWire.shared
        guard wire.password(code: code, exporter: KotlinByteArray(size: wire.exporterSize)) != nil else { return .failure(.code) }
        return .success(Self(port: port, code: code))
    }
}

struct InstallerVerification {
    var target: VerifiedInstallerTarget?
    private(set) var retry = 0
    private(set) var preparingWireless = false

    mutating func clear() {
        target?.wirelessCode.cancel()
        target = nil
    }

    mutating func refresh() {
        clear()
        retry += 1
    }

    mutating func selectWireless(_ enabled: Bool) {
        preparingWireless = enabled
        if enabled { refresh() }
        else { target?.wirelessCode.cancel() }
    }
}

enum InstallerVerificationFailure: Equatable {
    case unavailable, repair(String), status(String)

    init(_ error: Error, samePairing: Bool, statusMessage: String = "disconnected") {
        if !samePairing || Self.pairingRejected(error) {
            self = .repair("scan_other")
        } else if Self.temporarilyUnavailable(error) {
            self = .unavailable
        } else {
            self = .status(statusMessage)
        }
    }

    var message: String {
        switch self {
        case .unavailable: "disconnected"
        case .repair(let key), .status(let key): key
        }
    }

    static func temporarilyUnavailable(_ error: Error) -> Bool {
        error as? TVConnectionError == .unconfirmed || TVConnectionError.isTemporaryNetwork(error)
    }

    static func pairingRejected(_ error: Error) -> Bool {
        if error as? TVConnectionError == .denied { return true }
        guard let network = error as? URLError else { return false }
        switch network.code {
        case .cancelled, .userCancelledAuthentication, .serverCertificateHasBadDate, .serverCertificateUntrusted,
             .serverCertificateHasUnknownRoot, .serverCertificateNotYetValid, .clientCertificateRejected,
             .clientCertificateRequired: return true
        default: return false
        }
    }
}

struct VerifiedInstallerTarget {
    let tv: PairedTV
    let wirelessCode: WirelessCodeHandoff

    @MainActor func submitCode(_ input: WirelessPairingInput, for action: PairedInstallerAction, saved: PairedTV?, foreground: Bool,
                               nowMillis: Int64, pair: (WirelessPairingInput) -> Void) -> Bool {
        let selected = foreground && tv.profile == "android" && action.matches(tv) && action.matches(saved)
        guard wirelessCode.consume(nowMillis: nowMillis, sameTarget: selected) else { return false }
        pair(input)
        return true
    }
}

enum TVInstallerPage: Equatable {
    case packages, setup(TVPackagePlatform), updateOnTV, paired(PairedInstallerAction)

    static func update(_ tv: PairedTV) -> Self? {
        switch TVPackagePlatform(rawValue: tv.profile) {
        case .android: .updateOnTV
        case .lg: .paired(.updateLG(tv))
        case nil: nil
        }
    }

    var installer: TVPackagePlatform? {
        switch self {
        case .packages, .updateOnTV: nil
        case .setup(let platform): platform
        case .paired(.manageApps): .android
        case .paired(.updateLG): .lg
        }
    }

    var pairedAction: PairedInstallerAction? {
        if case let .paired(action) = self { return action }
        return nil
    }

    var updatesLG: Bool {
        if case .paired(.updateLG) = self { return true }
        return false
    }
}

enum PairedInstallerAction: Equatable {
    case updateLG(PairedTV)
    case manageApps(PairedTV)

    var tv: PairedTV {
        switch self {
        case let .updateLG(tv), let .manageApps(tv): tv
        }
    }

    func matches(_ saved: PairedTV?) -> Bool {
        !tv.pending && tv.confirmed(replacing: tv, latest: saved) != nil
    }

    @MainActor func authorize(saved: PairedTV?, verify: (PairedTV) async throws -> Int32) async throws -> (tv: PairedTV, version: Int32) {
        guard matches(saved) else { throw TVConnectionError.invalid }
        switch self {
        case .manageApps where tv.profile == "android", .updateLG where tv.profile == "lg": break
        default: throw TVConnectionError.invalid
        }
        let version = try await verify(tv)
        try Task.checkCancellation()
        return (tv, version)
    }
}

struct TVIdentity: Decodable {
    let protocolVersion: Int
    let profile: String
    let name: String
    private enum CodingKeys: String, CodingKey { case protocolVersion = "protocol", profile, name }
    func valid(for version: Int) -> Bool {
        protocolVersion == version && ["android", "lg"].contains(profile)
            && !name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && name.utf8.count <= 256
    }

    func verifiedVersion(savedProfile: String, scannedVersion: Int? = nil) -> Int32? {
        guard protocolVersion > 0, profile == savedProfile, valid(for: protocolVersion),
              scannedVersion == nil || scannedVersion == protocolVersion else { return nil }
        return Int32(exactly: protocolVersion)
    }
}

struct TVRemoteInventory {
    let version: Int32
    let state: TVRemoteState
    var pairing: PairedTV? = nil

    func canUseAdvertisement(_ command: String, value: String, on tv: PairedTV, local: Int32, verified: Int32,
                             allowed: [String], after error: Error) -> Bool {
        guard pairing?.samePairing(as: tv) == true, !tv.pending,
              CompanionProtocol.shared.canUseAdvertisedStop(command: command, local: local, authenticated: verified,
                                                           advertised: version),
              state.offers(command, value: value, allowed: allowed) else { return false }
        if error as? TVConnectionError == .inventoryTemporarilyUnavailable { return true }
        return TVConnectionError.isTemporaryNetwork(error)
    }

    @MainActor func perform(_ command: String, value: String, allowed: [String],
                            send: () async throws -> TVRemoteState.Result) async rethrows
        -> (inventory: Self, status: TVRemoteState.Result.Status, needsReadback: Bool) {
        guard state.offers(command, value: value, allowed: allowed) else { return (self, .unavailable, false) }
        let status = try await send().status
        return (self, status, CompanionProtocol.shared.refreshAfterCommand(status: status.rawValue))
    }

    func permits(_ command: String, value: String = "", fresh: Bool, allowed: [String]) -> Bool {
        (fresh || CompanionProtocol.shared.isStopCommand(command: command))
            && state.offers(command, value: value, allowed: allowed)
    }
}

struct TVRemoteState: Decodable {
    struct Input: Decodable { let value: String; let label: String }
    struct Media: Decodable { let kind: String?; let state: String }
    struct Result: Decodable {
        enum Status: String, Decodable { case accepted, busy, unavailable, uncertain }
        let status: Status
    }

    static let unavailable = Self(commands: [], inputs: [], media: nil)
    let commands: [String]
    let inputs: [Input]
    var media: Media?
    var input: String?

    func supported(allowed: [String]) -> Self? {
        guard Set(commands).count == commands.count,
              commands.allSatisfy({ CompanionProtocol.shared.validCommandId(id: $0) }),
              inputs.count <= 128, Set(inputs.map(\.value)).count == inputs.count,
              inputs.allSatisfy({ (1...2048).contains($0.value.utf16.count) && (1...255).contains($0.label.utf16.count) })
        else { return nil }
        return Self(commands: commands.filter(allowed.contains), inputs: inputs, media: media, input: input)
    }

    func offers(_ command: String, value: String = "", allowed: [String]) -> Bool {
        guard allowed.contains(command), commands.contains(command),
              CompanionProtocol.shared.acceptsCommandValue(command: command, value: value) else { return false }
        return value.isEmpty || inputs.contains(where: { $0.value == value })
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
