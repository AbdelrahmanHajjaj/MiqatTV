import Foundation
import MiqatKit

func changes(_ draft: TVThemeDraft) -> [String: String]? {
    draft.changes(keys: ["gold-400"], backgrounds: ["theme", "solid"], surfaces: ["glass"], maximum: 8192)
}

let existing = """
{"version":1,"background":"solid","lighting":20,"surface":"glass","colors":{"gold-400":"#123ABC"}}
"""
precondition(!TVThemeDraft.opensEditor(palette: nil, editingAvailable: false))
precondition(!TVThemeDraft.opensEditor(palette: "", editingAvailable: false))
precondition(TVThemeDraft.opensEditor(palette: "", editingAvailable: true))
precondition(!TVThemeDraft.opensEditor(palette: existing, editingAvailable: true))
let original = TVThemeDraft.read(existing)!
var draft = original
draft.colors?["gold-400"] = "#DEF123"
let patch = changes(draft)!
precondition(patch.count == 2 && patch["appearance.theme"] == "custom")
let saved = TVThemeDraft.read(patch["appearance.custom-theme"]!)!
precondition(saved.colors == ["gold-400": "#DEF123"] && saved.background == "solid"
    && saved.lighting == 20 && saved.surface == "glass")

precondition(TVThemeDraft.read("")?.version == 1)
let bom = "\u{FEFF}"
let existingWithBom = bom + existing
let atTVLimit = existingWithBom + String(repeating: " ", count: 8192 - existingWithBom.utf8.count)
precondition(TVThemeDraft.read(atTVLimit) == original)
precondition(TVThemeDraft.read(atTVLimit + " ") == nil)
precondition(TVThemeDraft.read(bom + existingWithBom) == nil)
precondition(TVThemeDraft.read(" " + existingWithBom) == nil)
precondition(TVThemeDraft.read("{\"version\":1,\"unknown\":true}") == nil)
precondition(TVThemeDraft.read("{\"version\":1,\"colors\":null}") == nil)
draft.colors?["gold-400"] = "#123"
precondition(changes(draft) == nil)
draft.colors = ["unexpected": "#123ABC"]
precondition(changes(draft) == nil)
draft = saved
draft.background = "theme"
precondition(changes(draft) == nil)
draft = saved
draft.lighting = 101
precondition(changes(draft) == nil)
print("TV theme edits preserve supported fields and select the custom theme together.")

struct PreviewPaletteSnapshot: Decodable {
    let values: [String: String]
    let customPalette: TVThemeDraft.PreviewPalette?
}

let paletteReply = #"{"values":{"appearance.theme":"custom"},"customPalette":{"lapis-900":"#112237"}}"#
let previewPalette = try JSONDecoder().decode(PreviewPaletteSnapshot.self, from: Data(paletteReply.utf8))
precondition(previewPalette.values == ["appearance.theme": "custom"])
precondition(previewPalette.customPalette?.colors == ["lapis-900": "#112237"])
for malformed in [#"{"lapis-900":12}"#, "[]", "null"] {
    let reply = "{\"values\":{\"appearance.theme\":\"custom\"},\"customPalette\":\(malformed)}"
    let snapshot = try JSONDecoder().decode(PreviewPaletteSnapshot.self, from: Data(reply.utf8))
    precondition(snapshot.values == ["appearance.theme": "custom"] && snapshot.customPalette?.colors == nil)
}
let absent = try JSONDecoder().decode(PreviewPaletteSnapshot.self,
    from: Data(#"{"values":{"appearance.theme":"custom"}}"#.utf8))
precondition(absent.customPalette == nil)
print("Read-only TV preview colors decode separately from editable values and tolerate malformed or absent metadata.")

let padded = existing + String(repeating: " ", count: 9000)
precondition(TVThemeDraft.read(padded) == nil)
func readPhoneFixture(_ document: String) -> TVThemeDraft? {
    TVThemeDraft.decode(document, maximum: 16384)
}
let local = readPhoneFixture(padded)!
let result = local.encoded(keys: ["gold-400"], backgrounds: ["solid"], surfaces: ["glass"], maximum: 16384)!
precondition(TVThemeDraft.read(result.payload) == local)
precondition(readPhoneFixture(padded + padded) == nil)
precondition(readPhoneFixture("") == nil)
precondition(readPhoneFixture(#"{"version":true}"#) == nil)
precondition(readPhoneFixture(##"{"version":1,"colors":{"gold\u002d400":"#8EDBD2"}}"##) != nil)
for duplicate in [#"{"version":1,"version":1}"#, #"{"version":1,"\u0076ersion":1}"#] {
    precondition(readPhoneFixture(duplicate) == nil)
    precondition(TVThemeDraft.read(duplicate) == nil)
}
for duplicate in [##"{"version":1,"colors":{"gold-400":"#8EDBD2","gold-400":"#8EDBD2"}}"##,
                  ##"{"version":1,"colors":{"gold-400":"#8EDBD2","gold\u002d400":"#8EDBD2"}}"##] {
    precondition(readPhoneFixture(duplicate) == nil)
    precondition(TVThemeDraft.read(duplicate) == nil)
}
print("Local theme import rejects repeated keys and accepts canonical documents within its file limit.")

let apps: Set = ["tv.a", "tv.b", "tv.c"]
var redirects = TVRedirects("tv.b=tv.c,tv.a=tv.b", apps: apps, maximum: 2048)!
precondition(redirects.value == "tv.a=tv.b,tv.b=tv.c")
redirects.add(from: "tv.c", to: "tv.a")
redirects.add(from: "tv.a", to: "tv.c")
redirects.add(from: "tv.c", to: "unknown")
precondition(redirects.value == "tv.a=tv.b,tv.b=tv.c")
redirects.remove("tv.a")
redirects.add(from: "tv.c", to: "tv.a")
precondition(redirects.value == "tv.b=tv.c,tv.c=tv.a")
redirects.remove("tv.b")
redirects.remove("tv.c")
precondition(redirects.value.isEmpty)

for invalid in ["tv.a=tv.a", "tv.a=tv.b,tv.b=tv.a", "tv.a=tv.b,tv.a=tv.c",
                "tv.a=unknown", "tv.a=tv.b,", "tv.a=tv.b=tv.c"] {
    precondition(TVRedirects(invalid, apps: apps, maximum: 2048) == nil)
}
var bounded = TVRedirects("", apps: apps, maximum: 8)!
bounded.add(from: "tv.a", to: "tv.b")
precondition(bounded.value.isEmpty)
print("TV redirects allow valid chains and reject cycles, unknown apps, duplicate sources and oversized payloads.")

var values = ["display.language": "system", "display.digits": "auto", "display.clock": "12",
              "appearance.position": "auto", "appearance.prayers": "both"]
var layout = TVPreviewLayout(values: values, systemLanguage: "ar")
precondition(layout.arabic && layout.easternDigits && layout.twelveHourClock)
precondition(layout.countdown == .mihrabRight && layout.prayerIndices == [2, 3])

values["display.language"] = "en"
values["appearance.prayers"] = "next"
values["appearance.favourites"] = "classic"
layout = TVPreviewLayout(values: values, systemLanguage: "ar")
precondition(!layout.arabic && !layout.easternDigits)
precondition(layout.countdown == .mihrabLeft && layout.prayerIndices == [3] && layout.favouriteRows == 1)

values["appearance.countdown"] = "compact"
precondition(TVPreviewLayout(values: values, systemLanguage: nil).countdown == .stripTop)
values["appearance.compact-position"] = "bottom"
precondition(TVPreviewLayout(values: values, systemLanguage: nil).countdown == .stripBottom)
values["appearance.countdown"] = "hidden"
values["appearance.prayers"] = "none"
layout = TVPreviewLayout(values: values, systemLanguage: nil)
precondition(layout.countdown == .hidden && layout.prayerIndices.isEmpty)
print("TV preview follows countdown placement, prayer selection, TV language and display settings.")

struct ClockSnapshot: Decodable {
    let systemClock: TVPreviewLayout.SystemClock?
}
let clockFixtures: [(String, String?)] = [
    (#"{"systemClock":"12"}"#, "12"), (#"{"systemClock":"24"}"#, "24"),
    (#"{"systemClock":"unknown"}"#, nil), (#"{"systemClock":12}"#, nil),
    (#"{"systemClock":null}"#, nil), ("{}", nil),
]
for (metadata, expectedFormat) in clockFixtures {
    let snapshot = try JSONDecoder().decode(ClockSnapshot.self, from: Data(metadata.utf8))
    precondition(snapshot.systemClock?.value == expectedFormat)
}
values["display.clock"] = "system"
precondition(!TVPreviewLayout(values: values, systemLanguage: nil).twelveHourClock)
precondition(TVPreviewLayout(values: values, systemLanguage: nil, twelveHourClock: true).twelveHourClock)
precondition(!TVPreviewLayout(values: values, systemLanguage: nil, twelveHourClock: false).twelveHourClock)
print("TV preview accepts the resolved clock and ignores missing or invalid optional clock metadata.")

let allowed = ["device.home", "device.inputs", "radio.play", "radio.stop", "tests.cancel"]
for profile in ["android", "lg"] {
    let otherProfile = profile == "android" ? "lg" : "android"
    for version in [1, 2, 3] {
        let identity = TVIdentity(protocolVersion: version, profile: profile, name: "Living room")
        precondition(identity.verifiedVersion(savedProfile: profile) == Int32(version))
        precondition(identity.verifiedVersion(savedProfile: profile, scannedVersion: version) == Int32(version))
        precondition(identity.verifiedVersion(savedProfile: profile, scannedVersion: version + 1) == nil)
        precondition(identity.verifiedVersion(savedProfile: "", scannedVersion: version) == nil)
        precondition(identity.verifiedVersion(savedProfile: otherProfile) == nil)
        precondition(identity.verifiedVersion(savedProfile: otherProfile, scannedVersion: version) == nil)
        let wire = CompanionProtocol.shared.remoteVersion(local: 2, authenticatedPeer: Int32(version))
        precondition(wire == (version == 3 ? 0 : Int32(version)))
    }
    precondition(TVIdentity(protocolVersion: 1, profile: profile, name: " ")
        .verifiedVersion(savedProfile: profile) == nil)
}
let oldAddress = TVEndpoint(url: URL(string: "https://192.168.1.20:45761")!, pin: "saved pin")
let newAddress = TVEndpoint(url: URL(string: "https://192.168.1.21:45761")!, pin: oldAddress.pin)
let savedTV = PairedTV(endpoint: oldAddress, clientID: "phone", secret: "credential", name: "Living room",
                       profile: "android", pending: false)
let repairedTV = savedTV.repairingAddress(newAddress)!
precondition(repairedTV.endpoint == newAddress && repairedTV.credential == savedTV.credential)
precondition(savedTV.repairingAddress(TVEndpoint(url: newAddress.url, pin: "different pin")) == nil)
precondition(repairedTV.confirmed(replacing: savedTV, latest: nil) == nil)
var renamedTV = savedTV
renamedTV.name = "Family room"
precondition(repairedTV.confirmed(replacing: savedTV, latest: renamedTV)?.name == renamedTV.name)
precondition(repairedTV.confirmed(replacing: savedTV, latest: repairedTV) == nil)
let replacementTV = PairedTV(endpoint: oldAddress, clientID: "new phone", secret: "new credential", name: "TV",
                             profile: "android", pending: false)
precondition(repairedTV.confirmed(replacing: savedTV, latest: replacementTV) == nil)
var pendingTV = savedTV
pendingTV.pending = true
precondition(pendingTV.repairingAddress(newAddress)?.pending == true)
for profile in ["android", "lg"] {
    var target = savedTV
    target.profile = profile
    let update: PairedInstallerAction = profile == "android" ? .manageApps(target) : .updateLG(target)
    let verified = try await update.authorize(saved: target) { selected in
        precondition(selected == target)
        return 1
    }
    precondition(update.matches(verified.tv) && verified.version == 1)
    precondition(!update.matches(target.repairingAddress(newAddress)))
    precondition(!update.matches(replacementTV))
    var identityReads = 0
    do {
        _ = try await update.authorize(saved: target) { _ in
            identityReads += 1
            throw TVConnectionError.denied
        }
        preconditionFailure("A denied identity authorized a saved TV update")
    } catch TVConnectionError.denied {
        let failure = InstallerVerificationFailure(TVConnectionError.denied, samePairing: update.matches(target))
        precondition(identityReads == 1 && failure == .repair("scan_other"))
    }
    var reassigned = target
    reassigned.endpoint = TVEndpoint(url: target.endpoint.url, pin: "another TV at the saved address")
    for stale in [nil, target.repairingAddress(newAddress), reassigned, replacementTV, pendingTV] {
        do {
            _ = try await update.authorize(saved: stale) { _ in preconditionFailure("Changed pairing reached verification") }
            preconditionFailure("Changed pairing authorized a saved TV update")
        } catch TVConnectionError.invalid { precondition(!update.matches(stale)) }
    }
}
let androidUpdate = TVInstallerPage.update(savedTV)
precondition(androidUpdate == .updateOnTV && androidUpdate?.installer == nil && androidUpdate?.pairedAction == nil)
precondition(TVInstallerPage.setup(.android).installer == .android)
precondition(TVInstallerPage.paired(.manageApps(savedTV)).installer == .android)
do {
    _ = try await PairedInstallerAction.updateLG(savedTV).authorize(saved: savedTV) { _ in
        preconditionFailure("An Android TV update reached the LG installer")
    }
    preconditionFailure("The LG installer accepted an Android TV")
} catch TVConnectionError.invalid {}
var lgUpdateTarget = savedTV
lgUpdateTarget.profile = "lg"
let lgUpdate = TVInstallerPage.update(lgUpdateTarget)
precondition(lgUpdate?.pairedAction == .updateLG(lgUpdateTarget) && lgUpdate?.installer == .lg)
var unknownPlatform = savedTV
unknownPlatform.profile = "unknown"
precondition(TVInstallerPage.update(unknownPlatform) == nil)
let handoffAction = PairedInstallerAction.manageApps(savedTV)
var companionAvailable = true
var identityChecks = 0
@MainActor func checkHandoffIdentity(_ target: PairedTV) throws -> Int32 {
    identityChecks += 1
    guard companionAvailable, target == savedTV else { throw TVConnectionError.unconfirmed }
    return 1
}
let beforeCode = try await handoffAction.authorize(saved: savedTV, verify: checkHandoffIdentity)
let handoff = VerifiedInstallerTarget(tv: beforeCode.tv, wirelessCode: WirelessCodeHandoff(verifiedAtMillis: 10, windowMillis: 5))
var codeSubmissions = 0
companionAvailable = false
for (port, code, expected) in [("", "123456", WirelessPairingInput.Failure.port), ("0", "123456", .port),
                               ("65536", "123456", .port), ("38115", "12345", .code), ("38115", "12X456", .code)] {
    guard case let .failure(failure) = WirelessPairingInput.parse(port: port, code: code), failure == expected else {
        preconditionFailure("Malformed wireless pairing fields reached the handoff")
    }
}
let corrected = try WirelessPairingInput.parse(port: "38115", code: "٠١٢٣٤٥").get()
precondition(handoff.submitCode(corrected, for: handoffAction, saved: savedTV, foreground: true, nowMillis: 11) { input in
    precondition(input.port == 38115 && input.code == "٠١٢٣٤٥")
    codeSubmissions += 1
})
precondition(!handoff.submitCode(corrected, for: handoffAction, saved: savedTV, foreground: true, nowMillis: 12) { _ in
    codeSubmissions += 1
})
precondition(codeSubmissions == 1 && identityChecks == 1)
do {
    _ = try await handoffAction.authorize(saved: savedTV, verify: checkHandoffIdentity)
    preconditionFailure("A code submission authorized an installation without Miqat")
} catch TVConnectionError.unconfirmed { precondition(identityChecks == 2) }
companionAvailable = true
let afterCode = try await handoffAction.authorize(saved: savedTV, verify: checkHandoffIdentity)
precondition(afterCode.tv == savedTV && identityChecks == 3)
let refreshed = VerifiedInstallerTarget(tv: afterCode.tv, wirelessCode: WirelessCodeHandoff(verifiedAtMillis: 20, windowMillis: 5))
precondition(refreshed.submitCode(corrected, for: handoffAction, saved: savedTV, foreground: true, nowMillis: 21) { _ in
    codeSubmissions += 1
})
precondition(codeSubmissions == 2)
for (saved, foreground, now) in [(replacementTV, true, 11), (repairedTV, true, 11), (pendingTV, true, 11),
                                 (savedTV, false, 11), (savedTV, true, 15)] {
    let invalid = VerifiedInstallerTarget(tv: savedTV, wirelessCode: WirelessCodeHandoff(verifiedAtMillis: 10, windowMillis: 5))
    precondition(!invalid.submitCode(corrected, for: handoffAction, saved: saved, foreground: foreground, nowMillis: Int64(now)) { _ in
        preconditionFailure("A changed, backgrounded or expired pairing submitted a debugging code")
    })
}
var modeVerification = InstallerVerification()
modeVerification.selectWireless(true)
let firstWirelessCheck = try await handoffAction.authorize(saved: savedTV, verify: checkHandoffIdentity)
let originalWirelessTarget = VerifiedInstallerTarget(tv: firstWirelessCheck.tv,
    wirelessCode: WirelessCodeHandoff(verifiedAtMillis: 30, windowMillis: 5))
modeVerification.target = originalWirelessTarget
let firstAttempt = modeVerification.retry
modeVerification.selectWireless(false)
precondition(!modeVerification.preparingWireless && modeVerification.retry == firstAttempt && modeVerification.target?.tv == savedTV)
modeVerification.selectWireless(true)
precondition(modeVerification.preparingWireless && modeVerification.retry == firstAttempt + 1 && modeVerification.target == nil)
precondition(!originalWirelessTarget.submitCode(corrected, for: handoffAction, saved: savedTV, foreground: true, nowMillis: 31) { _ in
    preconditionFailure("Switching to Classic left the original wireless grant active")
})
companionAvailable = false
do {
    _ = try await handoffAction.authorize(saved: savedTV, verify: checkHandoffIdentity)
    preconditionFailure("Returning to Wireless reused the previous identity check")
} catch TVConnectionError.unconfirmed { precondition(modeVerification.target == nil) }
companionAvailable = true
let verifiedAgain = try await handoffAction.authorize(saved: savedTV, verify: checkHandoffIdentity)
modeVerification.target = VerifiedInstallerTarget(tv: verifiedAgain.tv,
    wirelessCode: WirelessCodeHandoff(verifiedAtMillis: 35, windowMillis: 5))
precondition(modeVerification.target?.submitCode(corrected, for: handoffAction, saved: savedTV, foreground: true, nowMillis: 36) { _ in
    codeSubmissions += 1
} == true)
precondition(modeVerification.target?.submitCode(corrected, for: handoffAction, saved: savedTV, foreground: true, nowMillis: 37) { _ in
    preconditionFailure("The replacement verification accepted the code twice")
} == false)
precondition(codeSubmissions == 3 && identityChecks == 6)
let historicalData = try JSONEncoder().encode(pendingTV)
precondition(!String(decoding: historicalData, as: UTF8.self).contains("grantVersion"))
let historicalGrant = try JSONDecoder().decode(PairedTV.self, from: historicalData)
precondition(historicalGrant.grantVersion == nil)

@MainActor
func checkReconnect(_ record: PairedTV, scanned: Int?, replies: [TVIdentity?], completionDenied: Bool = false,
                    expectedCompletion: Int, expectedFailure: TVConnectionError? = nil) async throws {
    var reads = 0
    var completions = 0
    do {
        let result = try await record.reconnect(scannedVersion: scanned, localVersion: 2) {
            precondition(reads < replies.count)
            defer { reads += 1 }
            return replies[reads]
        } complete: {
            completions += 1
            return completionDenied
        }
        precondition(expectedFailure == nil && !result.pending && result.grantVersion == nil)
        precondition(result.profile == replies.compactMap { $0 }.last?.profile && result.credential == record.credential)
    } catch let failure as TVConnectionError {
        precondition(failure == expectedFailure)
    }
    precondition(reads == replies.count && completions == expectedCompletion)
}

let v1Identity = TVIdentity(protocolVersion: 1, profile: "android", name: "TV")
let v2Identity = TVIdentity(protocolVersion: 2, profile: "android", name: "TV")
pendingTV.profile = ""
for scanned in [nil, 1] as [Int?] {
    try await checkReconnect(pendingTV, scanned: scanned, replies: [v1Identity], expectedCompletion: 0)
    try await checkReconnect(pendingTV, scanned: scanned, replies: [nil], expectedCompletion: 0, expectedFailure: .denied)
}
try await checkReconnect(pendingTV, scanned: 2, replies: [v1Identity], expectedCompletion: 0,
                         expectedFailure: .unconfirmedProtocol)
try await checkReconnect(historicalGrant, scanned: 1,
                         replies: [TVIdentity(protocolVersion: 1, profile: "lg", name: "TV")],
                         expectedCompletion: 0, expectedFailure: .unconfirmedProtocol)
try await checkReconnect(pendingTV, scanned: 2, replies: [nil, v2Identity], expectedCompletion: 1)
pendingTV.grantVersion = 2
try await checkReconnect(pendingTV, scanned: nil, replies: [nil, v2Identity], expectedCompletion: 1)
try await checkReconnect(pendingTV, scanned: 1, replies: [nil], expectedCompletion: 0, expectedFailure: .denied)
try await checkReconnect(pendingTV, scanned: nil, replies: [nil, nil], completionDenied: true,
                         expectedCompletion: 1, expectedFailure: .denied)
try await checkReconnect(pendingTV, scanned: nil, replies: [nil, nil], expectedCompletion: 1, expectedFailure: .unconfirmed)
try await checkReconnect(savedTV, scanned: 2, replies: [nil], expectedCompletion: 0, expectedFailure: .denied)
func httpFailure(_ status: Int, path: String, length: Int64 = 2, count: Int = 2,
                 interruption: URLError? = nil) async throws -> TVConnectionError? {
    let bytes = AsyncThrowingStream<UInt8, Error> { stream in
        for _ in 0..<count { stream.yield(0) }
        stream.finish(throwing: interruption)
    }
    return try await TVConnectionError.httpFailure(status: status, path: path, bytes: bytes, expectedLength: length, limit: 2)
}

for path in ["info", "remote", "command", "settings", "adhan-default"] {
    let success = try await httpFailure(200, path: path)
    let mismatch = try await httpFailure(Int(CompanionProtocol.shared.MISMATCH_STATUS), path: path)
    let denied = try await httpFailure(403, path: path)
    let missing = try await httpFailure(404, path: path)
    precondition(success == nil && mismatch == nil && denied == .denied)
    precondition(missing == (path == "remote" ? .remoteUnavailable : .unconfirmed))
    for status in [400, 500, 503] {
        guard let failure = try await httpFailure(status, path: path) else {
            preconditionFailure("Ordinary HTTP failure accepted as a protocol reply")
        }
        let expected: TVConnectionError = path == "remote" && (500..<600).contains(status) ? .inventoryTemporarilyUnavailable : .unconfirmed
        precondition(failure == expected && !TVConnectionError.invalidatesAccess(failure))
    }
}
for code in [URLError.Code.networkConnectionLost, .notConnectedToInternet, .cannotConnectToHost, .timedOut] {
    precondition(InstallerVerificationFailure(URLError(code), samePairing: true) == .unavailable)
    precondition(InstallerVerificationFailure(URLError(code), samePairing: false) == .repair("scan_other"))
    precondition(InstallerVerificationFailure.temporarilyUnavailable(URLError(code)))
    precondition(!InstallerVerificationFailure.pairingRejected(URLError(code)))
}
for code in [URLError.Code.serverCertificateUntrusted, .userCancelledAuthentication, .cancelled] {
    precondition(!InstallerVerificationFailure.temporarilyUnavailable(URLError(code)))
    precondition(InstallerVerificationFailure(URLError(code), samePairing: true) == .repair("scan_other"))
    precondition(InstallerVerificationFailure.pairingRejected(URLError(code)))
}
let unavailableIdentity = try await httpFailure(503, path: "info")!
let deniedIdentity = try await httpFailure(403, path: "info")!
precondition(InstallerVerificationFailure.temporarilyUnavailable(unavailableIdentity))
precondition(!InstallerVerificationFailure.temporarilyUnavailable(deniedIdentity))
precondition(InstallerVerificationFailure(TVConnectionError.protocolMismatch(peer: 3), samePairing: true,
                                         statusMessage: "pairPhoneProtocolUpdate") == .status("pairPhoneProtocolUpdate"))
precondition(InstallerVerificationFailure(TVConnectionError.denied, samePairing: true) == .repair("scan_other"))
precondition(InstallerVerificationFailure.pairingRejected(TVConnectionError.denied))
precondition(!InstallerVerificationFailure.pairingRejected(TVConnectionError.unconfirmedProtocol))
do {
    let identity = Data(#"{"protocol":1,"profile":"lg","name":"TV"}"#.utf8)
    try TVConnectionError.requireCompleteReply(identity.count, expected: Int64(identity.count + 1), command: false)
    preconditionFailure("A short identity response was accepted")
} catch TVConnectionError.unconfirmedProtocol {
    precondition(!InstallerVerificationFailure.temporarilyUnavailable(TVConnectionError.unconfirmedProtocol))
}
for failure in [TVConnectionError.denied, .unconfirmedProtocol, .protocolMismatch(peer: 1)] {
    precondition(TVConnectionError.invalidatesAccess(failure))
}
let inventory = [TVRemoteState.Input(value: "HDMI_1", label: "HDMI 1")]
let remote = TVRemoteState(commands: allowed, inputs: inventory, media: .init(kind: "radio", state: "loading"))
let withdrawn = TVRemoteState(commands: ["device.home"], inputs: [], media: nil)
let advertised = TVRemoteInventory(version: 2, state: remote, pairing: savedTV)
let unavailableInventory = try await httpFailure(503, path: "remote", length: -1)!
let invalidInventoryReplies: [(Int64, Int, URLError?)] = [
    (3, 0, nil), (-1, 3, nil), (2, 1, nil), (-1, 1, URLError(.timedOut))
]
for (length, count, interruption) in invalidInventoryReplies {
    do {
        _ = try await httpFailure(503, path: "remote", length: length, count: count, interruption: interruption)
        preconditionFailure("An oversized or incomplete inventory error was accepted")
    } catch {
        for stop in ["radio.stop", "tests.cancel"] {
            precondition(!advertised.canUseAdvertisement(stop, value: "", on: savedTV, local: 2, verified: 2,
                                                        allowed: allowed, after: error))
        }
    }
}
for stop in ["radio.stop", "tests.cancel"] {
    for error: Error in [unavailableInventory as Error, URLError(.networkConnectionLost)] {
        for tv in [savedTV, renamedTV] {
            precondition(advertised.canUseAdvertisement(stop, value: "", on: tv, local: 2, verified: 2,
                                                       allowed: allowed, after: error))
        }
    }
    for tv in [replacementTV, repairedTV, pendingTV] {
        precondition(!advertised.canUseAdvertisement(stop, value: "", on: tv, local: 2, verified: 2,
                                                    allowed: allowed, after: unavailableInventory))
    }
    for error: Error in [TVConnectionError.denied as Error, TVConnectionError.unconfirmedProtocol,
                         TVConnectionError.remoteUnavailable, URLError(.serverCertificateUntrusted)] {
        precondition(!advertised.canUseAdvertisement(stop, value: "", on: savedTV, local: 2, verified: 2,
                                                    allowed: allowed, after: error))
    }
    for stale in [TVRemoteInventory(version: 2, state: withdrawn, pairing: savedTV),
                  TVRemoteInventory(version: 1, state: remote, pairing: savedTV),
                  TVRemoteInventory(version: 2, state: remote)] {
        precondition(!stale.canUseAdvertisement(stop, value: "", on: savedTV, local: 2, verified: 2,
                                               allowed: allowed, after: unavailableInventory))
    }
    precondition(!advertised.canUseAdvertisement(stop, value: "", on: savedTV, local: 2, verified: 1,
                                                allowed: allowed, after: unavailableInventory))
}
precondition(!advertised.canUseAdvertisement("radio.play", value: "", on: savedTV, local: 2, verified: 2,
                                            allowed: allowed, after: unavailableInventory))
for version in [Int32(1), Int32(2)] {
    let tv = TVRemoteInventory(version: version, state: remote)
    precondition(tv.permits("device.inputs", value: "HDMI_1", fresh: true, allowed: allowed))
    precondition(!tv.permits("device.inputs", value: "unlisted", fresh: true, allowed: allowed))
    precondition(!tv.permits("device.home", value: "HDMI_1", fresh: true, allowed: allowed))
    for action in ["device.home", "device.inputs", "radio.play"] {
        precondition(!tv.permits(action, fresh: false, allowed: allowed))
    }
    for stop in ["radio.stop", "tests.cancel"] {
        precondition(tv.permits(stop, fresh: false, allowed: allowed))
        precondition(remote.offers(stop, allowed: allowed))
        precondition(!withdrawn.offers(stop, allowed: allowed))
        precondition(!TVRemoteInventory(version: version, state: withdrawn)
            .permits(stop, fresh: false, allowed: allowed))
        precondition(!TVRemoteState.unavailable.offers(stop, allowed: allowed))
    }
}
var commandsSent = 0
let freshInventory = TVRemoteInventory(version: 1, state: remote)
let truncated = Data(#"{"status":"acc"#.utf8)
do {
    _ = try await freshInventory.perform("radio.play", value: "", allowed: allowed) {
        commandsSent += 1
        try TVConnectionError.requireCompleteReply(truncated.count, expected: 21, command: true)
        return try JSONDecoder().decode(TVRemoteState.Result.self, from: truncated)
    }
    preconditionFailure("Incomplete command reply was accepted")
} catch TVConnectionError.uncertainCommand {
    precondition(commandsSent == 1)
}
let changedInput = TVRemoteState.Input(value: "HDMI_2", label: "HDMI 2")
let changedInventory = TVRemoteInventory(version: 1, state: TVRemoteState(commands: ["device.inputs", "tests.cancel"],
                                                                          inputs: [changedInput], media: nil))
let withdrawnInput = await changedInventory.perform("device.inputs", value: "HDMI_1", allowed: allowed) {
    preconditionFailure("A withdrawn input sent a command")
}
precondition(withdrawnInput.status == .unavailable && !withdrawnInput.needsReadback
             && withdrawnInput.inventory.state.inputs.first?.value == "HDMI_2")
var withdrawnSends = 0
let withdrawnAfterRead = await freshInventory.perform("device.inputs", value: "HDMI_1", allowed: allowed) {
    withdrawnSends += 1
    return TVRemoteState.Result(status: .unavailable)
}
precondition(withdrawnAfterRead.status == .unavailable && withdrawnAfterRead.needsReadback && withdrawnSends == 1)
let withdrawnStop = await changedInventory.perform("radio.stop", value: "", allowed: allowed) {
    preconditionFailure("A withdrawn Stop sent a command")
}
precondition(withdrawnStop.status == .unavailable && !withdrawnStop.inventory.state.commands.contains("radio.stop"))
let explicitCancel = await changedInventory.perform("tests.cancel", value: "", allowed: allowed) {
    commandsSent += 1
    return TVRemoteState.Result(status: .accepted)
}
precondition(explicitCancel.status == .accepted && commandsSent == 2)
precondition(remote.supported(allowed: allowed)?.commands == allowed)
let additive = TVRemoteState(commands: ["device.home", "future.command"], inputs: [], media: nil)
    .supported(allowed: allowed)!
precondition(additive.commands == ["device.home"])
precondition(additive.offers("device.home", allowed: allowed))
precondition(!additive.offers("future.command", allowed: allowed))
precondition(TVRemoteState(commands: ["future.command"], inputs: [], media: nil)
    .supported(allowed: allowed)?.commands.isEmpty == true)
precondition(TVRemoteState(commands: ["device.home", "bad command"], inputs: [], media: nil).supported(allowed: allowed) == nil)
precondition(TVRemoteState(commands: ["future.command", "future.command"], inputs: [], media: nil)
    .supported(allowed: allowed) == nil)
precondition(TVRemoteState(commands: allowed, inputs: inventory + inventory, media: nil).supported(allowed: allowed) == nil)
precondition(remote.statusKey(for: "radio") == "loading_controls" && remote.statusKey(for: "adhan") == nil)
print("TV Remote validates capabilities and inputs and keeps only offered Stop actions available after uncertainty.")

let opening = ["appearance.theme": "mihrab", "appearance.lighting": "30", "prayer.method": "EGYPTIAN"]
let requested = TVSettingEdit(baseline: opening, changes: ["appearance.theme": "forest"],
                              conflicts: ["appearance.lighting"])
let refreshed = ["appearance.theme": "mihrab", "appearance.lighting": "42", "prayer.method": "KARACHI"]
precondition(requested.reviewKeys == ["appearance.lighting", "appearance.theme"])
precondition(requested.requestedValue(for: "appearance.lighting") == "30")
precondition(requested.remaining(against: refreshed) == ["appearance.theme": "forest"])
var confirmed = refreshed
confirmed["appearance.theme"] = "forest"
precondition(requested.remaining(against: confirmed).isEmpty)
let toggle = TVSettingEdit(baseline: opening, changes: ["display.seconds": "true"])
precondition(toggle.remaining(against: refreshed) == ["display.seconds": "true"])
print("TV settings review retains the submitted patch and recognizes a readback that already reflects it.")

let themeKey = "appearance.custom-theme"
let submittedTheme = ##"{"version":1.0,"lighting":2e1,"colors":{"lapis-950":"#081921","gold-400":"#DEF123"},"surface":"glass"}"##
let storedTheme = ##"{"surface":"glass","colors":{"gold-400":"#DEF123","lapis-950":"#081921"},"lighting":20,"version":1}"##
let themePatch = [themeKey: submittedTheme, "appearance.theme": "custom"]
let pendingTheme = TVSettingEdit(baseline: [themeKey: existing, "appearance.theme": "mihrab"], changes: themePatch)
precondition(pendingTheme.remaining(against: pendingTheme.baseline) == themePatch)
let afterLostResponse = [themeKey: storedTheme, "appearance.theme": "custom"]
precondition(pendingTheme.remaining(against: afterLostResponse).isEmpty)
let paletteOnlyReadback = [themeKey: storedTheme, "appearance.theme": "mihrab"]
let retry = TVSettingEdit(baseline: paletteOnlyReadback, changes: pendingTheme.remaining(against: paletteOnlyReadback))
precondition(retry.changes == themePatch)
let changedTheme = storedTheme.replacingOccurrences(of: "#DEF123", with: "#FFFFFF")
let interveningEdit = [themeKey: changedTheme, "appearance.theme": "custom"]
precondition(retry.remaining(against: interveningEdit) == themePatch)
precondition(retry.remaining(against: afterLostResponse).isEmpty)
var legacyReadback = afterLostResponse
legacyReadback[themeKey] = storedTheme.replacingOccurrences(of: "\"lighting\":20", with: "\"lighting\":20.0")
let correctedTheme = TVSettingEdit(baseline: legacyReadback, changes: afterLostResponse)
precondition(correctedTheme.remaining(against: legacyReadback) == correctedTheme.changes)
precondition(correctedTheme.remaining(against: afterLostResponse).isEmpty)
let invalidTheme = #"{"version":1,"version":1}"#
for readback in [changedTheme, invalidTheme, ""] {
    precondition(pendingTheme.remaining(against: [themeKey: readback, "appearance.theme": "custom"])
        == themePatch)
}
let activation = TVSettingEdit(baseline: paletteOnlyReadback, changes: ["appearance.theme": "custom"])
precondition(activation.remaining(against: afterLostResponse).isEmpty)
let invalidEdit = TVSettingEdit(baseline: [:], changes: [themeKey: invalidTheme])
precondition(invalidEdit.remaining(against: [themeKey: invalidTheme]) == invalidEdit.changes)
let clearedTheme = TVSettingEdit(baseline: [themeKey: existing], changes: [themeKey: ""])
precondition(clearedTheme.remaining(against: [themeKey: ""]).isEmpty)
print("TV settings retries the palette and Custom selection together and confirms both against readback.")
