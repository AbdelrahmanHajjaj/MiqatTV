import Foundation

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
    let saved = TVIdentity(protocolVersion: 1, profile: profile, name: "Living room")
    precondition(saved.remoteVersion(savedProfile: profile, local: 2) == 1)
    let otherProfile = profile == "android" ? "lg" : "android"
    precondition(saved.remoteVersion(savedProfile: otherProfile, local: 2) == 0)
    precondition(TVIdentity(protocolVersion: 2, profile: profile, name: "TV")
        .remoteVersion(savedProfile: profile, local: 2) == 2)
    precondition(TVIdentity(protocolVersion: 3, profile: profile, name: "TV")
        .remoteVersion(savedProfile: profile, local: 2) == 0)
    precondition(TVIdentity(protocolVersion: 1, profile: profile, name: " ")
        .remoteVersion(savedProfile: profile, local: 2) == 0)
}
let inventory = [TVRemoteState.Input(value: "HDMI_1", label: "HDMI 1")]
let remote = TVRemoteState(commands: allowed, inputs: inventory, media: .init(kind: "radio", state: "loading"))
let olderTV = TVRemoteInventory(version: 1, state: remote)
precondition(olderTV.permits("device.inputs", value: "HDMI_1", fresh: true, local: 2, allowed: allowed))
precondition(!olderTV.permits("device.inputs", value: "unlisted", fresh: true, local: 2, allowed: allowed))
precondition(!olderTV.permits("radio.stop", value: "", fresh: false, local: 2, allowed: allowed))
precondition(!olderTV.permits("tests.cancel", value: "", fresh: false, local: 2, allowed: allowed))
precondition(TVRemoteInventory(version: 2, state: remote).permits("radio.stop", value: "",
                                                                 fresh: false, local: 2, allowed: allowed))
precondition(remote.supported(allowed: allowed)?.commands == allowed)
precondition(remote.permits("device.inputs", value: "HDMI_1", fresh: true, allowed: allowed))
precondition(!remote.permits("device.inputs", value: "unlisted", fresh: true, allowed: allowed))
precondition(!remote.permits("device.home", value: "HDMI_1", fresh: true, allowed: allowed))
precondition(!remote.permits("device.inputs", fresh: false, allowed: allowed))
precondition(!remote.permits("radio.play", fresh: false, allowed: allowed))
precondition(remote.permits("radio.stop", fresh: false, allowed: allowed))
precondition(remote.permits("tests.cancel", fresh: false, allowed: allowed))
precondition(!TVRemoteState.unavailable.permits("radio.stop", fresh: false, allowed: allowed))
let additive = TVRemoteState(commands: ["device.home", "future.command"], inputs: [], media: nil)
    .supported(allowed: allowed)!
precondition(additive.commands == ["device.home"])
precondition(additive.permits("device.home", fresh: true, allowed: allowed))
precondition(!additive.permits("future.command", fresh: true, allowed: allowed))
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
