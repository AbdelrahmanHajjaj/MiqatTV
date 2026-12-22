import Foundation

struct WidgetSnapshot: Codable {
    static let appGroup = "group.tv.miqat.ios"
    static let widgetKind = "miqat.prayer"
    static var file: URL? {
        FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: appGroup)?
            .appending(path: "prayer-widget.json")
    }

    struct Day: Codable {
        let start: Date
        let times: [Date]?
        let hijri: String
        let gregorian: String
        var transitions: [Transition]?
    }

    struct Transition: Codable {
        let start: Date
        let nextIndex: Int
        let nextTime: Date
    }

    struct Palette: Codable {
        let id: String
        let name: String
        let colors: [String: String]
        var lightColors: [String: String]?
    }

    struct Scene: Codable {
        let id: String
        let name: String
    }

    struct Contrast: Codable {
        let shade: Int
        let minimumOpacity: Int
        let minimumHighlightOpacity: Int
        static let opaque = Self(shade: 255, minimumOpacity: 255, minimumHighlightOpacity: 256)
    }

    let days: [Day]
    let names: [String]
    let arabic: Bool
    let eastern: Bool
    let clock: String
    let timezone: String
    let colors: [String: String]
    var mode: String?
    var lightColors: [String: String]?
    var palettes: [Palette]?
    var scenes: [Scene]?
    var phoneScene: String?
    var phoneTheme: String?
    var phoneRecipe: String?
    var plainContrast: Contrast?
    var sceneContrast: Contrast?
    var phoneArtwork: Data?
    var locationConfirmed: Bool?
    var locationMessage: String?
    var unavailableMessage: String?
    var refreshMessage: String?

    static func decode(_ data: Data, recipeAliases: @autoclosure () -> [String: String]) throws -> Self {
        var snapshot = try JSONDecoder().decode(Self.self, from: data)
        if snapshot.phoneScene == "daylight", snapshot.phoneRecipe == nil, let theme = snapshot.phoneTheme {
            snapshot.phoneRecipe = recipeAliases()[theme] ?? theme
        }
        return snapshot
    }

    var locale: Locale {
        let language = arabic ? "ar-EG" : "en-US"
        return Locale(identifier: language + (eastern ? "-u-nu-arab" : "-u-nu-latn"))
    }

    private var calendar: Calendar {
        var result = Calendar(identifier: .gregorian)
        result.timeZone = TimeZone(identifier: timezone) ?? TimeZone(secondsFromGMT: 0)!
        return result
    }

    func day(at date: Date) -> Day? {
        let start = calendar.startOfDay(for: date)
        return days.first { $0.start == start }
    }

    func nextPrayer(at date: Date) -> (index: Int, time: Date)? {
        guard locationConfirmed == true, let day = day(at: date), day.times?.count == 6,
              let transition = day.transitions?.last(where: { $0.start <= date }),
              [0, 2, 3, 4, 5].contains(transition.nextIndex), transition.nextTime > date else { return nil }
        return (transition.nextIndex, transition.nextTime)
    }

    func needsRefresh(at date: Date) -> Bool {
        guard locationConfirmed == true else { return false }
        guard let current = day(at: date) else { return true }
        return current.start == days.last?.start && current.times != nil && nextPrayer(at: date) == nil
    }

    func previousPrayer(at date: Date, next: (index: Int, time: Date)) -> Date? {
        let current = day(at: date)
        if next.index == 0 && current?.times?.first == next.time {
            return calendar.date(byAdding: .day, value: -1, to: date).flatMap { day(at: $0)?.times?.last }
        }
        let index = next.index == 0 ? 5 : next.index == 2 ? 0 : next.index - 1
        guard let times = current?.times, times.indices.contains(index), times[index] < next.time else { return nil }
        return times[index]
    }

    /// A widget with a scene keeps the dark colours that read over it.
    func light(artwork: Bool, systemLight: Bool) -> Bool {
        !artwork && lightColors != nil && (mode == "light" || (mode == "system" && systemLight))
    }

    func colors(for id: String?, light: Bool = false) -> [String: String] {
        let base = light ? lightColors ?? colors : colors
        guard let id, let palette = palettes?.first(where: { $0.id == id }) else { return base }
        return base.merging(light ? palette.lightColors ?? palette.colors : palette.colors) { _, selected in selected }
    }

    enum Artwork: Equatable {
        case daylight(theme: String, minute: Int)
        case saved(Data)
        case scene(String)
    }

    func artwork(for choice: String?, at date: Date, opacityPercent: Int = 100, calendar: Calendar = .current) -> Artwork? {
        guard opacityPercent > 0 else { return nil }
        if let theme = daylightTheme(for: choice) {
            return .daylight(theme: theme, minute: PhoneClock.localMinute(at: date, calendar: calendar))
        }
        guard let id = choice == "app" ? phoneScene : choice, id != "plain" else { return nil }
        if choice == "app", let phoneArtwork { return .saved(phoneArtwork) }
        return scenes?.contains(where: { $0.id == id }) == true ? .scene(id) : nil
    }

    private func daylightTheme(for choice: String?) -> String? {
        guard choice == "app", phoneScene == "daylight" else { return nil }
        return phoneRecipe
    }

    func updateDates(from now: Date, until horizon: Date, circle: Bool, scene: String?) -> Set<Date> {
        var updates = Set([now])
        for day in days {
            for time in [day.start] + (day.times ?? []) where time > now && time <= horizon { updates.insert(time) }
        }
        let daylight = daylightTheme(for: scene) != nil
        if daylight || (circle && locationConfirmed == true) {
            var time = now.addingTimeInterval(1800)
            while time <= horizon {
                if daylight || nextPrayer(at: time) != nil { updates.insert(time) }
                time = time.addingTimeInterval(1800)
            }
        }
        return updates
    }

    func contrast(for palette: String?, artwork: Bool, light: Bool = false) -> Contrast? {
        // Dark text needs its own page behind it, whatever the Home Screen shows.
        if light { return .opaque }
        if let palette, palettes?.contains(where: { $0.id == palette }) == true { return nil }
        if let phoneTheme {
            guard phoneTheme == "custom" else { return nil }
        } else {
            guard let palettes else { return nil }
            let base = palettes.first(where: { $0.id == "mihrab" })?.colors ?? [:]
            if palettes.contains(where: {
                $0.colors == colors || base.merging($0.colors) { _, selected in selected } == colors
            }) {
                return nil
            }
        }
        return (artwork ? sceneContrast : plainContrast) ?? .opaque
    }

    static func opacity(percent: Int) -> Double {
        Double(min(100, max(0, percent))) / 100
    }
}
