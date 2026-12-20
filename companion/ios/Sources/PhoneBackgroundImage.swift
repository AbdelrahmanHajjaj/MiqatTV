import ImageIO
import OSLog
import SwiftUI
import UIKit

extension Color {
    init?(phoneHex hex: String?) {
        guard let hex, hex.hasPrefix("#"), hex.count == 7,
              let value = UInt32(hex.dropFirst(), radix: 16) else { return nil }
        self.init(red: Double((value >> 16) & 255) / 255,
                  green: Double((value >> 8) & 255) / 255,
                  blue: Double(value & 255) / 255)
    }
}

enum PhoneBackgroundImage {
    private struct Layer: Decodable {
        let mask: String
        let role: String
        let opacity: Double
    }

    private struct Catalog: Decodable {
        let daylight: [Double]
        let groundRoles: [String: String]
        let recipeAliases: [String: String]
        let recipes: [String: [String: [Layer]]]
    }

    private static let logger = Logger(subsystem: "tv.miqat.ios", category: "Background artwork")
    private static let catalog: Catalog? = {
        guard let url = Bundle.main.url(forResource: "phone-background-recipes", withExtension: "json") else {
            logger.error("Missing bundled phone-background-recipes.json")
            return nil
        }
        do {
            let data = try Data(contentsOf: url)
            let result = try JSONDecoder().decode(Catalog.self, from: data)
            guard result.daylight.count == 1440 else {
                logger.error("Incomplete daylight curve in phone-background-recipes.json")
                return nil
            }
            return result
        } catch {
            logger.error("Could not load bundled phone-background-recipes.json: \(error.localizedDescription)")
            return nil
        }
    }()
    static var recipeAliases: [String: String] { catalog?.recipeAliases ?? [:] }

    private static let images: NSCache<NSString, UIImage> = {
        let cache = NSCache<NSString, UIImage>()
        let isExtension = Bundle.main.bundleURL.pathExtension == "appex"
        cache.totalCostLimit = (isExtension ? 4 : 32) * 1024 * 1024
        return cache
    }()

    static func signature(ground: String, portrait: Bool, maxPixelSize: Int) -> UIImage? {
        let name = portrait ? "signature-portrait-relief" : "signature-relief"
        let key = "\(name):\(ground):\(maxPixelSize)" as NSString
        if let cached = images.object(forKey: key) { return cached }
        guard let color = Color(phoneHex: ground),
              let relief = thumbnail(name, ext: "png", maxPixelSize: maxPixelSize) else { return nil }
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        let image = UIGraphicsImageRenderer(size: relief.size, format: format).image { renderer in
            let rect = CGRect(origin: .zero, size: relief.size)
            UIColor(color).setFill()
            renderer.fill(rect)
            relief.draw(in: rect)
        }
        if let bitmap = image.cgImage {
            images.setObject(image, forKey: key, cost: bitmap.bytesPerRow * bitmap.height)
        }
        return image
    }

    static func composite(_ scene: String, theme: String, colors palette: [String: String],
                          maxPixelSize: Int, minute: Int) -> UIImage? {
        guard let catalog, let layers = catalog.recipes[theme]?[scene], let ground = catalog.groundRoles[scene] else { return nil }
        let colors = ([ground] + layers.map(\.role)).map { palette[$0] ?? "" }.joined(separator: ",")
        let width = min(maxPixelSize, 960)
        let key = "\(scene):\(theme):\(width):\(minute):\(colors)" as NSString
        if let cached = images.object(forKey: key) { return cached }
        let size = CGSize(width: CGFloat(width), height: CGFloat(width) * 9 / 16)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        let image = UIGraphicsImageRenderer(size: size, format: format).image { renderer in
            let rect = CGRect(origin: .zero, size: size)
            func color(_ role: String) -> UIColor { UIColor(Color(phoneHex: palette[role]) ?? .black) }
            color(ground).setFill()
            renderer.fill(rect)
            for layer in layers {
                let factor = scene == "daylight" && layer.mask == "glow" ? catalog.daylight[minute] : 1
                thumbnail(layer.mask, ext: "png", directory: "masks", maxPixelSize: width)?
                    .withTintColor(color(layer.role), renderingMode: .alwaysOriginal)
                    .draw(in: rect, blendMode: .normal, alpha: CGFloat(layer.opacity * factor))
            }
        }
        if let bitmap = image.cgImage {
            images.setObject(image, forKey: key, cost: bitmap.bytesPerRow * bitmap.height)
        }
        return image
    }

    static func thumbnail(_ scene: String, ext: String, directory: String? = nil, maxPixelSize: Int) -> UIImage? {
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
        Self.images.setObject(result, forKey: key, cost: image.bytesPerRow * image.height)
        return result
    }
}
