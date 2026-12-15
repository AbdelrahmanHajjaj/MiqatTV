import Foundation
import MiqatKit
import OSLog

enum TVPairingError: Error, Equatable {
    case denied, pairingChanged, protocolMismatch(Int32)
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
    case invalid, unconfirmed, credentialStorage, remoteUnavailable

    static func report(_ error: Error, action: String) {
        Logger(subsystem: "tv.miqat.ios", category: "Companion LAN").warning("\(action, privacy: .public) failed (\((error as NSError).code))")
    }
}

struct TVIdentity: Decodable {
    let protocolVersion: Int32
    let profile: String
    let name: String
    private enum CodingKeys: String, CodingKey { case protocolVersion = "protocol", profile, name }

    func verify(profile saved: String) throws {
        guard saved == profile else { throw TVConnectionError.unconfirmed }
    }

    func confirmedName(profile savedProfile: String, name savedName: String, pending: Bool) throws -> String {
        if pending && savedProfile.isEmpty { return savedName == "TV" ? name : savedName }
        try verify(profile: savedProfile)
        return savedName
    }

    func pairedVersion(profile: String, local: Int32, remote: Bool) throws -> Int32 {
        try verify(profile: profile)
        guard remote ? CompanionProtocol.shared.supportsPairedRemote(local: local, peer: protocolVersion) : local == protocolVersion
        else { throw TVPairingError.protocolMismatch(protocolVersion) }
        return protocolVersion
    }
}

enum TVPeerResponse {
    private static func fieldCount(_ data: Data) -> Int {
        var fields = 0, quoted = false, escaped = false
        for byte in data {
            if escaped { escaped = false }
            else if byte == 92 && quoted { escaped = true }
            else if byte == 34 { quoted.toggle() }
            else if byte == 58 && !quoted { fields += 1 }
        }
        return fields
    }

    static func validate(_ http: HTTPURLResponse, path: String, limit: Int) throws {
        let refused = [401, 403].contains(http.statusCode)
        if refused && path != "info" { throw TVPairingError.denied }
        guard refused || [200, 409].contains(http.statusCode) || (http.statusCode == 404 && path == "remote") else { throw TVConnectionError.unconfirmed }
        guard http.mimeType == "application/json", http.expectedContentLength <= Int64(limit)
        else { throw TVConnectionError.unconfirmed }
    }

    static func decode<Result: Decodable>(_ data: Data, http: HTTPURLResponse, path: String, local: Int32,
                                          expected: Int32?, pending: Bool = false, as type: Result.Type) throws -> Result {
        let complete = http.expectedContentLength == Int64(data.count)
        guard complete || http.expectedContentLength < 0 else { throw TVConnectionError.unconfirmed }
        guard !data.contains(0), let object = try JSONSerialization.jsonObject(with: data) as? [String: Any],
              fieldCount(data) == fieldCount(try JSONSerialization.data(withJSONObject: object))
        else { throw TVConnectionError.unconfirmed }
        let decoder = JSONDecoder()
        let rules = CompanionProtocol.shared
        let header = http.value(forHTTPHeaderField: rules.HEADER)
        let peer = header == nil ? rules.LEGACY_VERSION : rules.advertisedVersion(header: header)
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
        guard peer == expected else { throw TVConnectionError.unconfirmed }
        if http.statusCode == 404 { throw TVConnectionError.remoteUnavailable }
        return try decoder.decode(type, from: data)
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
              commands.allSatisfy({ $0.range(of: #"\A[a-z]+\.[a-z-]+\z"#, options: .regularExpression) != nil }),
              inputs.count <= 128, Set(inputs.map(\.value)).count == inputs.count,
              inputs.allSatisfy({ (1...2048).contains($0.value.utf16.count) && (1...255).contains($0.label.utf16.count) })
        else { return nil }
        return Self(commands: commands.filter(allowed.contains), inputs: inputs, media: media, input: input)
    }

    func permits(_ command: String, value: String = "", fresh: Bool, allowed: [String]) -> Bool {
        guard allowed.contains(command), commands.contains(command), value.utf16.count <= 2048 else { return false }
        if !value.isEmpty {
            guard command == "device.inputs", inputs.contains(where: { $0.value == value }) else { return false }
        }
        return fresh || command == "radio.stop" || command == "tests.cancel"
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
