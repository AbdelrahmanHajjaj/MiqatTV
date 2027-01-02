import SwiftUI
import UserNotifications

struct AlertSettings: View {
    @Binding var preferences: PhonePreferences
    let schedule: PrayerSchedule
    @ObservedObject var notifications: PrayerNotifications

    var body: some View {
        Form {
            Section {
                PhoneUi.bindRemindersEnabled().toggle($preferences)
                if notifications.permissionMissing {
                    AlertPermissionRepair(preferences: preferences)
                }
                if !preferences.locationConfirmed {
                    Text(preferences.text("phone_location_needed")).foregroundStyle(.secondary)
                }
                if notifications.scheduleFailed {
                    Text(preferences.text("phone_alert_schedule_failed")).foregroundStyle(.secondary)
                }
            }
            Section(preferences.text("phone_prayer_settings")) {
                ForEach([0, 2, 3, 4, 5], id: \.self) { index in
                    NavigationLink(preferences.prayerNames()[index]) {
                        PrayerAlertSettings(preferences: $preferences, schedule: schedule, index: index)
                    }
                }
            }
            Section(preferences.text("phone_alert_defaults")) {
                NavigationLink(preferences.text("phone_default_audio_title")) {
                    AdhanSettings(preferences: $preferences)
                }
                PhoneUi.bindRemindersAdhan().toggle($preferences)
                PhoneUi.bindRemindersPerPrayer().link(preferences, systemImage: "bell") {
                    AdhanPrayerSettings(preferences: $preferences)
                }
                let before = PhoneUi.bindRemindersBefore()
                let labels = PhoneData.list("remindChoices", arabic: preferences.arabic)
                before.picker(preferences, selection: $preferences.beforeReminder) {
                    ForEach(before.choices.indices, id: \.self) { index in
                        if let minutes = Int(before.choices[index]) {
                            Text(preferences.displayDigits(labels[index])).tag(minutes)
                        }
                    }
                }
                PhoneUi.bindRemindersSpoken().toggle($preferences)
                Text(preferences.text("phone_spoken_help")).foregroundStyle(.secondary)
                PhoneUi.bindRemindersAnnounce().toggle($preferences)
                Text(preferences.text("phone_announce_help")).foregroundStyle(.secondary)
            }
            Section(preferences.text("phone_advanced")) {
                PhoneUi.bindPrayerOffsets().link(preferences, systemImage: "clock") {
                    PrayerOffsets(preferences: $preferences, schedule: schedule)
                }
                let close = PhoneUi.bindRemindersClose()
                let closeLabels = PhoneData.list("callCloseChoices", arabic: preferences.arabic)
                close.picker(preferences, selection: $preferences.callClose) {
                    ForEach(close.choices.indices, id: \.self) { index in
                        if let minutes = Int(close.choices[index]) {
                            Text(preferences.displayDigits(closeLabels[index])).tag(minutes)
                        }
                    }
                }
            }
            Section(preferences.text("phone_quiet_title")) {
                Toggle(preferences.text("phone_quiet_enabled"), isOn: $preferences.quietHours.enabled)
                if preferences.quietHours.enabled {
                    PrayerClockPicker(preferences: preferences, label: "phone_quiet_start", minute: $preferences.quietHours.start)
                    PrayerClockPicker(preferences: preferences, label: "phone_quiet_end", minute: $preferences.quietHours.end)
                    Picker(preferences.text("phone_quiet_mode"), selection: $preferences.quietHours.mode) {
                        Text(preferences.text("phone_off")).tag(0)
                        Text(preferences.text("phone_silent")).tag(4)
                    }
                }
            }
            Section {
                PhoneUi.bindTestsOpen().link(preferences, systemImage: "bell") {
                    PhoneTestSettings(preferences: preferences, notifications: notifications)
                }
                PhoneTestControls(preferences: preferences, notifications: notifications) {
                    testButtons
                }
            }
        }
        .miqatSettingsSurface(preferences)
        .navigationTitle(preferences.text("phone_audio"))
        .onChange(of: preferences.alertsEnabled) { _, enabled in
            if enabled { Task { _ = await notifications.authorize() } }
        }
    }

    private var testButtons: some View {
        Group {
            Button(preferences.text("phone_test_notification")) { notifications.startTest(preferences: preferences, adhan: false) }
            Button(preferences.text("phone_test_adhan")) { notifications.startTest(preferences: preferences, adhan: true) }
        }
    }
}

private struct AdhanPrayerSettings: View {
    @Binding var preferences: PhonePreferences

    var body: some View {
        Form {
            Section {
                PhoneUi.bindPrayerAdhanFajr().toggle($preferences)
                PhoneUi.bindPrayerAdhanDhuhr().toggle($preferences)
                PhoneUi.bindPrayerAdhanAsr().toggle($preferences)
                PhoneUi.bindPrayerAdhanMaghrib().toggle($preferences)
                PhoneUi.bindPrayerAdhanIsha().toggle($preferences)
            } footer: {
                Text(preferences.text("phone_full_adhan_help"))
            }
        }
        .miqatSettingsSurface(preferences)
        .navigationTitle(PhoneUi.bindRemindersPerPrayer().title(preferences))
    }
}

struct AlertPermissionRepair: View {
    @Environment(\.openURL) private var openURL
    let preferences: PhonePreferences

    var body: some View {
        Button {
            if let settings = URL(string: UIApplication.openSettingsURLString) { openURL(settings) }
        } label: {
            Label(preferences.text("phone_repair"), systemImage: "gearshape")
        }
    }
}

struct PrayerAlertSettings: View {
    @EnvironmentObject private var audio: PhoneAdhan
    @Binding var preferences: PhonePreferences
    let schedule: PrayerSchedule
    let index: Int
    private let soundModes: [(Int, String)] = [(2, "phone_adhan"), (1, "phone_notification"), (4, "phone_silent")]

    var body: some View {
        let time = preferences.locationConfirmed ? schedule.day(at: .now, prefs: preferences)?[index] : nil
        let setting = $preferences.prayerAlerts[index]
        let before = setting.wrappedValue.beforeMinutes(preferences.beforeReminder)
        let after = setting.after.wrappedValue
        let calendar = PrayerSchedule.civilCalendar(preferences)
        let symbols = calendar.standaloneWeekdaySymbols
        Form {
            Toggle(preferences.text("phone_prayer_enabled"), isOn: setting.enabled)
            Section {
                Picker(preferences.text("phone_mode"), selection: setting.mode) {
                    ForEach(soundModes.indices, id: \.self) { i in
                        Text(preferences.text(soundModes[i].1)).tag(soundModes[i].0)
                    }
                }
                if let offset = PhoneUi.offsets.first(where: { $0.prayer == index }) {
                    offset.control.minute(preferences, label: preferences.text("phone_offset"),
                                          value: $preferences.offsets[index], preview: time)
                }
                let lead = Binding(get: { setting.wrappedValue.beforeMinutes(preferences.beforeReminder) },
                                   set: {
                                       var next = setting.wrappedValue
                                       next.before = $0
                                       next.beforeExplicit = true
                                       setting.wrappedValue = next
                                   })
                PrayerMinuteControl(preferences: preferences, label: preferences.text("phone_before"),
                                    value: lead, range: 0...60,
                                    preview: before == 0 ? nil : time?.addingTimeInterval(-Double(before * 60)))
                Button(preferences.text("phone_before_use_default")) { setting.beforeExplicit.wrappedValue = false }
                    .accessibilityIdentifier("call.before.default")
                PrayerMinuteControl(preferences: preferences, label: preferences.text("phone_after"),
                                    value: setting.after, range: 0...60,
                                    preview: after == 0 ? nil : time?.addingTimeInterval(Double(after * 60)))
            }
            .disabled(!setting.enabled.wrappedValue)
            Section(preferences.text("phone_adhan")) {
                Toggle(preferences.text("phone_default_audio"), isOn: setting.useDefaultAudio)
                AdhanSelectionRows(preferences: preferences, selection: setting.audio,
                    inherit: index == 0 ? preferences.adhan.fajrVoice : preferences.adhan.selection.voice,
                    defaultLevelAndLength: setting.useDefaultAudio.wrappedValue ? preferences.adhan.selection : nil)
            }
            .disabled(!setting.enabled.wrappedValue)
            ForEach(symbols.indices, id: \.self) { weekday in
                let bit = 1 << weekday
                let active = (setting.days.wrappedValue & bit) != 0
                Section {
                    Toggle(isOn: Binding(
                        get: { (setting.days.wrappedValue & bit) != 0 },
                        set: { enabled in
                            if enabled { setting.days.wrappedValue |= bit } else { setting.days.wrappedValue &= ~bit }
                        }
                    )) {
                        Text(symbols[weekday]).font(.headline)
                    }
                    if active {
                        Picker(preferences.text("phone_day_sound"), selection: setting.dayModes[weekday]) {
                            Text(preferences.text("phone_use_defaults")).tag(-1)
                            ForEach(soundModes.indices, id: \.self) { i in
                                Text(preferences.text(soundModes[i].1)).tag(soundModes[i].0)
                            }
                        }
                        .pickerStyle(.navigationLink)
                        if setting.dayModes[weekday].wrappedValue == 2 {
                            weekdayPercent("appVolume", selection: setting.dayVolumes[weekday], inherit: -5, minimum: 0)
                            weekdayPercent("phone_length", selection: setting.dayLengths[weekday], inherit: 0, minimum: 5)
                        }
                    }
                } header: {
                    if weekday == 0 { Text(preferences.text("phone_weekdays")) }
                }
                .disabled(!setting.enabled.wrappedValue)
            }
        }
        .miqatSettingsSurface(preferences)
        .navigationTitle(preferences.prayerNames()[index])
        .onDisappear { audio.stop(previewOnly: true) }
    }

    private func weekdayPercent(_ label: String, selection: Binding<Int>, inherit: Int, minimum: Int) -> some View {
        Picker(preferences.text(label), selection: selection) {
            Text(preferences.text("phone_use_defaults")).tag(inherit)
            ForEach(Array(stride(from: minimum, through: 100, by: 5)), id: \.self) { value in
                Text(preferences.displayDigits("\(value)%")).tag(value)
            }
        }
        .pickerStyle(.navigationLink)
    }
}

struct FastingSettings: View {
    @Binding var preferences: PhonePreferences
    @ObservedObject var notifications: PrayerNotifications

    var body: some View {
        Form {
            Section {
                Toggle(preferences.text("phone_fasting_eve"), isOn: $preferences.fastingAlerts.eve)
                if preferences.fastingAlerts.eve {
                    PrayerClockPicker(preferences: preferences, label: "phone_fasting_eve_time", minute: $preferences.fastingAlerts.eveMinute)
                }
                Toggle(preferences.text("phone_suhoor"), isOn: $preferences.fastingAlerts.suhoor)
                if preferences.fastingAlerts.suhoor {
                    Stepper(value: $preferences.fastingAlerts.suhoorMinutes, in: 5...120, step: 5) {
                        LabeledContent(preferences.text("phone_suhoor_minutes"),
                                       value: preferences.displayDigits(String(preferences.fastingAlerts.suhoorMinutes)))
                    }
                }
                Toggle(preferences.text("phone_iftar"), isOn: $preferences.fastingAlerts.iftar)
                if !preferences.locationConfirmed {
                    Text(preferences.text("phone_location_needed")).foregroundStyle(.secondary)
                }
                if notifications.permissionMissing {
                    AlertPermissionRepair(preferences: preferences)
                }
            }
            Section(preferences.text("phone_fasting_days")) {
                Toggle(preferences.text("phone_fasting_ramadan"), isOn: $preferences.fastingAlerts.ramadan)
                Toggle(preferences.text("phone_fasting_ashura"), isOn: $preferences.fastingAlerts.ashura)
                Toggle(preferences.text("phone_fasting_arafah"), isOn: $preferences.fastingAlerts.arafah)
                Toggle(preferences.text("phone_fasting_white_days"), isOn: $preferences.fastingAlerts.whiteDays)
                Toggle(preferences.text("phone_fasting_monday_thursday"), isOn: $preferences.fastingAlerts.mondayThursday)
            }
        }
        .miqatSettingsSurface(preferences)
        .navigationTitle(preferences.text("phone_fasting"))
        .onChange(of: [preferences.fastingAlerts.eve, preferences.fastingAlerts.suhoor, preferences.fastingAlerts.iftar]) { old, new in
            if zip(old, new).contains(where: { !$0.0 && $0.1 }) { Task { _ = await notifications.authorize() } }
        }
    }
}

struct PrayerClockPicker: View {
    let preferences: PhonePreferences
    let label: String
    @Binding var minute: Int
    @State private var editing = false
    @State private var hour = 0
    @State private var minuteWithinHour = 0

    var body: some View {
        let clockFormat = formatter(PhoneClock.pattern(preferences.clock))
        let time = formatted(minute, with: clockFormat)
        Button {
            hour = minute / 60
            minuteWithinHour = minute % 60
            editing = true
        } label: {
            LabeledContent(preferences.text(label), value: time)
        }
        .accessibilityLabel(preferences.text(label))
        .accessibilityValue(time)
        .accessibilityIdentifier(label)
        .sheet(isPresented: $editing) {
            NavigationStack {
                let hourFormat = formatter(PhoneClock.pattern(preferences.clock, hoursOnly: true))
                HStack(spacing: 0) {
                    Picker(preferences.text("phone_clock_hour"), selection: $hour) {
                        ForEach(0..<24) { value in
                            Text(formatted(value * 60, with: hourFormat)).tag(value)
                        }
                    }
                    .frame(minWidth: 0, maxWidth: .infinity)
                    .clipped()
                    Picker(preferences.text("phone_clock_minute"), selection: $minuteWithinHour) {
                        ForEach(0..<60) { value in
                            Text(preferences.displayDigits(String(format: "%02d", value))).tag(value)
                        }
                    }
                    .frame(minWidth: 0, maxWidth: .infinity)
                    .clipped()
                }
                .padding()
                .pickerStyle(.wheel)
                .navigationTitle(preferences.text(label))
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(preferences.text("cancel")) { editing = false }
                    }
                    ToolbarItem(placement: .confirmationAction) {
                        Button(preferences.text("done")) {
                            minute = hour * 60 + minuteWithinHour
                            editing = false
                        }
                    }
                }
            }
            .presentationDetents([.medium, .large])
        }
    }

    private func formatter(_ pattern: String) -> DateFormatter {
        let format = DateFormatter()
        format.locale = Locale(identifier: preferences.arabic ? "ar-EG" : "en-US")
        format.timeZone = TimeZone(secondsFromGMT: 0)
        format.dateFormat = pattern
        return format
    }

    private func formatted(_ minute: Int, with format: DateFormatter) -> String {
        preferences.displayDigits(format.string(from: Date(timeIntervalSince1970: Double(minute * 60))))
    }
}
