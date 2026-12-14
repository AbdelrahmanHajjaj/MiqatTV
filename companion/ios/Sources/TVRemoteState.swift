import Foundation
import MiqatKit
import OSLog

enum TVConnectionError: Error, Equatable {
    case invalid, unconfirmed, credentialStorage, remoteUnavailable, denied, unconfirmedProtocol, protocolMismatch(Int32)

    static func invalidatesAccess(_ error: Error) -> Bool {
        switch error as? Self {
        case .denied, .protocolMismatch, .unconfirmedProtocol: true
        default: false
        }
    }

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
        guard saved == profile else { throw TVConnectionError.denied }
    }

    func pairedVersion(profile: String, local: Int32, remote: Bool) throws -> Int32 {
        try verify(profile: profile)
        guard remote ? CompanionProtocol.shared.supportsPairedRemote(local: local, peer: protocolVersion) : local == protocolVersion
        else { throw TVConnectionError.protocolMismatch(protocolVersion) }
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
        if [401, 403].contains(http.statusCode) { throw TVConnectionError.denied }
        guard [200, 409].contains(http.statusCode) || (http.statusCode == 404 && path == "remote") else { throw TVConnectionError.unconfirmed }
        guard http.mimeType == "application/json", http.expectedContentLength <= Int64(limit)
        else { throw TVConnectionError.unconfirmed }
    }

    static func decode<Result: Decodable>(_ data: Data, http: HTTPURLResponse, path: String, local: Int32,
                                          expected: Int32?, as type: Result.Type) throws -> Result {
        let complete = http.expectedContentLength == Int64(data.count)
        guard complete || http.expectedContentLength < 0 else { throw TVConnectionError.unconfirmed }
        guard !data.contains(0), let object = try JSONSerialization.jsonObject(with: data) as? [String: Any],
              fieldCount(data) == fieldCount(try JSONSerialization.data(withJSONObject: object))
        else { throw TVConnectionError.unconfirmedProtocol }
        let decoder = JSONDecoder()
        let rules = CompanionProtocol.shared
        let header = http.value(forHTTPHeaderField: rules.HEADER)
        let peer = header == nil ? rules.LEGACY_VERSION : rules.advertisedVersion(header: header)
        if http.statusCode == 409, try decoder.decode([String: String].self, from: data) == ["error": "protocol-mismatch"] {
            guard complete, header != nil, peer > 0, peer != local, peer != expected else { throw TVConnectionError.unconfirmedProtocol }
            throw TVConnectionError.protocolMismatch(peer)
        }
        let missingRemote = path == "remote" && http.statusCode == 404
        guard http.statusCode == 200 || missingRemote else { throw TVConnectionError.unconfirmed }
        guard peer > 0, header != nil || complete else { throw TVConnectionError.unconfirmedProtocol }
        if path == "info" {
            let result = try decoder.decode(type, from: data)
            guard complete, let identity = result as? TVIdentity, identity.protocolVersion == peer,
                  ["android", "lg"].contains(identity.profile), identity.name.utf8.count <= 256,
                  !identity.name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            else { throw TVConnectionError.unconfirmedProtocol }
            if let expected, expected != peer { throw TVConnectionError.protocolMismatch(peer) }
            return result
        }
        guard peer == expected else { throw TVConnectionError.unconfirmedProtocol }
        if missingRemote { throw TVConnectionError.remoteUnavailable }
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
