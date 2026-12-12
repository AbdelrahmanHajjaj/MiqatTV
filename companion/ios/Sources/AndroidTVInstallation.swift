import Foundation
import MiqatKit

struct AndroidTVDebuggingRecord: Codable, Equatable {
    let port: Int
    let wireless: Bool
    let device: String?
    let guid: String?
    let pin: String?
    let host: String?

    enum Owner {
        case address(String), pairing(String)

        private var key: String {
            switch self {
            case .address(let host): "android-debugging." + host
            case .pairing(let pin): "android-debugging-pairing." + pin
            }
        }

        func read(from defaults: UserDefaults = .standard) throws -> AndroidTVDebuggingRecord? {
            guard let data = defaults.data(forKey: key) else { return nil }
            return try JSONDecoder().decode(AndroidTVDebuggingRecord.self, from: data)
        }

        func forReconnection(at host: String, from defaults: UserDefaults = .standard) throws -> AndroidTVDebuggingRecord? {
            let saved = try read(from: defaults)
            guard case .pairing = self else { return saved }
            if let saved { return saved.host == host ? saved : nil }
            return try Owner.address(host).read(from: defaults)
        }

        func save(_ record: AndroidTVDebuggingRecord, in defaults: UserDefaults = .standard) throws {
            defaults.set(try JSONEncoder().encode(record), forKey: key)
        }
    }
}

struct AndroidTVInstallation {
    enum Failure: Error, Equatable {
        case unreadableStatus, changedPackage, downgrade, rejected, unconfirmed, missingPairingComparison, differentTV

        func pairingMessage(peer: Int32?) -> String {
            self == .missingPairingComparison && peer == CompanionProtocol.shared.LEGACY_VERSION ? "tv_manual_update_on_tv" : "tv_adb_failed"
        }
    }

    enum Stage: Sendable {
        case sending(Double), verifying
    }

    typealias Exchange = @Sendable (String, URL?, @escaping @Sendable (Double) async -> Void) async throws -> Data

    private static let id = AndroidTVPackage.packageID
    private let exchange: Exchange

    init(exchange: @escaping Exchange) {
        self.exchange = exchange
    }

    private func pairingReply(_ pin: String) async throws -> Bool? {
        guard pin.utf8.count == 64, pin.range(of: "^[0-9a-f]{64}$", options: .regularExpression) != nil else {
            throw Failure.differentTV
        }
        let provider = AndroidTVSetupProvider { try await shell($0) }
        let result = try await provider.read("matches-pairing/" + pin)
        switch result {
        case "Row: 0 json=true": return true
        case "Row: 0 json=false": return false
        case "No result found.": return nil
        default: throw Failure.unreadableStatus
        }
    }

    private static func requireMatch(_ reply: Bool?) throws {
        guard let reply else { throw Failure.missingPairingComparison }
        guard reply else { throw Failure.differentTV }
    }

    @MainActor func confirmConnection(_ pin: String, connection: AndroidTVDebuggingRecord,
                                    legacyManagementDevice: (@MainActor () async throws -> String)? = nil,
                                    in defaults: UserDefaults = .standard) async throws {
        let reply = try await pairingReply(pin)
        if reply == nil, let legacyManagementDevice, let host = connection.host {
            let owner = AndroidTVDebuggingRecord.Owner.address(host)
            guard try AndroidTVDebuggingRecord.Owner.pairing(pin).read(from: defaults) == nil,
                  let legacy = try owner.read(from: defaults), let expected = legacy.device else {
                throw Failure.missingPairingComparison
            }
            guard legacy.wireless == connection.wireless,
                  !legacy.wireless || (legacy.guid != nil && legacy.guid == connection.guid && legacy.pin != nil && legacy.pin == connection.pin),
                  try await legacyManagementDevice() == expected else { throw Failure.differentTV }
            try Task.checkCancellation()
            guard try owner.read(from: defaults) == legacy,
                  try AndroidTVDebuggingRecord.Owner.pairing(pin).read(from: defaults) == nil else { throw Failure.differentTV }
            return
        }
        try Self.requireMatch(reply)
        try Task.checkCancellation()
        try AndroidTVDebuggingRecord.Owner.pairing(pin).save(connection, in: defaults)
    }

    func installedVersion() async throws -> UInt64? {
        let packages = try await shell("cmd package list packages --user 0 \(Self.id)")
        let lines = packages.split(whereSeparator: \.isNewline)
        guard lines.allSatisfy({ $0.hasPrefix("package:") }) else { throw Failure.unreadableStatus }
        let count = lines.filter { $0 == "package:" + Self.id }.count
        guard count <= 1 else { throw Failure.unreadableStatus }
        guard count == 1 else { return nil }

        let value = try await shell("dumpsys package \(Self.id) | grep -m1 'versionCode='")
        guard let field = value.split(whereSeparator: \.isWhitespace).first,
              field.hasPrefix("versionCode="),
              let code = UInt64(field.dropFirst("versionCode=".count)), code > 0 else {
            throw Failure.unreadableStatus
        }
        return code
    }

    static func isUpdate(_ candidate: UInt64?, installed: UInt64?) -> Bool {
        AndroidPackageUpdate.shared.available(installed: installed.flatMap { Int64(exactly: $0) } ?? 0,
                                              candidate: candidate.flatMap { Int64(exactly: $0) } ?? 0)
    }

    func install(_ file: URL, version: String, pairedTo pin: String? = nil, report: @escaping @Sendable (Stage) async -> Void) async throws {
        guard let code = UInt64(version), try AndroidTVPackage.version(of: file) == version else {
            throw Failure.changedPackage
        }
        let installed = try await installedVersion()
        if let installed, code < installed { throw Failure.downgrade }
        if let pin {
            guard Self.isUpdate(code, installed: installed) else { throw Failure.unconfirmed }
            try Self.requireMatch(try await pairingReply(pin))
        }

        let bytes = try file.resourceValues(forKeys: [.fileSizeKey]).fileSize ?? 0
        guard (1...AndroidTVPackage.maximumSize).contains(bytes) else { throw Failure.changedPackage }
        await report(.sending(0))
        try Task.checkCancellation()
        let result = try await exchange("exec:cmd package install -r --user 0 -S \(bytes)", file) {
            await report(.sending($0))
        }
        guard Self.text(result) == "Success" else { throw Failure.rejected }
        await report(.verifying)
        guard try await installedVersion() == code else { throw Failure.unconfirmed }
    }

    func launch() async throws {
        let response = try await shell("am start -W -n \(Self.id)/.MainActivity")
        guard response.split(whereSeparator: \.isNewline).contains("Status: ok") else { throw Failure.unconfirmed }
    }

    func shell(_ command: String) async throws -> String {
        let result = try await shellResult(command)
        guard result.code == 0 else { throw Failure.unreadableStatus }
        return result.output
    }

    func shellResult(_ command: String) async throws -> (output: String, code: Int) {
        try Task.checkCancellation()
        let stream = "shell:\(command); printf '\\nMIQAT_RC=%s\\n' \"$?\""
        let response = Self.text(try await exchange(stream, nil) { _ in })
        let marker = "MIQAT_RC="
        guard let trailer = response.split(whereSeparator: \.isNewline).last, trailer.hasPrefix(marker),
              let code = Int(trailer.dropFirst(marker.count)), (0...255).contains(code) else {
            throw Failure.unreadableStatus
        }
        let output = String(response.dropLast(trailer.count)).trimmingCharacters(in: .whitespacesAndNewlines)
        return (output, code)
    }

    private static func text(_ bytes: Data) -> String {
        String(decoding: bytes, as: UTF8.self).replacingOccurrences(of: "\r\n", with: "\n")
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }
}
