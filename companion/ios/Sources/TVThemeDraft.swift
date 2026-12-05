import Foundation

struct TVThemeDraft: Codable, Equatable {
    let version: Int
    var colors: [String: String]?
    var background: String?
    var lighting: Int?
    var surface: String?

    static func read(_ value: String, maximum: Int = 8192) -> Self? {
        if value.isEmpty {
            return Self(version: 1, colors: nil, background: nil, lighting: nil, surface: nil)
        }
        let data = Data(value.utf8)
        guard data.count <= maximum,
              let fields = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              Set(fields.keys).isSubset(of: ["version", "colors", "background", "lighting", "surface"]),
              fields.values.allSatisfy({ !($0 is NSNull) }),
              let theme = try? JSONDecoder().decode(Self.self, from: data),
              theme.version == 1 else { return nil }
        return theme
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
              surface.map(surfaces.contains) ?? true,
              let data = try? JSONEncoder().encode(self), data.count <= maximum else { return nil }
        return String(decoding: data, as: UTF8.self)
    }
}
