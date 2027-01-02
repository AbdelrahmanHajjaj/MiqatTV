import MiqatKit
import OSLog
import SwiftUI
import UniformTypeIdentifiers

struct PhoneSettingsFiles: View {
    @Binding var preferences: PhonePreferences
    @ObservedObject var notifications: PrayerNotifications
    @State private var incoming: PhoneSettingsDocument?
    @State private var skipped = false
    @State private var selected = Set<String>()
    @State private var opening = false
    @State private var saving = false
    @State private var reviewing = false
    @State private var reading: Task<Void, Never>?
    @State private var message: String?
    private static let logger = Logger(subsystem: "tv.miqat.ios", category: "Settings files")

    var body: some View {
        let values = incoming?.settings ?? PhoneSetting.available(preferences)
        let outgoing = PhoneSettingsDocument(PhoneSettingsFile.shared.selection(values: values, selected: selected))
        Form {
            Section {
                if incoming != nil {
                    PhoneUi.bindFilesImport().button(preferences) { reviewing = true }
                        .disabled(selected.isEmpty)
                    Button(preferences.text("cancel"), role: .cancel) { clear() }
                } else {
                    PhoneUi.bindFilesImport().button(preferences) {
#if MIQAT_FIXTURE
                        if let fixture = FixtureApp.settingsFile() { read(fixture); return }
#endif
                        opening = true
                    }
                    PhoneUi.bindFilesExport().button(preferences) { saving = true }
                        .disabled(outgoing.settings.isEmpty)
                    let share = PhoneUi.bindFilesShare()
                    share.identify(ShareLink(item: outgoing, preview: SharePreview("miqat-settings.json")) {
                        Label(share.title(preferences), systemImage: "square.and.arrow.up")
                    }).disabled(outgoing.settings.isEmpty)
                }
                if let message { Text(preferences.text(message)) }
                if reading != nil { ProgressView() }
            } footer: {
                if skipped { Text(preferences.text("phone_settings_skipped")) }
                else if incoming == nil { Text(preferences.text("phone_settings_excluded")) }
            }
            let all = Set(values.keys).subtracting([PhoneSettingsFile.shared.FAJR_SOURCE])
            if selected == all {
                PhoneUi.bindFilesClear().button(preferences) { selected = [] }
            } else {
                PhoneUi.bindFilesSelectAll().button(preferences) { selected = all }
            }
            groups(values, review: false)
        }
        .disabled(reading != nil)
        .navigationTitle((incoming == nil ? PhoneUi.bindFilesOpen() : PhoneUi.bindFilesImport()).title(preferences))
        .fileImporter(isPresented: $opening, allowedContentTypes: [.json]) { result in read(result) }
        .fileExporter(isPresented: $saving, item: outgoing, defaultFilename: "miqat-settings") { result in
            switch result {
            case .success: message = "phone_settings_saved"
            case .failure(let error):
                Self.logger.error("Settings export failed: \(error.localizedDescription, privacy: .private)")
                if (error as? CocoaError)?.code != .userCancelled { message = "phone_settings_export_failed" }
            }
        } onCancellation: {
            message = nil
        }
        .onDisappear { reading?.cancel() }
        .sheet(isPresented: $reviewing) {
            NavigationStack {
                Form {
                    Text(preferences.text("phone_settings_overwrite")).font(.headline)
                    groups(values.filter { selected.contains($0.key) }, review: true)
                }
                .navigationTitle(PhoneUi.bindFilesImport().title(preferences))
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(preferences.text("cancel")) { reviewing = false }
                    }
                    ToolbarItem(placement: .confirmationAction) {
                        PhoneUi.bindFilesOverwrite().button(preferences, role: .destructive) { apply() }
                            .tint(.red)
                    }
                }
            }
        }
    }

    private func read(_ result: Result<URL, Error>) {
        message = nil
        reading = Task {
            defer { reading = nil }
            do {
                let data = try await PhoneDocument.read(result.get(), maximum: PhoneSettingsDocument.maximum)
                guard !Task.isCancelled else { return }
                let parsed = try PhoneSettingsDocument.decode(data)
                selected = []
                skipped = parsed.skipped
                incoming = parsed.file
            } catch {
                Self.logger.error("Settings import failed: \(error.localizedDescription, privacy: .private)")
                if !Task.isCancelled && (error as? CocoaError)?.code != .userCancelled { message = "phone_settings_invalid" }
            }
        }
    }

    private func clear() {
        incoming = nil
        skipped = false
        selected = []
        message = nil
    }

    private func apply() {
        reviewing = false
        guard let incoming else { return }
        let old = preferences
        let next: PhonePreferences
        do { next = try incoming.applying(selected, to: old) }
        catch {
            Self.logger.error("Settings validation failed: \(error.localizedDescription, privacy: .private)")
            message = "phone_settings_invalid"
            return
        }
        preferences = next
        guard preferences == next else { return }
        clear()
        message = "phone_settings_saved"
        if !old.alertsEnabled && next.alertsEnabled || !old.fastingAlerts.enabled && next.fastingAlerts.enabled {
            Task { _ = await notifications.authorize() }
        }
    }

    @ViewBuilder
    private func groups(_ values: [String: String], review: Bool) -> some View {
        let fields = PhoneSetting.fields.filter { values[$0.id] != nil }
        let groups = Dictionary(grouping: fields, by: \.group)
        let order = fields.reduce(into: [String]()) { if $0.last != $1.group { $0.append($1.group) } }
        ForEach(order, id: \.self) { key in
            let title = Int(key.suffix(1)).map { preferences.prayerNames()[$0] } ?? preferences.text(key)
            let rows = groups[key] ?? []
            let ids = Set(rows.map(\.id))
            if review {
                Section(title) {
                    ForEach(rows) { field in
                        if let value = values[field.id] {
                            LabeledContent(field.title(preferences), value: field.display(value, preferences))
                        }
                    }
                }
            } else {
                let checked = ids.isSubset(of: selected)
                PhoneUi.bindFilesCategory().identify(Button {
                    if checked { selected.subtract(ids) } else { selected.formUnion(ids) }
                } label: {
                    Label(title, systemImage: checked ? "checkmark.square.fill" : "square")
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .contentShape(Rectangle())
                }, option: key)
                .accessibilityAddTraits(checked ? .isSelected : [])
            }
        }
    }
}

private extension PhoneSetting {
    func title(_ prefs: PhonePreferences) -> String {
        let name = prefs.text(label ?? PhoneData.rows[rowID]!.label)
        if rowID.hasPrefix("day-"), let day = Int(rowID.dropFirst(4).prefix(1)) {
            return PrayerSchedule.civilCalendar(prefs).weekdaySymbols[day] + " · " + name
        }
        return name
    }

    func display(_ value: String, _ prefs: PhonePreferences) -> String {
        if value == "true" || value == "false" { return prefs.text(value == "true" ? "on" : "off") }
        if value == "inherit" {
            return prefs.text(rowID == "voice" ? "phone_inherit" : rowID == "before" ? "phone_before_use_default" : "phone_use_defaults")
        }
        if let key = PhoneData.choiceLabels[id]?[value] { return prefs.text(key) }
        if value == "system" {
            return prefs.text(id == "display.clock" ? "phone_clock_system" : "system")
        }
        if rowID == "mode" || rowID == "quiet.mode" || id.hasSuffix("-sound") || id == "prayer.high-latitude" {
            return prefs.text("phone_" + value)
        }
        if id.hasSuffix("voice"), let voice = PhoneData.voices.first(where: { $0.id == value }) {
            return prefs.arabic ? voice.ar : voice.en
        }
        if rowID.hasPrefix("day-") {
            switch rowID {
            case let row where row.hasSuffix("-volume"):
                return value == "-5" ? prefs.text("phone_use_defaults") : prefs.displayDigits(value + "%")
            case let row where row.hasSuffix("-length-percent"):
                return value == "0" ? prefs.text("phone_use_defaults") : prefs.displayDigits(value + "%")
            default: break
            }
        }
        if id.hasSuffix(".volume") || id.hasSuffix(".length-percent") || id == "display.size" || id == "appearance.lighting" {
            return prefs.displayDigits(value + "%")
        }
        switch id {
        case "display.language": return value == "ar" ? "العربية" : "English"
        case "display.digits": return value == "auto" ? prefs.text("phone_auto") : value == "eastern" ? "٠١٢٣" : "0123"
        case "appearance.preset", "appearance.theme": return PhoneAppearance.themeName(value, preferences: prefs)
        case "appearance.background": return PhoneAppearance.backgroundName(value, preferences: prefs)
        case "prayer.method":
            if value == "city-default" { return prefs.text("cityDefaultMethod") }
            if let method = PhoneData.methods.first(where: { $0.id == value }) { return prefs.arabic ? method.ar : method.en }
        case "radio.station": return RadioStation.catalog.first { $0.id == value }?.title(prefs) ?? value
        case "quiet.start", "quiet.end", "fasting.eve-time":
            if let minute = Int(value) { return prefs.displayDigits(String(format: "%02d:%02d", minute / 60, minute % 60)) }
        default: break
        }
        if rowID == "weekdays", let mask = Int(value) {
            if mask == 0 || mask == 127 { return prefs.text(mask == 0 ? "phone_no_days" : "phone_every_day") }
            let days = PrayerSchedule.civilCalendar(prefs).shortStandaloneWeekdaySymbols
            return days.indices.filter { mask & (1 << $0) != 0 }.map { days[$0] }.joined(separator: " · ")
        }
        let lists = ["appearance.countdown": "homeCountdowns", "appearance.prayers": "homePrayerModes",
                     "prayer.asr": "asrSchools", "appearance.cycle": "appearanceCycleChoices",
                     "reminders.before": "remindChoices", "reminders.close": "callCloseChoices"]
        if let list = lists[id] {
            let names = PhoneData.list(list, arabic: prefs.arabic)
            let domain = list.hasSuffix("Choices") ? PhoneData.rows[id]?.choices : PhoneData.savedChoices[id]
            if let index = domain?.firstIndex(of: value), names.indices.contains(index) { return prefs.displayDigits(names[index]) }
        }
        return prefs.displayDigits(value)
    }
}
