import MiqatKit

struct TVSettingEdit {
    let baseline: [String: String]
    let changes: [String: String]
    var conflicts: [String] = []

    var reviewKeys: [String] { Set(changes.keys).union(conflicts).sorted() }

    func requestedValue(for key: String) -> String? { changes[key] ?? baseline[key] }

    func remaining(against values: [String: String]) -> [String: String] {
        let paletteKey = "appearance.custom-theme"
        let themeKey = "appearance.theme"
        var remaining = changes.filter { key, requested in
            let current = values[key]
            guard key == paletteKey, let current, !current.isEmpty, !requested.isEmpty else {
                return current != requested
            }
            return !ThemeDocument.companion.matchesTvReadback(requested: requested, readback: current,
                                                              maximumBytes: TVThemeDraft.maximumTVBytes)
        }
        if let palette = changes[paletteKey], !palette.isEmpty, changes[themeKey] == "custom",
           remaining[paletteKey] != nil || remaining[themeKey] != nil {
            remaining[paletteKey] = palette
            remaining[themeKey] = "custom"
        }
        return remaining
    }
}
