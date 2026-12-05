import MiqatKit
import SwiftUI

struct PhoneSettings: View {
    @EnvironmentObject private var audio: PhoneAdhan
    @EnvironmentObject private var radio: QuranRadio
    @Binding var preferences: PhonePreferences
    let schedule: PrayerSchedule
    @ObservedObject var notifications: PrayerNotifications
    let startSetup: () -> Void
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
                    PhoneAppearanceEditor(preferences: $preferences, schedule: schedule)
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
                NavigationLink {
                    AboutMiqat(preferences: preferences)
                } label: {
                    Label(preferences.text(PhoneData.actionLabels["device.about"]!), systemImage: "info.circle")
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

struct DisplaySettings: View {
    @Binding var preferences: PhonePreferences

    var body: some View {
        let languageLabel = preferences.text(PhoneData.actionLabels["display.language"]!)
        VStack(alignment: .leading) {
            Text(languageLabel).accessibilityHidden(true)
            Picker(languageLabel, selection: $preferences.language) {
                Text(preferences.text("system")).tag("system")
                Text("العربية").tag("ar")
                Text("English").tag("en")
            }.pickerStyle(.segmented)
        }
        let digitsLabel = preferences.text(PhoneData.controlLabels["display.digits"]!)
        VStack(alignment: .leading) {
            Text(digitsLabel).accessibilityHidden(true)
            Picker(digitsLabel, selection: $preferences.digits) {
                Text(preferences.arabic ? "حسب اللغة" : "Follow language").tag("auto")
                Text("123").tag("western")
                Text("١٢٣").tag("eastern")
            }.pickerStyle(.segmented)
        }
        let clockLabel = preferences.text(PhoneData.controlLabels["display.clock"]!)
        VStack(alignment: .leading) {
            Text(clockLabel).accessibilityHidden(true)
            Picker(clockLabel, selection: $preferences.clock) {
                Text(preferences.displayDigits("12")).tag("12")
                Text(preferences.displayDigits("24")).tag("24")
            }.pickerStyle(.segmented)
        }
        Toggle(preferences.text("phone_home_background"), isOn: $preferences.showArtwork)
        let ui = UiContract.shared
        Stepper(value: $preferences.displaySize,
                in: PhoneData.numberRange("display.size"),
                step: Int(ui.numberStep(id: "display.size"))) {
            LabeledContent(preferences.text(PhoneData.controlLabels["display.size"]!),
                           value: preferences.displayDigits("\(preferences.displaySize)%"))
        }
        Toggle(preferences.text(PhoneData.actionLabels["appearance.reduce-motion"]!), isOn: $preferences.reduceMotion)
    }
}

struct PhoneAppearanceEditor: View {
    @Binding var preferences: PhonePreferences
    let schedule: PrayerSchedule
    var finish: (() -> Void)?
    @State private var draft: AppearanceDraft?
    @State private var advanced = false

    private var selection: AppearanceDraft {
        draft ?? AppearanceDraft(preset: preferences.appearancePreset ?? "mihrab",
                                theme: preferences.theme, background: preferences.background)
    }

    private func presetBackground(_ id: String) -> String {
        let background = PhoneAppearance.catalog.themes[id]?.background ?? "miqat_signature"
        return PhoneAppearance.catalog.backgrounds.contains(background) ? background : "plain"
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
                        PhoneBackdrop(ground: PhoneAppearance.color("lapis-900", preferences: preview),
                                      scene: preview.background, shade: 0.74, portrait: false)
                    }
                    .clipShape(.rect(cornerRadius: 16))
            }
            Section {
                ForEach(PhoneData.appearanceRows.filter { $0.screen == "appearance" }) { row in
                    switch (row.id, row.component) {
                    case ("appearance.advanced", "disclosure"):
                        DisclosureGroup(preferences.text(row.label), isExpanded: $advanced) {
                            ForEach(PhoneData.appearanceRows.filter { $0.screen == "customize" }) { item in
                                appearanceRail(item, current: current, ground: ground)
                            }
                        }.accessibilityIdentifier("appearance.customize")
                    case ("appearance.apply", "button"):
                        Button(preferences.text(row.label)) {
                            preferences = preview
                            draft = nil
                        }.accessibilityIdentifier(row.id).disabled(draft == nil)
                    default:
                        appearanceRail(row, current: current, ground: ground)
                    }
                }
            }
            Section(preferences.text("homeLayout")) { DisplaySettings(preferences: $preferences) }
            if let finish { Button(preferences.text("setup_finish"), action: finish) }
        }
        .scrollContentBackground(.hidden)
        .background { PhoneBackdrop(ground: ground, scene: preferences.background, shade: 0.76).ignoresSafeArea() }
        .navigationTitle(preferences.text(finish == nil ? "phone_appearance" : "setup_appearance"))
        .toolbarBackground(ground, for: .navigationBar)
        .toolbarBackground(.visible, for: .navigationBar)
        .toolbarColorScheme(.dark, for: .navigationBar)
    }

    @ViewBuilder
    private func appearanceRail(_ row: PhoneData.AppearanceRow, current: AppearanceDraft, ground: Color) -> some View {
        Text(preferences.text(row.label)).font(.headline)
        switch (row.id, row.component) {
        case ("appearance.presets", "carousel"):
            rail("preset", selected: current.matchesPreset(presetBackground: presetBackground(current.preset)) ? current.preset : nil,
                 anchor: current.preset, ids: PhoneAppearance.catalog.themeOrder,
                 name: { PhoneAppearance.themeName($0, preferences: preferences) },
                 change: { draft = current.pickPreset(id: $0, background: presetBackground($0)) }) { id in
                PhoneBackdrop(ground: PhoneAppearance.color(PhoneAppearance.catalog.themes[id]?.colors["lapis-900"]) ?? ground,
                              scene: presetBackground(id), shade: 0, portrait: false, maxPixelSize: 240)
            }
        case ("appearance.theme", "carousel"):
            rail("theme", selected: current.theme, anchor: current.theme, ids: PhoneAppearance.catalog.themeOrder,
                 name: { PhoneAppearance.themeName($0, preferences: preferences) },
                 change: { draft = current.pickTheme(id: $0, resolvedBackground: current.background) }) { id in
                let colors = PhoneAppearance.catalog.themes[id]?.colors
                HStack(spacing: 0) {
                    ForEach(["lapis-900", "lapis-800", "gold-400", "plaster-100"], id: \.self) { role in
                        PhoneAppearance.color(colors?[role]) ?? ground
                    }
                }
            }
        case ("appearance.background", "carousel"):
            rail("background", selected: current.background, anchor: current.background, ids: PhoneAppearance.catalog.backgroundChoices,
                 name: { PhoneAppearance.backgroundName($0, preferences: preferences) },
                 change: { draft = current.pickBackground(id: $0) }) { id in
                PhoneBackdrop(ground: ground, scene: id, shade: 0, portrait: false, maxPixelSize: 240)
            }
        default:
            EmptyView()
        }
    }

    private func rail<Swatch: View>(_ kind: String, selected: String?, anchor: String, ids: [String], name: @escaping (String) -> String,
                                    change: @escaping (String) -> Void,
                                    @ViewBuilder swatch: @escaping (String) -> Swatch) -> some View {
        ScrollViewReader { reader in
            ScrollView(.horizontal) {
                LazyHStack(alignment: .top, spacing: 9) {
                ForEach(ids, id: \.self) { id in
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
                    .accessibilityIdentifier("appearance.\(kind).\(id)")
                    .id(id)
                }
            }
            }.scrollIndicators(.hidden)
                .onAppear { reader.scrollTo(anchor, anchor: .center) }
        }
    }
}

struct PrayerOffsets: View {
    @Binding var preferences: PhonePreferences
    let schedule: PrayerSchedule

    var body: some View {
        let times = preferences.locationConfirmed ? schedule.day(at: .now, prefs: preferences) : nil
        Form {
            ForEach(preferences.prayerNames().indices, id: \.self) { index in
                PrayerMinuteControl(preferences: preferences, label: preferences.prayerNames()[index],
                                    value: $preferences.offsets[index], range: PhoneData.offsetRange(index), preview: times?[index])
            }
        }
        .navigationTitle(preferences.text(PhoneData.actionLabels["prayer.offsets"]!))
    }
}

struct PrayerMinuteControl: View {
    let preferences: PhonePreferences
    let label: String
    @Binding var value: Int
    let range: ClosedRange<Int>
    let preview: Date?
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
                    .frame(width: inputWidth)
                    .onChange(of: editing) { _, active in if active { draft = formatted } }
                Text(preview.map(preferences.time) ?? "—").foregroundStyle(.secondary)
                Spacer(minLength: 0)
                Stepper(label, value: Binding(get: { value }, set: { next in
                    editing = false
                    value = next
                }), in: range)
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
            let changelog = preferences.text(PhoneData.actionLabels["about.changelog"]!)
            NavigationLink(changelog) {
                AboutText(title: changelog, sections: PhoneData.changelog.map { release in
                    (release.title.value(preferences.arabic), release.changes.map { $0.value(preferences.arabic) })
                })
            }
            let credits = preferences.text(PhoneData.actionLabels["about.credits"]!)
            NavigationLink(credits) {
                AboutText(title: credits, sections: PhoneData.credits.map { section in
                    (section.title.value(preferences.arabic), section.items.map { $0.value(preferences.arabic) })
                })
            }
        }
        .navigationTitle(preferences.text(PhoneData.actionLabels["device.about"]!))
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
