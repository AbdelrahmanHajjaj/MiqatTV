import MiqatKit

struct TVSettingEdit {
    let baseline: [String: String]
    let changes: [String: String]
    var conflicts: [String] = []

    var reviewKeys: [String] { Set(changes.keys).union(conflicts).sorted() }

    func requestedValue(for key: String) -> String? { changes[key] ?? baseline[key] }

    func remaining(against values: [String: String]) -> [String: String] {
        changes.filter { key, requested in
            let current = values[key]
            guard key == "appearance.custom-theme", let current, !current.isEmpty, !requested.isEmpty else {
                return current != requested
            }
            return !ThemeDocument.companion.equivalent(first: requested, second: current,
                                                       maximumBytes: TVThemeDraft.maximumTVBytes)
        }
    }
}
