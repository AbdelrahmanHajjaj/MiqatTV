import SwiftUI
import MiqatKit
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
    let themeOrder: [String]
    static let catalog: Self = PhoneData.load("phone-appearance")

    static func color(_ role: String, preferences: PhonePreferences) -> Color {
        let theme = catalog.themes[preferences.theme] ?? catalog.themes["mihrab"]
        return color(theme?.colors[role]) ?? .black
    }

    static func color(_ hex: String?) -> Color? {
        Color(phoneHex: hex)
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
        guard let index = catalog.themeOrder.firstIndex(of: id), names.indices.contains(index) else { return id }
        return names[index]
    }

    static func backgroundName(_ id: String, preferences: PhonePreferences) -> String {
        if id == "plain" { return preferences.arabic ? "بلا خلفية" : "Plain" }
        return catalog.backgroundArt.labels[id]?[preferences.arabic ? "ar" : "en"] ?? id
    }

    func resolved(_ scene: String, theme: String) -> String {
        PhoneBackground.shared.resolve(selected: scene, preset: themes[theme]?.background, defaultScene: backgroundArt.defaultScene)
    }
}

struct PhoneBackdrop: View {
    let ground: Color
    let scene: String
    let theme: String
    let shade: Double
    var portrait = true
    var maxPixelSize = 1600

    var body: some View {
        let resolved = PhoneAppearance.catalog.resolved(scene, theme: theme)
        Group {
            if resolved == "daylight" {
                TimelineView(.everyMinute) { time in backdrop(resolved, date: time.date) }
            } else {
                backdrop(resolved, date: .now)
            }
        }
        .accessibilityHidden(true)
        .allowsHitTesting(false)
    }

    private func backdrop(_ resolved: String, date: Date) -> some View {
        GeometryReader { frame in
            ZStack {
                ground
                if let image = PhoneBackgroundImage.artwork(resolved, theme: theme, portrait: portrait, maxPixelSize: maxPixelSize, date: date) {
                    Image(uiImage: image).resizable().scaledToFill()
                        .frame(width: frame.size.width, height: frame.size.height).clipped()
                    ground.opacity(shade)
                }
            }
        }
    }
}

extension PhoneBackgroundImage {
    static func artwork(_ scene: String, theme: String, portrait: Bool, maxPixelSize: Int, date: Date = .now) -> UIImage? {
        if let palette = PhoneAppearance.catalog.themes[theme]?.colors,
           let image = composite(scene, theme: theme, colors: palette, maxPixelSize: maxPixelSize,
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
