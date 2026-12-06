import MiqatKit
import SwiftUI

struct PhoneTestSettings: View {
    @EnvironmentObject private var audio: PhoneAdhan
    @EnvironmentObject private var library: AdhanLibrary
    @AppStorage("tests.prayer") private var selected = Int(PhoneTestPreview.companion.defaultPrayer)
    @State private var failed = false
    let preferences: PhonePreferences
    @ObservedObject var notifications: PrayerNotifications

    private var prayer: Int {
        PhoneTestPreview.companion.isPrayer(index: Int32(clamping: selected))
            ? selected : Int(PhoneTestPreview.companion.defaultPrayer)
    }

    var body: some View {
        Form {
            Section {
                PhoneTestControls(preferences: preferences, notifications: notifications) {
                    let chooser = PhoneUi.bindTestsPrayer()
                    chooser.picker(preferences, selection: Binding(get: { prayer }, set: { selected = $0 })) {
                        ForEach(chooser.choices, id: \.self) { choice in
                            if let index = Int(choice) { Text(preferences.prayerNames()[index]).tag(index) }
                        }
                    }
                    PhoneUi.bindTestsAdhanShort().button(preferences) { sample(.adhanShort) }
                    PhoneUi.bindTestsAdhanFull().button(preferences) { sample(.adhanFull) }
                    PhoneUi.bindTestsSpoken().button(preferences) { sample(.spoken) }
                    PhoneUi.bindTestsAnnouncement().button(preferences) { sample(.announcement) }
                    PhoneUi.bindTestsBackground().button(preferences) {
                        failed = false
                        notifications.startTest(preferences: preferences, adhan: true, prayer: prayer)
                    }
                }
                if failed {
                    Text(preferences.text("phone_test_failed")).foregroundStyle(.secondary)
                        .accessibilityIdentifier("phone.test.preview-failed")
                }
            }
        }
        .navigationTitle(PhoneUi.bindTestsOpen().title(preferences))
        .onDisappear { if audio.isTest { audio.stop(previewOnly: true) } }
    }

    private func sample(_ kind: PhoneTestPreview) {
        var selection = preferences.adhan.forPrayer(prayer, settings: preferences.prayerAlerts[prayer])
        selection.length = 100
        if let notice = kind.noticeKind {
            let calendar = PrayerSchedule.civilCalendar(preferences)
            let friday = calendar.component(.weekday, from: .now) == 6
            let clip = PhonePrayerRules.shared.announcementClip(kind: notice, mode: 1, prayer: Int32(prayer),
                friday: friday, spoken: true, announce: true)
            guard let clip, let url = PrayerNotificationRequest.spokenURL(clip) else { failed = true; return }
            failed = !audio.play(url: url, name: preferences.prayerNames()[prayer], selection: selection, test: true)
        } else {
            let fallback = prayer == 0 ? PhoneData.defaultFajrVoice : AdhanPreferences.defaultVoice
            let voice = library.url(selection.voice) == nil ? fallback : selection.voice
            guard let url = library.url(voice) else { failed = true; return }
            failed = !audio.play(url: url, name: library.name(voice, preferences: preferences), selection: selection,
                                 test: true, maxSeconds: Int(kind.maxSeconds))
        }
    }
}

struct PhoneTestControls<Actions: View>: View {
    @EnvironmentObject private var audio: PhoneAdhan
    @State private var expiredTestDate: Date?
    let preferences: PhonePreferences
    @ObservedObject var notifications: PrayerNotifications
    @ViewBuilder let actions: () -> Actions

    var body: some View {
        if audio.isTest {
            Text(preferences.text("phone_test_running")).accessibilityIdentifier("phone.test.playing")
                .accessibilityValue(audio.prayer.map { preferences.prayerNames()[$0] } ?? "")
            PhoneUi.bindTestsCancel().button(preferences, title: preferences.text("phone_stop"), action: cancel)
        } else if notifications.schedulingTest {
            ProgressView()
            PhoneUi.bindTestsCancel().button(preferences, action: cancel)
        } else if let date = notifications.testDate, date != expiredTestDate, date > .now {
            TimelineView(.periodic(from: .now, by: 1)) { context in
                let seconds = Int(ceil(date.timeIntervalSince(context.date)))
                let pending = preferences.text("phone_test_pending").replacingOccurrences(of: "%s",
                    with: preferences.displayDigits(String(seconds)))
                Text(seconds > 0 ? pending : preferences.text("phone_test_sent"))
                    .accessibilityIdentifier("phone.test.countdown")
                    .onChange(of: seconds <= 0, initial: true) { _, expired in
                        if expired { expiredTestDate = date }
                    }
            }
            PhoneUi.bindTestsCancel().button(preferences, action: cancel)
        } else {
            if notifications.testDate != nil { Text(preferences.text("phone_test_sent")) }
            actions()
        }
        if notifications.testFailed { Text(preferences.text("phone_test_failed")).foregroundStyle(.secondary) }
    }

    private func cancel() {
        notifications.cancelTest()
        if audio.isTest { audio.stop() }
    }
}
