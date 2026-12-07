import Foundation
import MiqatKit

struct TVIdentity: Decodable {
    let protocolVersion: Int
    let profile: String
    let name: String
    private enum CodingKeys: String, CodingKey { case protocolVersion = "protocol", profile, name }
    func valid(for version: Int) -> Bool {
        protocolVersion == version && ["android", "lg"].contains(profile)
            && !name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && name.utf8.count <= 256
    }

    func remoteVersion(savedProfile: String, local: Int32) -> Int32 {
        let rules = CompanionProtocol.shared
        guard profile == savedProfile, valid(for: protocolVersion), let peer = Int32(exactly: protocolVersion)
        else { return rules.NO_VERSION }
        return rules.remoteVersion(local: local, authenticatedPeer: peer)
    }
}

struct TVRemoteInventory {
    let version: Int32
    let state: TVRemoteState

    func permits(_ command: String, value: String, fresh: Bool, local: Int32, allowed: [String]) -> Bool {
        (fresh || version == local) && state.permits(command, value: value, fresh: fresh, allowed: allowed)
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

    func permits(_ command: String, value: String = "", fresh: Bool, allowed: [String]) -> Bool {
        guard allowed.contains(command), commands.contains(command),
              CompanionProtocol.shared.acceptsCommandValue(command: command, value: value) else { return false }
        if !value.isEmpty {
            guard inputs.contains(where: { $0.value == value }) else { return false }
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
