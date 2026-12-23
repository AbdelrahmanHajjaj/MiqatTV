import Foundation

let oldFile = """
{"days":[],"names":["Fajr","Sunrise","Dhuhr","Asr","Maghrib","Isha"],"arabic":false,
"eastern":false,"clock":"12","timezone":"UTC","colors":{"lapis-900":"#112233","gold-400":"#778899"}}
"""
var snapshot = try JSONDecoder().decode(WidgetSnapshot.self, from: Data(oldFile.utf8))
precondition(snapshot.palettes == nil)
precondition(snapshot.colors(for: "app") == snapshot.colors)
precondition(snapshot.contrast(for: "app", artwork: true) == nil)
precondition(snapshot.contrast(for: nil, artwork: false) == nil)
snapshot.palettes = [.init(id: "sand", name: "Sand", colors: ["lapis-900": "#FFEEDD"])]
let restored = try JSONDecoder().decode(WidgetSnapshot.self, from: JSONEncoder().encode(snapshot))
precondition(restored.colors(for: "sand") == ["lapis-900": "#FFEEDD", "gold-400": "#778899"])
precondition(restored.colors(for: "app") == snapshot.colors)
precondition(restored.colors(for: "retired") == snapshot.colors)
precondition(restored.contrast(for: "app", artwork: true)?.shade == 255)
precondition(restored.contrast(for: nil, artwork: false)?.minimumHighlightOpacity == 256)
precondition(restored.contrast(for: "sand", artwork: true) == nil)
let savedColors = snapshot.colors
snapshot.palettes?.append(.init(id: "mihrab", name: "Mihrab", colors: savedColors))
precondition(snapshot.contrast(for: nil, artwork: true) == nil)
let auroraColors = ["lapis-900": "#333355", "gold-400": "#AABBEE"]
var historicalPreset = WidgetSnapshot(days: snapshot.days, names: snapshot.names, arabic: snapshot.arabic,
    eastern: snapshot.eastern, clock: snapshot.clock, timezone: snapshot.timezone, colors: auroraColors)
historicalPreset.palettes = [
    .init(id: "mihrab", name: "Mihrab", colors: ["lapis-900": "#112233", "gold-400": "#778899", "disabled-text": "#333333"]),
    .init(id: "aurora", name: "Aurora", colors: auroraColors)
]
let restoredPreset = try JSONDecoder().decode(WidgetSnapshot.self, from: JSONEncoder().encode(historicalPreset))
precondition(restoredPreset.contrast(for: nil, artwork: true) == nil)
precondition(restoredPreset.contrast(for: "app", artwork: false) == nil)
snapshot.phoneTheme = "custom"
snapshot.plainContrast = .init(shade: 255, minimumOpacity: 185, minimumHighlightOpacity: 204)
snapshot.sceneContrast = .init(shade: 153, minimumOpacity: 241, minimumHighlightOpacity: 256)
let custom = try JSONDecoder().decode(WidgetSnapshot.self, from: JSONEncoder().encode(snapshot))
precondition(custom.contrast(for: "app", artwork: true)?.minimumOpacity == 241)
precondition(custom.contrast(for: nil, artwork: false)?.minimumHighlightOpacity == 204)
precondition(custom.contrast(for: "sand", artwork: false) == nil)
precondition(WidgetSnapshot.opacity(percent: -1) == 0)
precondition(WidgetSnapshot.opacity(percent: 41) == 0.41)
precondition(WidgetSnapshot.opacity(percent: 200) == 1)
let first = ISO8601DateFormatter().date(from: "2026-03-07T00:00:00Z")!
precondition(restored.artwork(for: "app", at: first) == nil)
snapshot.scenes = [.init(id: "tea_hills", name: "Tea hills"), .init(id: "miqat_quiet", name: "Miqat Quiet")]
snapshot.phoneScene = "tea_hills"
let withScenes = try JSONDecoder().decode(WidgetSnapshot.self, from: JSONEncoder().encode(snapshot))
precondition(withScenes.artwork(for: nil, at: first) == nil)
precondition(withScenes.artwork(for: "plain", at: first) == nil)
precondition(withScenes.artwork(for: "app", at: first) == .scene("tea_hills"))
precondition(withScenes.artwork(for: "miqat_quiet", at: first) == .scene("miqat_quiet"))
precondition(withScenes.artwork(for: "retired_scene", at: first) == nil)
snapshot.phoneScene = "plain"
precondition(snapshot.artwork(for: "app", at: first) == nil)
let darkOnly = restored.light(artwork: false, systemLight: true)
precondition(!darkOnly)
var bright = snapshot
bright.lightColors = ["lapis-900": "#F4EFE0", "gold-400": "#6B5200"]
for (mode, onLightPhone, onDarkPhone) in [("dark", false, false), ("light", true, true), ("system", true, false)] {
    bright.mode = mode
    precondition(bright.light(artwork: false, systemLight: true) == onLightPhone)
    precondition(bright.light(artwork: false, systemLight: false) == onDarkPhone)
    precondition(!bright.light(artwork: true, systemLight: true))
}
bright.palettes?[0].lightColors = ["lapis-900": "#FFFFFF"]
let brightFile = try JSONDecoder().decode(WidgetSnapshot.self, from: JSONEncoder().encode(bright))
precondition(brightFile.colors(for: nil) == snapshot.colors)
precondition(brightFile.colors(for: nil, light: true) == bright.lightColors)
precondition(brightFile.colors(for: "sand", light: true) == ["lapis-900": "#FFFFFF", "gold-400": "#6B5200"])
precondition(brightFile.contrast(for: "sand", artwork: false, light: true)?.minimumOpacity == 255)
print("Widget palette and scene selection, old snapshot compatibility and opacity bounds passed.")

let later = first.addingTimeInterval(6 * 3600)
snapshot.phoneTheme = nil
snapshot.phoneScene = "daylight"
snapshot.phoneArtwork = Data([1, 2, 3])
let recipeAliases = ["custom": "mihrab"]
let legacySaved = try WidgetSnapshot.decode(JSONEncoder().encode(snapshot), recipeAliases: recipeAliases)
precondition(legacySaved.artwork(for: "app", at: first) == .saved(Data([1, 2, 3])))
snapshot.phoneTheme = "sand"
snapshot.phoneArtwork = nil
var local = Calendar(identifier: .gregorian)
local.timeZone = TimeZone(secondsFromGMT: 5 * 3600 + 1800)!
let daylight = try WidgetSnapshot.decode(JSONEncoder().encode(snapshot), recipeAliases: recipeAliases)
precondition(daylight.artwork(for: "app", at: first, calendar: local) == .daylight(theme: "sand", minute: 330))
precondition(daylight.artwork(for: "app", at: later, calendar: local) == .daylight(theme: "sand", minute: 690))
precondition(daylight.updateDates(from: first, until: later, circle: false, scene: "app")
    == Set((0...12).map { first.addingTimeInterval(Double($0) * 1800) }))
for date in [first, later] {
    precondition(daylight.artwork(for: "tea_hills", at: date) == .scene("tea_hills"))
    precondition(daylight.artwork(for: "plain", at: date) == nil)
}
precondition(daylight.updateDates(from: first, until: later, circle: true, scene: "tea_hills") == [first])
snapshot.phoneTheme = "custom"
let legacyCustom = try WidgetSnapshot.decode(JSONEncoder().encode(snapshot), recipeAliases: recipeAliases)
precondition(legacyCustom.artwork(for: "app", at: first, calendar: local) == .daylight(theme: "mihrab", minute: 330))
snapshot.phoneRecipe = "aurora"
let customDaylight = try WidgetSnapshot.decode(JSONEncoder().encode(snapshot), recipeAliases: recipeAliases)
precondition(customDaylight.artwork(for: "app", at: later, calendar: local) == .daylight(theme: "aurora", minute: 690))
let hiddenDaylight = customDaylight.artwork(for: "app", at: later, opacityPercent: 0, calendar: local)
precondition(hiddenDaylight == nil)
precondition(customDaylight.contrast(for: "app", artwork: hiddenDaylight != nil)?.minimumOpacity == 185)
precondition(customDaylight.contrast(for: "app", artwork: true)?.minimumOpacity == 241)
snapshot.phoneScene = "halo"
snapshot.phoneArtwork = Data([3, 2, 1])
for date in [first, later] {
    precondition(snapshot.artwork(for: "app", at: date) == .saved(Data([3, 2, 1])))
}
print("One unconfirmed snapshot follows device-local Daylight across timeline entries and preserves static artwork.")

let tomorrow = first.addingTimeInterval(86400)
let unavailable = tomorrow.addingTimeInterval(86400)
let hours: [TimeInterval] = [5, 6, 12, 15, 18, 20]
func prayerDay(_ start: Date, nextFajr: Date? = nil) -> WidgetSnapshot.Day {
    let times = hours.map { start.addingTimeInterval($0 * 3600) }
    var transitions = [
        WidgetSnapshot.Transition(start: start, nextIndex: 0, nextTime: times[0]),
        .init(start: times[0], nextIndex: 1, nextTime: times[1]),
        .init(start: times[1], nextIndex: 2, nextTime: times[2]),
    ]
    if let nextFajr { transitions.append(.init(start: times[5], nextIndex: 0, nextTime: nextFajr)) }
    return .init(start: start, times: times, hijri: "", gregorian: "", transitions: transitions)
}
let firstTimes = prayerDay(first).times!
let tomorrowTimes = prayerDay(tomorrow).times!
var widget = WidgetSnapshot(days: [prayerDay(first, nextFajr: tomorrowTimes[0]), prayerDay(tomorrow),
    .init(start: unavailable, times: nil, hijri: "", gregorian: ""), prayerDay(unavailable.addingTimeInterval(86400))],
    names: snapshot.names, arabic: false, eastern: true, clock: "24", timezone: "UTC", colors: snapshot.colors)
precondition(widget.nextPrayer(at: first) == nil)
precondition(!widget.needsRefresh(at: first.addingTimeInterval(5 * 86400)))
widget.locationConfirmed = true
let afterFajr = firstTimes[0]
let sunrise = widget.nextPrayer(at: afterFajr)!
precondition(sunrise.index == 1 && sunrise.time == firstTimes[1])
precondition(widget.previousPrayer(at: afterFajr, next: sunrise) == firstTimes[0])
let dhuhr = widget.nextPrayer(at: firstTimes[1])!
precondition(dhuhr.index == 2 && dhuhr.time == firstTimes[2])
precondition(widget.previousPrayer(at: firstTimes[1], next: dhuhr) == firstTimes[1])
let isha = firstTimes[5]
let fajr = widget.nextPrayer(at: isha)!
precondition(fajr.index == 0 && fajr.time == tomorrowTimes[0])
precondition(widget.previousPrayer(at: isha, next: fajr) == isha)
precondition(widget.previousPrayer(at: tomorrow, next: fajr) == isha)
precondition(widget.nextPrayer(at: tomorrowTimes[5]) == nil)
precondition(widget.day(at: unavailable)?.times == nil && widget.nextPrayer(at: unavailable) == nil)
precondition(widget.day(at: first.addingTimeInterval(5 * 86400)) == nil)
precondition(!widget.needsRefresh(at: afterFajr) && !widget.needsRefresh(at: unavailable))
let lastDay = unavailable.addingTimeInterval(86400)
precondition(!widget.needsRefresh(at: lastDay))
precondition(widget.needsRefresh(at: lastDay.addingTimeInterval(20 * 3600)))
precondition(widget.needsRefresh(at: lastDay.addingTimeInterval(86400)))
print("Widget distinguishes unconfirmed, unavailable and expired schedules and rolls from Isha to Fajr.")
