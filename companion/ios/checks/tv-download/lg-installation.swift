import CryptoKit
import Foundation
import MiqatKit

enum LGInstallationCheck {
    static func run(_ package: URL) async throws {
        let bytes = try Data(contentsOf: package)
        let digest = Insecure.MD5.hash(data: bytes).map { String(format: "%02x", $0) }.joined()
        let valid = TV(digest: digest, before: "0.2.28.0", after: "0.2.28")
        try await LGInstallation(transport: valid).install(package, version: "0.2.28") { _ in }
        try await checkLaunch(valid)
        let journey = await valid.commands
        precondition(journey == ["list", "prepare", "upload", "digest", "list", "install", "list", "clean", "launch"])

        let upgrade = TV(digest: digest, before: "0.2.9", after: "0.2.28")
        try await LGInstallation(transport: upgrade).install(package, version: "0.2.28", verifyUpdate: { "0.2.9" }) { _ in }
        let updated = await upgrade.commands
        precondition(updated == ["list", "prepare", "upload", "digest", "list", "install", "list", "clean"])

        let concurrent = TV(digest: digest, before: "0.2.9", after: "0.2.28")
        await concurrent.reserveForOtherPhone()
        try await rejects(package, on: concurrent, with: .installBusy,
                          after: ["list", "prepare"], verifyUpdate: { "0.2.9" })

        let mismatched = TV(digest: digest, before: "0.2.9", after: "0.2.28")
        try await rejects(package, on: mismatched, with: .unconfirmed,
                          after: ["list", "prepare", "upload", "digest", "list", "clean"], verifyUpdate: { "0.2.28" })

        try await checkUpdateBeforeDownload(digest: digest)
        try await checkUpdateDuringDownload(bytes, digest: digest)
        try await checkRetainedUpdate(package, bytes: bytes, digest: digest)
        try await checkInstallationOutcome(bytes: bytes, digest: digest)
        try await checkUnrememberedPassphrase(digest: digest)

        let fresh = TV(digest: digest, after: "0.2.28")
        try await LGInstallation(transport: fresh).install(package, version: "0.2.28") { _ in }
        let installed = await fresh.commands
        precondition(installed == ["list", "prepare", "upload", "digest", "list", "install", "list", "clean"])

        for installedVersion in [nil, "0.2.28", "0.2.28.0", "0.2.100"] as [String?] {
            let paired = TV(digest: digest, before: installedVersion, after: "0.2.28")
            try await rejects(package, on: paired, with: installedVersion == "0.2.100" ? .downgrade : .unconfirmed,
                              after: ["list"], verifyUpdate: { "0.2.9" })
        }

        let newer = TV(digest: digest, before: "0.2.100", after: "0.2.28")
        try await rejects(package, on: newer, with: .downgrade, after: ["list"])

        let changed = TV(digest: digest, after: "0.2.28")
        try await rejects(package, on: changed, with: .changedPackage, after: [], selection: "0.2.27")

        let corrupt = TV(digest: "mismatch", after: "0.2.28")
        try await rejects(package, on: corrupt, with: .transferMismatch,
                          after: ["list", "prepare", "upload", "digest", "clean"])

        let interrupted = TV(digest: digest, after: "0.2.28", uploadFailure: .refused)
        try await rejects(package, on: interrupted, with: .refused,
                          after: ["list", "prepare", "upload", "clean"])

        let refused = TV(digest: digest, after: "0.2.28",
                         terminal: #"{"returnValue":true,"details":{"state":"FAILED"}} "#)
        try await rejects(package, on: refused, with: .refused,
                          after: ["list", "prepare", "upload", "digest", "list", "install"])

        let stalled = TV(digest: digest, after: "0.2.28", terminal: "")
        try await rejects(package, on: stalled, with: .missingConfirmation,
                          after: ["list", "prepare", "upload", "digest", "list", "install"])

        let stale = TV(digest: digest, after: "0.2.27")
        try await rejects(package, on: stale, with: .unconfirmed,
                          after: ["list", "prepare", "upload", "digest", "list", "install", "list"])

        let partial = try LGInstallation.installCompleted(Data(#"{"returnValue":true,"details":{"state":"INSTALLED"}"#.utf8))
        precondition(!partial)
        print("LG installation fixture verified command order, downgrade protection, transfer integrity and post-install version.")
    }

    @MainActor private static func checkLaunch(_ tv: TV) async throws {
        var grantValid = true
        var reads = 0
        func authorize() -> Bool {
            reads += 1
            return grantValid
        }
        let installation = LGInstallation(transport: tv)
        let allowed = try await installation.launch(ifAuthorized: authorize)
        let commands = await tv.commands
        grantValid = false
        let rejected = try await installation.launch(ifAuthorized: authorize)
        let after = await tv.commands
        precondition(allowed && !rejected && reads == 2 && commands == after)
    }

    @MainActor private final class Guide {
        var connection: TV?

        init(_ tv: TV) { connection = tv }

        func read(_ tv: TV) async throws -> String? {
            try await LGInstallation(transport: tv).refreshInstalledVersion(
                isCurrent: { self.connection === tv }, disconnect: { self.connection = nil })
        }
    }

    @MainActor private static func checkUnrememberedPassphrase(digest: String) async throws {
        let tv = TV(digest: digest, before: "0.2.28", after: "0.2.28")
        let guide = Guide(tv)
        let retry = LgGuidePassphrase()
        let phrase = "fixture-only"
        func connect(_ session: TV, entered: String, pairing: String?, key: String) async throws {
            let offered = retry.forConnection(pairing: pairing, hostKey: key, entered: entered, saved: nil)
            guard offered == phrase else { throw LGInstallation.Failure.refused }
            _ = try await LGInstallation(transport: session).confirmConnection(retry, pairing: pairing, hostKey: key,
                                                                               phrase: offered, remember: false)
            guide.connection = session
        }
        try await connect(tv, entered: phrase, pairing: "paired-lg", key: "approved")
        await tv.failVersionRead { throw LGInstallation.Failure.disconnected }
        do {
            _ = try await guide.read(tv)
            preconditionFailure("The simulated closed connection returned a version.")
        } catch LGInstallation.Failure.disconnected { precondition(guide.connection == nil) }
        let next = TV(digest: digest, before: "0.2.28", after: "0.2.28")
        try await connect(next, entered: "", pairing: "paired-lg", key: "approved")
        for (pairing, key) in [("other-grant", "approved"), ("paired-lg", "other-key")] {
            try await connect(next, entered: phrase, pairing: "paired-lg", key: "approved")
            do {
                try await connect(next, entered: "", pairing: pairing, key: key)
                preconditionFailure("A different TV or key reused the previous passphrase.")
            } catch LGInstallation.Failure.refused {
                precondition(retry.forConnection(pairing: "paired-lg", hostKey: "approved", entered: "", saved: nil).isEmpty)
            }
        }
        try await connect(next, entered: phrase, pairing: "paired-lg", key: "approved")
        retry.clear()
        precondition(retry.forConnection(pairing: "paired-lg", hostKey: "approved", entered: "", saved: nil).isEmpty)
    }

    @MainActor private static func checkUpdateBeforeDownload(digest: String) async throws {
        let offline = TVRelease(name: "tv.miqat.webos_0.2.28_all.ipk", tag: "v0.2.28", channel: .production, size: 1024,
                                url: TVRelease.list, digest: nil, checksums: nil, productionCode: 0)
        for (previous, live, eligible) in [("0.2.1", "0.2.28", false), ("0.2.28", "0.2.1", true)] {
            let tv = TV(digest: digest, before: previous, after: "0.2.28")
            let guide = Guide(tv)
            let atConnection = try await guide.read(tv)
            precondition(atConnection == previous)
            await tv.changeInstalled(to: live)
            do {
                _ = try await TVPackageDownload.download(offline, platform: .lg, readInstalled: {
                    try await guide.read(tv)
                }) { _ in preconditionFailure("An offline fixture must not transfer any bytes.") }
                preconditionFailure("There is no downloadable package.")
            } catch TVReleaseError.noUpdate {
                precondition(!eligible)
            } catch TVReleaseError.invalidMetadata {
                precondition(eligible)
            }
            let commands = await tv.commands
            precondition(commands == ["list", "list"])
            precondition(guide.connection === tv)
        }
        let lost = TV(digest: digest, before: "0.2.1", after: "0.2.28")
        let guide = Guide(lost)
        await lost.failVersionRead { throw LGInstallation.Failure.disconnected }
        do {
            _ = try await TVPackageDownload.download(offline, platform: .lg, readInstalled: { try await guide.read(lost) }) {
                _ in preconditionFailure("A failed live check must stop the download.")
            }
            preconditionFailure("The closed session returned a package.")
        } catch LGInstallation.Failure.disconnected {
            precondition(guide.connection == nil)
        }
        let reconnected = TV(digest: digest, before: "0.2.1", after: "0.2.28")
        guide.connection = reconnected
        let version = try await guide.read(reconnected)
        precondition(version == "0.2.1")
        await reconnected.failVersionRead { throw LGInstallation.Failure.refused }
        do {
            _ = try await guide.read(reconnected)
            preconditionFailure("A refused listApps request returned a version.")
        } catch LGInstallation.Failure.refused {
            precondition(guide.connection === reconnected)
        }
    }

    @MainActor private static func checkUpdateDuringDownload(_ bytes: Data, digest: String) async throws {
        let now = ProcessInfo.processInfo.systemUptime
        for current in ["0.2.9", "0.2.28", "0.3.0", nil] as [String?] {
            let tv = TV(digest: digest, before: "0.2.8", after: "0.2.28")
            let guide = Guide(tv)
            let previous = try await guide.read(tv)
            precondition(previous == "0.2.8")
            let ready = try await stageUpdate(bytes, uptime: now)
            defer { if FileManager.default.fileExists(atPath: ready.url.path) { ready.discard() } }
            await tv.changeInstalled(to: current)
            do {
                try await ready.confirmLGUpdate(keepOnDisconnect: { guide.connection == nil }) { try await guide.read(tv) }
                precondition(current == "0.2.9" && FileManager.default.fileExists(atPath: ready.url.path))
            } catch TVReleaseError.noUpdate {
                precondition(current != "0.2.9" && !FileManager.default.fileExists(atPath: ready.url.path))
            }
            let commands = await tv.commands
            precondition(commands == ["list", "list"])
            precondition(guide.connection === tv)
        }
        let failures: [(failure: LGInstallation.Failure, guideOpen: Bool, switchTV: Bool)] = [
            (.disconnected, true, false), (.disconnected, false, false), (.disconnected, true, true), (.refused, true, false)
        ]
        for attempt in failures {
            let tv = TV(digest: digest, before: "0.2.8", after: "0.2.28")
            let replacement = TV(digest: digest, before: "0.2.9", after: "0.2.28")
            let guide = Guide(tv)
            await tv.failVersionRead {
                if attempt.switchTV { await MainActor.run { guide.connection = replacement } }
                throw attempt.failure
            }
            let package = try await stageUpdate(bytes, uptime: now)
            defer { package.discard() }
            let retained = attempt.failure == .disconnected && attempt.guideOpen && !attempt.switchTV
            do {
                try await package.confirmLGUpdate(keepOnDisconnect: { attempt.guideOpen && guide.connection == nil }) {
                    try await guide.read(tv)
                }
                precondition(retained && guide.connection == nil)
                precondition(package.lgUpdateState(connected: false, installed: nil, uptime: now) == .disconnected)
                try await checkReconnect(package, digest: digest, uptime: now)
            } catch let failure as LGInstallation.Failure {
                precondition(!retained && failure == attempt.failure)
                let previous = attempt.failure == .disconnected ? nil : tv
                precondition(guide.connection === (attempt.switchTV ? replacement : previous))
            }
            precondition(FileManager.default.fileExists(atPath: package.url.path) == retained)
        }
        for code in [URLError.Code.timedOut, .networkConnectionLost, .cannotConnectToHost, .serverCertificateUntrusted, .cancelled] {
            let ready = try await stageUpdate(bytes, uptime: now)
            defer { ready.discard() }
            let interrupted = code == .timedOut || code == .networkConnectionLost || code == .cannotConnectToHost
            do {
                try await ready.confirmLGUpdate(keepOnDisconnect: { true }) { throw URLError(code) }
                precondition(interrupted)
                try await checkReconnect(ready, digest: digest, uptime: now)
            } catch let failure as URLError {
                precondition(!interrupted && failure.code == code)
            }
            precondition(FileManager.default.fileExists(atPath: ready.url.path) == interrupted)
        }
        let disconnected = try await stageUpdate(bytes, uptime: now)
        do {
            try await disconnected.confirmLGUpdate(keepOnDisconnect: { true }) { throw CancellationError() }
            preconditionFailure("A closed LG connection must discard the download.")
        } catch is CancellationError {
            precondition(!FileManager.default.fileExists(atPath: disconnected.url.path))
        }
    }

    private static func stageUpdate(_ bytes: Data, uptime: TimeInterval) async throws -> TVPackageDownload.Package {
        let sha = SHA256.hash(data: bytes).map { String(format: "%02x", $0) }.joined()
        let tag = "v0.2.28"
        let release = TVRelease(name: "tv.miqat.webos_0.2.28_all.ipk", tag: tag, channel: .production, size: bytes.count,
                                url: TVRelease.list, digest: sha, checksums: nil, productionCode: 0)
        let stream = AsyncStream<UInt8> { continuation in
            for byte in bytes { continuation.yield(byte) }
            continuation.finish()
        }
        let staged = try await TVPackageDownload.stage(stream, release: release, digest: sha) { _ in }
        return TVPackageDownload.Package(url: staged.url, tag: tag, version: try LgPackage.version(of: staged.url),
                                         verifiedUpdate: .init(uptime: uptime, sha256: sha))
    }

    @MainActor private static func checkInstallationOutcome(bytes: Data, digest: String) async throws {
        let revoked = TV(digest: digest, before: "0.2.8", after: "0.2.28")
        let update = try await stageUpdate(bytes, uptime: ProcessInfo.processInfo.systemUptime)
        var invalidated = false
        do {
            try await update.install(on: LGInstallation(transport: revoked), verifyUpdate: {
                let commands = await revoked.commands
                if commands.last == "list" { throw LGInstallation.Failure.refused }
                return "0.2.8"
            }, invalidated: { invalidated = true }) { _ in }
            preconditionFailure("Revoking pairing during the version read allowed installation")
        } catch LGInstallation.Failure.refused {
            let commands = await revoked.commands
            precondition(commands == ["list", "prepare", "upload", "digest", "list", "clean"])
            precondition(invalidated && !FileManager.default.fileExists(atPath: update.url.path))
        }
        let timeout = TV(digest: digest, before: "0.2.8", after: "0.2.28")
        let retry = try await stageUpdate(bytes, uptime: ProcessInfo.processInfo.systemUptime)
        defer { retry.discard() }
        do {
            try await retry.install(on: LGInstallation(transport: timeout), verifyUpdate: {
                throw URLError(.timedOut)
            }, invalidated: { preconditionFailure("Timeout discarded the local package") }) { _ in }
            preconditionFailure("Pairing timeout allowed installation")
        } catch let error as URLError where error.code == .timedOut {
            let commands = await timeout.commands
            precondition(commands == ["list", "prepare", "upload", "digest", "clean"])
            precondition(FileManager.default.fileExists(atPath: retry.url.path))
        }
        for version in ["0.2.28", "0.2.29"] {
            let tv = TV(digest: digest, before: "0.2.8", after: "0.2.28")
            let package = try await stageUpdate(bytes, uptime: ProcessInfo.processInfo.systemUptime)
            var selected = true
            do {
                try await package.install(on: LGInstallation(transport: tv), verifyUpdate: {
                    await tv.changeInstalled(to: version)
                    return version
                }, invalidated: { selected = false }) { _ in }
                preconditionFailure("The TV already had this version or newer when the upload completed")
            } catch let failure as LGInstallation.Failure {
                precondition(failure == (version == "0.2.28" ? .unconfirmed : .downgrade))
                precondition(!selected && !FileManager.default.fileExists(atPath: package.url.path))
            }
            let commands = await tv.commands
            precondition(commands == ["list", "prepare", "upload", "digest", "list", "clean"])
        }
        let slow = TV(digest: digest, before: "0.2.8", after: "0.2.8", terminal: "expired")
        do {
            try await retry.install(on: LGInstallation(transport: slow), verifyUpdate: { "0.2.8" },
                                    invalidated: { preconditionFailure("Expired slot discarded the package") }) { _ in }
            preconditionFailure("Expired slot allowed installation")
        } catch LGInstallation.Failure.reservationExpired {
            let commands = await slow.commands
            precondition(commands == ["list", "prepare", "upload", "digest", "list", "clean"])
            precondition(FileManager.default.fileExists(atPath: retry.url.path))
        }
        let starting = #"{"returnValue":true,"details":{"state":"STARTING"}}"#
        for terminal in [#"{"returnValue":false}"#, #"{"returnValue":true,"details":{"state":"FAILED"}}"#,
                         "{}", "invalid", String(repeating: " ", count: LGInstallation.responseLimit), "disconnected", starting] {
            let lost = terminal == "disconnected"
            let retained = lost || terminal == starting
            let package = try await stageUpdate(bytes, uptime: ProcessInfo.processInfo.systemUptime)
            defer { package.discard() }
            let tv = TV(digest: digest, before: "0.2.8", after: lost ? "0.2.28" : "0.2.8", terminal: terminal)
            var selected = true
            do {
                try await package.install(on: LGInstallation(transport: tv), verifyUpdate: { "0.2.8" },
                                          invalidated: { selected = false }) { _ in }
                preconditionFailure("An invalid or missing install response confirmed the update")
            } catch let failure as LGInstallation.Failure {
                precondition((failure == .disconnected) == lost)
                precondition((failure == .missingConfirmation) == (terminal == starting))
                precondition(selected == retained && FileManager.default.fileExists(atPath: package.url.path) == retained)
            }
            let current = try await Guide(tv).read(tv)
            let commands = await tv.commands
            precondition(commands == ["list", "prepare", "upload", "digest", "list", "install", "list"])
            let state = package.lgUpdateState(connected: true, installed: current, uptime: ProcessInfo.processInfo.systemUptime)
            precondition(state == (lost ? .noUpdate : retained ? .ready : .expired))
            if terminal == starting {
                do {
                    try await package.install(on: LGInstallation(transport: tv), verifyUpdate: { "0.2.8" },
                                              invalidated: { selected = false }) { _ in }
                    preconditionFailure("A pending installation was repeated")
                } catch LGInstallation.Failure.installBusy {
                    let retried = await tv.commands
                    precondition(retried == commands + ["list", "prepare"])
                    precondition(selected && FileManager.default.fileExists(atPath: package.url.path))
                }
            }
        }
    }

    @MainActor private static func checkRetainedUpdate(_ source: URL, bytes: Data, digest: String) async throws {
        let start = 100.0
        let end = start + Double(WebOsRelease.shared.packageRetryWindowMillis) / 1_000
        let package = try await stageUpdate(bytes, uptime: start)
        defer { package.discard() }
        let interrupted = TV(digest: digest, before: "0.2.9", after: "0.2.28", uploadFailure: .disconnected)
        try await rejects(package.url, on: interrupted, with: .disconnected,
                          after: ["list", "prepare", "upload", "clean"], verifyUpdate: { "0.2.9" })
        precondition(package.lgUpdateState(connected: false, installed: nil, uptime: start + 1) == .disconnected)
        try await checkReconnect(package, digest: digest, uptime: end - 1)
        precondition(package.lgUpdateState(connected: true, installed: "0.2.9", uptime: end) == .expired)
        let tampered = TV(digest: digest, before: "0.2.9", after: "0.2.28")
        var altered = bytes
        altered[altered.index(before: altered.endIndex)] ^= 1
        try altered.write(to: package.url)
        var selected: TVPackageDownload.Package? = package
        do {
            try await package.install(on: LGInstallation(transport: tampered), verifyUpdate: { "0.2.9" }, invalidated: { selected = nil }) { _ in }
            preconditionFailure("A different release digest allowed an upload.")
        } catch LGInstallation.Failure.changedPackage {
            let commands = await tampered.commands
            precondition(commands == ["list"] && selected == nil)
        }
        precondition(!FileManager.default.fileExists(atPath: package.url.path))
        precondition(package.lgUpdateState(connected: true, installed: "0.2.9", uptime: end - 1) == .expired)
        precondition(FileManager.default.fileExists(atPath: source.path))
    }

    @MainActor private static func checkReconnect(_ package: TVPackageDownload.Package, digest: String, uptime: TimeInterval) async throws {
        for current in ["0.2.9", "0.2.28", "0.2.30", nil] as [String?] {
            let tv = TV(digest: digest, before: current, after: "0.2.28")
            let version = try await Guide(tv).read(tv)
            let state = package.lgUpdateState(connected: true, installed: version, uptime: uptime)
            let commands = await tv.commands
            precondition(commands == ["list"])
            if current == "0.2.9" {
                precondition(state == .ready)
                try await package.install(on: LGInstallation(transport: tv), verifyUpdate: { "0.2.9" },
                                          invalidated: { preconditionFailure("A valid package was discarded.") }) { _ in }
            } else {
                precondition(state == .noUpdate)
            }
        }
    }

    private static func rejects(_ url: URL, on tv: TV, with expected: LGInstallation.Failure,
                                after sequence: [String], selection: String = "0.2.28", verifyUpdate: LGInstallation.UpdateCheck? = nil) async throws {
        do {
            try await LGInstallation(transport: tv).install(url, version: selection, verifyUpdate: verifyUpdate) { _ in }
            preconditionFailure("Expected \(expected).")
        } catch let actual as LGInstallation.Failure {
            precondition(actual == expected)
            let performed = await tv.commands
            precondition(performed == sequence)
        }
    }

    private actor TV: LGInstallation.Transport {
        let digest: String
        var before: String?
        let after: String
        let terminal: String
        let uploadFailure: LGInstallation.Failure?
        var commands: [String] = []
        var uploadedPath: String?
        private var reserved: String?

        func reserveForOtherPhone() { reserved = "other" }
        private var beforeVersionReply: (@Sendable () async throws -> Void)?

        init(digest: String, before: String? = nil, after: String,
             terminal: String = #"{"returnValue":true,"details":{"state":"INSTALLED"}}"#,
             uploadFailure: LGInstallation.Failure? = nil) {
            self.digest = digest
            self.before = before
            self.after = after
            self.terminal = terminal
            self.uploadFailure = uploadFailure
        }

        func changeInstalled(to version: String?) { before = version }
        func failVersionRead(_ action: @escaping @Sendable () async throws -> Void) { beforeVersionReply = action }

        func run(_ command: LGInstallation.Command, progress: @Sendable (Double) async -> Void) async throws -> Data {
            let text = command.text
            if text.contains("/dev/listApps ") {
                let version = commands.contains("install") ? after : before
                commands.append("list")
                try await beforeVersionReply?()
                let app = version.map { #"{"id":"tv.miqat.webos","version":"\#($0)"}"# } ?? ""
                return Data(#"{"returnValue":true,"apps":[\#(app)]}"#.utf8)
            }
            if text.hasPrefix("mkdir -p /media/developer/temp "), text.contains("mine=; for d in ") {
                commands.append("prepare")
                return Data((reserved == nil ? "ready" : "busy").utf8)
            }
            if text.hasPrefix("cat > /media/developer/temp/miqat-"), let input = command.input {
                let path = String(text.dropFirst("cat > ".count))
                precondition(path.hasSuffix(".ipk") && FileManager.default.fileExists(atPath: input.path))
                uploadedPath = path
                commands.append("upload")
                await progress(0.5)
                if let uploadFailure { throw uploadFailure }
                return Data()
            }
            if let path = uploadedPath, text == "md5sum \(path)" {
                commands.append("digest")
                return Data("\(digest)  \(path)\n".utf8)
            }
            if let path = uploadedPath, text.contains("mine=\(path).claim-") {
                guard reserved == nil else { return Data("busy".utf8) }
                reserved = path
                return Data("ready".utf8)
            }
            if let path = uploadedPath, text.contains("/dev/install "), text.contains("\"ipkUrl\":\"\(path)\""),
               text.contains("\"id\":\"tv.miqat.webos\""), command.streamsInstallStatus {
                precondition(reserved == path && text.contains("set -- \(path).claim-"))
                if terminal == "expired" {
                    precondition(text.contains("|| exit 75; exec "))
                    try command.checkExit(75, response: Data())
                }
                commands.append("install")
                if terminal == "disconnected" { throw LGInstallation.Failure.disconnected }
                let started = #"{"returnValue":true,"details":{"state":"{} still working \"TV\""},"extra":[{"nested":true}]}"#
                return Data((started + "\n" + terminal).utf8)
            }
            if let path = uploadedPath, text.hasPrefix("for d in \(path).claim-") {
                if reserved == path { reserved = nil }
                if text.hasSuffix("; rm -f \(path)") { commands.append("clean") }
                return Data()
            }
            if text.contains("applicationManager/launch "), text.contains("\"id\":\"tv.miqat.webos\"") {
                commands.append("launch")
                return Data(#"{"returnValue":true}"#.utf8)
            }
            preconditionFailure("Unexpected command.")
        }
    }
}
