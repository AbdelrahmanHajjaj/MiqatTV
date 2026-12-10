import Foundation
import MiqatKit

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
    var id: String { endpoint.pin }
    var credential: String { clientID + "." + secret }

    func repairingAddress(_ endpoint: TVEndpoint, currentProtocol: Bool) -> Self? {
        guard id == endpoint.pin, !pending || currentProtocol else { return nil }
        var record = self
        record.endpoint = endpoint
        return record
    }

    func confirmed(replacing saved: Self, latest: Self?) -> Self? {
        guard id == saved.id, let latest, latest.endpoint == saved.endpoint,
              latest.clientID == saved.clientID, latest.secret == saved.secret,
              latest.profile == saved.profile, latest.pending == saved.pending else { return nil }
        var confirmed = self
        if !latest.pending { confirmed.name = latest.name }
        return confirmed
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

    func permits(_ command: String, value: String = "", fresh: Bool, allowed: [String]) -> Bool {
        (fresh || command == "radio.stop" || command == "tests.cancel")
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
