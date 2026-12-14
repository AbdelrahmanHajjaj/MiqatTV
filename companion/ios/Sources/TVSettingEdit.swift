import MiqatKit

struct TVSettingEdit {
    let baseline: [String: String]
    let changes: [String: String]
    var conflicts: [String] = []

    var reviewKeys: [String] { Set(changes.keys).union(conflicts).sorted() }

    func requestedValue(for key: String) -> String? { changes[key] ?? baseline[key] }

    func remaining(against values: [String: String]) -> [String: String] {
        TvSettingEdits.shared.remaining(changes: changes, readback: values, maximumThemeBytes: TVThemeDraft.maximumTVBytes)
    }
}

enum TVRecordingSync {
    @MainActor static func upload(_ slots: [String], send: (Int, String) async throws -> Bool) async throws -> Set<String> {
        var copied = Set<String>()
        for (index, slot) in slots.enumerated() {
            try Task.checkCancellation()
            do {
                if try await send(index, slot) { copied.insert(slot) }
            } catch {
                try Task.checkCancellation()
                if error is CancellationError || TVConnectionError.invalidatesAccess(error) { throw error }
                TVConnectionError.report(error, action: "TV recording upload")
            }
        }
        return copied
    }
}
