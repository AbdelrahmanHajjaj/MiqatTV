import Combine
import Foundation
import MiqatKit
import UserNotifications

struct PrayerAlert: Codable, Equatable {
    var enabled = true
    var mode = 2
    var before = 0
    private var savedBeforeExplicit: Bool?
    private var savedAdhanEnabled: Bool?
    var after = 0
    var days = 127
    var dayModes = Array(repeating: -1, count: 7)
    private var savedDayVolumes: [Int]?
    private var savedDayLengths: [Int]?
    var useDefaultAudio = true
    var audio = AdhanSelection(voice: "inherit")

    var beforeExplicit: Bool {
        get { savedBeforeExplicit ?? (before > 0) }
        set { savedBeforeExplicit = newValue }
    }

    var adhanEnabled: Bool {
        get { savedAdhanEnabled ?? true }
        set { savedAdhanEnabled = newValue }
    }

    var dayVolumes: [Int] {
        get { savedDayVolumes ?? Array(repeating: -5, count: 7) }
        set { savedDayVolumes = newValue }
    }

    var dayLengths: [Int] {
        get { savedDayLengths ?? Array(repeating: 0, count: 7) }
        set { savedDayLengths = newValue }
    }

    func beforeMinutes(_ defaultMinutes: Int) -> Int {
        Int(PhonePrayerRules.shared.beforeMinutes(prayerMinutes: Int32(before), explicit: beforeExplicit,
                                                   defaultMinutes: Int32(defaultMinutes)))
    }

    var valid: Bool {
        (0...4).contains(mode) && (0...60).contains(before) && (0...60).contains(after)
            && (0...127).contains(days) && dayModes.count == 7 && dayModes.allSatisfy { (-1...4).contains($0) }
            && dayVolumes.count == 7 && dayVolumes.allSatisfy { (-5...100).contains($0) && $0 % 5 == 0 }
            && dayLengths.count == 7 && dayLengths.allSatisfy { (0...100).contains($0) && $0 % 5 == 0 }
    }
}

struct QuietHours: Codable, Equatable {
    var enabled = false
    var start = 1320
    var end = 420
    var mode = 4

    var valid: Bool { (0...1439).contains(start) && (0...1439).contains(end) && [0, 3, 4].contains(mode) }
}

struct FastingAlerts: Codable, Equatable {
    var eve = false
    var eveMinute = 1200
    var suhoor = false
    var suhoorMinutes = 30
    var iftar = false
    var ramadan = true
    var ashura = false
    var arafah = false
    var whiteDays = false
    var mondayThursday = false

    var enabled: Bool { eve || suhoor || iftar }
    var valid: Bool { (5...120).contains(suhoorMinutes) && (0...1439).contains(eveMinute) }
}

@MainActor
final class PrayerNotifications: ObservableObject {
    static let shared = PrayerNotifications()
    @Published private(set) var authorization: UNAuthorizationStatus?
    @Published private(set) var scheduleFailed = false
    @Published private(set) var alertSoundsBlocked = false
    @Published private(set) var testDate: Date?
    @Published private(set) var schedulingTest = false
    @Published private(set) var testFailed = false
    private let center = UNUserNotificationCenter.current()
    private var pending: (id: UUID, work: Task<Bool, Never>)?
    private var testCancelled = false
    private var mayRestoreTest = true
    private var testPrayer: Int?
    private static let schedulePrefix = "miqat.schedule."

    var permission: UNAuthorizationStatus { authorization ?? .notDetermined }
    var permissionMissing: Bool { permission == .denied || alertSoundsBlocked }

    func authorize() async -> Bool {
        do {
            let allowed = try await center.requestAuthorization(options: [.alert, .sound])
            authorization = await center.notificationSettings().authorizationStatus
            return allowed
        } catch {
            return false
        }
    }

    @discardableResult
    func refresh(preferences: PhonePreferences, schedule: PrayerSchedule) -> Task<Bool, Never> {
        let previous = pending?.work
        previous?.cancel()
        let id = UUID()
        let work = Task { [weak self] in
            _ = await previous?.value
            guard let self else { return false }
            defer { if self.pending?.id == id { self.pending = nil } }
            guard !Task.isCancelled else { return false }
            return await self.reconcile(preferences: preferences, schedule: schedule)
        }
        pending = (id, work)
        return work
    }

    func cancelTest() {
        mayRestoreTest = false
        testCancelled = true
        testPrayer = nil
        testDate = nil
        testFailed = false
        removeTestNotifications()
    }

    private func removeTestNotifications() {
        center.removePendingNotificationRequests(withIdentifiers: [AdhanNotification.testID])
        center.removeDeliveredNotifications(withIdentifiers: [AdhanNotification.testID])
    }

    func startTest(preferences: PhonePreferences, adhan: Bool,
                   prayer: Int = Int(PhoneTestPreview.companion.defaultPrayer)) {
        guard PhoneTestPreview.companion.isPrayer(index: Int32(clamping: prayer)),
              !schedulingTest, testDate.map({ $0 <= .now }) != false else { return }
        cancelTest()
        testCancelled = false
        testPrayer = adhan ? prayer : nil
        schedulingTest = true
        Task { await scheduleTest(preferences: preferences, adhan: adhan, prayer: prayer) }
    }

    private func scheduleTest(preferences: PhonePreferences, adhan: Bool, prayer: Int) async {
        defer { schedulingTest = false }
        guard !testCancelled else { return }
        let allowed = await authorize()
        guard !testCancelled, !Task.isCancelled else { return }
        guard allowed else { testFailed = true; return }
        let audible = await center.notificationSettings().soundSetting == .enabled
        guard !testCancelled, !Task.isCancelled else { return }
        let when = Date.now.addingTimeInterval(30)
        let content = UNMutableNotificationContent()
        content.title = preferences.text(adhan ? "phone_test_adhan" : "phone_test_notification")
        content.sound = PrayerNotificationRequest.shortSound
        content.userInfo["adhanTime"] = when.timeIntervalSince1970 * 1000
        if adhan && audible {
            content.userInfo["adhanPrayer"] = prayer
        }
        do {
            try await center.add(UNNotificationRequest(identifier: AdhanNotification.testID, content: content,
                trigger: UNTimeIntervalNotificationTrigger(timeInterval: 30, repeats: false)))
            if testCancelled || Task.isCancelled { removeTestNotifications(); return }
            testDate = when
        } catch {
            if !testCancelled && !Task.isCancelled { testFailed = true }
        }
    }

    func claimAdhan(_ request: AdhanNotification, preferences: PhonePreferences, schedule: PrayerSchedule) -> AdhanSelection? {
        let now = Date.now
        let rules = PhonePrayerRules.shared
        guard rules.due(time: request.time, now: now.timeIntervalSince1970 * 1000) else { return nil }
        let selection: AdhanSelection
        if request.isTest {
            guard PhoneTestPreview.companion.isPrayer(index: Int32(request.prayer)), !testCancelled, !schedulingTest,
                  testPrayer.map({ $0 == request.prayer }) != false,
                  testDate.map({ abs($0.timeIntervalSince1970 * 1000 - request.time) < 0.5 }) != false else { return nil }
            mayRestoreTest = false
            selection = preferences.adhan.forPrayer(request.prayer, settings: preferences.prayerAlerts[request.prayer])
        } else {
            guard preferences.locationConfirmed, preferences.alertsEnabled, preferences.valid else { return nil }
            let start = Date(timeIntervalSince1970: request.time / 1000 - 1)
            let plan = Self.plans(preferences, schedule: schedule, now: start, days: -1...1).first { plan in
                plan.adhan != nil && plan.event.time == request.time && Int(plan.event.prayer) == request.prayer
                    && Self.schedulePrefix + plan.event.id == request.identifier
            }
            guard let scheduled = plan?.adhan else { return nil }
            selection = scheduled
        }
        return PhoneStore.shared.claimAdhan(request.claimID) ? selection : nil
    }

    private func reconcile(preferences: PhonePreferences, schedule: PrayerSchedule) async -> Bool {
        let permissions = await center.notificationSettings()
        let existing = await center.pendingNotificationRequests()
        if !Task.isCancelled, mayRestoreTest,
           let request = existing.first(where: { $0.identifier == AdhanNotification.testID }),
           let trigger = request.trigger as? UNTimeIntervalNotificationTrigger, !trigger.repeats {
            let delivery = (request.content.userInfo["adhanTime"] as? Double).map { Date(timeIntervalSince1970: $0 / 1000) }
            if let deadline = delivery ?? trigger.nextTriggerDate(), deadline > .now {
                testPrayer = AdhanNotification(request)?.prayer
                testDate = deadline
                mayRestoreTest = false
            }
        }
        let previousBefore = PhoneStore.shared.readScheduledBeforeReminders()
        let hasWidget: Bool
        if preferences.locationConfirmed && !Task.isCancelled {
            hasWidget = await PrayerBackgroundRefresh.hasPrayerWidget()
        } else {
            hasWidget = false
        }
        guard !Task.isCancelled else { return false }
        let nowMs = Date.now.timeIntervalSince1970 * 1000
        let elapsedBefore = previousBefore.filter { $0.value <= nowMs && nowMs - $0.value < 3_600_000 }
        var knownBefore = previousBefore.filter { nowMs - $0.value < 3_600_000 }
        defer {
            if knownBefore != previousBefore { PhoneStore.shared.saveScheduledBeforeReminders(knownBefore) }
        }
        authorization = permissions.authorizationStatus
        let ours = existing.filter { $0.identifier.hasPrefix(Self.schedulePrefix) }
        guard preferences.locationConfirmed, preferences.valid,
              [.authorized, .provisional, .ephemeral].contains(permissions.authorizationStatus) else {
            center.removePendingNotificationRequests(withIdentifiers: ours.map(\.identifier))
            knownBefore = elapsedBefore
            PrayerBackgroundRefresh.schedule(enabled: preferences.valid && hasWidget)
            scheduleFailed = false
            alertSoundsBlocked = false
            return true
        }

        let now = Date.now
        PrayerBackgroundRefresh.schedule(enabled: hasWidget || preferences.alertsEnabled || preferences.fastingAlerts.enabled)
        let delivered = Set(await center.deliveredNotifications().map { $0.request.identifier })
        guard !Task.isCancelled else { return false }
        let requests = Self.plans(preferences, schedule: schedule, now: now)
            .filter {
                let id = Self.schedulePrefix + $0.event.id
                return !delivered.contains(id) && elapsedBefore[id] == nil
            }.prefix(60).map { plan in
            PrayerNotificationRequest(id: Self.schedulePrefix + plan.event.id, time: plan.event.time,
                title: plan.title, body: plan.body, audible: plan.audible,
                adhanPrayer: plan.adhan != nil && permissions.soundSetting == .enabled ? Int(plan.event.prayer) : nil,
                announcedClip: plan.announcedClip)
        }
        alertSoundsBlocked = permissions.soundSetting == .disabled && requests.contains(where: \.audible)
        let ids = Set(requests.map(\.id))
        knownBefore = knownBefore.filter { elapsedBefore[$0.key] != nil || ids.contains($0.key) }
        let existingByID = Dictionary(ours.map { ($0.identifier, $0) }, uniquingKeysWith: { first, _ in first })
        center.removePendingNotificationRequests(withIdentifiers: existingByID.keys.filter { !ids.contains($0) })
        scheduleFailed = false
        for request in requests {
            guard !Task.isCancelled else { return false }
            let before = request.id.hasPrefix(Self.schedulePrefix + "phone:before:")
            if before, let previous = previousBefore[request.id], previous <= Date.now.timeIntervalSince1970 * 1000 {
                knownBefore[request.id] = previous
                center.removePendingNotificationRequests(withIdentifiers: [request.id])
                continue
            }
            if let pending = existingByID[request.id], request.matches(pending) {
                if before { knownBefore[request.id] = request.time }
                continue
            }
            guard request.date > .now else { continue }
            do {
                try await center.add(request.makeRequest())
                if before { knownBefore[request.id] = request.time }
            } catch {
                scheduleFailed = true
            }
        }
        return !scheduleFailed
    }

    private struct Plan {
        let event: ReminderEvent
        let title: String
        let body: String
        let audible: Bool
        var adhan: AdhanSelection?
        var announcedClip: String?
    }

    private static func plans(_ prefs: PhonePreferences, schedule: PrayerSchedule, now: Date,
                              days: ClosedRange<Int> = -1...7) -> [Plan] {
        let calendar = PrayerSchedule.civilCalendar(prefs)
        let today = calendar.startOfDay(for: now)
        let nowMs = now.timeIntervalSince1970 * 1000
        var plans: [Plan] = []
        for offset in days {
            guard let date = calendar.prayerDayStart(adding: offset, to: today) else { continue }
            let times = schedule.day(at: date, prefs: prefs)
            let weekday = calendar.component(.weekday, from: date) - 1
            if prefs.alertsEnabled, let times {
                let alerts = prefs.prayerAlerts
                let modes = alerts.enumerated().map { index, setting -> Int in
                    index != 1 && setting.enabled ? setting.mode : 0
                }
                let events = PhonePrayerRules.shared.futureDayEvents(times: PrayerSchedule.kotlinTimes(times), now: nowMs,
                    modes: kotlinInts(modes), before: kotlinInts(alerts.enumerated().map {
                        $0.offset == 1 ? 0 : $0.element.beforeMinutes(prefs.beforeReminder)
                    }),
                    after: kotlinInts(alerts.map(\.after)))
                for event in events {
                    let index = Int(event.prayer)
                    let alert = alerts[index]
                    let timing = PrayerNotificationRequest.localTiming(prayerTime: event.prayerTime,
                        eventTime: event.time, calendar: calendar)
                    let dayMode = PhonePrayerRules.shared.effectiveMode(mode: Int32(alert.mode),
                        enabled: alert.enabled, dayMode: Int32(alert.dayModes[timing.weekday]))
                    let quiet = prefs.quietHours
                    let eligible = Int32(ReminderRules.shared.alertMode(mode: Double(dayMode), weekday: Double(timing.weekday),
                        daysMask: Double(alert.days), minute: Double(timing.minute), quiet: quiet.enabled,
                        start: Double(quiet.start), end: Double(quiet.end), quietMode: Double(quiet.mode)))
                    let selection = prefs.adhan.forPrayer(index, settings: alert, weekday: timing.weekday)
                    let audibleAdhan = selection.level > 0
                    let call = event.kind == "call"
                    let mode = call ? PhonePrayerRules.shared.callMode(mode: eligible, adhan: prefs.adhanEnabled,
                        prayerAdhan: alert.adhanEnabled, audibleAdhan: audibleAdhan) : eligible
                    guard mode > 0 else { continue }
                    let key = event.kind == "before" ? "phone_advance_title" : event.kind == "after" ? "phone_after_title" : "phone_adhan_title"
                    let friday = timing.weekday == 5
                    let fullAdhan = mode == 2 && call
                    let audible = mode == 1 || mode == 2 && (!fullAdhan || audibleAdhan)
                    let clip = PhonePrayerRules.shared.announcementClip(kind: event.kind, mode: mode, prayer: event.prayer,
                        friday: friday, spoken: prefs.spokenReminder, announce: prefs.timeAnnouncement)
                    let name = clip?.hasSuffix("_jumuah") == true ? prefs.text("jumuah") : prefs.prayerNames()[index]
                    let title = prefs.text(key).replacingOccurrences(of: "%s", with: name)
                    plans.append(.init(event: event, title: title, body: prefs.time(times[index]),
                                       audible: audible, adhan: fullAdhan && audible ? selection : nil, announcedClip: clip))
                }
            }
            plans.append(contentsOf: fastingPlans(prefs, calendar: calendar, date: date, times: times, weekday: weekday)
                .filter { $0.event.time > nowMs })
        }
        return plans.sorted { $0.event.time == $1.event.time ? $0.event.id < $1.event.id : $0.event.time < $1.event.time }
    }

    private static func fastingPlans(_ prefs: PhonePreferences, calendar: Calendar, date: Date, times: [Date]?, weekday: Int) -> [Plan] {
        let options = prefs.fastingAlerts
        guard options.enabled,
              let corrected = calendar.date(byAdding: .day, value: prefs.hijriOffset, to: date) else { return [] }
        let hijri = PrayerSchedule.hijriCalendar(prefs).dateComponents([.month, .day], from: corrected)
        guard let month = hijri.month, let day = hijri.day else { return [] }
        let eve = options.eve ? calendar.fastingEve(before: date, minute: options.eveMinute) : nil
        let optionsCore = FastingPreferences(ramadan: options.ramadan, ashura: options.ashura, arafah: options.arafah,
            whiteDays: options.whiteDays, mondayThursday: options.mondayThursday,
            suhoorMinutes: options.suhoor ? Int32(options.suhoorMinutes) : 0, iftar: options.iftar,
            eveMinutes: options.eve ? KotlinInt(value: Int32(options.eveMinute)) : nil)
        let events = FastingRules.shared.events(month: Int32(month), day: Int32(day), weekday: Int32(weekday),
            fajr: times.map { $0[0].timeIntervalSince1970 * 1000 } ?? .nan,
            maghrib: times.map { $0[4].timeIntervalSince1970 * 1000 } ?? .nan,
            preferences: optionsCore, fastDayStart: Int64(date.timeIntervalSince1970 * 1000),
            eve: eve.map { KotlinLong(value: Int64($0.timeIntervalSince1970 * 1000)) })
        return events.map { event in
            if event.kind == "fasting-eve" {
                return .init(event: event, title: prefs.text("phone_fasting_eve_notice"), body: prefs.hijriDate(date), audible: true)
            }
            let suhoor = event.kind == "suhoor"
            let time = prefs.time(Date(timeIntervalSince1970: event.prayerTime / 1000))
            return .init(event: event, title: prefs.text(suhoor ? "phone_suhoor_notice" : "phone_iftar_notice"),
                         body: prefs.text(suhoor ? "phone_suhoor_time" : "phone_iftar_time").replacingOccurrences(of: "%s", with: time),
                         audible: true)
        }
    }

    private static func kotlinInts(_ values: [Int]) -> KotlinIntArray {
        let array = KotlinIntArray(size: Int32(values.count))
        for (index, value) in values.enumerated() { array.set(index: Int32(index), value: Int32(value)) }
        return array
    }
}
