import Foundation

enum AndroidCleanupCheck {
    static func run() async throws {
        struct Platform: Decodable {
            let id: String
            let manageAppsReopen: [String: String]?
        }
        let data = try Data(contentsOf: URL(fileURLWithPath: "shared/data/tv-platforms.json"))
        let platforms = try JSONDecoder().decode([Platform].self, from: data)
        let guide = platforms.first { $0.id == "android" }?.manageAppsReopen
        precondition(guide?["en"]?.contains("Reopen Miqat") == true && guide?["ar"]?.contains("افتح ميقات") == true)
        precondition(platforms.first { $0.id == "lg" }?.manageAppsReopen == nil)
        let path = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: path) }
        let tv = TV(path: path)
        let service = AndroidTVRecovery(directory: path) { try await tv.shell($0) }
        let rows = [
            "com.example.optional", "com.example.favorite", "com.example.remote",
            "com.example.screen", "com.example.hardware", "com.google.android.tungsten.setupwraith",
            "com.android.systemui", "tv.miqat.home", "com.example;reboot", "com.mediatek.tv.service",
            "com.example.unknown", "com.example.keep",
        ]
        let entries = rows.map { $0 + "\t10\t0\tads\tnote" }
        let profiles = [
            "# guide\tcom.example.optional\tPrinting support\tدعم الطباعة",
            "# guide\tcom.example.unknown\tMissing translation\t",
            "# profile\tboard\tBUILD\t5\ttracking\tcom.example.optional",
            "# profile\tboard\tBUILD\t5\tkeep\tcom.example.keep",
        ]
        let catalogue = (entries + profiles).joined(separator: "\n")
        let unknown = AndroidTVCleanup.catalog(catalogue, firmware: "board\nBUILD\n6")
        precondition(!unknown.apps.contains(where: { $0.suggested || $0.id == "com.mediatek.tv.service" }))
        let guidance = unknown.apps.first(where: { $0.id == "com.example.optional" })?.guidance
        precondition(guidance?.text(arabic: false) == "Printing support")
        precondition(guidance?.text(arabic: true) == "دعم الطباعة")
        precondition(unknown.apps.first(where: { $0.id == "com.example.unknown" })?.guidance == nil)
        let ar10 = "BeyondTV4\nRP1A.200622.001\nAR10"
        let fingerprint = "TCL/BeyondTV6/BeyondTV4:11/RP1A.200622.001/AR10:user/release-keys"
        let strict = "com.tcl.bi\t45\t0\tbackground\n# profile\tBeyondTV4\tRP1A.200622.001\tAR10\ttracking\tcom.tcl.bi\t" + fingerprint
        let matched = AndroidTVCleanup.catalog(strict, firmware: ar10 + "\n" + fingerprint)
        precondition(matched.matched && matched.apps.first?.suggested == true)
        for mismatch in [ar10, ar10 + "\n" + fingerprint.replacingOccurrences(of: "BeyondTV6", with: "OtherProduct")] {
            let manual = AndroidTVCleanup.catalog(strict, firmware: mismatch)
            precondition(!manual.matched && manual.apps.first?.suggested == false)
        }
        precondition(AndroidTVCleanup.catalog(catalogue, firmware: "board\nBUILD\n5\nany-fingerprint").matched)
        let review = try await service.cleanupReview(catalog: catalogue)
        let offered = review.candidates
        precondition(Set(offered.map(\.id)) == [
            "com.example.optional", "com.example.hardware", "com.google.android.tungsten.setupwraith", "com.example.backon",
            "com.example.unknown",
        ])
        precondition(review.disabledEarlier == ["com.example.earlier"])
        precondition(review.other.first(where: { $0.id == "com.example.external" })?.state == .alreadyOff)
        precondition(review.other.first(where: { $0.id == "com.example.removed" })?.state == .unknown)
        precondition(review.other.first(where: { $0.id == "com.example.favorite" })?.state == .protected)
        precondition(offered.first(where: { $0.id == "com.example.backon" })?.suggested == false)
        precondition(offered.first(where: { $0.id == "com.example.optional" })?.suggested == true)
        try await service.undoCleanup(review.disabledEarlier)
        let earlier = await tv.history
        precondition(earlier == ["com.example.backon", "com.android.systemui", "com.mediatek.tv.service", "com.example.removed"])
        let selected = Set(offered.map(\.id)).subtracting(["com.example.backon"])
        let turnedOff = try await service.clean(selected, catalog: catalogue)
        precondition(turnedOff["com.example.optional"] == .miqatOff)
        precondition(turnedOff["com.example.hardware"] == .protected)
        precondition(turnedOff["com.google.android.tungsten.setupwraith"] == .protected)
        let disabled = await tv.disabled
        precondition(disabled == ["com.example.optional", "com.android.systemui", "com.example.external"])
        let updated = await tv.history
        precondition(updated.contains("com.example.optional"))
        let backup = try await service.export()
        let exported = try JSONSerialization.jsonObject(with: backup) as? [String: Any]
        precondition(exported?["disabledBySetup"] as? [String] == ["com.example.optional"])
        let afterCleanup = try await service.cleanupReview(catalog: catalogue)
        precondition(afterCleanup.lastCleanup == ["com.example.optional"])
        let singleRestore = try await service.restoreCleanupApp("com.example.optional")
        precondition(singleRestore == .on)
        let enabled = await tv.enabled
        precondition(enabled.contains("com.example.optional"))
        let after = await tv.disabled
        precondition(after == ["com.android.systemui", "com.example.external"])
        let retained = await tv.history
        precondition(retained == ["com.example.backon", "com.android.systemui", "com.mediatek.tv.service", "com.example.removed"])

        await tv.interruptAfterDisable()
        let interrupted = try await service.clean(["com.example.optional"], catalog: catalogue)
        precondition(interrupted["com.example.optional"] == .unknown)
        await tv.reconnect()
        let recovered = try await service.cleanupReview(catalog: catalogue)
        precondition(recovered.disabledEarlier.contains("com.example.optional"))
        precondition(recovered.lastCleanup == ["com.example.optional"])
        try await service.restore()

        await tv.changeHome()
        do {
            _ = try await service.clean(selected, catalog: catalogue)
            preconditionFailure("Do not clean with another Home active.")
        } catch AndroidTVRecovery.Failure.cleanupNotReady {}
        let unchanged = await tv.disabled
        precondition(unchanged == ["com.android.systemui", "com.example.external"])
        print("Android cleanup fixture protected selected apps and verified journaled disable and restore.")
    }

    private actor TV {
        let path: URL
        var home = "tv.miqat.home/.MainActivity"
        var enabled: Set<String> = [
            "tv.miqat.home", "com.example.optional", "com.example.favorite", "com.example.remote",
            "com.example.screen", "com.example.hardware", "com.google.android.tungsten.setupwraith", "com.example.backon",
            "com.mediatek.tv.service", "com.example.unknown", "com.example.keep",
        ]
        var disabled: Set<String> = ["com.example.earlier", "com.android.systemui", "com.example.external"]
        var history: Set<String> = ["com.example.earlier", "com.example.backon", "com.android.systemui",
                                    "com.mediatek.tv.service", "com.example.removed"]
        var interrupt = false
        var disconnected = false

        init(path: URL) { self.path = path }

        func changeHome() { home = "com.vendor.home/.Main" }
        func interruptAfterDisable() { interrupt = true }
        func reconnect() { disconnected = false }

        func shell(_ command: String) throws -> String {
            if disconnected { throw AndroidTVRecovery.Failure.unconfirmed }
            switch command {
            case "getprop ro.serialno": return "fake-cleanup"
            case AndroidTVCleanup.firmwareQuery: return "board\nBUILD\n5"
            case "pm list packages --user 0": return list(enabled.union(disabled))
            case "pm list packages -e --user 0": return list(enabled)
            case "pm list packages -d --user 0": return list(disabled)
            case "settings get secure screensaver_components": return "com.example.screen/.Dream"
            case "settings get secure enabled_accessibility_services": return "null"
            case "content query --uri content://tv.miqat.home.setup/apps":
                return #"Row: 0 json=[{"p":"com.example.favorite","fav":0}]"#
            case "content query --uri content://tv.miqat.home.setup/keys":
                return #"Row: 0 json=[{"p":"com.example.remote"}]"#
            case "dumpsys wifi | grep -F 'cname='": return "cname=com.google.android.tungsten.setupwraith"
            case "dumpsys package com.example.hardware": return "Package [com.example.hardware]"
            case "dumpsys package com.example.optional": return "Package [com.example.optional]"
            case "dumpsys package com.example.unknown": return "Package [com.example.unknown]"
            case "cmd package query-services --components --user 0 -a android.media.tv.TvInputService -p com.example.hardware":
                return "com.example.hardware/.InputService"
            case "cmd package query-services --components --user 0 -a android.media.tv.TvInputService -p com.example.optional":
                return "No services found"
            case "cmd package query-services --components --user 0 -a android.media.tv.TvInputService -p com.example.unknown":
                return "Unknown command"
            case "dumpsys activity activities | grep -E 'mResumedActivity|mFocusedApp|topResumedActivity'":
                return "mResumedActivity: tv.miqat.home/.MainActivity"
            case "pm disable-user --user 0 com.example.optional":
                let files = try FileManager.default.contentsOfDirectory(at: path, includingPropertiesForKeys: nil)
                precondition(files.count == 1)
                let data = try Data(contentsOf: files[0])
                let record = try JSONSerialization.jsonObject(with: data) as? [String: Any]
                precondition(record?["disabledBySetup"] as? [String] == ["com.example.optional"])
                precondition(history.contains("com.example.optional"))
                enabled.remove("com.example.optional")
                disabled.insert("com.example.optional")
                if interrupt {
                    disconnected = true
                    interrupt = false
                    throw AndroidTVRecovery.Failure.unconfirmed
                }
                return "com.example.optional new state: disabled-user"
            case "pm enable --user 0 com.example.optional", "pm enable --user 0 com.example.earlier":
                let name = String(command.split(separator: " ").last!)
                disabled.remove(name)
                enabled.insert(name)
                return "\(name) new state: enabled"
            default:
                if command.hasPrefix("cmd package resolve-activity ") { return home }
                if command.hasPrefix("am start -W ") { return "Status: ok" }
                if command.contains("bs=32769 count=1") { return history.sorted().joined(separator: "\n") }
                if command.contains("grep -qxF 'com.example.optional'") {
                    precondition(enabled.contains("com.example.optional"))
                    history.insert("com.example.optional")
                    return ""
                }
                if command.contains("grep -vxF") {
                    for name in ["com.example.earlier", "com.example.optional"] where command.contains("-e '\(name)'") {
                        precondition(enabled.contains(name))
                        history.remove(name)
                    }
                    return ""
                }
                preconditionFailure("Unexpected cleanup command.")
            }
        }

        private func list(_ packages: Set<String>) -> String {
            packages.sorted().map { "package:" + $0 }.joined(separator: "\n")
        }
    }
}
