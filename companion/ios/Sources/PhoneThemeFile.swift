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
        try await PhoneDocument.read(url, maximum: Int(ThemePalette.shared.importLimit()))
    }
}

enum PhoneDocument {
    static func read(_ url: URL, maximum: Int) async throws -> Data {
        return try await Task.detached(priority: .userInitiated) {
            let scoped = url.startAccessingSecurityScopedResource()
            defer { if scoped { url.stopAccessingSecurityScopedResource() } }
            guard try url.resourceValues(forKeys: [.isRegularFileKey]).isRegularFile == true else {
                throw CocoaError(.fileReadUnsupportedScheme)
            }
            let file = try FileHandle(forReadingFrom: url)
            defer {
                do { try file.close() }
                catch {
                    Logger(subsystem: "tv.miqat.ios", category: "File").error("Close failed: \(error.localizedDescription, privacy: .private)")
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
