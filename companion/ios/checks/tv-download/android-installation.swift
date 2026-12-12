import Foundation

enum AndroidInstallationCheck {
    private static let selectedPin = String(repeating: "b", count: 64)

    static func run(_ file: URL) async throws {
        let tv = TV(before: 41, after: 42)
        let service = installer(tv)
        try await service.install(file, version: "42") { _ in }
        try await service.launch()
        let calls = await tv.calls
        precondition(calls == ["list", "version", "upload", "list", "version", "launch"])

        let paired = TV(before: 41, after: 42)
        try await installer(paired).install(file, version: "42", pairedTo: selectedPin) { _ in }
        let updated = await paired.calls
        precondition(updated == ["list", "version", "pairing", "upload", "list", "version"])
        try await rejects(file, tv: TV(before: nil, after: 42), expected: .unconfirmed, calls: ["list"], updateOnly: true)
        try await rejects(file, tv: TV(before: 42, after: 42), expected: .unconfirmed, calls: ["list", "version"], updateOnly: true)
        try await rejects(file, tv: TV(before: 43, after: 42), expected: .downgrade, calls: ["list", "version"], updateOnly: true)

        let fresh = TV(before: nil, after: 42)
        try await installer(fresh).install(file, version: "42") { _ in }
        let setup = await fresh.calls
        precondition(setup == ["list", "upload", "list", "version"])

        try await rejects(file, tv: TV(before: 43, after: 42), expected: .downgrade, calls: ["list", "version"])
        try await rejects(file, tv: TV(before: nil, after: 42), expected: .changedPackage, calls: [], version: "41")
        try await rejects(file, tv: TV(before: nil, after: 42, result: "Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE]"),
                          expected: .rejected, calls: ["list", "upload"])
        try await rejects(file, tv: TV(before: 41, after: 41), expected: .unconfirmed,
                          calls: ["list", "version", "upload", "list", "version"])
        try await rejects(file, tv: TV(before: nil, after: 42, listStatus: 1),
                          expected: .unreadableStatus, calls: ["list"])
        try await checkPairings(file)
        print("Android fixture verified install order, downgrade protection, signature rejection and post-install version.")
    }

    @MainActor private static func checkPairings(_ file: URL) async throws {
        let suite = "tv.miqat.fixture." + UUID().uuidString
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        let host = "192.168.1.20"
        let oldData = Data(#"{"port":5555,"wireless":false,"device":"old-serial"}"#.utf8)
        defaults.set(oldData, forKey: "android-debugging." + host)
        let old = try AndroidTVDebuggingRecord.Owner.address(host).read(from: defaults)
        precondition(old?.device == "old-serial" && old?.host == nil)
        let oldHint = try AndroidTVDebuggingRecord.Owner.pairing(selectedPin).forReconnection(at: host, from: defaults)
        precondition(oldHint == old)
        let firstPin = String(repeating: "a", count: 64)
        let other = AndroidTVDebuggingRecord(port: 40000, wireless: true, device: nil, guid: "a", pin: "a", host: host)
        try await installer(TV(before: 41, after: 42, identity: firstPin)).confirmConnection(firstPin, connection: other, in: defaults)
        let current = AndroidTVDebuggingRecord(port: 40001, wireless: true, device: nil, guid: "b", pin: "b", host: host)
        let service = installer(TV(before: 41, after: 42))
        let probes: [(String, Int, AndroidTVInstallation.Failure)] = [
            ("Row: 0 json=false", 0, .differentTV), ("No result found.", 0, .missingPairingComparison),
            ("Row: 0 json=1", 0, .unreadableStatus), ("No result found.", 1, .unreadableStatus)
        ]
        for (reply, code, expected) in probes {
            let tv = TV(before: 41, after: 42, comparison: (reply, code))
            do {
                try await installer(tv).confirmConnection(selectedPin, connection: current, in: defaults)
                preconditionFailure("Unverified debugging connection was saved")
            } catch let failure as AndroidTVInstallation.Failure {
                precondition(failure == expected)
                precondition((failure.pairingMessage(peer: 1) == "tv_manual_update_on_tv") == (expected == .missingPairingComparison))
                precondition(failure.pairingMessage(peer: 2) == "tv_adb_failed")
            }
            let saved = try AndroidTVDebuggingRecord.Owner.pairing(selectedPin).read(from: defaults)
            precondition(saved == nil)
            try await rejects(file, tv: TV(before: 41, after: 42, comparison: (reply, code)), expected: expected,
                              calls: ["list", "version", "pairing"], updateOnly: true)
        }
        let historical = AndroidTVDebuggingRecord(port: 5555, wireless: false, device: nil, guid: nil, pin: nil, host: host)
        let legacy = installer(TV(before: 41, after: 42, comparison: ("No result found.", 0)))
        try await legacy.confirmConnection(selectedPin, connection: historical, legacyManagementDevice: { "old-serial" }, in: defaults)
        let afterManagement = try AndroidTVDebuggingRecord.Owner.pairing(selectedPin).read(from: defaults)
        precondition(afterManagement == nil && defaults.data(forKey: "android-debugging." + host) == oldData)
        try await rejectsConnection(.differentTV) {
            try await legacy.confirmConnection(selectedPin, connection: historical, legacyManagementDevice: { "other-TV" }, in: defaults)
        }
        try await rejectsConnection(.differentTV) {
            let wrongTV = installer(TV(before: 41, after: 42, identity: firstPin))
            try await wrongTV.confirmConnection(selectedPin, connection: historical,
                                                legacyManagementDevice: { preconditionFailure("A mismatch reached the address record") }, in: defaults)
        }
        try await service.confirmConnection(selectedPin, connection: current, in: defaults)
        let managed = try AndroidTVDebuggingRecord.Owner.pairing(selectedPin).forReconnection(at: host, from: defaults)
        precondition(managed == current)
        try await rejectsConnection(.missingPairingComparison) {
            try await legacy.confirmConnection(selectedPin, connection: historical,
                                               legacyManagementDevice: { preconditionFailure("Pairing was downgraded to an address") }, in: defaults)
        }
        let moved = AndroidTVDebuggingRecord(port: 5555, wireless: false, device: nil, guid: nil, pin: nil, host: "192.168.1.30")
        try await service.confirmConnection(selectedPin, connection: moved, in: defaults)
        let first = try AndroidTVDebuggingRecord.Owner.pairing(firstPin).read(from: defaults)
        let second = try AndroidTVDebuggingRecord.Owner.pairing(selectedPin).read(from: defaults)
        precondition(first == other && second == moved && defaults.data(forKey: "android-debugging." + host) == oldData)
        let previousAddress = try AndroidTVDebuggingRecord.Owner.pairing(selectedPin).forReconnection(at: host, from: defaults)
        let currentAddress = try AndroidTVDebuggingRecord.Owner.pairing(selectedPin).forReconnection(at: moved.host!, from: defaults)
        precondition(previousAddress == nil && currentAddress == moved)
    }

    @MainActor private static func rejectsConnection(_ expected: AndroidTVInstallation.Failure,
                                                     operation: @MainActor () async throws -> Void) async throws {
        do {
            try await operation()
            preconditionFailure("Unverified management connection succeeded")
        } catch let failure as AndroidTVInstallation.Failure {
            precondition(failure == expected)
        }
    }

    private static func rejects(_ file: URL, tv: TV, expected: AndroidTVInstallation.Failure,
                                calls: [String], version: String = "42", updateOnly: Bool = false) async throws {
        do {
            try await installer(tv).install(file, version: version, pairedTo: updateOnly ? selectedPin : nil) { _ in }
            preconditionFailure("Expected \(expected).")
        } catch let error as AndroidTVInstallation.Failure {
            precondition(error == expected)
            let performed = await tv.calls
            precondition(performed == calls)
        }
    }

    private static func installer(_ tv: TV) -> AndroidTVInstallation {
        AndroidTVInstallation { command, input, progress in
            try await tv.exchange(command, input: input, progress: progress)
        }
    }

    private actor TV {
        let before: Int?
        let after: Int
        let result: String
        let listStatus: Int
        let identity: String
        let comparison: (String, Int)?
        var calls: [String] = []

        init(before: Int?, after: Int, result: String = "Success", listStatus: Int = 0,
             identity: String = AndroidInstallationCheck.selectedPin, comparison: (String, Int)? = nil) {
            self.before = before
            self.after = after
            self.result = result
            self.listStatus = listStatus
            self.identity = identity
            self.comparison = comparison
        }

        func exchange(_ destination: String, input: URL?, progress: @Sendable (Double) async -> Void) async throws -> Data {
            let version = calls.contains("upload") ? after : before
            let query = "shell:content query --uri content://tv.miqat.home.setup/matches-pairing/"
            if destination.hasPrefix(query) {
                calls.append("pairing")
                let matches = destination.hasPrefix(query + identity + ";")
                let (reply, code) = comparison ?? ("Row: 0 json=" + String(matches), 0)
                return Data((reply + "\r\nMIQAT_RC=\(code)\r\n").utf8)
            }
            if destination.hasPrefix("shell:cmd package list packages --user 0 tv.miqat.home;") {
                calls.append("list")
                let packages = version == nil ? "package:tv.miqat.home.demo\r\n" : "package:tv.miqat.home\r\n"
                return Data((packages + "MIQAT_RC=\(listStatus)\r\n").utf8)
            }
            if destination.hasPrefix("shell:dumpsys package tv.miqat.home |") {
                calls.append("version")
                return Data("  versionCode=\(version!) minSdk=26 targetSdk=35\r\nMIQAT_RC=0\r\n".utf8)
            }
            if let input, destination.hasPrefix("exec:cmd package install -r --user 0 -S ") {
                let count = try Data(contentsOf: input).count
                precondition(destination.hasSuffix(" -S \(count)"))
                calls.append("upload")
                await progress(1)
                return Data((result + "\r\n").utf8)
            }
            if destination.hasPrefix("shell:am start -W -n tv.miqat.home/.MainActivity;") {
                calls.append("launch")
                return Data("Status: ok\r\nMIQAT_RC=0\r\n".utf8)
            }
            preconditionFailure("Unexpected Android command.")
        }
    }
}
