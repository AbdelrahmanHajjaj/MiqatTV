import CryptoKit
import Foundation
import MiqatKit
import OSLog

struct LGInstallation {
    static let responseLimit = 1024 * 1024

    enum Failure: Error, Equatable {
        case changedPackage, downgrade, transferMismatch, invalidResponse, refused, unconfirmed, missingConfirmation, disconnected
        case installBusy, reservationExpired
    }

    enum Stage: Sendable {
        case sending(Double), checkingTransfer, installing, verifyingVersion
    }

    struct Command: Sendable {
        let text: String
        let input: URL?
        let streamsInstallStatus: Bool

        func checkExit(_ status: Int32, response: Data) throws {
            if streamsInstallStatus && status == LgInstallSlot.companion.expiredExit && response.isEmpty {
                throw Failure.reservationExpired
            }
            guard status == 0 else { throw Failure.refused }
        }

        fileprivate init(_ text: String, input: URL? = nil, streamsInstallStatus: Bool = false) {
            self.text = text
            self.input = input
            self.streamsInstallStatus = streamsInstallStatus
        }
    }

    // The shell runs after a pinned SSH login and stops streaming on a terminal status.
    protocol Transport: Sendable {
        func run(_ command: Command, progress: @Sendable (Double) async -> Void) async throws -> Data
    }

    let transport: any Transport

    @MainActor func confirmConnection(_ retry: LgGuidePassphrase, pairing: String?, hostKey: String?,
                                      phrase: String, remember: Bool) async throws -> String? {
        let version = try await installedVersion()
        try Task.checkCancellation()
        retry.connected(pairing: pairing, hostKey: hostKey, phrase: phrase, remember: remember)
        return version
    }

    @MainActor func refreshInstalledVersion(isCurrent: () -> Bool, disconnect: () -> Void) async throws -> String? {
        try Task.checkCancellation()
        guard isCurrent() else { throw CancellationError() }
        let version: String?
        do {
            version = try await installedVersion()
        } catch let error where (error as? Failure) == .disconnected || error is CancellationError {
            if isCurrent() { disconnect() }
            throw error
        }
        try Task.checkCancellation()
        guard isCurrent() else { throw CancellationError() }
        return version
    }

    func installedVersion() async throws -> String? {
        let data = try await execute(Self.luna("com.webos.applicationManager/dev/listApps", json: #"{"subscribe":false}"#))
        guard let apps = try Self.reply(data).apps else { throw Failure.invalidResponse }
        let matches = apps.filter { $0.id == LgPackage.packageID }
        guard matches.count <= 1 else { throw Failure.invalidResponse }
        guard let match = matches.first else { return nil }
        guard let version = match.version else { throw Failure.invalidResponse }
        guard WebOsRelease.shared.validVersion(version: version) else { throw Failure.invalidResponse }
        return version
    }

    @discardableResult
    private func requireEligible(_ version: String, updateOnly: Bool) async throws -> String {
        let current = try await installedVersion() ?? ""
        let versions = WebOsRelease.shared
        guard versions.canInstallPackage(installed: current, candidate: version, updateOnly: updateOnly) else {
            if let order = versions.compareVersions(left: version, right: current), order.intValue < 0 {
                throw Failure.downgrade
            }
            throw Failure.unconfirmed
        }
        return current
    }

    typealias UpdateCheck = @MainActor @Sendable () async throws -> String?

    func install(_ file: URL, version: String, verifyUpdate: UpdateCheck? = nil, verifiedSHA256: String? = nil,
                 report: @Sendable (Stage) async -> Void) async throws {
        guard try LgPackage.version(of: file) == version else { throw Failure.changedPackage }
        try await requireEligible(version, updateOnly: verifyUpdate != nil)
        let digest = try Self.transferDigest(file, verifiedSHA256: verifiedSHA256)
        let slot = LgInstallSlot(id: UUID().uuidString.lowercased())
        let remote = slot.packagePath
        let cleanup = Command(slot.releaseCommand + "; rm -f \(remote)")
        guard try await execute(Command(slot.prepare)) == Data("ready".utf8) else { throw Failure.installBusy }
        do {
            await report(.sending(0))
            try Task.checkCancellation()
            _ = try await transport.run(Command("cat > \(remote)", input: file)) { progress in
                await report(.sending(min(1, max(0, progress))))
            }
            await report(.sending(1))
            await report(.checkingTransfer)
            let hashReply = try await execute(Command("md5sum \(remote)"))
            let remoteHash = String(data: hashReply, encoding: .ascii)?.split(whereSeparator: \.isWhitespace).first
            guard remoteHash == digest[...] else { throw Failure.transferMismatch }
            await report(.installing)
            _ = try await verifyUpdate?()
            let reservation = try await execute(Command(slot.reserve))
            guard reservation == Data("ready".utf8) else { throw Failure.installBusy }
            let installed = try await requireEligible(version, updateOnly: verifyUpdate != nil)
            if let verifyUpdate {
                guard let paired = try await verifyUpdate(),
                      WebOsRelease.shared.compareVersions(left: installed, right: paired)?.intValue == 0 else {
                    throw Failure.unconfirmed
                }
            }
        } catch {
            await clean(cleanup)
            throw error
        }

        let install = Self.luna("com.webos.appInstallService/dev/install",
                                json: #"{"id":"\#(LgPackage.packageID)","ipkUrl":"\#(remote)","subscribe":true}"#,
                                streaming: true, prefix: slot.begin)
        var confirmed = false
        do {
            let response = try await execute(install)
            guard try Self.installCompleted(response, finished: true) else { throw Failure.missingConfirmation }
            confirmed = true
            await report(.verifyingVersion)
            guard try await installedVersion() == version else { throw Failure.unconfirmed }
        } catch {
            if (error as? Failure) == .reservationExpired {
                await clean(cleanup)
            } else if confirmed || (error as? Failure) == .refused {
                await clean(Command(slot.releaseCommand))
            }
            throw error
        }
        await clean(cleanup)
    }

    private func clean(_ command: Command) async {
        guard !Task.isCancelled else { return }
        do {
            _ = try await execute(command)
        } catch {
            Logger(subsystem: "tv.miqat.ios", category: "TV packages")
                .error("LG installation cleanup failed (\((error as NSError).code))")
        }
    }

    func launch(ifAuthorized authorize: @MainActor () async -> Bool) async throws -> Bool {
        guard await authorize() else { return false }
        let data = try await execute(Self.luna("com.webos.applicationManager/launch", json: #"{"id":"\#(LgPackage.packageID)"}"#))
        _ = try Self.reply(data)
        return true
    }

    private func execute(_ command: Command) async throws -> Data {
        try Task.checkCancellation()
        let response = try await transport.run(command) { _ in }
        try Task.checkCancellation()
        guard response.count <= Self.responseLimit else { throw Failure.invalidResponse }
        return response
    }

    private static func luna(_ endpoint: String, json: String, streaming: Bool = false, prefix: String = "") -> Command {
        let mode = streaming ? "-i" : "-n 1"
        return Command(prefix + "/usr/bin/luna-send-pub \(mode) luna://\(endpoint) '\(json)'", streamsInstallStatus: streaming)
    }

    private static func transferDigest(_ file: URL, verifiedSHA256: String?) throws -> String {
        let input = try FileHandle(forReadingFrom: file)
        defer { try? input.close() }
        var size = 0
        var hash = Insecure.MD5()
        var releaseHash = SHA256()
        while let bytes = try input.read(upToCount: 65536), !bytes.isEmpty {
            try Task.checkCancellation()
            size += bytes.count
            guard size <= LgPackage.maximumSize else { throw Failure.changedPackage }
            hash.update(data: bytes)
            if verifiedSHA256 != nil { releaseHash.update(data: bytes) }
        }
        if let verifiedSHA256 {
            let actual = releaseHash.finalize().map { String(format: "%02x", $0) }.joined()
            guard actual == verifiedSHA256 else { throw Failure.changedPackage }
        }
        return hash.finalize().map { String(format: "%02x", $0) }.joined()
    }

    private struct Reply: Decodable {
        struct App: Decodable { let id: String; let version: String? }
        struct Details: Decodable { let state: String? }
        let returnValue: Bool?
        let details: Details?
        let apps: [App]?
    }

    private static func reply(_ data: Data) throws -> Reply {
        let parsed = try frames(data)
        guard !parsed.incomplete, parsed.replies.count == 1, let reply = parsed.replies.first else {
            throw Failure.invalidResponse
        }
        guard reply.returnValue == true else { throw Failure.refused }
        return reply
    }

    static func installCompleted(_ data: Data, finished: Bool = false) throws -> Bool {
        let parsed = try frames(data)
        var confirmed = false
        var started = false
        for frame in parsed.replies {
            let state = frame.details?.state?.uppercased() ?? ""
            guard let accepted = frame.returnValue else { throw Failure.invalidResponse }
            if !accepted || state.contains("FAILED") { throw Failure.refused }
            if state == "STARTING" { started = true }
            if state == "INSTALLED" || state.hasPrefix("SUCCESS") { confirmed = true }
        }
        if confirmed {
            if finished && parsed.incomplete { throw Failure.invalidResponse }
            return !parsed.incomplete
        }
        if finished && !started { throw Failure.invalidResponse }
        return false
    }

    private static func frames(_ data: Data) throws -> (replies: [Reply], incomplete: Bool) {
        guard data.count <= responseLimit else { throw Failure.invalidResponse }
        var result: [Reply] = []
        var start: Data.Index?
        var stack: [UInt8] = []
        var quoted = false
        var escape = false
        let decoder = JSONDecoder()
        for index in data.indices {
            let byte = data[index]
            guard let begin = start else {
                if byte == 9 || byte == 10 || byte == 13 || byte == 32 { continue }
                guard byte == 123, result.count < 1024 else { throw Failure.invalidResponse }
                start = index
                stack = [125]
                continue
            }
            if quoted {
                if escape { escape = false }
                else if byte == 92 { escape = true }
                else if byte == 34 { quoted = false }
            } else {
                switch byte {
                case 34: quoted = true
                case 123: stack.append(125)
                case 91: stack.append(93)
                case 125, 93:
                    guard stack.popLast() == byte else { throw Failure.invalidResponse }
                    if stack.isEmpty {
                        result.append(try decoder.decode(Reply.self, from: data[begin...index]))
                        start = nil
                    }
                default: break
                }
                guard stack.count <= 32 else { throw Failure.invalidResponse }
            }
        }
        return (result, start != nil)
    }
}
