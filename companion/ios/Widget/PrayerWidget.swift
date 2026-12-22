import AppIntents
import OSLog
import SwiftUI
import WidgetKit

extension WidgetSnapshot {
    private static let logger = Logger(subsystem: "tv.miqat.ios", category: "Widget snapshot")

    static func load() -> Self? {
        guard let url = file else {
            logger.error("Widget snapshot app group container unavailable")
            return nil
        }
        let data: Data
        do {
            data = try Data(contentsOf: url)
        } catch let error as CocoaError where [.fileReadNoSuchFile, .fileNoSuchFile].contains(error.code) {
            logger.debug("Widget snapshot unavailable: \(error.localizedDescription, privacy: .private)\n\(Thread.callStackSymbols.joined(separator: "\n"), privacy: .private)")
            return nil
        } catch {
            logger.error("Could not read widget snapshot: \(String(reflecting: error), privacy: .private)\n\(Thread.callStackSymbols.joined(separator: "\n"), privacy: .private)")
            return nil
        }
        let snapshot: Self
        do {
            snapshot = try decode(data, recipeAliases: PhoneBackgroundImage.recipeAliases)
        } catch {
            logger.error("Could not decode widget snapshot: \(String(reflecting: error), privacy: .private)\n\(Thread.callStackSymbols.joined(separator: "\n"), privacy: .private)")
            return nil
        }
        guard snapshot.names.count == 6, snapshot.days.allSatisfy({ $0.times.map { $0.count == 6 } ?? true }) else {
            logger.error("Widget snapshot has an invalid prayer count")
            return nil
        }
        return snapshot
    }
}

enum PrayerWidgetStyle: String, AppEnum {
    case adaptive, next, strip, timetable, circle

    static let typeDisplayRepresentation = TypeDisplayRepresentation(name: "Prayer layout")
    static let caseDisplayRepresentations: [Self: DisplayRepresentation] = [
        .adaptive: "Adaptive", .next: "Next prayer", .strip: "Prayer strip", .timetable: "Daily timetable", .circle: "Circle",
    ]
}

struct PrayerWidgetOptions: WidgetConfigurationIntent {
    static let title: LocalizedStringResource = "Prayer widget"

    @Parameter(title: "Layout", default: .adaptive) var layout: PrayerWidgetStyle
    @Parameter(title: "Hijri date", default: true) var hijri: Bool
    @Parameter(title: "Gregorian date", default: false) var gregorian: Bool
    @Parameter(title: "120% text size", default: false) var large: Bool
    @Parameter(title: "Theme") var palette: PrayerWidgetPalette?
    @Parameter(title: "Background scene") var scene: PrayerWidgetScene?
    @Parameter(title: "Background opacity (%)", default: 100, inclusiveRange: (0, 100)) var opacityPercent: Int
}

struct PrayerWidgetEntry: TimelineEntry {
    let date: Date
    let snapshot: WidgetSnapshot?
    let options: PrayerWidgetOptions

    var current: WidgetSnapshot.Day? { snapshot?.day(at: date) }

    var next: (index: Int, time: Date)? { snapshot?.nextPrayer(at: date) }

    var artwork: WidgetSnapshot.Artwork? {
        snapshot?.artwork(for: options.scene?.id, at: date, opacityPercent: options.opacityPercent)
    }
    func light(_ scheme: ColorScheme) -> Bool {
        snapshot?.light(artwork: artwork != nil, systemLight: scheme == .light) == true
    }
    func contrast(light: Bool) -> WidgetSnapshot.Contrast? {
        snapshot?.contrast(for: options.palette?.id, artwork: artwork != nil, light: light)
    }
    func backdropOpacity(light: Bool) -> Double {
        max(WidgetSnapshot.opacity(percent: options.opacityPercent), Double(contrast(light: light)?.minimumOpacity ?? 0) / 255)
    }
    func outlineHighlight(light: Bool) -> Bool {
        backdropOpacity(light: light) < Double(contrast(light: light)?.minimumHighlightOpacity ?? 0) / 255
    }

    var message: String {
        let fallback = String(localized: "Open Miqat")
        if snapshot?.needsRefresh(at: date) == true { return snapshot?.refreshMessage ?? fallback }
        if snapshot?.locationConfirmed == true { return snapshot?.unavailableMessage ?? fallback }
        return snapshot?.locationMessage ?? fallback
    }
}

struct PrayerWidgetProvider: AppIntentTimelineProvider {
    func placeholder(in context: Context) -> PrayerWidgetEntry {
        .init(date: .now, snapshot: nil, options: PrayerWidgetOptions())
    }

    func snapshot(for configuration: PrayerWidgetOptions, in context: Context) async -> PrayerWidgetEntry {
        .init(date: .now, snapshot: WidgetSnapshot.load(), options: configuration)
    }

    func timeline(for configuration: PrayerWidgetOptions, in context: Context) async -> Timeline<PrayerWidgetEntry> {
        let now = Date.now
        let snapshot = WidgetSnapshot.load()
        let horizon = now.addingTimeInterval(36 * 3600)
        let updates = snapshot?.updateDates(from: now, until: horizon, circle: [.adaptive, .next, .circle].contains(configuration.layout),
                                            scene: configuration.opacityPercent > 0 ? configuration.scene?.id : nil) ?? [now]
        let entries = updates.sorted().map { PrayerWidgetEntry(date: $0, snapshot: snapshot, options: configuration) }
        return Timeline(entries: entries, policy: .after(horizon))
    }
}

struct PrayerWidgetView: View {
    @Environment(\.widgetFamily) private var family
    @Environment(\.colorScheme) private var scheme
    @ScaledMetric(relativeTo: .body) private var bodyPoints: CGFloat = 15
    let entry: PrayerWidgetEntry
    private let icons = ["sunrise", "sun.horizon", "sun.max", "sun.min", "sunset", "moon.stars"]
    private var light: Bool { entry.light(scheme) }

    var body: some View {
        Group {
            if let snapshot = entry.snapshot, let next = entry.next {
                switch entry.options.layout {
                case .circle: circle(snapshot, next: next)
                case .next where family == .systemMedium: pair(snapshot, next: next)
                case .strip where family != .systemSmall: strip(snapshot, next: next)
                case .timetable where family == .systemMedium: mediumTimetable(snapshot, next: next)
                case .timetable where family == .systemLarge: timetable(snapshot, next: next)
                case .adaptive where family == .systemLarge: timetable(snapshot, next: next)
                case .adaptive where family == .systemMedium: pair(snapshot, next: next)
                default: summary(snapshot, next: next)
                }
            } else {
                VStack(alignment: .leading, spacing: 8) {
                    Image(systemName: "sun.horizon")
                    Text(entry.message).font(textFont(1)).multilineTextAlignment(.center)
                }
            }
        }
        .font(textFont(1))
        .foregroundStyle(color("plaster-100", fallback: .white))
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .environment(\.layoutDirection, entry.snapshot?.arabic == true ? .rightToLeft : .leftToRight)
        .environment(\.locale, entry.snapshot?.locale ?? .current)
        .containerBackground(for: .widget) {
            PrayerWidgetBackdrop(artwork: entry.artwork,
                phoneColors: entry.snapshot?.colors ?? [:],
                ground: color("lapis-900", fallback: Color(red: 0.04, green: 0.18, blue: 0.20)),
                opacity: entry.backdropOpacity(light: light), contrast: entry.contrast(light: light))
        }
        .widgetURL(URL(string: "miqat://prayer"))
    }

    @ViewBuilder
    private func pair(_ snapshot: WidgetSnapshot, next: (index: Int, time: Date)) -> some View {
        if let following = snapshot.nextPrayer(at: next.time.addingTimeInterval(1)), following.time > next.time {
            let start = snapshot.previousPrayer(at: entry.date, next: next) ?? entry.date
            let span = next.time.timeIntervalSince(start)
            let progress = span > 0 ? min(1, max(0, entry.date.timeIntervalSince(start) / span)) : 0
            VStack(spacing: 4) {
                HStack(spacing: 4) {
                    endpoint(snapshot, next).foregroundStyle(color("gold-400", fallback: .yellow))
                    ZStack {
                        Circle().trim(from: 0, to: 0.7222).stroke(color("plaster-100", fallback: .white).opacity(0.25), lineWidth: 2)
                            .rotationEffect(.degrees(140))
                        Circle().trim(from: progress * 0.7222, to: 0.7222)
                            .stroke(color("gold-400", fallback: .yellow), style: StrokeStyle(lineWidth: 2, lineCap: .round))
                            .rotationEffect(.degrees(140))
                        Text(timerInterval: entry.date...next.time, pauseTime: next.time, countsDown: true)
                            .font(textFont(1).monospacedDigit()).multilineTextAlignment(.center).padding(6)
                    }.aspectRatio(1, contentMode: .fit).frame(maxWidth: .infinity)
                    endpoint(snapshot, following)
                }
                dates
            }.lineLimit(1).minimumScaleFactor(0.65)
        } else {
            summary(snapshot, next: next)
        }
    }

    private func endpoint(_ snapshot: WidgetSnapshot, _ prayer: (index: Int, time: Date)) -> some View {
        VStack(spacing: 6) {
            Label(snapshot.names[prayer.index], systemImage: icons[prayer.index])
            Text(clock(prayer.time, snapshot)).font(textFont(1.15).monospacedDigit())
        }.frame(maxWidth: .infinity)
    }

    private func summary(_ snapshot: WidgetSnapshot, next: (index: Int, time: Date), inCircle: Bool = false) -> some View {
        VStack(spacing: 4) {
            Label(snapshot.names[next.index], systemImage: icons[next.index])
                .font(textFont(inCircle ? 1.2 : 1).weight(.semibold))
                .lineLimit(1)
            Text(clock(next.time, snapshot)).font(textFont(inCircle ? 1 : 1.25).monospacedDigit())
                .lineLimit(1)
            Text(timerInterval: entry.date...next.time, pauseTime: next.time, countsDown: true)
                .font(textFont(inCircle ? 0.8 : 1).monospacedDigit())
                .lineLimit(1)
                .multilineTextAlignment(.center)
            dates
        }
        .minimumScaleFactor(0.75)
    }

    private func circle(_ snapshot: WidgetSnapshot, next: (index: Int, time: Date)) -> some View {
        let ratio = snapshot.previousPrayer(at: entry.date, next: next).flatMap { previous -> Double? in
            guard previous < next.time else { return nil }
            return next.time.timeIntervalSince(entry.date) / next.time.timeIntervalSince(previous)
        } ?? 0
        return ZStack {
            Circle().strokeBorder(color("plaster-100", fallback: .white).opacity(0.20), lineWidth: 3)
            Circle().trim(from: 0, to: min(1, max(0, ratio)))
                .stroke(color("gold-400", fallback: .yellow), style: StrokeStyle(lineWidth: 3, lineCap: .round))
                .rotationEffect(.degrees(-90)).padding(2)
            summary(snapshot, next: next, inCircle: true).padding(10)
        }
        .aspectRatio(1, contentMode: .fit)
    }

    private func strip(_ snapshot: WidgetSnapshot, next: (index: Int, time: Date)) -> some View {
        VStack(spacing: 8) {
            dates
            HStack(spacing: 4) {
                ForEach(0..<6, id: \.self) { index in
                    VStack(spacing: 3) {
                        Image(systemName: icons[index]).accessibilityHidden(true)
                        Text(snapshot.names[index]).font(textFont(0.75)).lineLimit(1).minimumScaleFactor(0.6)
                        Text(clock(prayerTime(index, next: next), snapshot))
                            .font(textFont(0.75).monospacedDigit()).lineLimit(1).minimumScaleFactor(0.6)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 4)
                    .background(index == next.index && !entry.outlineHighlight(light: light) ? .white.opacity(0.17) : .clear,
                                in: .rect(cornerRadius: 6))
                    .overlay {
                        if index == next.index && entry.outlineHighlight(light: light) {
                            RoundedRectangle(cornerRadius: 6).strokeBorder(color("gold-400", fallback: .yellow), lineWidth: 2)
                        }
                    }
                }
            }
        }
    }

    private func timetable(_ snapshot: WidgetSnapshot, next: (index: Int, time: Date)) -> some View {
        VStack(alignment: .leading, spacing: 7) {
            summary(snapshot, next: next)
            ForEach(0..<6, id: \.self) { index in
                HStack {
                    Label(snapshot.names[index], systemImage: icons[index])
                    Spacer()
                    Text(clock(prayerTime(index, next: next), snapshot))
                }
                .fontWeight(index == next.index ? .semibold : .regular)
            }
        }
    }

    private func mediumTimetable(_ snapshot: WidgetSnapshot, next: (index: Int, time: Date)) -> some View {
        VStack(spacing: 5) {
            HStack {
                Label(snapshot.names[next.index], systemImage: icons[next.index])
                    .foregroundStyle(color("gold-400", fallback: .yellow))
                Spacer(minLength: 4)
                Text(timerInterval: entry.date...next.time, pauseTime: next.time, countsDown: true)
                    .monospacedDigit()
            }
            .font(textFont(1).weight(.semibold))
            .lineLimit(1)
            .minimumScaleFactor(0.65)
            dates
            Grid(horizontalSpacing: 12, verticalSpacing: 4) {
                ForEach(0..<3, id: \.self) { index in
                    GridRow {
                        compactPrayer(index, snapshot, next: next)
                        compactPrayer(index + 3, snapshot, next: next)
                    }
                }
            }
        }
    }

    private func compactPrayer(_ index: Int, _ snapshot: WidgetSnapshot, next: (index: Int, time: Date)) -> some View {
        HStack(spacing: 3) {
            Text(snapshot.names[index])
            Spacer(minLength: 2)
            Text(clock(prayerTime(index, next: next), snapshot)).monospacedDigit()
        }
        .font(textFont(0.75))
        .lineLimit(1)
        .minimumScaleFactor(0.65)
        .foregroundStyle(index == next.index ? color("gold-400", fallback: .yellow) : color("plaster-100", fallback: .white))
    }

    private var dates: some View {
        VStack(spacing: 1) {
            if entry.options.hijri, let date = entry.current?.hijri { Text(date).lineLimit(1) }
            if entry.options.gregorian, let date = entry.current?.gregorian { Text(date).lineLimit(1) }
        }
        .font(textFont(0.75))
        .minimumScaleFactor(0.7)
    }

    private func textFont(_ relativeSize: CGFloat) -> Font {
        .system(size: bodyPoints * relativeSize * (entry.options.large ? 1.2 : 1))
    }

    private func prayerTime(_ index: Int, next: (index: Int, time: Date)) -> Date {
        if index == next.index { return next.time }
        return entry.current?.times?[index] ?? next.time
    }

    private func clock(_ date: Date, _ snapshot: WidgetSnapshot) -> String {
        let formatter = DateFormatter()
        formatter.locale = snapshot.locale
        formatter.timeZone = TimeZone(identifier: snapshot.timezone)
        formatter.dateFormat = PhoneClock.pattern(snapshot.clock)
        return formatter.string(from: date)
    }

    private func color(_ key: String, fallback: Color) -> Color {
        Color(phoneHex: entry.snapshot?.colors(for: entry.options.palette?.id, light: light)[key]) ?? fallback
    }
}

@main
struct PrayerWidget: Widget {
    var body: some WidgetConfiguration {
        AppIntentConfiguration(kind: WidgetSnapshot.widgetKind, intent: PrayerWidgetOptions.self, provider: PrayerWidgetProvider()) {
            PrayerWidgetView(entry: $0)
        }
        .configurationDisplayName("Miqat Prayer")
        .description("Next prayer and the daily timetable.")
        .supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
    }
}
