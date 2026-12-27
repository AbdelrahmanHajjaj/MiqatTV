import MiqatKit
import SwiftUI
import UniformTypeIdentifiers
import UserNotifications

extension View {
    func miqatSettingsSurface(_ preferences: PhonePreferences) -> some View {
        scrollContentBackground(.hidden)
            .background {
                PhoneBackdrop(preferences: preferences, scene: preferences.showArtwork ? preferences.background : "plain",
                              shade: 0.82, whiteChrome: true)
                    .ignoresSafeArea()
            }
            .toolbarColorScheme(preferences.light ? .light : .dark, for: .navigationBar)
    }

    /// A filled button whose label stays readable on every theme's accent.
    func miqatProminent(_ preferences: PhonePreferences) -> some View {
        buttonStyle(.borderedProminent).foregroundStyle(PhoneAppearance.color("lapis-900", preferences: preferences))
    }
}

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
                    AlertSettings(preferences: $preferences, schedule: schedule, notifications: notifications)
                } label: {
                    summary("phone_audio", preferences.text(preferences.alertsEnabled ? "on" : "off"), systemImage: "bell")
                }
                NavigationLink {
                    LocationSettings(preferences: $preferences, schedule: schedule)
                } label: {
                    summary("phone_calculation", preferences.locationConfirmed ? preferences.city.name(preferences.arabic)
                        : preferences.text("phone_confirm_location"), systemImage: "location")
                }
                NavigationLink {
                    FastingSettings(preferences: $preferences, notifications: notifications)
                } label: {
                    summary("phone_fasting", preferences.text(preferences.fastingAlerts.enabled ? "on" : "off"), systemImage: "moon")
                }
            }
            Section(preferences.text("phone_settings_app")) {
                NavigationLink {
                    PhoneAppearanceEditor(preferences: $preferences, schedule: schedule, openHome: openHome)
                } label: {
                    summary("appearance_title", PhoneAppearance.themeName(preferences.theme, preferences: preferences),
                            systemImage: "paintbrush")
                }
                NavigationLink {
                    PhoneDisplaySettings(preferences: $preferences, schedule: schedule)
                } label: {
                    Label(preferences.text("phone_display_language"), systemImage: "textformat.size")
                }
                PhoneUi.bindFilesOpen().link(preferences, systemImage: "doc.badge.gearshape") {
                    PhoneSettingsFiles(preferences: $preferences, notifications: notifications)
                }
            }
            Section(preferences.text("phone_settings_support")) {
                PhoneUi.bindDeviceHealth().link(preferences, systemImage: "heart.text.square") {
                    PhoneDeviceHealth(preferences: $preferences, schedule: schedule, notifications: notifications)
                }
                Button(action: repeatSetup) {
                    Label(preferences.text("setup_again"), systemImage: "arrow.counterclockwise")
                }
                PhoneUi.bindDeviceAbout().link(preferences, systemImage: "info.circle") {
                    AboutMiqat(preferences: preferences)
                }
            }
            Section {
                Button(preferences.text("phone_reset"), role: .destructive) { reset = true }
            }
        }
        .miqatSettingsSurface(preferences)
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

    private func summary(_ title: String, _ value: String, systemImage: String) -> some View {
        HStack {
            Label(preferences.text(title), systemImage: systemImage)
            Spacer()
            Text(value).foregroundStyle(.secondary).lineLimit(1)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(preferences.text(title))
        .accessibilityValue(value)
    }

    /// A finished guide starts again at the location step and keeps every saved choice.
    private func repeatSetup() {
        if preferences.setupLocationContinued == true {
            var next = preferences
            next.setupLocationContinued = nil
            next.setupAlerts = next.alertsEnabled
            preferences = next
        }
        startSetup()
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
        .miqatSettingsSurface(preferences)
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
            language.picker(preferences, selection: $preferences.language, options: language.choices.map { choice in
                (value: choice, label: choice == "system" ? preferences.text("system") : choice == "ar" ? "العربية" : "English")
            })
        }
        let size = PhoneUi.bindDisplaySize()
        size.stepper(value: $preferences.displaySize) {
            LabeledContent(size.definition.title(preferences),
                           value: preferences.displayDigits("\(preferences.displaySize)%"))
        }
        let clock = PhoneUi.bindDisplayClock()
        VStack(alignment: .leading) {
            Text(clock.title(preferences)).accessibilityHidden(true)
            clock.picker(preferences, selection: $preferences.clock, options: clock.choices.map { choice in
                (value: choice, label: choice == "system" ? preferences.text("phone_clock_system") : preferences.displayDigits(choice))
            })
        }
        let digits = PhoneUi.bindDisplayDigits()
        let followLanguage = PhoneData.list("homeSides", arabic: preferences.arabic).first ?? "auto"
        let digitLabels = ["auto": followLanguage, "western": "123", "eastern": "١٢٣"]
        VStack(alignment: .leading) {
            Text(digits.title(preferences)).accessibilityHidden(true)
            digits.picker(preferences, selection: $preferences.digits, options: digits.choices.map { choice in
                (value: choice, label: digitLabels[choice] ?? choice)
            })
        }
        PhoneUi.bindAppearanceReduceMotion().toggle($preferences)
    }
}

private struct PhoneDisplaySettings: View {
    @Binding var preferences: PhonePreferences
    let schedule: PrayerSchedule

    var body: some View {
        Form {
            DisplaySettings(preferences: $preferences)
            PhoneUi.bindDisplayOpenClock().link(preferences, systemImage: "clock") {
                PhoneClockScreen(preferences: preferences, schedule: schedule)
            }
        }
        .miqatSettingsSurface(preferences)
        .navigationTitle(preferences.text("phone_display_language"))
    }
}

struct PhoneAppearanceEditor: View {
    @Binding var preferences: PhonePreferences
    let schedule: PrayerSchedule
    var finish: (() -> Void)?
    var openHome: (() -> Void)?
    @State private var draft: AppearanceDraft?
    @State private var advanced = false
    @State private var making = false
    @State private var paletteDraft: PhoneCustomTheme?
    @State private var paletteEditor: PaletteEditor?
    @State private var importingPalette = false
    @State private var importFailed = false
    @State private var importTask: Task<Void, Never>?

    private struct PaletteEditor: Identifiable {
        let id = UUID()
        let draft: TVThemeDraft
    }

    private var saved: AppearanceDraft {
        AppearanceDraft(preset: preferences.appearancePreset ?? "mihrab",
                        theme: preferences.theme, background: preferences.background)
    }

    private var selection: AppearanceDraft { draft ?? saved }

    private var pending: Bool {
        guard let draft else { return false }
        if let paletteDraft, paletteDraft != preferences.customTheme { return true }
        return draft != saved
    }

    private func presetBackground(_ id: String) -> String {
        let catalog = PhoneAppearance.catalog
        return PhoneBackground.shared.resolve(selected: "theme", preset: catalog.themes[id]?.background,
                                              defaultScene: catalog.backgroundArt.defaultScene)
    }

    private func appearance(_ selection: AppearanceDraft) -> PhonePreferences {
        var result = preferences
        result.appearancePreset = selection.preset
        result.theme = selection.theme
        result.background = selection.background
        if let paletteDraft { result.customTheme = paletteDraft }
        return result
    }

    /// Cancel and Apply stay in reach while a choice waits.
    private func pendingBar(_ preview: PhonePreferences) -> some View {
        HStack(spacing: 24) {
            ForEach(SharedPhoneAppearanceRow.allCases, id: \.self) { row in
                switch row {
                case .appearanceCancel:
                    PhoneUi.bindAppearanceCancel().button(preferences, action: drop)
                        .buttonStyle(.bordered)
                case .appearanceApply:
                    PhoneUi.bindAppearanceApply().button(preferences) {
                        importTask?.cancel()
                        preferences = preview
                        if preferences == preview { drop() }
                    }
                    .miqatProminent(preview)
                default:
                    EmptyView()
                }
            }
        }
        .controlSize(.large)
        .frame(maxWidth: .infinity)
        .padding(12)
        .background(PhoneAppearance.color("lapis-900", preferences: preview))
    }

    var body: some View {
        let current = selection
        let preview = appearance(current)
        let ground = PhoneAppearance.color("lapis-900", preferences: preview)
        Form {
            sections(current, preview: preview)
        }
        .foregroundStyle(PhoneAppearance.color("plaster-100", preferences: preview))
        .tint(PhoneAppearance.color("gold-400", preferences: preview))
        .scrollContentBackground(.hidden)
        .background {
            PhoneBackdrop(preferences: preview, scene: preview.background, shade: 0.76, whiteChrome: true)
                .ignoresSafeArea()
        }
        .safeAreaInset(edge: .bottom, spacing: 0) {
            if pending { pendingBar(preview) }
        }
        .navigationTitle(preferences.text(finish == nil ? "appearance_title" : "setup_appearance"))
        .toolbarBackground(ground, for: .navigationBar)
        .toolbarBackground(.visible, for: .navigationBar)
        .toolbarColorScheme(preview.light ? .light : .dark, for: .navigationBar)
        .sheet(item: $paletteEditor) { editor in
            PhoneThemeEditor(preferences: preferences, draft: editor.draft) { stage($0) }
        }
        .fileImporter(isPresented: $importingPalette, allowedContentTypes: [.json]) { result in
            switch result {
            case .success(let url): importPalette(url)
            case .failure(let error as CocoaError) where error.code == .userCancelled: return
            case .failure(let error):
                PhoneThemeFile.logFailure("picker", error: error)
                importFailed = true
            }
        }
        .onAppear { making = preferences.theme == "custom" }
        .onDisappear(perform: drop)
    }

    private func sections(_ current: AppearanceDraft, preview: PhonePreferences) -> some View {
        Group {
            Section {
                let mode = PhoneUi.bindAppearanceMode()
                VStack(alignment: .leading) {
                    Text(mode.title(preferences)).accessibilityHidden(true)
                    mode.picker(preferences, selection: $preferences.mode, options: mode.choices.map { choice in
                        let label = PhoneData.choiceLabels[mode.definition.id]?[choice]
                        return (value: choice, label: label.map { preferences.text($0) } ?? choice)
                    })
                }
            }
            Section {
                AppearanceSample(preferences: preview, saved: preferences, schedule: schedule)
                ForEach(SharedPhoneAppearanceRow.allCases, id: \.self) { row in
                    switch row {
                    case .appearancePresets:
                        presetRail(current: current)
                    case .appearanceAdvanced:
                        PhoneUi.bindAppearanceAdvanced().disclosure(preferences, expanded: $advanced) {
                            ForEach(SharedPhoneCustomizeRow.allCases, id: \.self) { item in
                                customizeRail(item, current: current)
                            }
                        }
                    case .appearanceCancel, .appearanceApply:
                        EmptyView()
                    }
                }
            }
            Section(preferences.text("homeLayout")) {
                if finish == nil {
                    HomeLayoutSettings(preferences: $preferences)
                }
                Toggle(preferences.text("phone_home_background"), isOn: $preferences.showArtwork)
                if let openHome {
                    PhoneUi.bindAppearanceHome().button(preferences) {
                        drop()
                        advanced = false
                        openHome()
                    }
                }
                if finish == nil {
                    PhoneUi.bindAppearanceReset().button(preferences) { preferences.resetHomeLayout() }
                }
            }
            if let finish {
                Section(preferences.text("phone_display")) { DisplaySettings(preferences: $preferences) }
                Button(preferences.text("setup_finish"), action: finish)
            } else {
                Section(preferences.text("phone_light_motion")) {
                    PhoneUi.bindAppearanceSkyMotion().toggle($preferences)
                    PhoneUi.bindAppearanceCounterclockwise().toggle($preferences)
                    PhoneUi.bindAppearancePrayerGlow().toggle($preferences)
                    let light = PhoneUi.bindAppearanceLighting()
                    light.stepper(value: $preferences.lighting) {
                        LabeledContent(light.definition.title(preferences),
                                       value: preferences.displayDigits("\(preferences.lighting)%"))
                    }
                    let cycle = PhoneUi.bindAppearanceCycle()
                    let labels = PhoneData.list("appearanceCycleChoices", arabic: preferences.arabic)
                    VStack(alignment: .leading) {
                        Text(cycle.title(preferences)).accessibilityHidden(true)
                        cycle.picker(preferences, selection: $preferences.appearanceCycle, options: zip(cycle.choices, labels).compactMap { choice, label in
                            Int(choice).map { (value: $0, label: preferences.displayDigits(label)) }
                        })
                        .accessibilityLabel(cycle.title(preferences))
                    }
                }
            }
        }
        .listRowBackground(PhoneAppearance.color("lapis-800", preferences: preview))
    }

    private func drop() {
        importTask?.cancel()
        importTask = nil
        importFailed = false
        draft = nil
        paletteDraft = nil
    }

    private func presetRail(current: AppearanceDraft) -> some View {
        rail(PhoneUi.bindAppearancePresets(), itemKind: "preset",
             selected: current.matchesPreset(presetBackground: presetBackground(current.preset)) ? current.preset : nil,
             anchor: current.preset, preview: appearance(current), width: 132,
             change: { id in
                 importTask?.cancel()
                 draft = current.pickPreset(id: id, background: presetBackground(id))
             }) { id in
            ThemeMiniature(preferences: appearance(current.pickPreset(id: id, background: presetBackground(id))))
        }
    }

    @ViewBuilder
    private func customizeRail(_ row: SharedPhoneCustomizeRow, current: AppearanceDraft) -> some View {
        let preview = appearance(current)
        switch row {
        case .appearanceTheme:
            rail(PhoneUi.bindAppearanceTheme(), itemKind: "theme", selected: current.theme, anchor: current.theme,
                 preview: preview, width: 104,
                 change: { id in
                     importTask?.cancel()
                     making = id == "custom"
                     if making { makeOwn(current) }
                     else { draft = current.pickTheme(id: id, resolvedBackground: current.background) }
                 }) { id in
                let unmade = id == "custom" && preview.customTheme?.draft == nil
                ThemeSwatches(preferences: unmade ? preview
                    : appearance(current.pickTheme(id: id, resolvedBackground: current.background)))
            }
        case .appearanceBackground:
            rail(PhoneUi.bindAppearanceBackground(), itemKind: "background", selected: current.background,
                 anchor: current.background, preview: preview, width: 104,
                 change: { id in
                     importTask?.cancel()
                     draft = current.pickBackground(id: id)
                 }) { id in
                PhoneBackdrop(preferences: PhoneAppearance.tone(preview, over: id), scene: id, shade: 0,
                              portrait: false, maxPixelSize: 240)
                    .frame(height: 60)
            }
        case .appearancePalette:
            PhoneUi.bindAppearancePalette().disclosure(preferences, expanded: Binding(get: { making }, set: { open in
                making = open
                if open && current.theme != "custom" { makeOwn(current) }
            })) {
                PalettePickers(preferences: preview, change: stage)
                Button(preferences.text("phone_theme_edit")) {
                    importTask?.cancel()
                    paletteEditor = PaletteEditor(draft: PhoneAppearance.editable(preview))
                }
                .accessibilityIdentifier("appearance.theme.edit")
            }
            Button(preferences.text("phone_theme_import")) {
                importTask?.cancel()
                importFailed = false
                importingPalette = true
            }.accessibilityIdentifier("appearance.theme.import")
            if importFailed {
                Text(preferences.text("phone_theme_file_invalid")).foregroundStyle(.secondary)
            }
        }
    }

    /// Selects the custom theme. The first one starts from the colours on screen.
    private func makeOwn(_ current: AppearanceDraft) {
        importTask?.cancel()
        let preview = appearance(current)
        if preview.customTheme?.draft == nil {
            guard let palette = PhoneAppearance.acceptTheme(PhoneAppearance.editable(preview)) else { return }
            paletteDraft = palette
        }
        draft = current.pickTheme(id: "custom", resolvedBackground: current.background)
    }

    private func stage(_ palette: PhoneCustomTheme) {
        let current = selection
        paletteDraft = palette
        draft = current.pickTheme(id: "custom", resolvedBackground: current.background)
        making = true
        importFailed = false
    }

    private func importPalette(_ url: URL) {
        importTask?.cancel()
        importTask = Task {
            let data: Data
            do {
                data = try await PhoneThemeFile.read(url)
            } catch {
                PhoneThemeFile.logFailure("import", error: error)
                if !Task.isCancelled { importFailed = true }
                return
            }
            guard !Task.isCancelled else { return }
            guard !data.isEmpty, let input = String(data: data, encoding: .utf8),
                  let theme = PhoneAppearance.readTheme(input),
                  let accepted = PhoneAppearance.acceptTheme(theme) else {
                importFailed = true
                return
            }
            stage(accepted)
        }
    }

    @ViewBuilder
    private func rail<Swatch: View>(_ binding: PhoneChoiceBinding, itemKind: String, selected: String?, anchor: String,
                                    preview: PhonePreferences, width: CGFloat,
                                    change: @escaping (String) -> Void,
                                    @ViewBuilder swatch: @escaping (String) -> Swatch) -> some View {
        let row = PhoneData.rows[binding.definition.storageId]
        let visible = selected.map { row?.presented($0) ?? $0 }
        let accent = PhoneAppearance.color("gold-400", preferences: preview)
        let ink = PhoneAppearance.color("plaster-100", preferences: preview)
        let tile = PhoneAppearance.color("lapis-900", preferences: preview)
        Text(binding.title(preferences)).font(.headline)
        binding.identify(ScrollViewReader { reader in
            ScrollView(.horizontal) {
                LazyHStack(alignment: .top, spacing: 8) {
                    ForEach(binding.choices, id: \.self) { id in
                        Button { change(id) } label: {
                            VStack(spacing: 5) {
                                swatch(id).clipShape(.rect(cornerRadius: 12))
                                Text(itemKind == "background" ? PhoneAppearance.backgroundName(id, preferences: preferences)
                                     : PhoneAppearance.themeName(id, preferences: preferences))
                                    .font(.caption).lineLimit(2).multilineTextAlignment(.center)
                                    .foregroundStyle(id == visible ? accent : ink)
                            }
                            .padding(4)
                            .padding(.bottom, 2)
                            .frame(width: width)
                            .background(tile, in: .rect(cornerRadius: 16))
                            .overlay {
                                if id == visible { RoundedRectangle(cornerRadius: 16).strokeBorder(accent, lineWidth: 3) }
                            }
                        }
                        .buttonStyle(.plain)
                        .accessibilityAddTraits(id == visible ? .isSelected : [])
                        .accessibilityIdentifier("appearance.\(itemKind).\(id)")
                        .id(id)
                    }
                }
            }
            .scrollIndicators(.hidden)
            .onAppear { reader.scrollTo(row?.presented(anchor) ?? anchor, anchor: .center) }
        }.accessibilityElement(children: .contain))
    }
}

private struct PhoneClockScreen: View {
    let preferences: PhonePreferences
    let schedule: PrayerSchedule
    @ScaledMetric(relativeTo: .largeTitle) private var faceSize: CGFloat = 64

    var body: some View {
        let tone = PhoneAppearance.tone(preferences, over: preferences.background)
        let ink = PhoneAppearance.color("plaster-100", preferences: tone)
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
                        PhoneNextPrayerHeading(preferences: preferences, prayer: Int(next.next), tomorrow: tomorrow)
                        Text(preferences.prayerNames()[Int(next.next)] + " · " + preferences.time(date)).font(.title2)
                    } else {
                        Text(preferences.text("phone_unavailable"))
                            .foregroundStyle(PhoneAppearance.secondaryArtworkText(tone))
                    }
                }
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
                .padding(24)
            }
        }
        .foregroundStyle(ink)
        .background {
            PhoneBackdrop(preferences: tone, scene: preferences.background, shade: 0.76).ignoresSafeArea()
        }
        .environment(\.colorScheme, tone.light ? .light : .dark)
        .toolbarColorScheme(tone.light ? .light : .dark, for: .navigationBar)
        .navigationTitle(preferences.text("clockScreen"))
    }
}

private struct PhoneThemeEditor: View {
    @Environment(\.dismiss) private var dismiss
    let preferences: PhonePreferences
    @State var draft: TVThemeDraft
    let stage: (PhoneCustomTheme) -> Void

    var body: some View {
        let accepted = PhoneAppearance.acceptTheme(draft)
        NavigationStack {
            Form {
                ThemeColorFields(preferences: preferences, keys: PhoneAppearance.catalog.themeKeys, colors: $draft.colors)
                if accepted == nil {
                    Text(preferences.text("phone_theme_colors_invalid")).foregroundStyle(.secondary)
                }
            }
            .navigationTitle(preferences.text("phone_theme_edit"))
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(preferences.text("cancel")) { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(preferences.text("done")) {
                        if let accepted { stage(accepted); dismiss() }
                    }
                    .disabled(accepted == nil)
                    .accessibilityIdentifier("appearance.theme.done")
                }
            }
        }
    }
}

private struct HomeLayoutSettings: View {
    @Binding var preferences: PhonePreferences

    var body: some View {
        layoutChoice(PhoneUi.bindAppearanceCountdown(), $preferences.homeCountdown, labels("homeCountdowns"))
        layoutChoice(PhoneUi.bindAppearancePrayers(), $preferences.homePrayers, labels("homePrayerModes"))
    }

    private func labels(_ id: String) -> [String] { PhoneData.list(id, arabic: preferences.arabic) }

    private func layoutChoice(_ control: PhoneChoiceBinding, _ value: Binding<String>, _ names: [String]) -> some View {
        let domain = UiContract.shared.choices(id: control.definition.id)
        let choices = (0..<Int(domain.size)).map { domain.get(index: Int32($0)) as String? }
        return VStack(alignment: .leading) {
            Text(control.title(preferences)).accessibilityHidden(true)
            control.picker(preferences, selection: value, options: control.choices.compactMap { choice in
                choices.firstIndex(of: choice).map { index in
                    let key = PhoneData.choiceLabels[control.definition.id]?[choice]
                    return (value: choice, label: key.map { preferences.text($0) } ?? names[index])
                }
            })
            .accessibilityLabel(control.title(preferences))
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
        .miqatSettingsSurface(preferences)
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
        .miqatSettingsSurface(preferences)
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
