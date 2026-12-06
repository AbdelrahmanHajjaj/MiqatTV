import MiqatKit
import SwiftUI
import UserNotifications

struct PhoneSettings: View {
    @EnvironmentObject private var audio: PhoneAdhan
    @EnvironmentObject private var radio: QuranRadio
    @Binding var preferences: PhonePreferences
    let schedule: PrayerSchedule
    @ObservedObject var notifications: PrayerNotifications
    let startSetup: () -> Void
    let openHome: () -> Void
    @State private var reset = false
    @State private var resetFailed = false

    var body: some View {
        Form {
            Section(preferences.text("phone_settings_prayer")) {
                NavigationLink {
                    LocationSettings(preferences: $preferences, schedule: schedule)
                } label: {
                    Label(preferences.text("phone_calculation"), systemImage: "location")
                }
                NavigationLink {
                    AlertSettings(preferences: $preferences, schedule: schedule, notifications: notifications)
                } label: {
                    Label(preferences.text("phone_audio"), systemImage: "bell")
                }
                NavigationLink {
                    FastingSettings(preferences: $preferences, notifications: notifications)
                } label: {
                    Label(preferences.text("phone_fasting"), systemImage: "moon")
                }
            }
            Section(preferences.text("phone_settings_app")) {
                NavigationLink {
                    PhoneAppearanceEditor(preferences: $preferences, schedule: schedule, openHome: openHome)
                } label: {
                    Label(preferences.text("phone_appearance"), systemImage: "paintbrush")
                }
            }
            Section(preferences.text("phone_settings_support")) {
                if !preferences.setupFinished {
                    Button(action: startSetup) {
                        Label(preferences.text("setup_start"), systemImage: "arrow.counterclockwise")
                    }
                }
                PhoneUi.bindDeviceHealth().link(preferences, systemImage: "heart.text.square") {
                    PhoneDeviceHealth(preferences: $preferences, schedule: schedule, notifications: notifications)
                }
                PhoneUi.bindDeviceAbout().link(preferences, systemImage: "info.circle") {
                    AboutMiqat(preferences: preferences)
                }
            }
            Section {
                Button(preferences.text("phone_reset"), role: .destructive) { reset = true }
            }
        }
        .navigationTitle(preferences.text("phone_settings"))
        .alert(preferences.text("phone_reset"), isPresented: $reset) {
            Button(preferences.text("phone_reset"), role: .destructive) {
                guard PhoneStore.shared.save(PhonePreferences()) else { return }
                notifications.cancelTest()
                audio.stop()
                radio.stop()
                do {
                    try PhoneStore.shared.clearAdhanClaims()
                    startSetup()
                } catch { resetFailed = true }
            }
            Button(preferences.text("cancel"), role: .cancel) {}
        } message: {
            Text(preferences.text("phone_reset_confirm"))
        }
        .alert(preferences.text("phone_reset_cleanup_failed"), isPresented: $resetFailed) {
            Button(preferences.text("done"), role: .cancel) {}
        }
    }
}

private struct PhoneDeviceHealth: View {
    @Binding var preferences: PhonePreferences
    let schedule: PrayerSchedule
    @ObservedObject var notifications: PrayerNotifications

    var body: some View {
        Form {
            Section {
                status("phone_location", preferences.locationConfirmed
                       ? "phone_health_confirmed" : "phone_health_unconfirmed", id: "location")
                if !preferences.locationConfirmed {
                    NavigationLink(preferences.text("phone_calculation")) {
                        LocationSettings(preferences: $preferences, schedule: schedule)
                    }
                }
            }
            Section {
                status("scheduledAlerts", preferences.alertsEnabled ? "on" : "off", id: "alerts")
                status("phone_notifications", notificationStatus, id: "notifications")
                if notifications.alertSoundsBlocked {
                    Text(preferences.text("phone_health_sounds_off"))
                }
                if notifications.scheduleFailed {
                    Text(preferences.text("phone_alert_schedule_failed"))
                }
                if notifications.permissionMissing {
                    AlertPermissionRepair(preferences: preferences)
                        .accessibilityIdentifier("phone.health.app-settings")
                } else if notifications.authorization == .notDetermined {
                    Button(preferences.text("phone_permission_notifications")) {
                        Task { _ = await notifications.authorize() }
                    }
                }
            }
        }
        .navigationTitle(PhoneUi.bindDeviceHealth().title(preferences))
    }

    private var notificationStatus: String {
        guard let authorization = notifications.authorization else { return "phone_health_checking" }
        switch authorization {
        case .notDetermined: return "phone_health_not_requested"
        case .denied: return "phone_health_blocked"
        case .authorized: return "phone_health_allowed"
        case .provisional, .ephemeral: return "phone_health_limited"
        @unknown default: return "phone_health_unknown"
        }
    }

    private func status(_ label: String, _ value: String, id: String) -> some View {
        LabeledContent(preferences.text(label), value: preferences.text(value))
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(preferences.text(label))
            .accessibilityValue(preferences.text(value))
            .accessibilityIdentifier("phone.health.\(id)")
    }
}

struct DisplaySettings: View {
    @Binding var preferences: PhonePreferences

    var body: some View {
        let language = PhoneUi.bindDisplayLanguage()
        VStack(alignment: .leading) {
            Text(language.title(preferences)).accessibilityHidden(true)
            language.picker(preferences, selection: $preferences.language) {
                Text(preferences.text("system")).tag("system")
                Text("العربية").tag("ar")
                Text("English").tag("en")
            }.pickerStyle(.segmented)
        }
        let digits = PhoneUi.bindDisplayDigits()
        let digitLabels = ["auto": preferences.arabic ? "حسب اللغة" : "Follow language", "western": "123", "eastern": "١٢٣"]
        VStack(alignment: .leading) {
            Text(digits.title(preferences)).accessibilityHidden(true)
            digits.picker(preferences, selection: $preferences.digits) {
                ForEach(digits.choices, id: \.self) { choice in
                    Text(digitLabels[choice] ?? choice).tag(choice)
                }
            }.pickerStyle(.segmented)
        }
        let clock = PhoneUi.bindDisplayClock()
        VStack(alignment: .leading) {
            Text(clock.title(preferences)).accessibilityHidden(true)
            clock.picker(preferences, selection: $preferences.clock) {
                ForEach(clock.choices, id: \.self) { choice in
                    Text(choice == "system" ? preferences.text("phone_clock_system") : preferences.displayDigits(choice)).tag(choice)
                }
            }.pickerStyle(.segmented)
        }
        Toggle(preferences.text("phone_home_background"), isOn: $preferences.showArtwork)
        let size = PhoneUi.bindDisplaySize()
        size.stepper(value: $preferences.displaySize) {
            LabeledContent(size.definition.title(preferences),
                           value: preferences.displayDigits("\(preferences.displaySize)%"))
        }
        PhoneUi.bindAppearanceReduceMotion().toggle($preferences)
    }
}

struct PhoneAppearanceEditor: View {
    @Binding var preferences: PhonePreferences
    let schedule: PrayerSchedule
    var finish: (() -> Void)?
    var openHome: (() -> Void)?
    @State private var draft: AppearanceDraft?
    @State private var advanced = false

    private var selection: AppearanceDraft {
        draft ?? AppearanceDraft(preset: preferences.appearancePreset ?? "mihrab",
                                theme: preferences.theme, background: preferences.background)
    }

    private func presetBackground(_ id: String) -> String {
        PhoneAppearance.catalog.resolved("theme", theme: id)
    }

    private func appearance(_ selection: AppearanceDraft) -> PhonePreferences {
        var result = preferences
        result.appearancePreset = selection.preset
        result.theme = selection.theme
        result.background = selection.background
        return result
    }

    var body: some View {
        let ground = PhoneAppearance.color("lapis-900", preferences: preferences)
        let current = selection
        let preview = appearance(current)
        let previewGround = PhoneAppearance.color("lapis-900", preferences: preview)
        let ink = PhoneAppearance.color("plaster-100", preferences: preview)
        Form {
            NavigationLink {
                PrayerHome(preferences: .constant(preview), schedule: schedule, preview: true)
            } label: {
                Label(preferences.text("appearancePreview"), systemImage: "eye")
                    .font(.headline)
                    .foregroundStyle(ink)
                    .frame(maxWidth: .infinity, minHeight: 86, alignment: .leading)
                    .padding(.horizontal, 16)
                    .background {
                        PhoneBackdrop(ground: previewGround,
                                      scene: preview.background, theme: preview.theme, shade: 0.74, portrait: false)
                            .overlay(PhoneAppearance.ambient(preview))
                    }
                    .clipShape(.rect(cornerRadius: 16))
            }
            Section {
                ForEach(SharedPhoneAppearanceRow.allCases, id: \.self) { row in
                    switch row {
                    case .appearancePresets:
                        presetRail(current: current, ground: ground)
                    case .appearanceAdvanced:
                        PhoneUi.bindAppearanceAdvanced().disclosure(preferences, expanded: $advanced) {
                            ForEach(SharedPhoneCustomizeRow.allCases, id: \.self) { item in
                                customizeRail(item, current: current, ground: previewGround)
                            }
                        }
                    case .appearanceApply:
                        PhoneUi.bindAppearanceApply().button(preferences) {
                            preferences = preview
                            draft = nil
                        }.disabled(draft == nil)
                    }
                }
            }
            Section(preferences.text("homeLayout")) {
                if finish == nil {
                    let light = PhoneUi.bindAppearanceLighting()
                    light.stepper(value: $preferences.lighting) {
                        LabeledContent(light.definition.title(preferences),
                                       value: preferences.displayDigits("\(preferences.lighting)%"))
                    }
                    let cycle = PhoneUi.bindAppearanceCycle()
                    let labels = PhoneData.list("appearanceCycleChoices", arabic: preferences.arabic)
                    VStack(alignment: .leading) {
                        Text(cycle.title(preferences)).accessibilityHidden(true)
                        cycle.picker(preferences, selection: $preferences.appearanceCycle) {
                            ForEach(cycle.choices.indices, id: \.self) { index in
                                if let minutes = Int(cycle.choices[index]) {
                                    Text(preferences.displayDigits(labels[index])).tag(minutes)
                                }
                            }
                        }
                        .pickerStyle(.segmented)
                        .accessibilityLabel(cycle.title(preferences))
                    }
                    HomeLayoutSettings(preferences: $preferences)
                }
                DisplaySettings(preferences: $preferences)
                if finish == nil {
                    PhoneUi.bindDisplayOpenClock().link(preferences, systemImage: "clock") {
                        PhoneClockScreen(preferences: preferences, schedule: schedule)
                    }
                }
                if let openHome {
                    PhoneUi.bindAppearanceHome().button(preferences) {
                        draft = nil
                        advanced = false
                        openHome()
                    }
                }
            }
            if let finish { Button(preferences.text("setup_finish"), action: finish) }
        }
        .scrollContentBackground(.hidden)
        .background { PhoneBackdrop(ground: ground, scene: preferences.background, theme: preferences.theme, shade: 0.76).ignoresSafeArea() }
        .navigationTitle(preferences.text(finish == nil ? "phone_appearance" : "setup_appearance"))
        .toolbarBackground(ground, for: .navigationBar)
        .toolbarBackground(.visible, for: .navigationBar)
        .toolbarColorScheme(.dark, for: .navigationBar)
    }

    private func presetRail(current: AppearanceDraft, ground: Color) -> some View {
        rail(PhoneUi.bindAppearancePresets(), itemKind: "preset",
             selected: current.matchesPreset(presetBackground: presetBackground(current.preset)) ? current.preset : nil,
             anchor: current.preset,
             name: { PhoneAppearance.themeName($0, preferences: preferences) },
             change: { draft = current.pickPreset(id: $0, background: presetBackground($0)) }) { id in
            PhoneBackdrop(ground: PhoneAppearance.color(PhoneAppearance.catalog.themes[id]?.colors["lapis-900"]) ?? ground,
                          scene: presetBackground(id), theme: id, shade: 0, portrait: false, maxPixelSize: 240)
        }
    }

    @ViewBuilder
    private func customizeRail(_ row: SharedPhoneCustomizeRow, current: AppearanceDraft, ground: Color) -> some View {
        switch row {
        case .appearanceTheme:
            rail(PhoneUi.bindAppearanceTheme(), itemKind: "theme", selected: current.theme, anchor: current.theme,
                 name: { PhoneAppearance.themeName($0, preferences: preferences) },
                 change: { draft = current.pickTheme(id: $0, resolvedBackground: current.background) }) { id in
                let colors = PhoneAppearance.catalog.themes[id]?.colors
                HStack(spacing: 0) {
                    ForEach(["lapis-900", "lapis-800", "gold-400", "plaster-100"], id: \.self) { role in
                        PhoneAppearance.color(colors?[role]) ?? ground
                    }
                }
            }
        case .appearanceBackground:
            rail(PhoneUi.bindAppearanceBackground(), itemKind: "background", selected: current.background,
                 anchor: current.background,
                 name: { PhoneAppearance.backgroundName($0, preferences: preferences) },
                 change: { draft = current.pickBackground(id: $0) }) { id in
                PhoneBackdrop(ground: ground, scene: id, theme: current.theme, shade: 0, portrait: false, maxPixelSize: 240)
            }
        }
    }

    @ViewBuilder
    private func rail<Swatch: View>(_ binding: PhoneChoiceBinding, itemKind: String, selected: String?, anchor: String,
                                    name: @escaping (String) -> String,
                                    change: @escaping (String) -> Void,
                                    @ViewBuilder swatch: @escaping (String) -> Swatch) -> some View {
        Text(binding.title(preferences)).font(.headline)
        binding.identify(ScrollViewReader { reader in
            ScrollView(.horizontal) {
                LazyHStack(alignment: .top, spacing: 9) {
                    ForEach(binding.choices, id: \.self) { id in
                        Button { change(id) } label: {
                            VStack(alignment: .leading, spacing: 5) {
                                swatch(id)
                                    .frame(height: 46)
                                    .clipShape(.rect(cornerRadius: 8))
                                    .overlay(alignment: .topTrailing) {
                                        if id == selected {
                                            Image(systemName: "checkmark.circle.fill")
                                                .symbolRenderingMode(.palette)
                                                .foregroundStyle(.white, .black)
                                                .padding(5)
                                        }
                                    }
                                Text(name(id)).font(.caption).lineLimit(2)
                            }
                            .frame(width: 110, alignment: .leading)
                        }
                        .buttonStyle(.plain)
                        .accessibilityAddTraits(id == selected ? .isSelected : [])
                        .accessibilityIdentifier("appearance.\(itemKind).\(id)")
                        .id(id)
                    }
                }
            }
            .scrollIndicators(.hidden)
            .onAppear { reader.scrollTo(anchor, anchor: .center) }
        }.accessibilityElement(children: .contain))
    }
}

private struct PhoneClockScreen: View {
    let preferences: PhonePreferences
    let schedule: PrayerSchedule
    @ScaledMetric(relativeTo: .largeTitle) private var faceSize: CGFloat = 64

    var body: some View {
        let ground = PhoneAppearance.color("lapis-900", preferences: preferences)
        let ink = PhoneAppearance.color("plaster-100", preferences: preferences)
        TimelineView(.periodic(from: .now, by: 1)) { timeline in
            ScrollView {
                VStack(spacing: 20) {
                    Text(preferences.time(timeline.date))
                        .font(.system(size: faceSize, weight: .semibold, design: .rounded))
                        .monospacedDigit()
                        .accessibilityIdentifier("phone.clock.time")
                    Text(preferences.hijriDate(timeline.date))
                        .accessibilityIdentifier("phone.clock.hijri")
                    if let next = schedule.current(at: timeline.date, prefs: preferences).selection(at: timeline.date).next {
                        let date = Date(timeIntervalSince1970: next.nextTime / 1000)
                        let calendar = PrayerSchedule.civilCalendar(preferences)
                        let tomorrow = calendar.startOfDay(for: date) > calendar.startOfDay(for: timeline.date)
                        Text(preferences.text("phone_next") + (tomorrow ? " · " + preferences.text("phone_tomorrow") : ""))
                            .font(.subheadline)
                        Text(preferences.prayerNames()[Int(next.next)] + " · " + preferences.time(date)).font(.title2)
                    } else {
                        Text(preferences.text("phone_unavailable")).foregroundStyle(.secondary)
                    }
                }
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
                .padding(24)
            }
        }
        .foregroundStyle(ink)
        .background {
            PhoneBackdrop(ground: ground, scene: preferences.showArtwork ? preferences.background : "plain",
                          theme: preferences.theme, shade: 0.76).ignoresSafeArea()
        }
        .navigationTitle(preferences.text("clockScreen"))
    }
}

private struct HomeLayoutSettings: View {
    @Binding var preferences: PhonePreferences

    var body: some View {
        layoutChoice(PhoneUi.bindAppearanceCountdown(), $preferences.homeCountdown, labels("homeCountdowns"))
        layoutChoice(PhoneUi.bindAppearancePosition(), $preferences.homePosition, labels("homeSides") + labels("homeBars"))
        layoutChoice(PhoneUi.bindAppearancePrayers(), $preferences.homePrayers, labels("homePrayerModes"))
        let opacity = PhoneUi.bindAppearanceMihrabOpacity()
        opacity.stepper(value: $preferences.mihrabOpacity) {
            LabeledContent(opacity.definition.title(preferences),
                           value: preferences.displayDigits("\(preferences.mihrabOpacity)%"))
        }
        PhoneUi.bindAppearanceReset().button(preferences) { preferences.resetHomeLayout() }
    }

    private func labels(_ id: String) -> [String] { PhoneData.list(id, arabic: preferences.arabic) }

    private func layoutChoice(_ control: PhoneChoiceBinding, _ value: Binding<String>, _ names: [String]) -> some View {
        VStack(alignment: .leading) {
            Text(control.title(preferences)).accessibilityHidden(true)
            ScrollView(.horizontal) {
                control.picker(preferences, selection: value) {
                    ForEach(control.choices.indices, id: \.self) { index in
                        Text(names[index]).tag(control.choices[index])
                    }
                }
                .pickerStyle(.segmented)
                .accessibilityLabel(control.title(preferences))
                .fixedSize(horizontal: true, vertical: false)
            }
            .scrollIndicators(.hidden)
        }
    }
}

struct PrayerOffsets: View {
    @Binding var preferences: PhonePreferences
    let schedule: PrayerSchedule
    @State private var editorRevision = 0

    var body: some View {
        let times = preferences.locationConfirmed ? schedule.day(at: .now, prefs: preferences) : nil
        Form {
            ForEach(PhoneUi.offsets.indices, id: \.self) { index in
                let prayer = PhoneUi.offsets[index].prayer
                PhoneUi.offsets[index].control.minute(preferences, label: preferences.prayerNames()[prayer],
                                                      value: $preferences.offsets[prayer], preview: times?[prayer])
            }
            .id(editorRevision)
            PhoneUi.bindOffsetsReset().button(preferences) {
                preferences.offsets = Array(repeating: 0, count: preferences.offsets.count)
                editorRevision += 1
            }
        }
        .navigationTitle(PhoneUi.bindPrayerOffsets().title(preferences))
    }
}

struct PrayerMinuteControl: View {
    let preferences: PhonePreferences
    let label: String
    @Binding var value: Int
    let range: ClosedRange<Int>
    let preview: Date?
    var step = 1
    @State private var draft = ""
    @FocusState private var editing: Bool
    @ScaledMetric private var inputWidth = 48.0

    private var formatted: String { preferences.displayDigits(String(value)) }

    var body: some View {
        VStack(alignment: .leading) {
            Text(label)
            HStack {
                TextField(label, text: Binding(get: { editing ? draft : formatted }, set: update))
                    .focused($editing)
                    .keyboardType(.numbersAndPunctuation)
                    .submitLabel(.done)
                    .onSubmit { editing = false }
                    .textFieldStyle(.roundedBorder)
                    .monospacedDigit()
                    .environment(\.layoutDirection, .leftToRight)
                    .frame(width: inputWidth)
                    .onChange(of: editing) { _, active in if active { draft = formatted } }
                Text(preview.map(preferences.time) ?? "—").foregroundStyle(.secondary)
                Spacer(minLength: 0)
                Stepper(label, value: Binding(get: { value }, set: { next in
                    editing = false
                    value = next
                }), in: range, step: step)
                .labelsHidden()
            }
        }
    }

    private func update(_ text: String) {
        draft = text
        let normalized = DisplayText.shared.digits(value: text, eastern: false)
            .replacingOccurrences(of: "−", with: "-").trimmingCharacters(in: .whitespacesAndNewlines)
        if let next = Int(normalized), range.contains(next), next != value { value = next }
    }
}

struct AboutMiqat: View {
    let preferences: PhonePreferences

    var body: some View {
        List {
            let version = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? ""
            LabeledContent(preferences.text("aboutVersion"), value: preferences.displayDigits(version))
            Text(preferences.text("aboutDeveloper"))
            Text(preferences.text("aboutSadaqah"))
            if let url = PhoneData.feedback["github"] {
                Link(preferences.text("aboutGithub"), destination: url)
            }
            let changelog = PhoneUi.bindAboutChangelog()
            changelog.link(preferences) {
                AboutText(title: changelog.title(preferences), sections: PhoneData.changelog.map { release in
                    (release.title.value(preferences.arabic), release.changes.map { $0.value(preferences.arabic) })
                })
            }
            let credits = PhoneUi.bindAboutCredits()
            credits.link(preferences) {
                AboutText(title: credits.title(preferences), sections: PhoneData.credits.map { section in
                    (section.title.value(preferences.arabic), section.items.map { $0.value(preferences.arabic) })
                })
            }
        }
        .navigationTitle(PhoneUi.bindDeviceAbout().title(preferences))
    }
}

private struct AboutText: View {
    let title: String
    let sections: [(heading: String, lines: [String])]

    var body: some View {
        List(sections.indices, id: \.self) { index in
            Section {
                ForEach(sections[index].lines, id: \.self) { Text($0) }
            } header: {
                if !sections[index].heading.isEmpty { Text(sections[index].heading) }
            }
        }
        .navigationTitle(title)
    }
}
