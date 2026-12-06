import AVFoundation
import Combine
import CoreLocation
import MiqatKit
import SwiftUI
import UserNotifications

@main
@MainActor
struct MiqatApp: App {
    @UIApplicationDelegateAdaptor(PhoneApplicationDelegate.self) private var delegate
    @Environment(\.scenePhase) private var scenePhase
    @StateObject private var store = PhoneStore.shared
    @StateObject private var notifications = PrayerNotifications.shared
    @StateObject private var library = AdhanLibrary()
    @StateObject private var adhan = PhoneAdhan()
    @StateObject private var radio = QuranRadio()
    @StateObject private var tvs = PairedTVs()
    @State private var tab = "prayer"
    @State private var prayerPath: [PrayerHome.Destination] = []
    @State private var setup = false
    @State private var showAdhan = false
    private let schedule = PrayerSchedule.shared

    private var settings: Binding<PhonePreferences> {
        Binding(get: { store.preferences }, set: { _ = store.save($0) })
    }

    var body: some Scene {
        WindowGroup {
            TabView(selection: $tab) {
                NavigationStack(path: $prayerPath) {
                    PrayerHome(preferences: settings, schedule: schedule, resumeSetup: { setup = true })
                }
                .tabItem { Label(store.preferences.text("phone_home"), systemImage: "sun.horizon") }
                .tag("prayer")
                NavigationStack { YourTVs(preferences: store.preferences) }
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
                AdhanPlayback(preferences: store.preferences)
            }
            .onChange(of: adhan.prayer) { _, prayer in
                if prayer == nil {
                    if store.preferences.callClose == 0 { showAdhan = false }
                } else if store.preferences.adhan.showScreen && !setup { showAdhan = true }
            }
            .onChange(of: store.preferences, initial: true) { _, prefs in
                refreshAlerts()
                radio.refreshMetadata(prefs)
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
        guard notifications.claimAdhan(request, preferences: prefs, schedule: schedule) else { return false }
        let index = request.prayer
        let settings = prefs.prayerAlerts[index]
        let selection = prefs.adhan.forPrayer(index, settings: settings)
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
        let mutedTest = notification.request.identifier == AdhanNotification.testID && PhoneAdhan.mutedTestFixtureEnabled
        let fallback: UNNotificationPresentationOptions = mutedTest ? [.banner, .list] : [.banner, .list, .sound]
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
        case calendar(Date?)
        case location
        case prayerAlert(Int)
        case qibla
    }

    @Environment(\.scenePhase) private var appearanceScene
    @Environment(\.accessibilityReduceMotion) private var systemReducesMotion
    @EnvironmentObject private var audio: PhoneAdhan
    @EnvironmentObject private var radio: QuranRadio
    @EnvironmentObject private var notifications: PrayerNotifications
    @Binding var preferences: PhonePreferences
    let schedule: PrayerSchedule
    var preview = false
    var resumeSetup: (() -> Void)?
    @StateObject private var location = PhoneLocation()
    @State private var showPlayback = false
    @State private var showRadio = false
    @State private var visible = false
    @State private var rotationBase = [String]()
    @State private var rotatedTheme: String?
    @State private var rotatedBackground: String?
    @State private var rotationDeadline = 0.0

    private var appearance: PhonePreferences {
        guard !preview, preferences.appearanceCycle > 0,
              rotationBase == [preferences.theme, preferences.background, String(preferences.appearanceCycle)],
              let rotatedTheme, let rotatedBackground else { return preferences }
        var result = preferences
        result.theme = rotatedTheme
        result.background = rotatedBackground
        return result
    }
    private var ground: Color { PhoneAppearance.color("lapis-900", preferences: appearance) }
    private var ink: Color { PhoneAppearance.color("plaster-100", preferences: appearance) }
    private var accent: Color { PhoneAppearance.color("gold-400", preferences: appearance) }
    private var secondaryText: AnyShapeStyle { PhoneAppearance.secondaryArtworkText(appearance) }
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
                VStack(alignment: .leading, spacing: 20) {
                    if let resumeSetup, !preferences.setupFinished {
                        Button(action: resumeSetup) {
                            Label(preferences.text("setup_resume"), systemImage: "gearshape")
                        }
                        .phoneArtworkButton(appearance)
                    }
                    VStack(alignment: .leading, spacing: 16) {
                        Text(preferences.text("phone_greeting")).font(.title2.weight(.semibold))
                        Text(preferences.arabic ? "ميقات" : "Miqat").font(.largeTitle.bold())
                        Text(PhoneData.verse)
                            .font(.title3)
                            .environment(\.layoutDirection, .rightToLeft)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(24)
                    .background {
                        PhoneBackdrop(preferences: appearance, scene: scene, shade: 0.74, portrait: false)
                    }
                    .clipShape(.rect(cornerRadius: 24))
                    VStack(alignment: .leading, spacing: 10) {
                        if preview {
                            dateLabels(context.date)
                            Label(preferences.city.name(preferences.arabic), systemImage: "location")
                        } else {
                            NavigationLink(value: Destination.calendar(nil)) { dateLabels(context.date) }
                            cityAction
                        }
                        if let event = HijriObservance.upcoming(from: context.date, preferences: preferences) {
                            let label = Label(event.label, systemImage: "calendar.badge.clock").font(.subheadline)
                            if preview { label }
                            else {
                                NavigationLink(value: Destination.calendar(event.date)) { label }
                            }
                        }
                    }
                    if !layout.afterPrayers {
                        countdown(layout, next: next, date: nextDate, now: context.date, tomorrow: tomorrow)
                    }
                    if let rows {
                        if !rows.isEmpty { PrayerTimesList(preferences: appearance, rows: rows, editable: !preview) }
                    } else {
                        Text(preferences.text("phone_unavailable")).foregroundStyle(secondaryText)
                            .accessibilityIdentifier("phone.prayers.unavailable")
                    }
                    if layout.afterPrayers {
                        countdown(layout, next: next, date: nextDate, now: context.date, tomorrow: tomorrow)
                    }
                    if !preview && preferences.locationConfirmed {
                        if notifications.permissionMissing && (preferences.alertsEnabled || preferences.fastingAlerts.enabled) {
                            AlertPermissionRepair(preferences: preferences)
                        } else if notifications.scheduleFailed {
                            Text(preferences.text("phone_alert_schedule_failed")).foregroundStyle(secondaryText)
                        } else if !preferences.alertsEnabled {
                            Text(preferences.text("phone_alerts_off")).foregroundStyle(secondaryText)
                        }
                    }
                    if !preview && audio.prayer != nil { adhanControls }
                    if !preview && radio.hasSession {
                        Button {
                            if radio.wantsPlay { radio.pause() }
                            else if let station = RadioStation.catalog.first(where: { $0.id == preferences.radioStation }) {
                                audio.stop(previewOnly: true)
                                radio.play(station: station, preferences: preferences)
                            }
                        } label: {
                            Label(preferences.text(radio.wantsPlay ? "phone_pause" : "phone_resume"),
                                  systemImage: radio.wantsPlay ? "pause.fill" : "play.fill")
                        }
                        .disabled(audio.prayer != nil)
                    }
                }
                .padding()
                .foregroundStyle(ink)
                .tint(accent)
                .frame(maxWidth: 640)
                .frame(maxWidth: .infinity)
            }
            .background {
                PhoneBackdrop(preferences: appearance, scene: scene, shade: 0.82, whiteChrome: true, ambientLighting: true)
                    .ignoresSafeArea()
            }
            .onChange(of: context.date) { _, date in updateAppearance(at: date) }
        }
        .navigationTitle(preferences.text(preview ? "appearancePreview" : "phone_home"))
        .navigationDestination(for: Destination.self) { destination in
            switch destination {
            case .calendar(let selectedDay):
                HijriMonth(preferences: preferences, schedule: schedule, selectedDay: selectedDay)
            case .location:
                LocationSettings(preferences: $preferences, schedule: schedule)
            case .prayerAlert(let index):
                PrayerAlertSettings(preferences: $preferences, schedule: schedule, index: index)
            case .qibla:
                QiblaView(preferences: preferences)
            }
        }
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(ground, for: .navigationBar)
        .toolbarBackground(.visible, for: .navigationBar)
        .toolbarColorScheme(.dark, for: .navigationBar)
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
            if !preview {
                NavigationLink(value: Destination.qibla) {
                    Image(systemName: "location.north.line").accessibilityLabel(preferences.text("phone_qibla"))
                }
                Button { showRadio = true } label: {
                    Image(systemName: "radio").accessibilityLabel(preferences.text("phone_radio"))
                }
                .accessibilityIdentifier("phone.radio.open")
            }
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

    @ViewBuilder
    private func countdown(_ layout: PhoneHomeLayout, next: PrayerSelection?, date: Date?, now: Date, tomorrow: Bool) -> some View {
        if layout.showsCountdown, let next, let date, preferences.prayerNames().indices.contains(Int(next.next)) {
            let physicalSide = layout.side(rightToLeft: preferences.arabic)
            let side = preferences.arabic ? -physicalSide : physicalSide
            let surface = PhoneAppearance.color("lapis-800", preferences: appearance)
            HStack {
                if side > 0 { Spacer(minLength: 24).frame(maxWidth: 42) }
                HStack {
                    VStack(alignment: .leading) {
                        Text(preferences.text("phone_next") + (tomorrow ? " · " + preferences.text("phone_tomorrow") : ""))
                            .font(.subheadline)
                        Text(preferences.prayerNames()[Int(next.next)]).font(.title2.bold()).foregroundStyle(accent)
                        Text(preferences.time(date))
                    }
                    Spacer()
                    let seconds = max(0, Int(ceil(date.timeIntervalSince(now))))
                    Text(preferences.displayDigits(String(format: "%d:%02d:%02d",
                        seconds / 3600, seconds / 60 % 60, seconds % 60)))
                        .font(.title2.monospacedDigit())
                        .foregroundStyle(accent)
                }
                .background {
                    if layout.showsMihrab && PhoneAppearance.mihrabNeedsTextSurface(appearance) { surface }
                }
                .padding()
                .padding(.top, layout.showsMihrab ? 22 : 0)
                .background {
                    if layout.showsMihrab {
                        GeometryReader { geometry in
                            TVMihrab.design.path(in: CGRect(origin: .zero, size: geometry.size))
                                .fill(surface.opacity(Double(preferences.mihrabOpacity) / 100))
                        }
                    } else {
                        RoundedRectangle(cornerRadius: 16).fill(surface)
                    }
                }
                .accessibilityIdentifier("phone.home.countdown")
                if side < 0 { Spacer(minLength: 24).frame(maxWidth: 42) }
            }
        }
    }

    private func updateAppearance(at date: Date) {
        guard visible, appearanceScene == .active, !preview else { return }
        let minutes = Int32(preferences.appearanceCycle)
        let base = [preferences.theme, preferences.background, String(minutes)]
        if rotationBase != base {
            rotationBase = base
            rotatedTheme = preferences.theme
            rotatedBackground = preferences.background
            rotationDeadline = 0
        }
        let rule = AppearanceRotation.shared
        let now = date.timeIntervalSince1970 * 1_000
        if rule.needsStart(now: now, at: rotationDeadline, value: minutes) {
            rotationDeadline = rule.next(now: now, value: minutes)
        } else if rule.due(now: now, at: rotationDeadline, value: minutes) {
            rotatedTheme = nextAppearance(PhoneUi.bindAppearanceTheme().choices.filter { $0 != "custom" },
                                          current: rotatedTheme ?? preferences.theme)
            rotatedBackground = nextAppearance(PhoneUi.bindAppearanceBackground().choices.filter { $0 != "theme" },
                                                current: rotatedBackground ?? preferences.background)
            rotationDeadline = rule.next(now: now, value: minutes)
        }
    }

    private func nextAppearance(_ options: [String], current: String) -> String {
        guard options.count > 1 else { return current }
        let rule = AppearanceRotation.shared
        let count = Int32(options.count), index = Int32(options.firstIndex(of: current) ?? -1)
        let draw = Int32.random(in: 0..<rule.candidateCount(count: count, current: index))
        return options[Int(rule.pick(count: count, current: index, draw: draw))]
    }

    private func dateLabels(_ date: Date) -> some View {
        VStack(alignment: .leading) {
            Text(preferences.hijriDate(date)).font(.headline)
            Text(preferences.gregorianDate(date)).font(.subheadline)
        }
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

    private var cityAction: some View {
        let title = preferences.locationConfirmed ? preferences.city.name(preferences.arabic)
            : preferences.text("phone_confirm_location")
        return Group {
            if location.pending {
                ProgressView(preferences.text("phone_location_working"))
                Button(preferences.text("phone_location_cancel")) { location.cancel() }
            } else if preferences.locationConfirmed && location.canLocate {
                Button { location.find() } label: { Label(title, systemImage: "location") }
            } else {
                NavigationLink(value: Destination.location) { Label(title, systemImage: "location") }
            }
            if location.failed {
                Text(preferences.text(location.permissionBlocked ? "phone_location_denied" : "phone_location_timeout"))
                    .foregroundStyle(secondaryText)
            }
        }
    }
}

struct PrayerTimesList: View {
    let preferences: PhonePreferences
    let rows: [PhoneHomePrayer]
    var editable = false
    private let icons = ["sunrise", "sun.horizon", "sun.max", "sun.min", "sunset", "moon.stars"]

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

    private func row(_ occurrence: PhoneHomePrayer, name: String, navigates: Bool) -> some View {
        HStack {
            Label(name, systemImage: icons[Int(occurrence.prayer)])
            Spacer()
            Text(preferences.time(Date(timeIntervalSince1970: occurrence.time / 1000))).monospacedDigit()
            if navigates {
                Image(systemName: "chevron.forward").font(.caption).accessibilityHidden(true)
            }
        }
        .fontWeight(occurrence.upcoming ? .semibold : .regular)
        .foregroundStyle(PhoneAppearance.color(occurrence.upcoming ? "gold-400" : "plaster-100", preferences: preferences))
        .padding(12)
        .contentShape(Rectangle())
        .background(occurrence.upcoming ? PhoneAppearance.color("lapis-700", preferences: preferences) : .clear)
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
                                .buttonStyle(.borderedProminent)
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
                        .buttonStyle(.borderedProminent)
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
