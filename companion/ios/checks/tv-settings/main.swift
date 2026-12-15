import Foundation
import MiqatKit

func changes(_ draft: TVThemeDraft) -> [String: String]? {
    draft.changes(keys: ["gold-400"], backgrounds: ["theme", "solid"], surfaces: ["glass"], maximum: 8192)
}

let existing = """
{"version":1,"background":"solid","lighting":20,"surface":"glass","colors":{"gold-400":"#123ABC"}}
"""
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

func peerReply<T: Decodable>(_ body: String, header: String?, status: Int = 200, length: Int? = nil,
                             path: String = "info", local: Int32 = 2, expected: Int32? = nil, pending: Bool = false, as type: T.Type) throws -> T {
    let data = Data(body.utf8)
    var fields = ["Content-Type": "application/json", "Content-Length": String(length ?? data.count)]
    fields["Miqat-Protocol"] = header
    let response = HTTPURLResponse(url: URL(string: "https://192.168.1.10")!, statusCode: status,
                                   httpVersion: "HTTP/1.1", headerFields: fields)!
    try TVPeerResponse.validate(response, path: path, limit: 4096)
    return try TVPeerResponse.decode(data, http: response, path: path, local: local, expected: expected, pending: pending, as: type)
}

func identity(_ version: Int, _ profile: String = "android", _ name: String = "Living room") -> String {
    #"{"protocol":\#(version),"profile":"\#(profile)","name":"\#(name)"}"#
}

func expectError<T, E: Error & Equatable>(_ expected: E, _ operation: @autoclosure () throws -> T) {
    do { _ = try operation(); preconditionFailure("Expected \(expected)") }
    catch { precondition(error as? E == expected) }
}

for version in [1, 2, 3] {
    let peer = try peerReply(identity(version), header: version == 1 ? nil : String(version), as: TVIdentity.self)
    precondition(peer.protocolVersion == Int32(version))
    let settings = try? peer.pairedVersion(profile: "android", local: 2, remote: false)
    let remote = try? peer.pairedVersion(profile: "android", local: 2, remote: true)
    precondition(settings == (version == 2 ? peer.protocolVersion : nil))
    precondition(remote == (version <= 2 ? peer.protocolVersion : nil))
    expectError(TVConnectionError.unconfirmed, try peer.pairedVersion(profile: "lg", local: 2, remote: true))
}
for (body, header, length) in [(identity(2), nil, nil), (identity(2), "02", nil), (identity(2), "2, 2", nil),
                               (identity(2), "3", nil), (identity(1), nil, 1000),
                               (#"{"protocol":1,"\u0070rotocol":1,"profile":"lg","name":"TV"}"#, nil, nil),
                               (identity(1, "android", " "), nil, nil), (identity(1, "unknown"), nil, nil)] as [(String, String?, Int?)] {
    let peer = try? peerReply(body, header: header, length: length, as: TVIdentity.self)
    precondition(peer == nil)
}
let refusalBody = #"{"error":"protocol-mismatch"}"#
for (peer, message) in [(Int32(1), "pairProtocolUpdate"), (3, "pairPhoneProtocolUpdate")] {
    expectError(TVPairingError.protocolMismatch(peer), try peerReply(refusalBody, header: String(peer), status: 409,
                path: "settings", expected: 2, as: [String: String].self))
    precondition(CompanionProtocol.shared.updateMessage(local: 2, peer: peer, localIsPhone: true) == message)
}
expectError(TVConnectionError.unconfirmed, try peerReply(refusalBody, header: "1", status: 409,
            path: "command", expected: 1, as: TVRemoteState.Result.self))
for header in [nil, "01", "1, 1"] as [String?] {
    expectError(header == nil ? TVConnectionError.remoteUnavailable : .unconfirmed,
                try peerReply("{}", header: header, status: 404, path: "remote", expected: 1, as: TVRemoteState.self))
}

@MainActor func checkGrantRecovery() async throws {
    var completed = 0
    let scanned = URL(string: "https://192.168.1.11")!
    try await TVGrantRecovery.waitForScan(scanned) { () -> (URL?, Task<Void, Error>)? in
        guard completed < 2 else { return nil }
        let endpoint = completed == 0 ? nil : URL(string: "https://192.168.1.10")
        return (endpoint, Task<Void, Error> { @MainActor in completed += 1 })
    }
    precondition(completed == 2)

    let original = try await TVGrantRecovery.recover { "original" } replacement: {
        preconditionFailure("Tried a replacement before confirming the original")
    }
    precondition(original == "original")
    let peer = try peerReply(identity(2), header: "2", as: TVIdentity.self)
    let savedName = try peer.confirmedName(profile: "android", name: "Family TV", pending: false)
    precondition(savedName == "Family TV")
    expectError(TVConnectionError.unconfirmed, try peer.confirmedName(profile: "lg", name: "TV", pending: false))
    let timeout = URLError(.timedOut)
    do {
        _ = try await TVGrantRecovery.recover { throw timeout } replacement: { () -> String? in throw TVPairingError.denied }
        preconditionFailure("Expected original transport failure")
    } catch let error as URLError { precondition(error.code == .timedOut) }

    for (ack, final, previouslyAcknowledged) in [(200, 403, false), (200, 401, false), (400, 403, false), (400, 200, false),
                                                 (200, 503, false), (200, 403, true), (200, 200, true)] {
        var reads = 0, posts = 0, discarded = false, remembered = false
        do {
            _ = try await TVGrantRecovery.identity(local: 1, issued: nil, scanned: nil, acknowledged: previouslyAcknowledged) {
                reads += 1
                let status = reads == 1 && !previouslyAcknowledged ? 403 : final
                if status == 503 { throw timeout }
                return try peerReply(status == 200 ? identity(1) : "{}", header: nil, status: status, local: 1, pending: true, as: TVIdentity.self)
            } acknowledge: {
                posts += 1
                if ack == 400 { throw TVConnectionError.unconfirmed }
            } remember: { remembered = true } discard: { discarded = true }
            precondition(final == 200)
        } catch TVPairingError.denied { precondition([401, 403].contains(final)) }
        catch let error as URLError { precondition(final == 503 && error.code == .timedOut) }
        precondition(posts == (previouslyAcknowledged ? 0 : 1) && reads == posts + 1)
        precondition(remembered == (!previouslyAcknowledged && ack == 200))
        precondition(discarded == ([401, 403].contains(final) && (previouslyAcknowledged || remembered)))
    }
    for local in [Int32(1), 2] {
        do {
            _ = try await TVGrantRecovery.identity(local: local, issued: nil, scanned: local, acknowledged: false) {
                try peerReply("{}", header: "2", status: 403, local: local, pending: true, as: TVIdentity.self)
            } acknowledge: { preconditionFailure("Acknowledged on another protocol") }
              remember: { preconditionFailure() } discard: { preconditionFailure("Discarded the pending grant") }
            preconditionFailure("Expected refusal")
        } catch TVPairingError.denied {}
    }
}
try await checkGrantRecovery()

let slots = ["adhan-default", "adhan-fajr"]
for firstStatus in [200, 503, 401, 403] {
    var sent: [String] = []
    do {
        let copied = try await TVRecordingSync.upload(slots) { index, slot in
            sent.append(slot)
            let result = try peerReply(index == 0 ? "[]" : #"{"status":"saved"}"#,
                header: "2", status: index == 0 ? firstStatus : 200, path: slot, expected: 2, as: [String: String].self)
            return result["status"] == "saved"
        }
        precondition([200, 503].contains(firstStatus) && sent == slots && copied == [slots[1]])
    } catch TVPairingError.denied {
        precondition([401, 403].contains(firstStatus) && sent == [slots[0]])
    }
}

let allowed = ["device.home", "device.inputs", "radio.play", "radio.stop", "tests.cancel"]
let inventory = [TVRemoteState.Input(value: "HDMI_1", label: "HDMI 1")]
let remote = TVRemoteState(commands: allowed, inputs: inventory, media: .init(kind: "radio", state: "loading"))
precondition(remote.supported(allowed: allowed)?.commands == allowed)
precondition(remote.permits("device.inputs", value: "HDMI_1", fresh: true, allowed: allowed))
precondition(!remote.permits("device.inputs", value: "unlisted", fresh: true, allowed: allowed))
precondition(!remote.permits("device.home", value: "HDMI_1", fresh: true, allowed: allowed))
precondition(!remote.permits("device.inputs", fresh: false, allowed: allowed))
precondition(!remote.permits("radio.play", fresh: false, allowed: allowed))
precondition(remote.permits("radio.stop", fresh: false, allowed: allowed))
precondition(remote.permits("tests.cancel", fresh: false, allowed: allowed))
precondition(!TVRemoteState.unavailable.permits("radio.stop", fresh: false, allowed: allowed))
let mixed = TVRemoteState(commands: ["device.home", "future.command"], inputs: [], media: nil)
precondition(mixed.supported(allowed: allowed)?.commands == ["device.home"])
precondition(TVRemoteState(commands: ["future.command"], inputs: [], media: nil).supported(allowed: allowed)?.commands.isEmpty == true)
precondition(TVRemoteState(commands: ["future.command", "future.command"], inputs: [], media: nil).supported(allowed: allowed) == nil)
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
