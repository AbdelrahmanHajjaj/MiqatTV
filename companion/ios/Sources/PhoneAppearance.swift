import SwiftUI
import ImageIO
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
        struct Layer: Decodable {
            let mask: String
            let role: String
            let opacity: Double
        }

        let scenes: [String]
        let defaultScene: String
        let labels: [String: [String: String]]
        let daylight: [Double]
        let recipes: [String: [String: [Layer]]]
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
        guard let hex, hex.hasPrefix("#"), hex.count == 7,
              let value = UInt32(hex.dropFirst(), radix: 16) else { return nil }
        return Color(red: Double((value >> 16) & 255) / 255,
                     green: Double((value >> 8) & 255) / 255,
                     blue: Double(value & 255) / 255)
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

enum PhoneBackgroundImage {
    private static let images = NSCache<NSString, UIImage>()

    static func artwork(_ scene: String, theme: String, portrait: Bool, maxPixelSize: Int, date: Date = .now) -> UIImage? {
        let catalog = PhoneAppearance.catalog
        if let layers = catalog.backgroundArt.recipes[theme]?[scene], let palette = catalog.themes[theme]?.colors {
            let time = Calendar.current.dateComponents([.hour, .minute], from: date)
            let minute = scene == "daylight" ? (time.hour ?? 0) * 60 + (time.minute ?? 0) : 0
            let width = min(maxPixelSize, 960)
            let key = "\(scene):\(theme):\(width):\(minute)" as NSString
            if let cached = images.object(forKey: key) { return cached }
            let size = CGSize(width: CGFloat(width), height: CGFloat(width) * 9 / 16)
            let format = UIGraphicsImageRendererFormat()
            format.scale = 1
            format.opaque = true
            let image = UIGraphicsImageRenderer(size: size, format: format).image { renderer in
                let rect = CGRect(origin: .zero, size: size)
                func color(_ role: String) -> UIColor { UIColor(PhoneAppearance.color(palette[role]) ?? .black) }
                color(scene == "lattice" ? "lapis-900" : "lapis-950").setFill()
                renderer.fill(rect)
                for layer in layers {
                    let factor = scene == "daylight" && layer.mask == "glow" ? catalog.backgroundArt.daylight[minute] : 1
                    thumbnail(layer.mask, ext: "png", directory: "masks", maxPixelSize: width)?
                        .withTintColor(color(layer.role), renderingMode: .alwaysOriginal)
                        .draw(in: rect, blendMode: .normal, alpha: CGFloat(layer.opacity * factor))
                }
            }
            images.setObject(image, forKey: key, cost: width * Int(size.height) * 4)
            return image
        }
        guard catalog.backgroundArt.scenes.contains(scene) else { return nil }
        let ext = scene == "miqat_signature" && portrait ? "png" : "jpg"
        return thumbnail(scene, ext: ext, maxPixelSize: maxPixelSize)
    }

    private static func thumbnail(_ scene: String, ext: String, directory: String? = nil, maxPixelSize: Int) -> UIImage? {
        let key = "\(directory ?? "")/\(scene).\(ext):\(maxPixelSize)" as NSString
        if let cached = Self.images.object(forKey: key) { return cached }
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: maxPixelSize,
        ]
        guard let url = Bundle.main.url(forResource: scene, withExtension: ext, subdirectory: directory),
              let source = CGImageSourceCreateWithURL(url as CFURL, nil),
              let image = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) else { return nil }
        let result = UIImage(cgImage: image)
        Self.images.totalCostLimit = 32 * 1024 * 1024
        Self.images.setObject(result, forKey: key, cost: image.bytesPerRow * image.height)
        return result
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
