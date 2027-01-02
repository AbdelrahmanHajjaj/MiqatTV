import AVFoundation
import Combine
import CoreLocation
import MiqatKit
import SwiftUI
import UserNotifications

@MainActor
struct PhoneRoot: View {
    let delegate: PhoneApplicationDelegate
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.colorScheme) private var systemScheme
    @StateObject private var store = PhoneStore.shared
    @StateObject private var notifications = PrayerNotifications.shared
    @StateObject private var library = AdhanLibrary()
    @StateObject private var adhan: PhoneAdhan
    @StateObject private var radio: QuranRadio
    @StateObject private var tvs = PairedTVs.shared
    @State private var tab = "prayer"
    @State private var prayerPath: [PrayerHome.Destination] = []
    @State private var calendarDay: Date?
    @State private var calendarVisit = 0
    @State private var setup = false
    @State private var showAdhan = false
    private let schedule = PrayerSchedule.shared

    init(delegate: PhoneApplicationDelegate, adhan: @autoclosure @escaping () -> PhoneAdhan,
         radio: @autoclosure @escaping () -> QuranRadio) {
        self.delegate = delegate
        _adhan = StateObject(wrappedValue: adhan())
        _radio = StateObject(wrappedValue: radio())
    }

    private var settings: Binding<PhonePreferences> {
        Binding(get: { shown }, set: { _ = store.save($0) })
    }

    /// The saved settings with the phone's current appearance, for display.
    private var shown: PhonePreferences {
        var result = store.preferences
        result.systemLight = systemScheme == .light
        return result
    }

    private var scheme: ColorScheme? {
        store.preferences.mode == "system" ? nil : store.preferences.light ? .light : .dark
    }

    var body: some View {
        let shown = self.shown
        Group {
            TabView(selection: $tab) {
                NavigationStack { QiblaView(preferences: shown) }
                    .tabItem { Label(shown.text("phone_qibla"), systemImage: "location.north.line") }
                    .tag("qibla")
                NavigationStack {
                    HijriMonth(preferences: shown, schedule: schedule, selectedDay: calendarDay).id(calendarVisit)
                }
                .tabItem { Label(shown.text("phone_calendar_short"), systemImage: "calendar") }
                .tag("calendar")
                NavigationStack(path: $prayerPath) {
                    PrayerHome(preferences: settings, schedule: schedule, openCalendar: { day in
                        calendarDay = day
                        tab = "calendar"
                    }, resumeSetup: { setup = true })
                }
                .tabItem { Label(store.preferences.text("phone_home"), systemImage: "sun.horizon") }
                .tag("prayer")
                NavigationStack { YourTVs(preferences: shown) }
                    .tabItem { Label(store.preferences.text("tvs"), systemImage: "tv") }
                    .tag("tvs")
                NavigationStack {
                    PhoneSettings(preferences: settings, schedule: schedule, notifications: notifications,
                                  startSetup: {
                                      tab = "prayer"
                                      setup = true
                                  }, openHome: {
                                      prayerPath.removeAll()
                                      tab = "prayer"
                                  })
                }
                .tabItem { Label(store.preferences.text("settings"), systemImage: "gearshape") }
                .tag("settings")
            }
            .environment(\.layoutDirection, store.preferences.arabic ? .rightToLeft : .leftToRight)
            .environment(\.locale, Locale(identifier: store.preferences.arabic ? "ar" : "en"))
            .modifier(PhoneDisplayScale(preferences: store.preferences))
            .tint(PhoneAppearance.color("gold-400", preferences: shown))
            .preferredColorScheme(scheme)
            .onChange(of: tab) { previous, current in
                // Every visit opens on today, or on the day picked on Home.
                if current == "calendar" { calendarVisit += 1 }
                else if previous == "calendar" { calendarDay = nil }
            }
            .sheet(isPresented: $setup) {
                NavigationStack {
                    PhoneSetup(preferences: settings, schedule: schedule, notifications: notifications)
                }
                .interactiveDismissDisabled()
            }
            .onAppear {
                if store.loadIfNeeded(), !store.preferences.setupStarted { setup = true }
                delegate.handleAdhan = handleAdhan
                adhan.onPlayback = { radio.pauseForAdhan($0, preferences: store.preferences) }
                adhan.onPlaybackEnded = { radio.adhanEnded(store.preferences) }
                if scenePhase == .active { delegate.presentPendingAdhan() }
            }
            .fullScreenCover(isPresented: $showAdhan) {
                AdhanPlayback(preferences: shown)
            }
            .onChange(of: adhan.prayer) { _, prayer in
                if prayer == nil {
                    if store.preferences.callClose == 0 { showAdhan = false }
                } else if store.preferences.adhan.showScreen && !setup { showAdhan = true }
            }
            .onChange(of: store.preferences, initial: true) { _, prefs in
                refreshAlerts()
                radio.updatePreferences(prefs, adhanPlaying: adhan.prayer != nil)
            }
            .onChange(of: notifications.permission) { _, _ in refreshAlerts() }
            .onReceive(library.removedRecording, perform: removeVoiceReferences)
            .onOpenURL { url in if url.scheme == "miqat" && url.host == "prayer" { tab = "prayer" } }
            .onChange(of: scenePhase) { _, phase in
                if phase == .active {
                    delegate.presentPendingAdhan()
                    delegate.travel.update(store.preferences)
                    delegate.travel.refresh()
                    refreshAlerts()
                }
                if phase == .background { adhan.stop(previewOnly: true) }
            }
            .onReceive(NotificationCenter.default.publisher(for: UIApplication.significantTimeChangeNotification)
                .merge(with: NotificationCenter.default.publisher(for: NSLocale.currentLocaleDidChangeNotification))) { _ in
                refreshAlerts()
            }
            .onReceive(NotificationCenter.default.publisher(for: AVAudioSession.interruptionNotification)
                .receive(on: RunLoop.main)) { event in
                if (event.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt) == AVAudioSession.InterruptionType.began.rawValue {
                    radio.pause()
                    adhan.stop()
                }
            }
            .onReceive(NotificationCenter.default.publisher(for: AVAudioSession.routeChangeNotification)
                .receive(on: RunLoop.main)) { event in
                if (event.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt)
                    == AVAudioSession.RouteChangeReason.oldDeviceUnavailable.rawValue {
                    radio.pause()
                    adhan.pauseForRouteChange()
                }
            }
            .environmentObject(adhan)
            .environmentObject(library)
            .environmentObject(radio)
            .environmentObject(tvs)
            .environmentObject(notifications)
            .environment(\.requestBackgroundLocation, { delegate.travel.requestBackground() })
            .alert(store.preferences.text("phone_save_failed"), isPresented: $store.saveFailed) {
                Button(store.preferences.text("done"), role: .cancel) {}
            }
        }
    }

    private func refreshAlerts() {
        guard store.loadIfNeeded() else { return }
        schedule.publishWidget(preferences: store.preferences)
        notifications.refresh(preferences: store.preferences, schedule: schedule)
    }

    private func removeVoiceReferences(_ id: String) {
        var prefs = store.preferences
        if prefs.adhan.selection.voice == id { prefs.adhan.selection.voice = AdhanPreferences.defaultVoice }
        if prefs.adhan.fajrVoice == id { prefs.adhan.fajrVoice = PhoneData.defaultFajrVoice }
        for index in prefs.prayerAlerts.indices where prefs.prayerAlerts[index].audio.voice == id {
            prefs.prayerAlerts[index].audio.voice = "inherit"
        }
        if prefs != store.preferences { store.save(prefs) }
    }

    private func handleAdhan(_ request: AdhanNotification, tapped: Bool) -> Bool {
        if tapped { tab = "prayer" }
        if adhan.playingAdhan == request.claimID && adhan.prayer != nil {
            if tapped && !setup { showAdhan = true }
            return true
        }
        let prefs = store.preferences
        if request.isTest && adhan.prayer != nil && !adhan.isTest { return true }
        guard let selection = notifications.claimAdhan(request, preferences: prefs, schedule: schedule) else { return false }
        let index = request.prayer
        let fallback = index == 0 ? PhoneData.defaultFajrVoice : AdhanPreferences.defaultVoice
        let prayerTime = Date(timeIntervalSince1970: request.time / 1000)
        let title = request.isTest ? prefs.text("phone_test_adhan")
            : prefs.prayerNames()[index] + " · " + prefs.time(prayerTime)
        let artwork = PhoneRemotePlayback.artwork(prefs)
        let candidates = selection.voice == fallback ? [fallback] : [selection.voice, fallback]
        for voice in candidates {
            guard let url = library.url(voice),
                  adhan.play(url: url, name: library.name(voice, preferences: prefs), selection: selection,
                             prayer: index, claimID: request.claimID, mediaTitle: title, artwork: artwork,
                             test: request.isTest) else { continue }
            if tapped && !setup { showAdhan = true }
            return true
        }
        return false
    }
}

@MainActor
final class PhoneApplicationDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    var handleAdhan: ((AdhanNotification, Bool) -> Bool)?
    private var pendingAdhan: AdhanNotification?
    private var travelPreferences: AnyCancellable?
    let travel = TravelLocation()
    func application(_ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        TVPackageDownload.discardAbandonedPackages()
        UNUserNotificationCenter.current().delegate = self
        PrayerBackgroundRefresh.register()
        travel.authorizationChanged = { [weak self] in self?.travel.update(PhoneStore.shared.preferences) }
        travel.didLocate = { fix, useSystemZone in
            let store = PhoneStore.shared
            var prefs = store.preferences
            guard prefs.locationConfirmed, prefs.automaticLocation || prefs.travelRefresh else { return }
            let point = fix.coordinate
            let city = PhoneData.closestCity(latitude: point.latitude, longitude: point.longitude).id
            let coordinates = PhonePreferences.Coordinates(latitude: point.latitude, longitude: point.longitude)
            let zone = useSystemZone ? "" : prefs.zoneID
            guard prefs.cityID != city || prefs.custom != coordinates || prefs.zoneID != zone else { return }
            prefs.cityID = city
            prefs.custom = coordinates
            prefs.zoneID = zone
            store.save(prefs)
            PrayerNotifications.shared.refresh(preferences: store.preferences, schedule: PrayerSchedule.shared)
            PrayerSchedule.shared.publishWidget(preferences: store.preferences)
        }
        travelPreferences = PhoneStore.shared.$preferences.sink { [weak self] prefs in
            self?.travel.update(prefs)
        }
        return true
    }

    nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification) async
        -> UNNotificationPresentationOptions {
        let fallback: UNNotificationPresentationOptions = [.banner, .list, .sound]
        guard let request = AdhanNotification(notification.request),
              await center.notificationSettings().soundSetting == .enabled else {
            return fallback
        }
        let handled = await MainActor.run { self.handleAdhan?(request, false) ?? false }
        return handled ? [.banner, .list] : fallback
    }

    nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse) async {
        guard response.actionIdentifier == UNNotificationDefaultActionIdentifier,
              let request = AdhanNotification(response.notification.request),
              await center.notificationSettings().soundSetting == .enabled else { return }
        await MainActor.run {
            self.pendingAdhan = request
            if UIApplication.shared.applicationState == .active { self.presentPendingAdhan() }
        }
    }

    func presentPendingAdhan() {
        guard let handleAdhan, let pendingAdhan else { return }
        self.pendingAdhan = nil
        _ = handleAdhan(pendingAdhan, true)
    }
}

struct PrayerHome: View {
    enum Destination: Hashable {
        case location
        case prayerAlert(Int)
    }

    @Environment(\.scenePhase) private var appearanceScene
    @Environment(\.accessibilityReduceMotion) private var systemReducesMotion
    @Environment(\.dynamicTypeSize) private var textSize
    @EnvironmentObject private var audio: PhoneAdhan
    @EnvironmentObject private var radio: QuranRadio
    @EnvironmentObject private var notifications: PrayerNotifications
    @Binding var preferences: PhonePreferences
    let schedule: PrayerSchedule
    let openCalendar: (Date?) -> Void
    var resumeSetup: (() -> Void)?
    @StateObject private var location = PhoneLocation()
    @State private var showPlayback = false
    @State private var showRadio = false
    @State private var visible = false
    @State private var rotation: RotationState?
    private static let rotationChoices = AppearanceRotation.shared.nativeChoices(
        themes: PhoneUi.bindAppearanceTheme().choices, backgrounds: PhoneUi.bindAppearanceBackground().choices)

    private var appearance: PhonePreferences {
        guard preferences.appearanceCycle > 0, let rotation,
              rotation.matches(theme: preferences.theme, background: preferences.background,
                               minutes: Int32(preferences.appearanceCycle), preset: nil) else { return preferences }
        var result = preferences
        result.theme = rotation.theme
        result.background = rotation.background
        return result
    }
    private var ground: Color { PhoneAppearance.color("lapis-900", preferences: appearance) }
    private var ink: Color { PhoneAppearance.color("plaster-100", preferences: appearance) }
    private var accent: Color { PhoneAppearance.color("gold-400", preferences: appearance) }
    private var secondaryText: AnyShapeStyle { PhoneAppearance.secondaryArtworkText(appearance) }
    /// The colours of the text over the landscape.
    private var tone: PhonePreferences { PhoneAppearance.tone(appearance, over: scene) }
    private var moving: Bool { !systemReducesMotion && !preferences.reduceMotion }
    private var scene: String { preferences.showArtwork ? appearance.background : "plain" }

    var body: some View {
        TimelineView(.periodic(from: .now, by: 1)) { context in
            let day = schedule.current(at: context.date, prefs: preferences)
            let selection = day.selection(at: context.date)
            let next = selection.next
            let nextDate = next.map { Date(timeIntervalSince1970: $0.nextTime / 1000) }
            let tomorrow = nextDate.map { PrayerSchedule.civilCalendar(preferences).startOfDay(for: $0) > day.start } ?? false
            let layout = preferences.homeLayout
            let rows = layout.prayerRows(selection: selection)
            ScrollView {
                VStack(spacing: 20) {
                    hero(layout, day: day, next: next, date: nextDate, now: context.date, tomorrow: tomorrow)
                    VStack(alignment: .leading, spacing: 20) {
                        if let event = HijriObservance.upcoming(from: context.date, preferences: preferences) {
                            Button { openCalendar(event.date) } label: {
                                Label(event.label, systemImage: "calendar.badge.clock").font(.body.weight(.medium))
                            }
                        }
                        if let resumeSetup, !preferences.setupFinished {
                            Button(action: resumeSetup) {
                                Label(preferences.text("setup_resume"), systemImage: "gearshape")
                            }
                            .phoneArtworkButton(appearance)
                        }
                        if let rows {
                            if !rows.isEmpty { PrayerTimesList(preferences: appearance, rows: rows, editable: true) }
                        } else {
                            Text(preferences.text("phone_unavailable")).foregroundStyle(secondaryText)
                                .accessibilityIdentifier("phone.prayers.unavailable")
                        }
                        if preferences.locationConfirmed {
                            if notifications.permissionMissing && (preferences.alertsEnabled || preferences.fastingAlerts.enabled) {
                                AlertPermissionRepair(preferences: preferences)
                            } else if notifications.scheduleFailed {
                                Text(preferences.text("phone_alert_schedule_failed")).foregroundStyle(secondaryText)
                            } else if !preferences.alertsEnabled {
                                Text(preferences.text("phone_alerts_off")).foregroundStyle(secondaryText)
                            }
                        }
                        if audio.prayer != nil { adhanControls }
                        if radio.hasSession {
                            Button {
                                if radio.requested { radio.stop() }
                                else if let station = RadioStation.catalog.first(where: { $0.id == preferences.radioStation }) {
                                    audio.stop(previewOnly: true)
                                    radio.play(station: station, preferences: preferences)
                                }
                            } label: {
                                Label(radio.requested ? preferences.text("phone_radio_stop") : PhoneUi.bindRadioPlay().title(preferences),
                                      systemImage: radio.requested ? "stop.fill" : "play.fill")
                            }
                            .disabled(audio.prayer != nil && !radio.requested)
                        }
                    }
                    .padding([.horizontal, .bottom])
                    .foregroundStyle(ink)
                    .tint(accent)
                    .frame(maxWidth: 640)
                }
                .frame(maxWidth: .infinity)
            }
            .background {
                PhoneBackdrop(preferences: appearance, scene: scene, shade: 0.82, whiteChrome: true, ambientLighting: true)
                    .ignoresSafeArea()
            }
            .onChange(of: context.date) { _, date in updateAppearance(at: date) }
        }
        .navigationTitle(preferences.text("phone_home"))
        .navigationDestination(for: Destination.self) { destination in
            switch destination {
            case .location:
                LocationSettings(preferences: $preferences, schedule: schedule)
            case .prayerAlert(let index):
                PrayerAlertSettings(preferences: $preferences, schedule: schedule, index: index)
            }
        }
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(ground, for: .navigationBar)
        .toolbarBackground(.visible, for: .navigationBar)
        .toolbarColorScheme(appearance.light ? .light : .dark, for: .navigationBar)
        .onChange(of: location.fix) { _, fix in
            guard let fix, preferences.locationConfirmed else { return }
            preferences = preferences.useDeviceLocation(.init(latitude: fix.coordinate.latitude,
                                                               longitude: fix.coordinate.longitude), confirmed: true)
        }
        .onChange(of: preferences.locationConfirmed) { _, confirmed in
            if !confirmed { location.cancel() }
        }
        .onAppear { visible = true }
        .onDisappear { visible = false; location.cancel() }
        .toolbar {
            Button { showRadio = true } label: {
                Image(systemName: "radio").accessibilityLabel(preferences.text("phone_radio"))
            }
            .accessibilityIdentifier("phone.radio.open")
        }
        .sheet(isPresented: $showPlayback) { AdhanPlayback(preferences: preferences) }
        .sheet(isPresented: $showRadio) {
            NavigationStack {
                RadioSettings(preferences: $preferences).toolbar {
                    Button(preferences.text("done")) { showRadio = false }
                }
            }
        }
    }

    /// The landscape with the countdown, the verse, the date and the city.
    private func hero(_ layout: PhoneHomeLayout, day: PrayerSchedule.DisplayDay, next: PrayerSelection?, date: Date?,
                      now: Date, tomorrow: Bool) -> some View {
        let tone = self.tone
        let accent = PhoneAppearance.color("gold-400", preferences: tone)
        let signature = PhoneAppearance.catalog.resolved(scene, preferences: appearance) == "miqat_signature"
        return VStack(spacing: 16) {
            Text(preferences.text("phone_greeting")).font(.title3.weight(.semibold))
                .frame(maxWidth: .infinity, alignment: .leading)
            if layout.showsCountdown, let next, let date, preferences.prayerNames().indices.contains(Int(next.next)) {
                countdown(next, day: day, date: date, now: now, tomorrow: tomorrow)
            }
            Text(PhoneData.verse)
                .font(.title3)
                .foregroundStyle(accent)
                .multilineTextAlignment(.center)
                .environment(\.layoutDirection, .rightToLeft)
            dateAndCity(now)
        }
        .padding(20)
        .frame(maxWidth: 640)
        .frame(maxWidth: .infinity)
        .foregroundStyle(PhoneAppearance.color("plaster-100", preferences: tone))
        .tint(accent)
        .environment(\.colorScheme, tone.light ? .light : .dark)
        .background {
            PhoneBackdrop(preferences: tone, scene: scene, shade: signature ? 0.16 : 0.6, portrait: false,
                          prayer: next.map { Int($0.next) })
                .overlay {
                    if signature, let next { HomeSky(accent: accent, prayer: Int(next.next), moving: moving && preferences.skyMotion) }
                }
        }
        .clipShape(UnevenRoundedRectangle(bottomLeadingRadius: 28, bottomTrailingRadius: 28))
    }

    private func countdown(_ next: PrayerSelection, day: PrayerSchedule.DisplayDay, date: Date, now: Date, tomorrow: Bool) -> some View {
        let seconds = max(0, Int(ceil(date.timeIntervalSince(now))))
        let index = Int(next.next)
        let ringed = !textSize.isAccessibilitySize
        let accent = PhoneAppearance.color("gold-400", preferences: tone)
        return VStack(spacing: 8) {
            PhoneNextPrayerHeading(preferences: preferences, prayer: index, tomorrow: tomorrow)
                .fontWeight(.medium)
            Label(preferences.prayerNames()[index], systemImage: PrayerTimesList.icons[index])
                .font(.title2.bold()).foregroundStyle(accent)
            Text(preferences.displayDigits(String(format: "%d:%02d:%02d",
                seconds / 3600, seconds / 60 % 60, seconds % 60)))
                .font(.largeTitle.weight(.bold).monospacedDigit())
            Text(preferences.time(date))
                .font(.title3.weight(.semibold).monospacedDigit())
        }
        .lineLimit(ringed ? 1 : nil)
        .minimumScaleFactor(0.75)
        .multilineTextAlignment(.center)
        .frame(width: ringed ? 192 : nil, height: ringed ? 240 : nil)
        .frame(maxWidth: .infinity)
        .background {
            if ringed {
                CountdownDial(progress: day.progress(to: next, at: now),
                              ground: PhoneAppearance.color("lapis-900", preferences: tone), accent: accent,
                              counterclockwise: preferences.counterclockwise, glowing: moving && preferences.prayerGlow)
                    .frame(width: 240, height: 240)
            }
        }
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("phone.home.countdown")
    }

    private func updateAppearance(at date: Date) {
        guard visible, appearanceScene == .active else { return }
        let rule = AppearanceRotation.shared
        let now = date.timeIntervalSince1970 * 1_000
        let base = rule.prepare(previous: rotation, theme: preferences.theme, background: preferences.background,
                                minutes: Int32(preferences.appearanceCycle), preset: nil,
                                initialBackground: preferences.background, now: now, active: true)
        let next = rule.advance(state: base, now: now, choices: Self.rotationChoices) {
            KotlinDouble(value: Double.random(in: 0..<1))
        }
        if rotation !== next { rotation = next }
    }

    private func dateAndCity(_ date: Date) -> some View {
        let layout = textSize >= .xxxLarge
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: 6))
            : AnyLayout(HStackLayout(alignment: .center, spacing: 12))
        return layout {
            Button { openCalendar(nil) } label: {
                Label {
                    VStack(alignment: .leading, spacing: 3) {
                        Text(preferences.hijriDate(date)).font(.body.weight(.semibold))
                        Text(preferences.gregorianDate(date)).font(.subheadline)
                    }
                    .multilineTextAlignment(.leading)
                } icon: {
                    Image(systemName: "calendar")
                }
                .frame(minHeight: 44)
                .contentShape(Rectangle())
            }
            .accessibilityIdentifier("phone.home.date")
            if textSize < .xxxLarge { Spacer(minLength: 0) }
            cityAction
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 12)
        .padding(.vertical, 5)
        .background(PhoneAppearance.color("lapis-900", preferences: tone).opacity(0.85), in: .rect(cornerRadius: 14))
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("phone.home.date-city")
    }

    private var adhanControls: some View {
        Button { showPlayback = true } label: {
            HStack {
                Image(systemName: audio.paused ? "pause.fill" : "waveform")
                    .symbolEffect(.pulse, isActive: !audio.paused && !systemReducesMotion && !preferences.reduceMotion)
                    .accessibilityHidden(true)
                Text(audio.mediaTitle ?? preferences.text("phone_adhan_controls"))
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            .foregroundStyle(ground)
            .padding(.vertical, 6)
        }
        .buttonStyle(.borderedProminent)
        .accessibilityValue(preferences.text(audio.paused ? "phone_paused" : "phone_playing"))
        .accessibilityHint(preferences.text("phone_adhan_controls"))
    }

    /// The pin finds this phone. The name opens Location.
    private var cityAction: some View {
        VStack(alignment: .trailing) {
            HStack {
                if location.pending {
                    ProgressView().accessibilityLabel(preferences.text("phone_location_working"))
                    Button(preferences.text("phone_location_cancel")) { location.cancel() }
                } else if preferences.locationConfirmed && location.canLocate {
                    Button { location.find() } label: {
                        Image(systemName: "location")
                            .frame(minWidth: 44, minHeight: 44)
                            .contentShape(Rectangle())
                            .accessibilityLabel(preferences.text("phone_use_location"))
                    }
                    .accessibilityIdentifier("phone.home.locate")
                }
                NavigationLink(value: Destination.location) {
                    Text(preferences.locationConfirmed ? preferences.city.name(preferences.arabic)
                         : preferences.text("phone_confirm_location"))
                        .font(.body.weight(.semibold))
                        .multilineTextAlignment(.trailing)
                        .frame(minHeight: 44)
                        .contentShape(Rectangle())
                }
                .accessibilityIdentifier("phone.home.city")
            }
            if location.failed {
                Text(preferences.text(location.permissionBlocked ? "phone_location_denied" : "phone_location_timeout"))
                    .font(.caption)
                    .multilineTextAlignment(.trailing)
                    .foregroundStyle(PhoneAppearance.secondaryArtworkText(tone))
            }
        }
    }
}

struct PrayerTimesList: View {
    @Environment(\.dynamicTypeSize) private var textSize
    let preferences: PhonePreferences
    let rows: [PhoneHomePrayer]
    var editable = false
    static let icons = ["sunrise", "sun.horizon", "sun.max", "sun.min", "sunset", "moon.stars"]

    var body: some View {
        let names = preferences.prayerNames()
        VStack(spacing: 0) {
            ForEach(rows, id: \.prayer) { occurrence in
                let index = Int(occurrence.prayer)
                if editable, index != 1 {
                    NavigationLink(value: PrayerHome.Destination.prayerAlert(index)) {
                        row(occurrence, name: names[index], navigates: true)
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("miqat.prayer.\(index)")
                } else {
                    row(occurrence, name: names[index], navigates: false)
                }
                if occurrence.prayer != rows.last?.prayer { Divider() }
            }
        }
        .background(PhoneAppearance.color("lapis-800", preferences: preferences), in: .rect(cornerRadius: 16))
        .clipShape(.rect(cornerRadius: 16))
        .overlay {
            RoundedRectangle(cornerRadius: 16)
                .strokeBorder(PhoneAppearance.color("mist-400", preferences: preferences).opacity(0.2))
                .allowsHitTesting(false)
        }
    }

    private func alertIcon(_ index: Int) -> String {
        guard preferences.prayerAlerts.indices.contains(index) else { return "bell" }
        let alert = preferences.prayerAlerts[index]
        return !alert.enabled || alert.mode == 0 ? "bell.slash" : alert.mode == 2 ? "speaker.wave.2" : "bell"
    }

    private func row(_ occurrence: PhoneHomePrayer, name: String, navigates: Bool) -> some View {
        let accent = PhoneAppearance.color("gold-400", preferences: preferences)
        let layout = textSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: 6))
            : AnyLayout(HStackLayout(alignment: .center, spacing: 10))
        return layout {
            Label(name, systemImage: Self.icons[Int(occurrence.prayer)])
                .font(.body.weight(occurrence.upcoming ? .bold : .medium))
            if !textSize.isAccessibilitySize { Spacer(minLength: 4) }
            HStack(spacing: 10) {
                Text(preferences.time(Date(timeIntervalSince1970: occurrence.time / 1000)))
                    .font(.title3.weight(.semibold).monospacedDigit())
                if navigates {
                    Image(systemName: alertIcon(Int(occurrence.prayer))).font(.subheadline).frame(width: 22)
                        .foregroundStyle(PhoneAppearance.color(occurrence.upcoming ? "gold-400" : "mist-400", preferences: preferences))
                        .accessibilityHidden(true)
                }
            }
        }
        .foregroundStyle(PhoneAppearance.color("plaster-100", preferences: preferences))
        .padding(.horizontal, 16)
        .padding(.vertical, 10)
        .frame(maxWidth: .infinity, minHeight: 52, alignment: .leading)
        .background(occurrence.upcoming ? PhoneAppearance.color("lapis-700", preferences: preferences) : .clear)
        .overlay(alignment: .leading) {
            if occurrence.upcoming { Rectangle().fill(accent).frame(width: 4).allowsHitTesting(false) }
        }
        .contentShape(Rectangle())
    }
}

struct PhoneSetup: View {
    @Environment(\.dismiss) private var dismiss
    @Binding var preferences: PhonePreferences
    let schedule: PrayerSchedule
    @ObservedObject var notifications: PrayerNotifications
    @State private var continuing = false

    var body: some View {
        Group {
            if preferences.setupLocationContinued == true {
                PhoneAppearanceEditor(preferences: $preferences, schedule: schedule, finish: {
                    preferences.setupFinished = true
                    if preferences.setupFinished { dismiss() }
                })
            } else if preferences.setupStarted {
                LocationSettings(preferences: $preferences, schedule: schedule, setup: true)
                    .safeAreaInset(edge: .bottom) {
                        VStack {
                            Button(preferences.text("setup_next"), action: continueSetup)
                                .miqatProminent(preferences)
                                .disabled(!preferences.locationConfirmed)
                            if !preferences.locationConfirmed {
                                Button(preferences.text("setup_later")) {
                                    preferences.setupLocationContinued = true
                                }
                            }
                        }
                        .padding()
                        .frame(maxWidth: .infinity)
                        .background(.regularMaterial)
                    }
            } else {
                VStack(spacing: 20) {
                    Image(systemName: "sun.horizon").font(.system(size: 64)).accessibilityHidden(true)
                    Text(preferences.text("setup_welcome")).font(.largeTitle.bold())
                    Button(preferences.text("setup_start")) { preferences.setupStarted = true }
                        .miqatProminent(preferences)
                }
                .multilineTextAlignment(.center)
                .padding()
            }
        }
        .toolbar {
            ToolbarItem(placement: .cancellationAction) {
                Button(preferences.text("setup_skip")) {
                    preferences.setupStarted = true
                    dismiss()
                }
                .disabled(continuing)
            }
        }
        .disabled(continuing)
    }

    private func continueSetup() {
        guard preferences.locationConfirmed, !continuing else { return }
        continuing = true
        let wantsAlerts = preferences.setupAlerts ?? true
        Task {
            defer { continuing = false }
            var allowed = false
            if wantsAlerts { allowed = await notifications.authorize() }
            guard preferences.locationConfirmed else { return }
            var next = preferences
            next.alertsEnabled = allowed
            next.setupLocationContinued = true
            preferences = next
        }
    }
}
