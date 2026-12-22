import SwiftUI
import MiqatKit
import OSLog
import UIKit

struct PhoneAppearance: Decodable {
    struct Theme: Decodable {
        let colors: [String: String]
        let background: String?
        let lighting: Int?
        let surface: String?
    }

    struct BackgroundArt: Decodable {
        let scenes: [String]
        let defaultScene: String
        let labels: [String: [String: String]]
    }

    let backgroundArt: BackgroundArt
    let themes: [String: Theme]
    /// Light palettes drawn by hand. Other themes derive theirs.
    let lightColors: [String: [String: String]]
    let themeOrder: [String]
    let themeKeys: [String]
    let themeSurfaces: [String]
    let themeBackgrounds: [String]
    let themeGlassOpacity: Float
    static let catalog: Self = PhoneData.load("phone-appearance")

    static func color(_ role: String, preferences: PhonePreferences) -> Color {
        color(colors(preferences)[role]) ?? .black
    }

    /// The colours on screen, light or dark.
    static func colors(_ preferences: PhonePreferences) -> [String: String] {
        let dark = authoredColors(preferences)
        return preferences.light ? lightColors(dark, theme: preferences.theme) : dark
    }

    static func lightColors(_ dark: [String: String], theme: String) -> [String: String] {
        if let designed = catalog.lightColors[theme] { return designed }
        let key = catalog.themeKeys.map { dark[$0] ?? "" }.joined() as NSString
        if let saved = derived.object(forKey: key) as? [String: String] { return saved }
        let light = LightPalette.shared.of(colors: dark)
        derived.setObject(light as NSDictionary, forKey: key)
        return light
    }

    private static let derived = NSCache<NSString, NSDictionary>()

    /// The dark palette a theme is written in.
    static func authoredColors(_ preferences: PhonePreferences) -> [String: String] {
        let base = catalog.themes["mihrab"]?.colors ?? [:]
        let overrides = preferences.theme == "custom" ? preferences.customTheme?.draft?.colors
            : catalog.themes[preferences.theme]?.colors
        return base.merging(overrides ?? [:]) { _, selected in selected }
    }

    static func readTheme(_ input: String) -> TVThemeDraft? {
        TVThemeDraft.decode(input, maximum: ThemePalette.shared.importLimit())
    }

    static func acceptTheme(_ draft: TVThemeDraft) -> PhoneCustomTheme? {
        let limit = Int(ThemePalette.shared.importLimit())
        guard let result = draft.encoded(keys: catalog.themeKeys, backgrounds: catalog.themeBackgrounds,
                                          surfaces: catalog.themeSurfaces, maximum: limit) else { return nil }
        let base = catalog.themes["mihrab"]?.colors ?? [:]
        let colors = result.document.mergedColors(base: base)
        guard ThemePalette.shared.readable(colors: colors, surface: draft.surface, glassOpacity: catalog.themeGlassOpacity, whiteControls: true)
        else { return nil }
        return PhoneCustomTheme(draft: draft, payload: result.payload)
    }

    /// The custom theme, or a new one that starts from the colours on screen.
    static func editable(_ preferences: PhonePreferences) -> TVThemeDraft {
        var source = preferences
        if source.customTheme?.draft != nil { source.theme = "custom" }
        var theme = source.customTheme?.draft ?? TVThemeDraft(version: 1)
        theme.colors = authoredColors(source).filter { catalog.themeKeys.contains($0.key) }
        return theme
    }

    static func recolored(_ theme: TVThemeDraft, colors: [String: String]) -> PhoneCustomTheme? {
        var next = theme
        next.colors = colors
        if let accepted = acceptTheme(next) { return accepted }
        // An imported glass surface can be too clear for the new colours.
        next.surface = nil
        return acceptTheme(next)
    }

    /// Text over a landscape keeps the theme's dark colours, even on a light page.
    static func tone(_ preferences: PhonePreferences, over scene: String) -> PhonePreferences {
        catalog.resolved(scene, preferences: preferences) == "plain" ? preferences : preferences.scenic
    }

    static func color(_ hex: String?) -> Color? {
        Color(phoneHex: hex)
    }

    static func rgb(_ hex: String?) -> Int32? {
        guard let hex, hex.hasPrefix("#"), hex.count == 7 else { return nil }
        return Int32(hex.dropFirst(), radix: 16)
    }

    static func artworkShade(_ minimum: Double, preferences: PhonePreferences, whiteChrome: Bool) -> Double {
        guard preferences.theme == "custom" || preferences.light else { return minimum }
        let least = preferences.light ? max(minimum, 240.0 / 255) : minimum
        let colors = Self.colors(preferences)
        guard let ground = rgb(colors["lapis-900"]), let ink = rgb(colors["plaster-100"]),
              let muted = rgb(colors["mist-400"]), let accent = rgb(colors["gold-400"]) else { return 1 }
        let palette = ThemePalette.shared
        var opacity = palette.artworkOpacity(ground: ground, ink: ink, muted: muted, accent: accent,
                                             minimum: Int32(least * 255))
        if whiteChrome && !preferences.light {
            opacity = palette.artworkOpacity(ground: ground, ink: 0xFFFFFF, muted: muted, accent: accent,
                                            minimum: opacity)
        }
        return max(least, Double(opacity) / 255)
    }

    static func secondaryArtworkText(_ preferences: PhonePreferences) -> AnyShapeStyle {
        preferences.theme == "custom" || preferences.light ? AnyShapeStyle(color("mist-400", preferences: preferences))
            : AnyShapeStyle(HierarchicalShapeStyle.secondary)
    }

    static func ambient(_ preferences: PhonePreferences) -> Color {
        let level = AppearanceLighting.shared.ambient(saved: Int32(preferences.lighting),
                                                       preset: Int32(PhonePreferences.defaultLighting))
        return (level > 0 ? color("gold-400", preferences: preferences) : .black).opacity(abs(level))
    }

    static func themeNames(_ preferences: PhonePreferences) -> [String] {
        PhoneData.list("themeNames", arabic: preferences.arabic)
    }

    static func themeName(_ id: String, preferences: PhonePreferences) -> String {
        let names = themeNames(preferences)
        if id == "custom" { return names.last ?? preferences.text("phone_theme_edit") }
        guard let index = catalog.themeOrder.firstIndex(of: id), names.indices.contains(index) else { return id }
        return names[index]
    }

    static func backgroundName(_ id: String, preferences: PhonePreferences) -> String {
        if id == "plain" { return preferences.text("phone_plain_short") }
        return catalog.backgroundArt.labels[id]?[preferences.arabic ? "ar" : "en"] ?? id
    }

    func recipeTheme(_ preferences: PhonePreferences) -> String {
        PhoneBackground.shared.recipeTheme(theme: preferences.theme, preset: preferences.appearancePreset)
    }

    func resolved(_ scene: String, preferences: PhonePreferences) -> String {
        let custom = preferences.theme == "custom" ? preferences.customTheme?.draft?.background : nil
        return PhoneBackground.shared.resolve(selected: scene, preset: custom ?? themes[recipeTheme(preferences)]?.background,
                                              defaultScene: backgroundArt.defaultScene)
    }
}

extension View {
    @ViewBuilder
    func phoneArtworkButton(_ preferences: PhonePreferences) -> some View {
        if preferences.theme == "custom" {
            buttonStyle(.borderless)
        } else {
            buttonStyle(.bordered)
        }
    }
}

struct PhoneCustomTheme: Codable, Equatable {
    let draft: TVThemeDraft?
    let payload: String

    fileprivate init(draft: TVThemeDraft, payload: String) {
        self.draft = draft
        self.payload = payload
    }

    init(from decoder: Decoder) throws {
        do {
            payload = try decoder.singleValueContainer().decode(String.self)
        } catch {
            Logger(subsystem: "tv.miqat.ios", category: "Appearance").error("Stored phone theme is not a string")
            payload = ""
        }
        draft = PhoneAppearance.readTheme(payload)
    }

    func encode(to encoder: Encoder) throws {
        var container = encoder.singleValueContainer()
        try container.encode(payload)
    }

    static func == (lhs: Self, rhs: Self) -> Bool { lhs.draft == rhs.draft }
}

struct PhoneBackdrop: View {
    let preferences: PhonePreferences
    let scene: String
    let shade: Double
    var portrait = true
    var maxPixelSize = 1600
    var whiteChrome = false
    var ambientLighting = false
    var prayer: Int?

    private var lit: Bool {
        ambientLighting && !preferences.light && preferences.lighting != PhonePreferences.defaultLighting
    }

    var body: some View {
        let resolved = PhoneAppearance.catalog.resolved(scene, preferences: preferences)
        let opacity = shade == 0 || (resolved == "plain" && !lit) ? shade
            : PhoneAppearance.artworkShade(shade, preferences: preferences, whiteChrome: whiteChrome)
        Group {
            if resolved == "daylight" && opacity < 1 {
                TimelineView(.everyMinute) { time in backdrop(resolved, opacity: opacity, date: time.date) }
            } else {
                backdrop(resolved, opacity: opacity, date: .now)
            }
        }
        .accessibilityHidden(true)
        .allowsHitTesting(false)
    }

    @ViewBuilder
    private func backdrop(_ resolved: String, opacity: Double, date: Date) -> some View {
        let ground = PhoneAppearance.color("lapis-900", preferences: preferences)
        let layers = GeometryReader { frame in
            ZStack {
                ground
                if opacity < 1, resolved == "miqat_signature" {
                    Stillwater(colors: PhoneAppearance.authoredColors(preferences),
                               prayer: prayer ?? PrayerSchedule.shared.upcomingPrayer(at: date))
                } else if opacity < 1, let image = PhoneBackgroundImage.artwork(resolved, preferences: preferences,
                        portrait: portrait, maxPixelSize: maxPixelSize, date: date) {
                    Image(uiImage: image).resizable().scaledToFill()
                        .frame(width: frame.size.width, height: frame.size.height).clipped()
                }
                if lit && preferences.theme == "custom" { PhoneAppearance.ambient(preferences) }
                if resolved != "plain" || (lit && preferences.theme == "custom") { ground.opacity(opacity) }
                if lit && preferences.theme != "custom" { PhoneAppearance.ambient(preferences) }
            }
        }
        if preferences.theme == "custom" && opacity < 1 && (resolved != "plain" || lit) {
            layers.drawingGroup(opaque: true, colorMode: .nonLinear)
        } else {
            layers
        }
    }
}

extension PhoneBackgroundImage {
    static func artwork(_ scene: String, preferences: PhonePreferences, portrait: Bool, maxPixelSize: Int,
                        date: Date = .now) -> UIImage? {
        let recipe = PhoneAppearance.catalog.recipeTheme(preferences)
        let palette = PhoneAppearance.authoredColors(preferences)
        if scene == "miqat_signature", let ground = palette["lapis-900"],
           ground != PhoneAppearance.catalog.themes["mihrab"]?.colors["lapis-900"],
           let image = signature(ground: ground, portrait: portrait, maxPixelSize: maxPixelSize) {
            return image
        }
        if let image = composite(scene, theme: recipe, colors: palette, maxPixelSize: maxPixelSize,
                                 minute: scene == "daylight" ? PhoneClock.localMinute(at: date) : 0) {
            return image
        }
        guard PhoneAppearance.catalog.backgroundArt.scenes.contains(scene) else { return nil }
        let ext = scene == "miqat_signature" && portrait ? "png" : "jpg"
        return thumbnail(scene, ext: ext, maxPixelSize: maxPixelSize)
    }
}

struct PhoneDisplayScale: ViewModifier {
    @Environment(\.dynamicTypeSize) private var systemSize
    @Environment(\.accessibilityReduceMotion) private var systemReducesMotion
    let preferences: PhonePreferences

    func body(content: Content) -> some View {
        let percent = min(150, max(80, preferences.displaySize))
        let adjusted = Self.scaledSize(from: systemSize, percent: percent)
        content
            .dynamicTypeSize(systemSize.isAccessibilitySize ? max(adjusted, systemSize) : adjusted)
            .transaction {
                if systemReducesMotion || preferences.reduceMotion {
                    $0.animation = nil
                    $0.disablesAnimations = true
                }
            }
    }

    private static func scaledSize(from system: DynamicTypeSize, percent: Int) -> DynamicTypeSize {
        let sizes: [(DynamicTypeSize, UIContentSizeCategory)] = [
            (.xSmall, .extraSmall), (.small, .small), (.medium, .medium), (.large, .large),
            (.xLarge, .extraLarge), (.xxLarge, .extraExtraLarge), (.xxxLarge, .extraExtraExtraLarge),
            (.accessibility1, .accessibilityMedium), (.accessibility2, .accessibilityLarge),
            (.accessibility3, .accessibilityExtraLarge), (.accessibility4, .accessibilityExtraExtraLarge),
            (.accessibility5, .accessibilityExtraExtraExtraLarge),
        ]
        guard percent != 100, let current = sizes.firstIndex(where: { $0.0 == system }) else { return system }
        let points = sizes.map { size in
            UIFont.preferredFont(forTextStyle: .body,
                                 compatibleWith: UITraitCollection(preferredContentSizeCategory: size.1)).pointSize
        }
        let target = points[current] * CGFloat(percent) / 100
        let nearest = points.indices.min(by: { abs(points[$0] - target) < abs(points[$1] - target) }) ?? current
        return sizes[nearest].0
    }
}
