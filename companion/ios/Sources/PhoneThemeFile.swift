import Foundation
import MiqatKit
import OSLog

enum PhoneThemeFile {
    private static let logger = Logger(subsystem: "tv.miqat.ios", category: "Appearance")

    static func logFailure(_ operation: String, error: Error, stack: [String] = Thread.callStackSymbols) {
        let details = error.localizedDescription + "\n" + stack.joined(separator: "\n")
        logger.error("Theme \(operation, privacy: .public) failed: \(details, privacy: .private)")
    }

    static func read(_ url: URL) async throws -> Data {
        let maximum = Int(ThemePalette.shared.importLimit())
        return try await Task.detached(priority: .userInitiated) {
            let scoped = url.startAccessingSecurityScopedResource()
            defer { if scoped { url.stopAccessingSecurityScopedResource() } }
            let file = try FileHandle(forReadingFrom: url)
            defer {
                do { try file.close() }
                catch {
                    logFailure("file close", error: error)
                }
            }
            var data = Data()
            while let chunk = try file.read(upToCount: maximum - data.count + 1), !chunk.isEmpty {
                data.append(chunk)
                guard data.count <= maximum else { throw CocoaError(.fileReadTooLarge) }
            }
            return data
        }.value
    }
}
