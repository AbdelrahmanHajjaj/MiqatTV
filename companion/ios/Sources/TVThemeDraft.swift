import Foundation
import MiqatKit
import OSLog

struct TVThemeDraft: Encodable, Equatable {
    static let maximumTVBytes: Int32 = 8192

    let version: Int
    var colors: [String: String]?
    var background: String?
    var lighting: Int?
    var surface: String?
    private static let logger = Logger(subsystem: "tv.miqat.ios", category: "Appearance")

    struct PreviewPalette: Decodable {
        let colors: [String: String]?

        init(from decoder: Decoder) throws {
            let container = try decoder.singleValueContainer()
            do {
                colors = try container.decode([String: String].self)
            } catch let error as DecodingError {
                let stack = Thread.callStackSymbols.joined(separator: "\n")
                TVThemeDraft.logger.warning("TV preview palette could not be decoded: \(String(describing: error), privacy: .private)\n\(stack, privacy: .private)")
                colors = nil
            }
        }
    }

    static func opensEditor(palette: String?, editingAvailable: Bool) -> Bool {
        editingAvailable && (palette?.isEmpty ?? true)
    }

    static func read(_ value: String) -> Self? {
        if value.isEmpty {
            return Self(version: 1, colors: nil, background: nil, lighting: nil, surface: nil)
        }
        return decode(value, maximum: maximumTVBytes)
    }

    static func decode(_ value: String, maximum: Int32) -> Self? {
        guard let document = ThemeDocument.companion.parse(document: value, maximumBytes: maximum,
                                                           integerPolicy: .exactValue, allowLeadingBom: true)
        else { return nil }
        return Self(version: 1, colors: document.colors, background: document.background,
                    lighting: document.lighting?.intValue, surface: document.surface)
    }

    func changes(keys: [String], backgrounds: [String], surfaces: [String], maximum: Int) -> [String: String]? {
        guard let result = encoded(keys: keys, backgrounds: backgrounds, surfaces: surfaces, maximum: maximum)
        else { return nil }
        return TvSettingEdits.shared.changesFor(id: "appearance.custom-theme", value: result.payload)
    }

    func encoded(keys: [String], backgrounds: [String], surfaces: [String], maximum: Int)
        -> (payload: String, document: ThemeDocument)? {
        do {
            let payload = String(decoding: try JSONEncoder().encode(self), as: UTF8.self)
            guard let document = ThemeDocument.companion.parse(document: payload, maximumBytes: Int32(clamping: maximum)),
                  document.supports(roles: keys, backgrounds: backgrounds, surfaces: surfaces) else { return nil }
            return (payload, document)
        } catch {
            Self.logger.error("Theme JSON could not be encoded: \(error.localizedDescription, privacy: .private)")
            return nil
        }
    }
}
