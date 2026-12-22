import CoreLocation
import MiqatKit
import SwiftUI

private struct BackgroundLocationRequestKey: EnvironmentKey {
    static let defaultValue: () -> Void = {}
}

extension EnvironmentValues {
    var requestBackgroundLocation: () -> Void {
        get { self[BackgroundLocationRequestKey.self] }
        set { self[BackgroundLocationRequestKey.self] = newValue }
    }
}

final class PhoneLocation: NSObject, ObservableObject, CLLocationManagerDelegate {
    @Published private(set) var pending = false
    @Published private(set) var failed = false
    @Published private(set) var fix: CLLocation?
    @Published private(set) var heading: CLHeading?
    @Published private(set) var authorizationStatus = CLAuthorizationStatus.notDetermined
    private var manager = CLLocationManager()
    private var timeout: Task<Void, Never>?
    private var requested = false
    private var compass = false

    var canLocate: Bool { [.authorizedAlways, .authorizedWhenInUse].contains(authorizationStatus) }
    var permissionBlocked: Bool { [.denied, .restricted].contains(authorizationStatus) }

    init(compass: Bool = false) {
        self.compass = compass
        super.init()
        configureManager()
    }

    func find() {
        guard !pending else { return }
        cancel()
        manager.delegate = nil
        manager = CLLocationManager()
        configureManager()
        pending = true
        failed = false
        if manager.authorizationStatus == .notDetermined {
            manager.requestWhenInUseAuthorization()
        } else {
            startIfAuthorized()
        }
    }

    func cancel() {
        timeout?.cancel()
        timeout = nil
        manager.stopUpdatingLocation()
        manager.stopUpdatingHeading()
        pending = false
        requested = false
        fix = nil
        heading = nil
    }

    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        guard manager === self.manager else { return }
        if authorizationStatus != manager.authorizationStatus { failed = false }
        authorizationStatus = manager.authorizationStatus
        if pending { startIfAuthorized() }
        else if compass && requested &&
                    (manager.accuracyAuthorization != .fullAccuracy ||
                     ![.authorizedAlways, .authorizedWhenInUse].contains(manager.authorizationStatus)) {
            fail()
        }
    }

    private func startIfAuthorized() {
        switch manager.authorizationStatus {
        case .authorizedAlways, .authorizedWhenInUse:
            guard !requested else { return }
            if compass && manager.accuracyAuthorization != .fullAccuracy { fail(); return }
            requested = true
            manager.startUpdatingLocation()
            if compass && CLLocationManager.headingAvailable() { manager.startUpdatingHeading() }
            timeout = Task { @MainActor [weak self] in
                try? await Task.sleep(for: .seconds(20))
                guard !Task.isCancelled else { return }
                self?.fail()
            }
        case .notDetermined:
            break
        default:
            fail()
        }
    }

    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard manager === self.manager, (pending || (compass && requested)), let latest = locations.last,
              !compass || (manager.accuracyAuthorization == .fullAccuracy && latest.horizontalAccuracy <= 1000),
              LocationRules.shared.usableLocation(latitude: latest.coordinate.latitude,
                 longitude: latest.coordinate.longitude, accuracyMetres: latest.horizontalAccuracy,
                 ageMs: -latest.timestamp.timeIntervalSinceNow * 1000) else { return }
        if compass {
            timeout?.cancel()
            pending = false
            if fix != nil { return }
        } else {
            cancel()
        }
        fix = latest
    }

    func locationManager(_ manager: CLLocationManager, didUpdateHeading heading: CLHeading) {
        if manager === self.manager && compass && requested { self.heading = heading }
    }

    func locationManagerShouldDisplayHeadingCalibration(_ manager: CLLocationManager) -> Bool { compass }

    func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        guard manager === self.manager, pending, (error as? CLError)?.code != .locationUnknown else { return }
        fail()
    }

    private func fail() {
        cancel()
        failed = true
    }

    private func configureManager() {
        manager.desiredAccuracy = compass ? kCLLocationAccuracyBest : kCLLocationAccuracyHundredMeters
        authorizationStatus = manager.authorizationStatus
        manager.delegate = self
    }
}

struct LocationSettings: View {
    @Environment(\.requestBackgroundLocation) private var requestBackgroundLocation
    @Environment(\.openURL) private var openURL
    @Binding var preferences: PhonePreferences
    let schedule: PrayerSchedule
    var setup = false
    @StateObject private var location = PhoneLocation()
    @State private var showCoordinates = false
    @State private var allowBackground = false

    var body: some View {
        Form {
            Section {
                let city = PhoneUi.bindPrayerLocation()
                city.identify(NavigationLink {
                    CityPicker(preferences: $preferences, choose: location.cancel)
                } label: {
                    LabeledContent(city.title(preferences), value: preferences.city.name(preferences.arabic))
                })
                if location.pending {
                    ProgressView(preferences.text("phone_location_working"))
                    Button(preferences.text("phone_location_cancel")) { location.cancel() }
                } else if location.permissionBlocked {
                    Text(preferences.text("phone_location_denied")).foregroundStyle(.secondary)
                    if !preferences.automaticLocation || !TravelLocation.supportsBackground {
                        Button(preferences.text("phone_location_settings"), action: openLocationSettings)
                    }
                } else {
                    Button {
                        location.find()
                    } label: {
                        Label(preferences.text("phone_location_title"), systemImage: "location")
                    }
                }
                if location.failed && !location.permissionBlocked {
                    Text(preferences.text("phone_location_timeout")).foregroundStyle(.secondary)
                }
                Button(preferences.text("phone_custom_location")) {
                    location.cancel()
                    showCoordinates = true
                }
                LabeledContent(preferences.text("phone_zone"), value: preferences.zone.identifier)
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel(preferences.text("phone_zone"))
                    .accessibilityValue(preferences.zone.identifier)
                    .accessibilityIdentifier("miqat.location.saved-timezone")
                Button(preferences.text("phone_confirm_location")) { preferences.locationConfirmed = true }
                    .disabled(preferences.locationConfirmed || location.pending)
                    .accessibilityIdentifier("miqat.location.confirm")
            }
            if setup {
                Section {
                    PhoneUi.bindRemindersEnabled().toggle($preferences, value: Binding(
                        get: { preferences.setupAlerts ?? true },
                        set: { preferences.setupAlerts = $0 }
                    ))
                }
            }
            Section {
                Toggle(preferences.text("phone_travel_refresh"), isOn: $preferences.travelRefresh)
                    .disabled(!preferences.locationConfirmed)
                Toggle(preferences.text("phone_automatic_location"), isOn: Binding(
                    get: { preferences.automaticLocation },
                    set: { enabled in
                        if enabled { allowBackground = true }
                        else { preferences.automaticLocation = false }
                    }
                ))
                .disabled(!preferences.locationConfirmed || (!TravelLocation.supportsBackground && !preferences.automaticLocation))
                if !TravelLocation.supportsBackground {
                    Text(preferences.text("phone_background_unavailable")).foregroundStyle(.secondary)
                } else if preferences.automaticLocation && location.authorizationStatus != .authorizedAlways {
                    Text(preferences.text("phone_background_location_denied")).foregroundStyle(.secondary)
                    Button(preferences.text("phone_location_settings"), action: openLocationSettings)
                }
            }
            Section {
                let method = PhoneUi.bindPrayerMethod()
                let methodName: (String) -> String? = { id in
                    if id == "city-default" { return preferences.text("cityDefaultMethod") }
                    return PhoneData.methods.first(where: { $0.id == id }).map { preferences.arabic ? $0.ar : $0.en }
                }
                method.picker(preferences, selection: $preferences.method) {
                    ForEach(method.choices, id: \.self) { id in
                        if let name = methodName(id) { Text(name).tag(id) }
                    }
                }
                .accessibilityValue(Text(methodName(PhoneData.rows["prayer.method"]?.presented(preferences.method) ?? preferences.method) ?? ""))
                let school = PhoneUi.bindPrayerAsr()
                let schools = PhoneData.list("asrSchools", arabic: preferences.arabic)
                VStack(alignment: .leading) {
                    Text(school.title(preferences)).accessibilityHidden(true)
                    let asr = Binding(get: { preferences.hanafi ? "hanafi" : "shafi" },
                                      set: { preferences.hanafi = $0 == "hanafi" })
                    school.picker(preferences, selection: asr, options: school.choices.map { choice in
                        (value: choice, label: schools[choice == "hanafi" ? 1 : 0])
                    })
                }
                Picker(preferences.text("phone_high_latitude"), selection: $preferences.highLatitude) {
                    ForEach(["middle", "seventh", "angle"], id: \.self) { option in
                        Text(preferences.text("phone_" + option)).tag(option)
                    }
                }
                let sunrise = preferences.locationConfirmed ? schedule.day(at: .now, prefs: preferences)?[1] : nil
                PhoneUi.bindOffsetsSunrise().minute(preferences, label: preferences.text("phone_sunrise_offset"),
                                                    value: $preferences.offsets[1], preview: sunrise)
                let hijri = PhoneUi.bindPrayerHijri()
                hijri.stepper(value: $preferences.hijriOffset) {
                    Text(hijri.definition.title(preferences) + " · " + preferences.displayDigits(String(preferences.hijriOffset)))
                }
                if !setup {
                    PhoneUi.bindPrayerOnline().link(preferences, systemImage: "clock") {
                        PhoneOnlinePrayer(preferences: preferences, schedule: schedule)
                    }
                }
            }
        }
        .miqatSettingsSurface(preferences)
        .navigationTitle(preferences.text(setup ? "setup_essentials" : "phone_location_title"))
        .sheet(isPresented: $showCoordinates) {
            NavigationStack { AdvancedLocation(preferences: $preferences) }
        }
        .alert(preferences.text("phone_background_location_title"), isPresented: $allowBackground) {
            Button(preferences.text("phone_background_continue")) {
                preferences.automaticLocation = true
                requestBackgroundLocation()
            }
            Button(preferences.text("cancel"), role: .cancel) {}
        } message: { Text(preferences.text("phone_background_location_body")) }
        .onChange(of: location.fix) { _, fix in
            guard let fix else { return }
            preferences = preferences.useDeviceLocation(.init(latitude: fix.coordinate.latitude,
                                                               longitude: fix.coordinate.longitude), confirmed: false)
        }
        .onAppear {
            if setup && !preferences.triedSetupLocation && !preferences.locationConfirmed {
                preferences.triedSetupLocation = true
                location.find()
            }
        }
        .onDisappear { location.cancel() }
    }

    private func openLocationSettings() {
        if let settings = URL(string: UIApplication.openSettingsURLString) { openURL(settings) }
    }
}

struct CityPicker: View {
    @Environment(\.dismiss) private var dismiss
    @Binding var preferences: PhonePreferences
    let choose: () -> Void
    @State private var query = ""

    var body: some View {
        let countries = Dictionary(grouping: PhoneData.cities.filter(matches)) { $0.country(preferences.arabic) }
        List {
            ForEach(countries.keys.sorted(), id: \.self) { country in
                Section(country) {
                    ForEach(countries[country, default: []]) { city in
                        Button(city.name(preferences.arabic)) {
                            choose()
                            preferences = preferences.select(city: city)
                            dismiss()
                        }
                    }
                }
            }
        }
        .searchable(text: $query, prompt: preferences.text("phone_search"))
        .miqatSettingsSurface(preferences)
        .navigationTitle(preferences.text("phone_choose_city"))
    }

    private func matches(_ city: City) -> Bool {
        query.isEmpty || [city.en, city.ar, city.countryEn, city.countryAr].contains { $0.localizedStandardContains(query) }
    }
}

struct AdvancedLocation: View {
    @Environment(\.dismiss) private var dismiss
    @Binding var preferences: PhonePreferences
    @State private var latitude: String
    @State private var longitude: String
    @State private var zone: String
    @State private var choosingZone = false

    init(preferences: Binding<PhonePreferences>) {
        _preferences = preferences
        let saved = preferences.wrappedValue
        _latitude = State(initialValue: String(saved.coordinates.latitude))
        _longitude = State(initialValue: String(saved.coordinates.longitude))
        _zone = State(initialValue: saved.zoneID)
    }

    private var coordinates: PhonePreferences.Coordinates? {
        guard let lat = PhonePrayerRules.shared.parseCoordinate(value: latitude)?.doubleValue,
              let lng = PhonePrayerRules.shared.parseCoordinate(value: longitude)?.doubleValue else { return nil }
        let point = PhonePreferences.Coordinates(latitude: lat, longitude: lng)
        return point.valid ? point : nil
    }

    var body: some View {
        Form {
            TextField(preferences.text("phone_latitude"), text: $latitude).keyboardType(.numbersAndPunctuation)
            TextField(preferences.text("phone_longitude"), text: $longitude).keyboardType(.numbersAndPunctuation)
            let zoneChoice = PhoneUi.bindPrayerZone()
            let zoneName = zone.isEmpty ? preferences.text("phone_system") : zone
            zoneChoice.identify(Button {
                choosingZone = true
            } label: {
                LabeledContent(zoneChoice.title(preferences), value: zoneName)
            }
            .accessibilityLabel(zoneChoice.title(preferences))
            .accessibilityValue(zoneName))
        }
        .navigationDestination(isPresented: $choosingZone) {
            PrayerTimeZonePicker(preferences: preferences, zone: zone) { selected in
                zone = selected
                choosingZone = false
            }
        }
        .miqatSettingsSurface(preferences)
        .navigationTitle(preferences.text("phone_custom_location"))
        .toolbar {
            ToolbarItem(placement: .cancellationAction) {
                Button(preferences.text("cancel")) { dismiss() }
            }
            ToolbarItem(placement: .confirmationAction) {
                Button(preferences.text("apply")) {
                    guard let coordinates else { return }
                    var next = preferences
                    if coordinates != next.coordinates { next.custom = coordinates }
                    if next.coordinates != preferences.coordinates || zone != preferences.zoneID {
                        next.locationConfirmed = false
                        next.automaticLocation = false
                        next.travelRefresh = false
                    }
                    next.zoneID = zone
                    preferences = next
                    if preferences == next { dismiss() }
                }
                .disabled(coordinates == nil)
            }
        }
    }
}

private struct PrayerTimeZonePicker: View {
    let preferences: PhonePreferences
    let zone: String
    let select: (String) -> Void
    @State private var query = ""

    var body: some View {
        let zones = ([""] + TimeZone.knownTimeZoneIdentifiers).filter {
            query.isEmpty || label($0).localizedStandardContains(query)
        }
        List(zones, id: \.self) { id in
            Button {
                select(id)
            } label: {
                HStack {
                    Text(label(id))
                    Spacer()
                    if id == zone { Image(systemName: "checkmark").accessibilityHidden(true) }
                }
                .contentShape(Rectangle())
            }
            .accessibilityAddTraits(id == zone ? .isSelected : [])
        }
        .miqatSettingsSurface(preferences)
        .navigationTitle(preferences.text("phone_zone"))
        .searchable(text: $query, prompt: preferences.text("phone_search"))
    }

    private func label(_ id: String) -> String {
        id.isEmpty ? preferences.text("phone_system") : id
    }
}
