import CoreTransferable
import Foundation
import MiqatKit
import UniformTypeIdentifiers

struct PhoneSettingsDocument: Codable, Transferable {
    static let maximum = Int(PhoneSettingsFile.shared.LIMIT)
    private let format: String
    private let version: Int32
    let settings: [String: String]

    init(_ settings: [String: String]) {
        format = PhoneSettingsFile.shared.FORMAT
        version = PhoneSettingsFile.shared.VERSION
        self.settings = settings
    }

    static var transferRepresentation: some TransferRepresentation {
        DataRepresentation(exportedContentType: .json) { (file: PhoneSettingsDocument) in
            try JSONEncoder().encode(file)
        }
        .suggestedFileName("miqat-settings.json")
    }

    static func decode(_ data: Data) throws -> (file: Self, skipped: Bool) {
        guard data.count <= maximum, !data.contains(0) else { throw CocoaError(.fileReadCorruptFile) }
        let file = try JSONDecoder().decode(Self.self, from: data)
        guard file.format == PhoneSettingsFile.shared.FORMAT, file.version == PhoneSettingsFile.shared.VERSION,
              jsonFieldCount(data) == file.settings.count + 3 else { throw CocoaError(.fileReadCorruptFile) }
        var accepted = [String: String]()
        for field in PhoneSetting.fields {
            guard let value = file.settings[field.id] else { continue }
            guard field.accepts(value) else { throw CocoaError(.fileReadCorruptFile) }
            accepted[field.id] = value
        }
        let policy = PhoneSettingsFile.shared
        let source = file.settings[policy.FAJR_SOURCE]
        let reviewed = policy.review(accepted: accepted, source: source, ios: true)
        guard !reviewed.isEmpty else { throw CocoaError(.fileReadCorruptFile) }
        let metadata = reviewed[policy.FAJR_VOICE] != nil && source != nil ? 1 : 0
        return (Self(reviewed), reviewed.count + metadata != file.settings.count)
    }

    func applying(_ selected: Set<String>, to current: PhonePreferences) throws -> PhonePreferences {
        var next = current
        var remaining = selected
        guard !selected.isEmpty else { throw CocoaError(.fileReadCorruptFile) }
        for field in PhoneSetting.fields where remaining.remove(field.id) != nil {
            guard let value = settings[field.id], field.accepts(value, reviewed: true), field.set(&next, value) else {
                throw CocoaError(.fileReadCorruptFile)
            }
        }
        guard remaining.isEmpty, next.valid else { throw CocoaError(.fileReadCorruptFile) }
        if selected.contains("reminders.enabled") { next.setupAlerts = next.alertsEnabled }
        return next
    }
}

struct PhoneSetting: Identifiable {
    let id: String
    let rowID: String
    let group: String
    let label: String?
    let read: (PhonePreferences) -> String
    let set: (inout PhonePreferences, String) -> Bool

    private init<Value: LosslessStringConvertible>(_ group: String, _ id: String,
                                                   _ path: WritableKeyPath<PhonePreferences, Value>,
                                                   row: String? = nil, label: String? = nil) {
        self.id = id
        self.group = group
        rowID = row ?? id
        self.label = label
        read = { String($0[keyPath: path]) }
        set = { next, raw in
            guard let value = Value(raw) else { return false }
            next[keyPath: path] = value
            return String(next[keyPath: path]) == raw
        }
    }

    private static let specs = Dictionary(uniqueKeysWithValues: fields.map { ($0.id, $0.spec()) })

    private func spec() -> SettingSpec {
        let row = PhoneData.rows[rowID]!
        let choices: [String]
        switch rowID {
        case "voice": choices = ["inherit"] + PhoneData.voices.map(\.id)
        case "reminders.voice": choices = PhoneData.voices.map(\.id)
        default: choices = row.choices ?? []
        }
        let bounds = row.bounds ?? [0, 0, 1]
        return SettingSpec(id: id, kind: row.kind, group: group, options: choices,
                           minimum: bounds[0], maximum: bounds[1], step: bounds[2])
    }

    func accepts(_ value: String, reviewed: Bool = false) -> Bool {
        guard let spec = Self.specs[id] else { return false }
        if reviewed && id == PhoneSettingsFile.shared.FAJR_VOICE && value == "inherit" { return true }
        return PhoneSettingsFile.shared.accepts(spec: spec, value: value)
    }

    static func available(_ preferences: PhonePreferences) -> [String: String] {
        var values = [String: String]()
        for field in fields {
            let value = field.id == PhoneSettingsFile.shared.FAJR_VOICE
                ? preferences.adhan.forPrayer(0, settings: preferences.prayerAlerts[0]).voice
                : field.read(preferences)
            if field.accepts(value) { values[field.id] = value }
        }
        let policy = PhoneSettingsFile.shared
        if values[policy.FAJR_VOICE] != nil && preferences.prayerAlerts[0].audio.voice == "inherit" {
            values[policy.FAJR_SOURCE] = policy.fajrSource(ios: true)
        }
        return values
    }

    static let fields: [PhoneSetting] = {
        var items: [PhoneSetting] = [
            .init("phone_appearance", "display.language", \.language),
            .init("phone_appearance", "display.digits", \.digits),
            .init("phone_appearance", "display.clock", \.clock),
            .init("phone_appearance", "display.size", \.displaySize),
            .init("phone_appearance", "appearance.sky-motion", \.skyMotion),
            .init("phone_appearance", "appearance.prayer-glow", \.prayerGlow),
            .init("phone_appearance", "display.reduce-motion", \.reduceMotion),
            .init("phone_appearance", "appearance.home-background", \.showArtwork),
            .init("phone_appearance", "appearance.countdown", \.homeCountdown),
            .init("phone_appearance", "appearance.prayers", \.homePrayers),
            .init("phone_appearance", "appearance.mode", \.mode),
            .init("phone_appearance", "appearance.preset", \.filePreset),
            .init("phone_appearance", "appearance.theme", \.theme),
            .init("phone_appearance", "appearance.background", \.background),
            .init("phone_appearance", "appearance.lighting", \.lighting),
            .init("phone_appearance", "appearance.cycle", \.appearanceCycle),
            .init("phone_calculation", "prayer.method", \.method),
            .init("phone_calculation", "prayer.asr", \.fileSchool),
            .init("phone_calculation", "prayer.high-latitude", \.highLatitude),
            .init("phone_calculation", "prayer.hijri-offset", \.hijriOffset),
            .init("phone_calculation", "prayer.sunrise-offset", \.offsets[1], label: "phone_sunrise_offset"),
            .init("phone_audio", "reminders.enabled", \.alertsEnabled),
            .init("phone_audio", "reminders.before", \.beforeReminder),
            .init("phone_audio", "reminders.spoken", \.spokenReminder),
            .init("phone_audio", "reminders.adhan", \.adhanEnabled),
            .init("phone_audio", "reminders.announce", \.timeAnnouncement),
            .init("phone_audio", "reminders.close", \.callClose),
            .init("phone_audio", "reminders.full-screen", \.adhan.showScreen),
            .init("phone_audio", "reminders.voice", \.adhan.selection.voice),
            .init("phone_audio", "reminders.fajr-voice", \.adhan.fajrVoice),
            .init("phone_audio", "reminders.volume", \.adhan.selection.level),
            .init("phone_audio", "reminders.length-percent", \.adhan.selection.length),
            .init("phone_quiet_title", "quiet.enabled", \.quietHours.enabled),
            .init("phone_quiet_title", "quiet.start", \.quietHours.start),
            .init("phone_quiet_title", "quiet.end", \.quietHours.end),
            .init("phone_quiet_title", "quiet.mode", \.quietHours.fileMode),
            .init("phone_fasting", "fasting.eve", \.fastingAlerts.eve),
            .init("phone_fasting", "fasting.eve-time", \.fastingAlerts.eveMinute),
            .init("phone_fasting", "fasting.suhoor", \.fastingAlerts.suhoor),
            .init("phone_fasting", "fasting.suhoor-minutes", \.fastingAlerts.suhoorMinutes),
            .init("phone_fasting", "fasting.iftar", \.fastingAlerts.iftar),
            .init("phone_fasting", "fasting.ramadan", \.fastingAlerts.ramadan),
            .init("phone_fasting", "fasting.ashura", \.fastingAlerts.ashura),
            .init("phone_fasting", "fasting.arafah", \.fastingAlerts.arafah),
            .init("phone_fasting", "fasting.white-days", \.fastingAlerts.whiteDays),
            .init("phone_fasting", "fasting.monday-thursday", \.fastingAlerts.mondayThursday),
            .init("phone_radio", "radio.station", \.radioStation, label: "phone_radio_station"),
            .init("phone_radio", "radio.resume", \.radioResume, label: "phone_radio_resume_after_adhan")
        ]
        for (index, prayer) in ["fajr", "sunrise", "dhuhr", "asr", "maghrib", "isha"].enumerated() where index != 1 {
            let prefix = "call." + prayer + "."
            let group = "prayerNames:\(index)"
            items.append(.init(group, "prayer.adhan-" + prayer, \.prayerAlerts[index].adhanEnabled, label: "adhanRow"))
            items.append(.init(group, prefix + "offset", \.offsets[index], label: "phone_offset"))
            func add<Value: LosslessStringConvertible>(_ suffix: String, _ path: WritableKeyPath<PrayerAlert, Value>) {
                let base: WritableKeyPath<PhonePreferences, PrayerAlert> = \.prayerAlerts[index]
                items.append(.init(group, prefix + suffix, base.appending(path: path), row: suffix))
            }
            add("enabled", \.enabled)
            add("mode", \.fileMode)
            add("before", \.fileBefore)
            add("after", \.after)
            add("default-audio", \.useDefaultAudio)
            add("voice", \.audio.voice)
            add("volume", \.audio.level)
            add("length-percent", \.audio.length)
            add("weekdays", \.days)
            for day in 0..<7 {
                add("day-\(day)-sound", \.[sound: day])
                add("day-\(day)-volume", \.dayVolumes[day])
                add("day-\(day)-length-percent", \.dayLengths[day])
            }
        }
        return items.filter { PhoneData.rows[$0.rowID] != nil }
    }()
}

private extension PhonePreferences {
    var fileSchool: String {
        get { hanafi ? "hanafi" : "shafi" }
        set { hanafi = newValue == "hanafi" }
    }
    var filePreset: String {
        get { appearancePreset ?? PhoneData.defaults["appearance.preset"] ?? "mihrab" }
        set { appearancePreset = newValue }
    }
}

private extension QuietHours {
    var fileMode: String {
        get { PhoneData.rows["quiet.mode"]?.choices?.first { PhonePrayerRules.shared.quietMode(value: $0) == mode } ?? "" }
        set { mode = Int(PhonePrayerRules.shared.quietMode(value: newValue)) }
    }
}

private extension PrayerAlert {
    var fileBefore: String {
        get { beforeExplicit ? String(before) : "inherit" }
        set {
            beforeExplicit = newValue != "inherit"
            if let minutes = Int(newValue) { before = minutes }
        }
    }

    var fileMode: String {
        get { modeName(mode) }
        set { mode = Int(PhonePrayerRules.shared.prayerMode(value: newValue)) }
    }

    subscript(sound day: Int) -> String {
        get { dayModes[day] == -1 ? "inherit" : modeName(dayModes[day]) }
        set { dayModes[day] = newValue == "inherit" ? -1 : Int(PhonePrayerRules.shared.prayerMode(value: newValue)) }
    }

    func modeName(_ code: Int) -> String {
        PhoneData.rows["mode"]?.choices?.first { PhonePrayerRules.shared.prayerMode(value: $0) == code } ?? ""
    }
}
