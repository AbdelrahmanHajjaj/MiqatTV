import MiqatKit
import SwiftUI

struct HiddenPhoneUiBinding<Kind> {
    let id: String
    let state: String
    let reason: String
}

struct PhoneUiDefinition {
    let id: String
    let label: String
    let storageId: String
    let choices: [String]

    init(id: String, label: String, storageId: String? = nil, choices: [String] = []) {
        self.id = id
        self.label = label
        self.storageId = storageId ?? id
        self.choices = choices
    }

    func title(_ preferences: PhonePreferences) -> String { preferences.text(label) }
}

struct PhoneActionBinding {
    let definition: PhoneUiDefinition
    private let identifier: String?
    private let label: String?

    init(_ definition: PhoneUiDefinition, identifier: String? = nil, label: String? = nil) {
        self.definition = definition
        self.identifier = identifier
        self.label = label
    }

    func title(_ preferences: PhonePreferences) -> String { preferences.text(label ?? definition.label) }

    func button(_ preferences: PhonePreferences, title customTitle: String? = nil,
                role: ButtonRole? = nil, action: @escaping () -> Void) -> some View {
        Button(customTitle ?? title(preferences), role: role, action: action).accessibilityIdentifier(identifier ?? definition.id)
    }

    func identify<Content: View>(_ content: Content, option: String? = nil) -> some View {
        let base = identifier ?? definition.id
        return content.accessibilityIdentifier(option.map { "\(base).\($0)" } ?? base)
    }

    func link<Destination: View>(_ preferences: PhonePreferences, systemImage: String? = nil,
                                 @ViewBuilder destination: () -> Destination) -> some View {
        NavigationLink {
            destination()
        } label: {
            if let systemImage { Label(title(preferences), systemImage: systemImage) }
            else { Text(title(preferences)) }
        }
        .accessibilityIdentifier(identifier ?? definition.id)
    }

    func disclosure<Content: View>(_ preferences: PhonePreferences, expanded: Binding<Bool>,
                                   @ViewBuilder content: @escaping () -> Content) -> some View {
        DisclosureGroup(isExpanded: expanded, content: content) {
            Text(title(preferences)).accessibilityIdentifier(identifier ?? definition.id)
        }
    }
}

struct PhoneChoiceBinding {
    let definition: PhoneUiDefinition
    private let label: String?
    private let identifier: String?
    var choices: [String] { definition.choices }

    init(_ definition: PhoneUiDefinition, label: String? = nil, identifier: String? = nil) {
        self.definition = definition
        self.label = label
        self.identifier = identifier
    }

    func title(_ preferences: PhonePreferences) -> String { preferences.text(label ?? definition.label) }

    private func presented<Value: LosslessStringConvertible & Hashable>(_ source: Binding<Value>) -> Binding<Value> {
        guard let row = PhoneData.rows[definition.storageId] else { return source }
        return Binding(get: {
            let saved = source.wrappedValue
            return Value(row.presented(String(saved))) ?? saved
        }, set: { value in
            if row.presented(String(source.wrappedValue)) != String(value) { source.wrappedValue = value }
        })
    }

    func picker<Value: LosslessStringConvertible & Hashable, Options: View>(_ preferences: PhonePreferences, selection: Binding<Value>,
                                                @ViewBuilder options: () -> Options) -> some View {
        identify(Picker(title(preferences), selection: presented(selection)) { options() })
    }

    func picker<Value: LosslessStringConvertible & Hashable>(_ preferences: PhonePreferences, selection source: Binding<Value>,
                                 options: [(value: Value, label: String)]) -> some View {
        let selection = presented(source)
        return ViewThatFits(in: .horizontal) {
            identify(Picker(title(preferences), selection: selection) {
                ForEach(options.indices, id: \.self) { index in
                    Text(options[index].label).tag(options[index].value)
                }
            }
            .pickerStyle(.segmented)
            .fixedSize(horizontal: true, vertical: false))
            identify(VStack(alignment: .leading, spacing: 0) {
                ForEach(options.indices, id: \.self) { index in
                    let selected = options[index].value == selection.wrappedValue
                    Button {
                        selection.wrappedValue = options[index].value
                    } label: {
                        HStack {
                            Text(options[index].label)
                            Spacer()
                            if selected { Image(systemName: "checkmark").foregroundStyle(.tint).accessibilityHidden(true) }
                        }
                        .frame(minHeight: 44)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityAddTraits(selected ? .isSelected : [])
                }
            }
            .accessibilityElement(children: .contain)
            .accessibilityLabel(title(preferences)))
        }
    }

    func identify<Content: View>(_ content: Content, option: String? = nil) -> some View {
        let base = identifier ?? definition.id
        return content.accessibilityIdentifier(option.map { "\(base).\($0)" } ?? base)
    }
}

struct PhoneToggleBinding {
    let definition: PhoneUiDefinition
    let value: WritableKeyPath<PhonePreferences, Bool>
    var label: String? = nil

    func toggle(_ preferences: Binding<PhonePreferences>) -> some View {
        toggle(preferences, value: preferences[dynamicMember: value])
    }

    func toggle(_ preferences: Binding<PhonePreferences>, value isOn: Binding<Bool>) -> some View {
        PhoneLiveToggleBinding(definition: definition).toggle(preferences.wrappedValue, value: isOn, label: label)
    }
}

struct PhoneLiveToggleBinding {
    let definition: PhoneUiDefinition

    func toggle(_ preferences: PhonePreferences, value isOn: Binding<Bool>, label: String? = nil) -> some View {
        Toggle(preferences.text(label ?? definition.label), isOn: isOn)
            .accessibilityIdentifier(definition.id)
    }
}

struct PhoneNumberBinding {
    let definition: PhoneUiDefinition

    private var range: ClosedRange<Int> {
        let ui = UiContract.shared
        return Int(ui.minimum(id: definition.id))...Int(ui.maximum(id: definition.id))
    }

    private var step: Int { Int(UiContract.shared.numberStep(id: definition.id)) }

    func stepper<Label: View>(value: Binding<Int>, @ViewBuilder label: () -> Label) -> some View {
        Stepper(value: value, in: range, step: step) { label() }.accessibilityIdentifier(definition.id)
    }

    func minute(_ preferences: PhonePreferences, label: String, value: Binding<Int>, preview: Date?) -> some View {
        PrayerMinuteControl(preferences: preferences, label: label, value: value, range: range, preview: preview, step: step)
            .accessibilityIdentifier(definition.id)
    }
}

enum PhoneUi: SharedPhoneUiContract {
    static func bindFilesOpen() -> PhoneActionBinding { PhoneActionBinding(SharedPhoneUiDefinition.filesOpen) }
    static func bindFilesImport() -> PhoneActionBinding { PhoneActionBinding(SharedPhoneUiDefinition.filesImport) }
    static func bindFilesExport() -> PhoneActionBinding { PhoneActionBinding(SharedPhoneUiDefinition.filesExport) }
    static func bindFilesShare() -> PhoneActionBinding { PhoneActionBinding(SharedPhoneUiDefinition.filesShare) }
    static func bindFilesSelectAll() -> PhoneActionBinding { PhoneActionBinding(SharedPhoneUiDefinition.filesSelectAll) }
    static func bindFilesClear() -> PhoneActionBinding { PhoneActionBinding(SharedPhoneUiDefinition.filesClear) }
    static func bindFilesCategory() -> PhoneActionBinding { PhoneActionBinding(SharedPhoneUiDefinition.filesCategory) }
    static func bindFilesOverwrite() -> PhoneActionBinding { PhoneActionBinding(SharedPhoneUiDefinition.filesOverwrite) }
    static func bindPrayerLocation() -> PhoneChoiceBinding {
        PhoneChoiceBinding(SharedPhoneUiDefinition.prayerLocation, label: "phone_city", identifier: "miqat.location.city")
    }

    static func bindPrayerMethod() -> PhoneChoiceBinding { PhoneChoiceBinding(SharedPhoneUiDefinition.prayerMethod) }
    static func bindPrayerAsr() -> PhoneChoiceBinding { PhoneChoiceBinding(SharedPhoneUiDefinition.prayerAsr) }
    static func bindPrayerZone() -> PhoneChoiceBinding {
        PhoneChoiceBinding(SharedPhoneUiDefinition.prayerZone, label: "phone_zone", identifier: "miqat.location.timezone")
    }

    static func bindPrayerHijri() -> PhoneNumberBinding { PhoneNumberBinding(definition: SharedPhoneUiDefinition.prayerHijri) }
    static func bindPrayerToday() -> PhoneActionBinding { PhoneActionBinding(SharedPhoneUiDefinition.prayerToday, label: "phone_today") }
    static func bindPrayerOnline() -> PhoneActionBinding { PhoneActionBinding(SharedPhoneUiDefinition.prayerOnline) }
    static func bindRemindersEnabled() -> PhoneToggleBinding {
        PhoneToggleBinding(definition: SharedPhoneUiDefinition.remindersEnabled, value: \.alertsEnabled)
    }
    static func bindRemindersClose() -> PhoneChoiceBinding { PhoneChoiceBinding(SharedPhoneUiDefinition.remindersClose) }
    static func bindRemindersBefore() -> PhoneChoiceBinding { PhoneChoiceBinding(SharedPhoneUiDefinition.remindersBefore) }
    static func bindRemindersSpoken() -> PhoneToggleBinding {
        PhoneToggleBinding(definition: SharedPhoneUiDefinition.remindersSpoken, value: \.spokenReminder)
    }
    static func bindRemindersAdhan() -> PhoneToggleBinding {
        PhoneToggleBinding(definition: SharedPhoneUiDefinition.remindersAdhan, value: \.adhanEnabled)
    }
    static func bindRemindersAnnounce() -> PhoneToggleBinding {
        PhoneToggleBinding(definition: SharedPhoneUiDefinition.remindersAnnounce, value: \.timeAnnouncement)
    }
    static func bindRemindersPerPrayer() -> PhoneActionBinding {
        PhoneActionBinding(SharedPhoneUiDefinition.remindersPerPrayer)
    }
    static func bindPrayerAdhanFajr() -> PhoneToggleBinding {
        PhoneToggleBinding(definition: SharedPhoneUiDefinition.prayerAdhanFajr, value: \.prayerAlerts[0].adhanEnabled)
    }
    static func bindPrayerAdhanDhuhr() -> PhoneToggleBinding {
        PhoneToggleBinding(definition: SharedPhoneUiDefinition.prayerAdhanDhuhr, value: \.prayerAlerts[2].adhanEnabled)
    }
    static func bindPrayerAdhanAsr() -> PhoneToggleBinding {
        PhoneToggleBinding(definition: SharedPhoneUiDefinition.prayerAdhanAsr, value: \.prayerAlerts[3].adhanEnabled)
    }
    static func bindPrayerAdhanMaghrib() -> PhoneToggleBinding {
        PhoneToggleBinding(definition: SharedPhoneUiDefinition.prayerAdhanMaghrib, value: \.prayerAlerts[4].adhanEnabled)
    }
    static func bindPrayerAdhanIsha() -> PhoneToggleBinding {
        PhoneToggleBinding(definition: SharedPhoneUiDefinition.prayerAdhanIsha, value: \.prayerAlerts[5].adhanEnabled)
    }

    static func bindPrayerOffsets() -> PhoneActionBinding { PhoneActionBinding(SharedPhoneUiDefinition.prayerOffsets) }
    static func bindRemindersVoice() -> PhoneChoiceBinding {
        PhoneChoiceBinding(SharedPhoneUiDefinition.remindersVoice, label: "phone_voice")
    }

    static func bindRemindersFajrVoice() -> PhoneChoiceBinding { PhoneChoiceBinding(SharedPhoneUiDefinition.remindersFajrVoice) }
    static func bindRemindersVolume() -> PhoneNumberBinding { PhoneNumberBinding(definition: SharedPhoneUiDefinition.remindersVolume) }
    static func bindRadioStation() -> PhoneChoiceBinding { PhoneChoiceBinding(SharedPhoneUiDefinition.radioStation) }
    static func bindRadioPlayback() -> PhoneLiveToggleBinding {
        PhoneLiveToggleBinding(definition: SharedPhoneUiDefinition.radioPlayback)
    }
    static func bindRadioPlay() -> PhoneActionBinding { PhoneActionBinding(SharedPhoneUiDefinition.radioPlay) }
    static func bindRadioStop() -> PhoneActionBinding { PhoneActionBinding(SharedPhoneUiDefinition.radioStop) }
    static func bindRadioResume() -> PhoneToggleBinding {
        PhoneToggleBinding(definition: SharedPhoneUiDefinition.radioResume, value: \.radioResume,
                           label: "phone_radio_resume_after_adhan")
    }
    static func bindDisplayLanguage() -> PhoneChoiceBinding { PhoneChoiceBinding(SharedPhoneUiDefinition.displayLanguage) }
    static func bindDisplayDigits() -> PhoneChoiceBinding { PhoneChoiceBinding(SharedPhoneUiDefinition.displayDigits) }
    static func bindDisplayClock() -> PhoneChoiceBinding { PhoneChoiceBinding(SharedPhoneUiDefinition.displayClock) }
    static func bindDisplaySize() -> PhoneNumberBinding { PhoneNumberBinding(definition: SharedPhoneUiDefinition.displaySize) }
    static func bindDisplayOpenClock() -> PhoneActionBinding { PhoneActionBinding(SharedPhoneUiDefinition.displayOpenClock) }
    static func bindAppearancePresets() -> PhoneChoiceBinding { PhoneChoiceBinding(SharedPhoneUiDefinition.appearancePresets) }
    static func bindAppearanceAdvanced() -> PhoneActionBinding {
        PhoneActionBinding(SharedPhoneUiDefinition.appearanceAdvanced, identifier: "appearance.customize")
    }

    static func bindAppearanceTheme() -> PhoneChoiceBinding { PhoneChoiceBinding(SharedPhoneUiDefinition.appearanceTheme) }
    static func bindAppearanceBackground() -> PhoneChoiceBinding { PhoneChoiceBinding(SharedPhoneUiDefinition.appearanceBackground) }
    static func bindAppearanceApply() -> PhoneActionBinding { PhoneActionBinding(SharedPhoneUiDefinition.appearanceApply) }
    static func bindAppearanceCountdown() -> PhoneChoiceBinding { PhoneChoiceBinding(SharedPhoneUiDefinition.appearanceCountdown) }
    static func bindAppearancePrayers() -> PhoneChoiceBinding { PhoneChoiceBinding(SharedPhoneUiDefinition.appearancePrayers) }
    static func bindAppearanceReset() -> PhoneActionBinding { PhoneActionBinding(SharedPhoneUiDefinition.appearanceReset) }
    static func bindAppearanceLighting() -> PhoneNumberBinding { PhoneNumberBinding(definition: SharedPhoneUiDefinition.appearanceLighting) }
    static func bindAppearanceCycle() -> PhoneChoiceBinding { PhoneChoiceBinding(SharedPhoneUiDefinition.appearanceCycle) }
    static func bindAppearanceHome() -> PhoneActionBinding { PhoneActionBinding(SharedPhoneUiDefinition.appearanceHome) }
    static func bindAppearanceSkyMotion() -> PhoneToggleBinding {
        PhoneToggleBinding(definition: SharedPhoneUiDefinition.appearanceSkyMotion, value: \.skyMotion)
    }

    static func bindAppearancePrayerGlow() -> PhoneToggleBinding {
        PhoneToggleBinding(definition: SharedPhoneUiDefinition.appearancePrayerGlow, value: \.prayerGlow)
    }

    static func bindAppearanceReduceMotion() -> PhoneToggleBinding {
        PhoneToggleBinding(definition: SharedPhoneUiDefinition.appearanceReduceMotion, value: \.reduceMotion)
    }

    static func bindDeviceHealth() -> PhoneActionBinding {
        PhoneActionBinding(SharedPhoneUiDefinition.deviceHealth, label: "phone_device_health")
    }
    static func bindDeviceAbout() -> PhoneActionBinding { PhoneActionBinding(SharedPhoneUiDefinition.deviceAbout) }
    static func bindAboutChangelog() -> PhoneActionBinding { PhoneActionBinding(SharedPhoneUiDefinition.aboutChangelog) }
    static func bindAboutCredits() -> PhoneActionBinding { PhoneActionBinding(SharedPhoneUiDefinition.aboutCredits) }
    static func bindTestsCancel() -> PhoneActionBinding { PhoneActionBinding(SharedPhoneUiDefinition.testsCancel) }
    static func bindTestsOpen() -> PhoneActionBinding { PhoneActionBinding(SharedPhoneUiDefinition.testsOpen) }
    static func bindTestsPrayer() -> PhoneChoiceBinding { PhoneChoiceBinding(SharedPhoneUiDefinition.testsPrayer) }
    static func bindTestsAdhanShort() -> PhoneActionBinding { PhoneActionBinding(SharedPhoneUiDefinition.testsAdhanShort) }
    static func bindTestsAdhanFull() -> PhoneActionBinding { PhoneActionBinding(SharedPhoneUiDefinition.testsAdhanFull) }
    static func bindTestsSpoken() -> PhoneActionBinding { PhoneActionBinding(SharedPhoneUiDefinition.testsSpoken) }
    static func bindTestsAnnouncement() -> PhoneActionBinding { PhoneActionBinding(SharedPhoneUiDefinition.testsAnnouncement) }
    static func bindTestsBackground() -> PhoneActionBinding {
        PhoneActionBinding(SharedPhoneUiDefinition.testsBackground, label: "phone_test_background")
    }

    static func bindOffsetsFajr() -> PhoneNumberBinding { PhoneNumberBinding(definition: SharedPhoneUiDefinition.offsetsFajr) }
    static func bindOffsetsSunrise() -> PhoneNumberBinding { PhoneNumberBinding(definition: SharedPhoneUiDefinition.offsetsSunrise) }
    static func bindOffsetsDhuhr() -> PhoneNumberBinding { PhoneNumberBinding(definition: SharedPhoneUiDefinition.offsetsDhuhr) }
    static func bindOffsetsAsr() -> PhoneNumberBinding { PhoneNumberBinding(definition: SharedPhoneUiDefinition.offsetsAsr) }
    static func bindOffsetsMaghrib() -> PhoneNumberBinding { PhoneNumberBinding(definition: SharedPhoneUiDefinition.offsetsMaghrib) }
    static func bindOffsetsIsha() -> PhoneNumberBinding { PhoneNumberBinding(definition: SharedPhoneUiDefinition.offsetsIsha) }
    static func bindOffsetsReset() -> PhoneActionBinding { PhoneActionBinding(SharedPhoneUiDefinition.offsetsReset) }

}
