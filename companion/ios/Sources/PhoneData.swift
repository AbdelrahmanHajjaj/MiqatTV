import Combine
import Foundation
import MiqatKit
import OSLog

struct Localized<Value: Decodable>: Decodable {
    let en: Value
    let ar: Value
    func value(_ arabic: Bool) -> Value { arabic ? ar : en }
}

struct City: Identifiable, Decodable {
    let id: String
    let en: String
    let ar: String
    let countryEn: String
    let countryAr: String
    let lat: Double
    let lng: Double
    let method: String
    let hanafi: Bool

    func name(_ arabic: Bool) -> String { arabic ? ar : en }
    func country(_ arabic: Bool) -> String { arabic ? countryAr : countryEn }
}

struct CalculationMethod: Identifiable, Codable {
    struct Preset: Codable {
        let fajr: Double
        let isha: Double
        let interval: Int
    }

    let id: String
    let en: String
    let ar: String
    let preset: Preset?
    let methodAdjustments: [Int]?
}

enum PhoneData {
    private struct SacredText: Decodable { let prayerVerse: [String]; let adhanCall: String }
    struct Release: Decodable {
        let title: Localized<String>
        let changes: [Localized<String>]
    }
    private struct Changelog: Decodable { let releases: [Release] }
    struct CreditSection: Decodable {
        let title: Localized<String>
        let items: [Localized<String>]
    }
    private struct Credits: Decodable { let sections: [CreditSection] }
    private struct PhoneContract: Decodable {
        struct Control: Decodable {
            let id: String
            let `default`: String
        }
        let defaultCity: String
        let defaultFajrVoice: String
        let controls: [Control]
    }

    static let cities: [City] = load("cities")
    static let methods: [CalculationMethod] = load("methods")
    static let voices: [AdhanVoice] = load("voices")
    static let phoneStrings: [String: Localized<String>] = load("phone-strings")
    static let sharedStrings = try! JSONSerialization.jsonObject(with: resource("strings", "json")) as! [String: Any]
    private static let sacredText = load("sacred-text", as: SacredText.self)
    static let verse = sacredText.prayerVerse.joined(separator: " ")
    static let adhanCall = sacredText.adhanCall
    static let feedback: [String: URL] = load("feedback")
    static let changelog = load("changelog", as: Changelog.self).releases
    static let credits = load("credits", as: Credits.self).sections
    private static let contract: PhoneContract = load("phone-ui-contract")
    static let defaultCity = cities.first(where: { $0.id == contract.defaultCity })!
    static let defaultFajrVoice = contract.defaultFajrVoice
    static let defaults = Dictionary(uniqueKeysWithValues: contract.controls.map { ($0.id, $0.default) })

    static func load<Value: Decodable>(_ name: String, as type: Value.Type = Value.self) -> Value {
        try! JSONDecoder().decode(type, from: resource(name, "json"))
    }

    static func resource(_ name: String, _ extensionName: String) -> Data {
        try! Data(contentsOf: Bundle.main.url(forResource: name, withExtension: extensionName)!)
    }

    static func text(_ key: String, arabic: Bool) -> String {
        phoneStrings[key]?.value(arabic)
            ?? (sharedStrings[key] as? [String: String])?[arabic ? "ar" : "en"]
            ?? key
    }

    static func list(_ key: String, arabic: Bool) -> [String] {
        (sharedStrings[key] as? [String: [String]])?[arabic ? "ar" : "en"] ?? []
    }

    static func choiceLabel(_ key: String, value: String, arabic: Bool) -> String {
        guard let choices = sharedStrings[key] as? [String: [String]],
              let index = choices["values"]?.firstIndex(of: value),
              let labels = choices[arabic ? "ar" : "en"], labels.indices.contains(index) else { return value }
        return labels[index]
    }

    static func closestCity(latitude: Double, longitude: Double) -> City {
        func distance(to city: City) -> Double {
            LocationRules.shared.distanceKm(latitude: latitude, longitude: longitude,
                                           otherLatitude: city.lat, otherLongitude: city.lng)
        }
        return cities.min { distance(to: $0) < distance(to: $1) } ?? defaultCity
    }
}

struct PhonePreferences: Codable, Equatable {
    var cityID = PhoneData.defaultCity.id
    var custom: Coordinates?
    var locationConfirmed = false
    var method = PhoneData.defaults[SharedPhoneUiDefinition.prayerMethod.storageId] ?? PhoneData.defaultCity.method
    var hanafi = PhoneData.defaultCity.hanafi
    var highLatitude = PhoneData.defaults["prayer.high-latitude"] ?? "middle"
    var zoneID = ""
    var offsets = [0, 0, 0, 0, 0, 0]
    var hijriOffset = 0
    var language = "system"
    var digits = PhoneData.defaults[SharedPhoneUiDefinition.displayDigits.storageId] ?? "auto"
    var clock = PhoneData.defaults[SharedPhoneUiDefinition.displayClock.storageId] ?? "12"
    var theme = PhoneData.defaults[SharedPhoneUiDefinition.appearanceTheme.storageId] ?? "mihrab"
    var customTheme: PhoneCustomTheme?
    var background = PhoneData.defaults[SharedPhoneUiDefinition.appearanceBackground.storageId] ?? "miqat_signature"
    var appearancePreset: String?
    var displaySize = 100
    var reduceMotion = false
    var showArtwork = true
    private var savedHomeCountdown: String?
    private var savedHomePosition: String?
    private var savedHomePrayers: String?
    private var savedMihrabOpacity: Int?
    private var savedLighting: Int?
    private var savedAppearanceCycle: Int?
    var setupStarted = false
    var setupFinished = false
    var setupLocationContinued: Bool?
    var setupAlerts: Bool?
    var triedSetupLocation = false
    var alertsEnabled = false
    private var savedBeforeReminder: Int?
    private var savedSpokenReminder: Bool?
    private var savedAdhanEnabled: Bool?
    private var savedTimeAnnouncement: Bool?
    private var savedCallClose: Int?
    var prayerAlerts = Array(repeating: PrayerAlert(), count: 6)
    var quietHours = QuietHours()
    var fastingAlerts = FastingAlerts()
    var adhan = AdhanPreferences()
    var radioStation = "cairo"
    private var savedRadioResume: Bool?
    var automaticLocation = false
    var travelRefresh = false

    struct Coordinates: Codable, Equatable {
        let latitude: Double
        let longitude: Double
        var valid: Bool { (-90...90).contains(latitude) && (-180...180).contains(longitude) }
    }

    var city: City { PhoneData.cities.first { $0.id == cityID } ?? PhoneData.defaultCity }
    var effectiveMethod: String { PrayerRules.shared.effectiveMethod(saved: method, cityMethod: city.method) }
    var coordinates: Coordinates { custom ?? Coordinates(latitude: city.lat, longitude: city.lng) }
    var zone: TimeZone { TimeZone(identifier: zoneID) ?? .autoupdatingCurrent }
    var radioResume: Bool {
        get { savedRadioResume ?? PhoneRadioResume.companion.defaultEnabled }
        set { savedRadioResume = newValue }
    }
    var homeCountdown: String {
        get { savedHomeCountdown ?? PhoneData.defaults[SharedPhoneUiDefinition.appearanceCountdown.storageId] ?? "mihrab" }
        set { savedHomeCountdown = newValue }
    }
    var homePosition: String {
        get { savedHomePosition ?? PhoneData.defaults[SharedPhoneUiDefinition.appearancePosition.storageId] ?? "auto" }
        set { savedHomePosition = newValue }
    }
    var homePrayers: String {
        get { savedHomePrayers ?? PhoneData.defaults[SharedPhoneUiDefinition.appearancePrayers.storageId] ?? "all" }
        set { savedHomePrayers = newValue }
    }
    var mihrabOpacity: Int {
        get { savedMihrabOpacity ?? Int(PhoneData.defaults[SharedPhoneUiDefinition.appearanceMihrabOpacity.storageId] ?? "") ?? 85 }
        set { savedMihrabOpacity = newValue }
    }
    var homeLayout: PhoneHomeLayout { PhoneHomeLayout(countdown: homeCountdown, position: homePosition, prayers: homePrayers) }

    mutating func resetHomeLayout() {
        savedHomeCountdown = nil
        savedHomePosition = nil
        savedHomePrayers = nil
        savedMihrabOpacity = nil
    }

    static var defaultLighting: Int {
        Int(PhoneData.defaults[SharedPhoneUiDefinition.appearanceLighting.storageId] ?? "") ?? 35
    }
    var lighting: Int {
        get { savedLighting ?? Self.defaultLighting }
        set { savedLighting = newValue }
    }
    var appearanceCycle: Int {
        get { savedAppearanceCycle ?? Int(PhoneData.defaults[SharedPhoneUiDefinition.appearanceCycle.storageId] ?? "0") ?? 0 }
        set { savedAppearanceCycle = newValue }
    }
    var beforeReminder: Int {
        get { savedBeforeReminder ?? Int(PhoneData.defaults[SharedPhoneUiDefinition.remindersBefore.storageId] ?? "0") ?? 0 }
        set { savedBeforeReminder = newValue }
    }
    var spokenReminder: Bool {
        get { savedSpokenReminder ?? (PhoneData.defaults[SharedPhoneUiDefinition.remindersSpoken.storageId] == "true") }
        set { savedSpokenReminder = newValue }
    }
    var adhanEnabled: Bool {
        get { savedAdhanEnabled ?? (PhoneData.defaults[SharedPhoneUiDefinition.remindersAdhan.storageId] != "false") }
        set { savedAdhanEnabled = newValue }
    }
    var timeAnnouncement: Bool {
        get { savedTimeAnnouncement ?? (PhoneData.defaults[SharedPhoneUiDefinition.remindersAnnounce.storageId] == "true") }
        set { savedTimeAnnouncement = newValue }
    }
    var callClose: Int {
        get { savedCallClose ?? Int(PhoneData.defaults[SharedPhoneUiDefinition.remindersClose.storageId] ?? "0") ?? 0 }
        set { savedCallClose = newValue }
    }
    var arabic: Bool {
        language == "ar" || (language == "system" && Locale.preferredLanguages.first?.hasPrefix("ar") == true)
    }

    var valid: Bool {
        coordinates.valid && offsets.count == 6 && offsets.allSatisfy { (-30...30).contains($0) }
            && (-2...2).contains(hijriOffset) && ["middle", "seventh", "angle"].contains(highLatitude)
            && PhoneUi.bindAppearanceCountdown().choices.contains(homeCountdown)
            && PhoneUi.bindAppearancePosition().choices.contains(homePosition)
            && PhoneUi.bindAppearancePrayers().choices.contains(homePrayers)
            && Int(UiContract.shared.mihrabOpacity(value: Double(mihrabOpacity))) == mihrabOpacity
            && Int(AppearanceLighting.shared.resolve(saved: Int32(clamping: lighting), preset: -1)) == lighting
            && lighting >= 0 && PhoneUi.bindAppearanceCycle().choices.contains(String(appearanceCycle))
            && prayerAlerts.count == 6 && prayerAlerts.allSatisfy(\.valid)
            && PhoneUi.bindRemindersBefore().choices.contains(String(beforeReminder))
            && PhoneUi.bindRemindersClose().choices.contains(String(callClose))
            && prayerAlerts[1].before == 0 && prayerAlerts[1].after == 0
            && quietHours.valid && fastingAlerts.valid
            && adhan.selection.valid && prayerAlerts.allSatisfy { $0.audio.valid }
    }

    func text(_ key: String) -> String { PhoneData.text(key, arabic: arabic) }
    func prayerNames() -> [String] { PhoneData.list("prayerNames", arabic: arabic) }
    func displayDigits(_ value: String) -> String {
        DisplayText.shared.digits(value: value, eastern: digits == "eastern" || (digits == "auto" && arabic))
    }

    func restoringAppearance() -> Self {
        var next = self
        if let draft = customTheme?.draft {
            next.customTheme = PhoneAppearance.acceptTheme(draft)
        } else {
            next.customTheme = nil
        }
        if next.theme == "custom" ? next.customTheme == nil : PhoneAppearance.catalog.themes[next.theme] == nil {
            next.theme = PhoneData.defaults[SharedPhoneUiDefinition.appearanceTheme.storageId] ?? "mihrab"
        }
        return next
    }

    func select(city: City) -> Self {
        var next = self
        next.cityID = city.id
        next.custom = nil
        next.method = PrayerRules.shared.methodAfterCitySelection(saved: method, cityMethod: city.method)
        next.hanafi = city.hanafi
        next.locationConfirmed = false
        next.automaticLocation = false
        next.travelRefresh = false
        return next
    }

    func useDeviceLocation(_ point: Coordinates, confirmed: Bool) -> Self {
        let nearest = PhoneData.closestCity(latitude: point.latitude, longitude: point.longitude)
        var next = self
        next.cityID = nearest.id
        next.custom = point
        next.zoneID = ""
        if !locationConfirmed {
            next.method = PrayerRules.shared.methodAfterCitySelection(saved: method, cityMethod: nearest.method)
            next.hanafi = nearest.hanafi
        }
        next.locationConfirmed = confirmed
        return next
    }
}

@MainActor
final class PhoneStore: ObservableObject {
    static let shared = PhoneStore()
    private static let directory = URL.applicationSupportDirectory.appending(path: "Prayer", directoryHint: .isDirectory)
    private static let file = directory.appending(path: "preferences.json")
    private static let claimsFile = directory.appending(path: "adhan-claims.json")
    private static let beforeSchedule = directory.appending(path: "before-reminders.json")
    private static let logger = Logger(subsystem: "tv.miqat.ios", category: "prayer-settings")
    @Published private(set) var preferences: PhonePreferences
    @Published var saveFailed = false
    private var loaded = false

    private init() {
        preferences = PhonePreferences()
        _ = loadIfNeeded()
    }

    func loadIfNeeded() -> Bool {
        if loaded { return true }
        do {
            let data = try Data(contentsOf: Self.file)
            let saved = try? JSONDecoder().decode(PhonePreferences.self, from: data)
            loaded = true
            if let saved, saved.valid { preferences = saved.restoringAppearance() }
        } catch let error as CocoaError where [.fileReadNoSuchFile, .fileNoSuchFile].contains(error.code) {
            loaded = true
        } catch {
            return false
        }
        return true
    }

    @discardableResult
    func save(_ value: PhonePreferences) -> Bool {
        guard loaded else { saveFailed = true; return false }
        do {
            try Self.write(value, to: Self.file)
            preferences = value
            return true
        } catch {
            saveFailed = true
            return false
        }
    }

    func claimAdhan(_ id: String) -> Bool {
        guard id.utf8.count <= 256 else { return false }
        do {
            let old: [String]
            if FileManager.default.fileExists(atPath: Self.claimsFile.path) {
                old = try JSONDecoder().decode([String].self, from: Data(contentsOf: Self.claimsFile))
            } else {
                old = []
            }
            guard !old.contains(id) else { return false }
            try Self.write(Array((old + [id]).suffix(64)), to: Self.claimsFile)
            return true
        } catch {
            return false
        }
    }

    func clearAdhanClaims() throws {
        if FileManager.default.fileExists(atPath: Self.claimsFile.path) {
            try FileManager.default.removeItem(at: Self.claimsFile)
        }
    }

    func readScheduledBeforeReminders() -> [String: Double] {
        guard FileManager.default.fileExists(atPath: Self.beforeSchedule.path) else { return [:] }
        do {
            let data = try Data(contentsOf: Self.beforeSchedule)
            return try JSONDecoder().decode([String: Double].self, from: data)
        } catch {
            Self.logger.error("Reading before-prayer schedule failed: \(error.localizedDescription, privacy: .private)")
            return [:]
        }
    }

    func saveScheduledBeforeReminders(_ requested: [String: Double]) {
        do { try Self.write(requested, to: Self.beforeSchedule) }
        catch { Self.logger.error("Saving before-prayer schedule failed: \(error.localizedDescription, privacy: .private)") }
    }

    private static func write<Value: Encodable>(_ value: Value, to file: URL) throws {
        var directory = Self.directory
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        var attributes = URLResourceValues()
        attributes.isExcludedFromBackup = true
        try directory.setResourceValues(attributes)
        try JSONEncoder().encode(value).write(to: file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }
}
