import Foundation
import OSLog

struct TVThemeDraft: Codable, Equatable {
    let version: Int
    var colors: [String: String]?
    var background: String?
    var lighting: Int?
    var surface: String?
    private static let logger = Logger(subsystem: "tv.miqat.ios", category: "Appearance")

    static func read(_ value: String) -> Self? {
        if value.isEmpty {
            return Self(version: 1, colors: nil, background: nil, lighting: nil, surface: nil)
        }
        return decode(value, maximum: 8192, hasUniqueFields: { _ in true })
    }

    static func readPhone(_ value: String, maximum: Int, hasUniqueFields: (Int) -> Bool) -> Self? {
        decode(value, maximum: maximum, hasUniqueFields: hasUniqueFields)
    }

    private static func decode(_ value: String, maximum: Int, hasUniqueFields: (Int) -> Bool) -> Self? {
        let data = Data(value.utf8)
        guard data.count <= maximum else { return nil }
        do {
            guard let fields = try JSONSerialization.jsonObject(with: data) as? [String: Any],
                  Set(fields.keys).isSubset(of: ["version", "colors", "background", "lighting", "surface"]),
                  fields.values.allSatisfy({ !($0 is NSNull) }),
                  hasUniqueFields(fields.count + ((fields["colors"] as? [String: Any])?.count ?? 0))
            else { return nil }
            let theme = try JSONDecoder().decode(Self.self, from: data)
            return theme.version == 1 ? theme : nil
        } catch {
            logger.error("Theme JSON could not be decoded")
            return nil
        }
    }

    func changes(keys: [String], backgrounds: [String], surfaces: [String], maximum: Int) -> [String: String]? {
        guard let value = encoded(keys: keys, backgrounds: backgrounds, surfaces: surfaces, maximum: maximum)
        else { return nil }
        return ["appearance.custom-theme": value, "appearance.theme": "custom"]
    }

    func encoded(keys: [String], backgrounds: [String], surfaces: [String], maximum: Int) -> String? {
        guard version == 1,
              (colors ?? [:]).allSatisfy({ key, value in
                  keys.contains(key) && value.utf8.count == 7
                      && value.range(of: "^#[0-9a-fA-F]{6}$", options: .regularExpression) != nil
              }),
              background.map({ $0 != "theme" && backgrounds.contains($0) }) ?? true,
              lighting.map({ (0...100).contains($0) }) ?? true,
              surface.map(surfaces.contains) ?? true else { return nil }
        do {
            let data = try JSONEncoder().encode(self)
            return data.count <= maximum ? String(decoding: data, as: UTF8.self) : nil
        } catch {
            Self.logger.error("Theme JSON could not be encoded")
            return nil
        }
    }
}
