import CryptoKit
import Foundation
import JavaScriptCore
import MiqatKit
import OSLog
import Security

extension TVConnectionError {

    static func updateMessage(peer: Int32) -> String {
        CompanionProtocol.shared.updateMessage(local: Int32(TVProtocol.current.version), peer: peer, localIsPhone: true)
    }

    static func isUpdateMessage(_ message: String?) -> Bool {
        message == "pairProtocolUpdate" || message == "pairPhoneProtocolUpdate"
    }

    static func message(for error: Error, fallback: String) -> String {
        guard let peer = (error as? Self)?.mismatchedPeer else { return fallback }
        return updateMessage(peer: peer)
    }

}

struct TVProtocol: Decodable {
    let version: Int
    let port: Int
    let timeoutMillis: Int
    let pairWindowMillis: Int
    let maxQrBytes: Int
    let maxBodyBytes: Int
    let maxResponseBytes: Int
    let commands: [String]
    static let current: Self = PhoneData.load("lan")
}

extension TVEndpoint {

    var valid: Bool {
        let config = TVProtocol.current
        guard let parts = URLComponents(url: url, resolvingAgainstBaseURL: false),
              parts.scheme == "https", parts.port == config.port, let host = parts.host,
              parts.user == nil, parts.password == nil, parts.query == nil, parts.fragment == nil,
              parts.percentEncodedPath.isEmpty, url.absoluteString == "https://\(host):\(config.port)",
              pin.range(of: "^[0-9a-f]{64}$", options: .regularExpression) != nil else { return false }
        return Self.isPrivateIPv4(host)
    }

    static func isPrivateIPv4(_ host: String) -> Bool {
        let octets = host.split(separator: ".", omittingEmptySubsequences: false).compactMap { part -> UInt8? in
            guard let value = UInt8(part), String(value) == part else { return nil }
            return value
        }
        return octets.count == 4 && (octets[0] == 10 || (octets[0] == 172 && (16...31).contains(octets[1]))
            || (octets[0] == 192 && octets[1] == 168))
    }
}

struct TVPairQR: Decodable {
    private let type: String
    private let version: Int
    private let advertisedProtocolVersion: Int?
    let url: URL
    let pin: String
    let token: String
    let certificate: String?

    private enum CodingKeys: String, CodingKey {
        case type, version, url, pin, token, certificate
        case advertisedProtocolVersion = "protocolVersion"
    }

    var endpoint: TVEndpoint { .init(url: url, pin: pin) }
    var protocolVersion: Int { advertisedProtocolVersion ?? 1 }

    static func decode(_ code: String) throws -> Self {
        guard code.utf8.count <= TVProtocol.current.maxQrBytes else { throw TVConnectionError.invalid }
        var data = Data(code.utf8)
        let compactVersion: Int? = code.hasPrefix("MIQ4:") ? 4 : code.hasPrefix("MIQ3:") ? 3 : nil
        if compactVersion != nil {
            let js = JSContext()!
            js.evaluateScript(String(decoding: PhoneData.resource("PairingQr", "js"), as: UTF8.self))
            guard let decoded = js.objectForKeyedSubscript("PairingQr")?
                .invokeMethod("decode", withArguments: [code])?.toDictionary() else { throw TVConnectionError.invalid }
            data = try JSONSerialization.data(withJSONObject: decoded)
        }
        let pair = try JSONDecoder().decode(Self.self, from: data)
        let fields = (try JSONSerialization.jsonObject(with: data) as? [String: Any])?.keys.sorted()
        var expected = ["type", "version", "url", "pin", "token"]
        if pair.version == 1 { expected.append("certificate") }
        if compactVersion != nil { expected.append("protocolVersion") }
        guard fields == expected.sorted() else { throw TVConnectionError.invalid }
        guard pair.type == "miqat-tv-pair",
              compactVersion.map({ pair.version == $0 }) ?? [1, 2].contains(pair.version),
              pair.endpoint.valid, tokenShape(pair.token) else { throw TVConnectionError.invalid }
        if pair.version == 1 {
            guard let certificate = pair.certificate, certificate.utf8.count <= 4096,
                  let der = Data(base64Encoded: certificate), der.base64EncodedString() == certificate,
                  hexHash(der) == pair.pin else { throw TVConnectionError.invalid }
        } else if pair.certificate != nil {
            throw TVConnectionError.invalid
        }
        return pair
    }

    static func tokenShape(_ token: String) -> Bool {
        token.utf8.count == 43 && token.range(of: "^[A-Za-z0-9_-]+$", options: .regularExpression) != nil
    }

    static func hexHash(_ bytes: Data) -> String {
        SHA256.hash(data: bytes).map { String(format: "%02x", $0) }.joined()
    }
}

enum TVKeychain {
    private static let attributes: [String: Any] = [
        kSecClass as String: kSecClassGenericPassword,
        kSecAttrService as String: "tv.miqat.ios.companion",
        kSecAttrAccount as String: "paired-tvs",
    ]

    static func load() throws -> [PairedTV] {
        var request = attributes
        request[kSecReturnData as String] = true
        request[kSecMatchLimit as String] = kSecMatchLimitOne
        var item: CFTypeRef?
        let status = SecItemCopyMatching(request as CFDictionary, &item)
        if status == errSecItemNotFound { return [] }
        guard status == errSecSuccess, let bytes = item as? Data else { throw TVConnectionError.credentialStorage }
        return try JSONDecoder().decode([PairedTV].self, from: bytes)
    }

    static func save(_ value: [PairedTV]) throws {
        let data: [String: Any] = [kSecValueData as String: try JSONEncoder().encode(value)]
        var status = SecItemUpdate(attributes as CFDictionary, data as CFDictionary)
        if status == errSecItemNotFound {
            var record = attributes.merging(data) { $1 }
            record[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
            status = SecItemAdd(record as CFDictionary, nil)
        }
        guard status == errSecSuccess else { throw TVConnectionError.credentialStorage }
    }
}

final class TVConnection: NSObject, URLSessionTaskDelegate {
    private static let logger = Logger(subsystem: "tv.miqat.ios", category: "Companion LAN")
    private let endpoint: TVEndpoint
    private var session: URLSession?
    @MainActor private var recordingProgress: [ObjectIdentifier: (Int) -> Void] = [:]

    @MainActor init(_ endpoint: TVEndpoint, configuration: URLSessionConfiguration = .ephemeral) throws {
        guard endpoint.valid else { throw TVConnectionError.invalid }
        self.endpoint = endpoint
        super.init()
        session = makeSession(timeout: Double(TVProtocol.current.timeoutMillis) / 1000, configuration: configuration)
    }

    private func makeSession(timeout: TimeInterval, configuration config: URLSessionConfiguration = .ephemeral) -> URLSession {
        config.tlsMinimumSupportedProtocolVersion = .TLSv12
        config.timeoutIntervalForRequest = timeout
        config.timeoutIntervalForResource = timeout
        config.urlCache = nil
        config.httpCookieStorage = nil
        config.httpShouldSetCookies = false
        config.urlCredentialStorage = nil
        config.connectionProxyDictionary = [:]
        return URLSession(configuration: config, delegate: self, delegateQueue: nil)
    }

    @MainActor func close() {
        session?.invalidateAndCancel()
        session = nil
    }

    private enum RemoteExchange: Equatable {
        case identity
        case actions(version: Int32)
    }

    @MainActor private func identity(for tv: PairedTV) async throws -> TVIdentity {
        guard tv.endpoint == endpoint else { throw TVConnectionError.invalid }
        return try await exchange("info", as: TVIdentity.self, credential: tv.credential, remoteExchange: .identity)
    }

    @MainActor func reconnect(_ tv: PairedTV, scannedVersion: Int? = nil) async throws -> PairedTV {
        try await tv.reconnect(scannedVersion: scannedVersion, localVersion: TVProtocol.current.version) {
            do {
                return try await self.identity(for: tv)
            } catch TVConnectionError.denied {
                Self.reportFailure(TVConnectionError.denied, action: "Saved TV identity")
                return nil
            }
        } complete: {
            do {
                let reply = try await self.request("pair-complete", as: [String: String].self, body: [:], credential: tv.credential)
                guard reply["state"] == "paired" else { throw TVConnectionError.unconfirmed }
            } catch TVConnectionError.denied {
                Self.reportFailure(TVConnectionError.denied, action: "TV pairing acknowledgement")
                return true
            } catch let error as URLError {
                try Task.checkCancellation()
                Self.reportFailure(error, action: "TV pairing acknowledgement")
            } catch let error as DecodingError {
                Self.reportFailure(error, action: "TV pairing acknowledgement")
            } catch TVConnectionError.unconfirmed {
                Self.reportFailure(TVConnectionError.unconfirmed, action: "TV pairing acknowledgement")
            }
            return false
        }
    }

    @MainActor func verifiedVersion(for tv: PairedTV, scannedVersion: Int? = nil) async throws -> Int32 {
        guard !tv.pending else { throw TVConnectionError.invalid }
        let identity = try await self.identity(for: tv)
        if identity.profile != tv.profile, identity.verifiedVersion(savedProfile: identity.profile) != nil {
            throw TVConnectionError.denied
        }
        guard let version = identity.verifiedVersion(savedProfile: tv.profile, scannedVersion: scannedVersion)
        else { throw TVConnectionError.unconfirmedProtocol }
        return version
    }

    @MainActor private func remoteVersion(for tv: PairedTV) async throws -> Int32 {
        let peer = try await verifiedVersion(for: tv)
        let rules = CompanionProtocol.shared
        let version = rules.remoteVersion(local: Int32(TVProtocol.current.version), authenticatedPeer: peer)
        guard version != rules.NO_VERSION else { throw TVConnectionError.protocolMismatch(peer: peer) }
        return version
    }

    @MainActor func remote(for tv: PairedTV) async throws -> TVRemoteInventory {
        let version = try await remoteVersion(for: tv)
        return try await remote(for: tv, version: version)
    }

    @MainActor private func remote(for tv: PairedTV, version: Int32) async throws -> TVRemoteInventory {
        let state: TVRemoteState
        do {
            state = try await exchange("remote", as: TVRemoteState.self, credential: tv.credential,
                                       remoteExchange: .actions(version: version))
        } catch TVConnectionError.remoteUnavailable {
            Self.reportFailure(TVConnectionError.remoteUnavailable, action: "Paired TV remote inventory")
            return TVRemoteInventory(version: version, state: .unavailable)
        }
        guard let supported = state.supported(allowed: TVProtocol.current.commands) else { throw TVConnectionError.invalid }
        return TVRemoteInventory(version: version, state: supported, pairing: tv)
    }

    @MainActor func command(_ id: String, value: String, on tv: PairedTV, previous: TVRemoteInventory?) async throws
        -> (inventory: TVRemoteInventory, status: TVRemoteState.Result.Status, needsReadback: Bool) {
        let version = try await remoteVersion(for: tv)
        let inventory: TVRemoteInventory
        do {
            inventory = try await remote(for: tv, version: version)
        } catch {
            try Task.checkCancellation()
            guard let previous, previous.canUseAdvertisement(id, value: value, on: tv,
                    local: Int32(TVProtocol.current.version), verified: version, allowed: TVProtocol.current.commands,
                    after: error) else { throw error }
            Self.reportFailure(error, action: "Using previously advertised stop after TV inventory refresh failed")
            inventory = previous
        }
        return try await inventory.perform(id, value: value, allowed: TVProtocol.current.commands) {
            do {
                return try await self.exchange("command", as: TVRemoteState.Result.self, body: ["id": id, "value": value],
                                               credential: tv.credential, remoteExchange: .actions(version: inventory.version))
            } catch TVConnectionError.uncertainCommand {
                Self.reportFailure(TVConnectionError.uncertainCommand, action: "TV command reply")
                return TVRemoteState.Result(status: .uncertain)
            }
        }
    }

    @MainActor func request<Result: Decodable>(_ path: String, as: Result.Type, body: [String: Any]? = nil,
                                    credential: String? = nil, recording: URL? = nil,
                                    progress: ((Int) -> Void)? = nil) async throws -> Result {
        try await exchange(path, as: Result.self, body: body, credential: credential, recording: recording,
                           progress: progress, remoteExchange: nil)
    }

    @MainActor private func exchange<Result: Decodable>(_ path: String, as: Result.Type, body: [String: Any]? = nil,
                                    credential: String? = nil, recording: URL? = nil,
                                    progress: ((Int) -> Void)? = nil, remoteExchange: RemoteExchange?) async throws -> Result {
        let read = body == nil && recording == nil
        let jsonPost = body != nil && recording == nil
        let permitted = switch path {
        case "info", "remote": read && credential != nil
        case "settings": recording == nil && credential != nil
        case "pair", "pair-status": jsonPost && credential == nil
        case "pair-complete": jsonPost && credential != nil
        case "command": jsonPost && credential != nil && remoteExchange != nil
        case "adhan-default", "adhan-fajr": body == nil && recording != nil && credential != nil
        default: false
        }
        guard permitted, let session else { throw TVConnectionError.invalid }
        try Task.checkCancellation()
        let local = TVProtocol.current.version
        let versions = CompanionProtocol.shared
        let wireVersion: Int32 = if case let .actions(version)? = remoteExchange { version } else { Int32(local) }
        let route = read ? versions.LEGACY_VERSION : wireVersion
        var request = URLRequest(url: endpoint.url.appending(path: "v\(route)", directoryHint: .isDirectory)
            .appending(path: path, directoryHint: .notDirectory))
        request.setValue(String(wireVersion), forHTTPHeaderField: versions.HEADER)
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        if let credential {
            let tokens = credential.split(separator: ".")
            guard tokens.count == 2, tokens.allSatisfy({ TVPairQR.tokenShape(String($0)) }) else { throw TVConnectionError.invalid }
            request.setValue("Bearer " + credential, forHTTPHeaderField: "Authorization")
        }
        if let recording {
            let limit = 20 * 1024 * 1024
            let size = try recording.resourceValues(forKeys: [.fileSizeKey]).fileSize ?? 0
            guard (1...limit).contains(size) else { throw TVConnectionError.invalid }
            let bytes = try Data(contentsOf: recording, options: .mappedIfSafe)
            guard bytes.count == size else { throw TVConnectionError.invalid }
            request.httpMethod = "POST"
            request.httpBody = bytes
            request.setValue("application/octet-stream", forHTTPHeaderField: "Content-Type")
        } else if let body {
            let bytes = try JSONSerialization.data(withJSONObject: body)
            guard bytes.count <= TVProtocol.current.maxBodyBytes else { throw TVConnectionError.invalid }
            request.httpMethod = "POST"
            request.httpBody = bytes
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        }
        let connection = recording == nil ? session : makeSession(timeout: 60)
        let connectionID = ObjectIdentifier(connection)
        if recording != nil { recordingProgress[connectionID] = progress }
        defer {
            if connection !== session {
                recordingProgress.removeValue(forKey: connectionID)
                connection.invalidateAndCancel()
            }
        }
        try Task.checkCancellation()
        let (bytes, response) = try await connection.bytes(for: request)
        guard let http = response as? HTTPURLResponse else { throw TVConnectionError.unconfirmed }
        let responseLimit = TVProtocol.current.maxResponseBytes
        let expectedLength = http.expectedContentLength
        if let failure = try await TVConnectionError.httpFailure(status: http.statusCode, path: path, bytes: bytes,
                                                                expectedLength: expectedLength, limit: responseLimit) {
            throw failure
        }
        let declared = http.value(forHTTPHeaderField: versions.HEADER)
        let match = versions.response(local: wireVersion, declared: declared, legacyIdentity: versions.NO_VERSION)
        let protocolRefusal = http.statusCode == Int(versions.MISMATCH_STATUS)
        let legacyRead = read && http.statusCode == 200 && declared == nil
        let identityVersion = declared == nil ? versions.LEGACY_VERSION : match.advertised
        let otherIdentity = remoteExchange == .identity && http.statusCode == 200
            && identityVersion != versions.NO_VERSION && Int(identityVersion) != local
        let legacyAction = remoteExchange == .actions(version: versions.LEGACY_VERSION) && http.statusCode == 200
        guard protocolRefusal ? match.mismatch : (match.accepted || legacyRead || otherIdentity || (legacyAction && declared == nil)) else {
            throw TVConnectionError.unconfirmedProtocol
        }
        let commandReply = path == "command" && http.statusCode == 200
        let requiresCompleteLength = protocolRefusal || legacyRead || otherIdentity || legacyAction || recording != nil
        guard http.mimeType == "application/json",
              expectedLength <= Int64(responseLimit), !requiresCompleteLength || expectedLength > 0 else {
            if commandReply { throw TVConnectionError.uncertainCommand }
            throw requiresCompleteLength ? TVConnectionError.unconfirmedProtocol : TVConnectionError.unconfirmed
        }
        do {
            let result = try await TVConnectionError.readBody(bytes, expectedLength: expectedLength, limit: responseLimit)
            if requiresCompleteLength {
                try TVConnectionError.requireCompleteReply(result.count, expected: expectedLength, command: commandReply)
            }
            let decoder = JSONDecoder()
            if protocolRefusal {
                guard try decoder.decode([String: String].self, from: result) == ["error": versions.MISMATCH_ERROR] else {
                    throw TVConnectionError.unconfirmedProtocol
                }
                throw TVConnectionError.protocolMismatch(peer: match.advertised)
            }
            if remoteExchange == .identity {
                let decoded = try decoder.decode(Result.self, from: result)
                guard let identity = decoded as? TVIdentity,
                      identity.valid(for: Int(identityVersion))
                else { throw TVConnectionError.unconfirmedProtocol }
                return decoded
            }
            if legacyRead && !legacyAction {
                guard let credential else { throw TVConnectionError.unconfirmedProtocol }
                try await confirmLegacyIdentity(path: path, data: result, credential: credential,
                                                legacyVersion: versions.LEGACY_VERSION)
                throw TVConnectionError.unconfirmedProtocol
            }
            return try decoder.decode(Result.self, from: result)
        } catch let error as URLError where remoteExchange == .identity {
            try Task.checkCancellation()
            throw error
        } catch let error where requiresCompleteLength && !TVConnectionError.invalidatesAccess(error) {
            try Task.checkCancellation()
            Self.reportFailure(error, action: "TV protocol reply")
            throw commandReply ? TVConnectionError.uncertainCommand : TVConnectionError.unconfirmedProtocol
        }
    }

    @MainActor private func confirmLegacyIdentity(path: String, data: Data, credential: String,
                                                  legacyVersion: Int32) async throws {
        let decoder = JSONDecoder()
        switch path {
        case "info":
            let identity = try decoder.decode(TVIdentity.self, from: data)
            guard identity.valid(for: Int(legacyVersion)) else { throw TVConnectionError.unconfirmedProtocol }
            throw TVConnectionError.protocolMismatch(peer: legacyVersion)
        case "settings":
            let state = try decoder.decode(TVSettingsState.self, from: data)
            guard state.systemLanguage != nil else {
                throw TVConnectionError.unconfirmedProtocol
            }
        case "remote":
            let state = try decoder.decode(TVRemoteState.self, from: data)
            guard state.supported(allowed: TVProtocol.current.commands) != nil else { throw TVConnectionError.unconfirmedProtocol }
        default:
            throw TVConnectionError.unconfirmedProtocol
        }
        _ = try await request("info", as: TVIdentity.self, credential: credential)
    }

    static func reportFailure(_ error: Error, action: String) {
        let failure = error as NSError
        let stack = Thread.callStackSymbols.joined(separator: "\n")
        logger.warning("\(action, privacy: .public) failed (\(failure.domain, privacy: .private):\(failure.code)); \(stack, privacy: .private)")
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didSendBodyData bytesSent: Int64,
                    totalBytesSent: Int64, totalBytesExpectedToSend: Int64) {
        guard totalBytesExpectedToSend > 0 else { return }
        let percent = Int(min(totalBytesSent, totalBytesExpectedToSend) * 100 / totalBytesExpectedToSend)
        let connectionID = ObjectIdentifier(session)
        Task { @MainActor [weak self] in self?.recordingProgress[connectionID]?(percent) }
    }

    func urlSession(_ session: URLSession, didReceive challenge: URLAuthenticationChallenge,
                    completionHandler: @escaping (URLSession.AuthChallengeDisposition, URLCredential?) -> Void) {
        guard challenge.protectionSpace.authenticationMethod == NSURLAuthenticationMethodServerTrust,
              let trust = challenge.protectionSpace.serverTrust, challenge.protectionSpace.host == endpoint.url.host,
              SecTrustSetNetworkFetchAllowed(trust, false) == errSecSuccess,
              let chain = SecTrustCopyCertificateChain(trust) as? [SecCertificate], chain.count == 1,
              let leaf = chain.first, TVPairQR.hexHash(SecCertificateCopyData(leaf) as Data) == endpoint.pin,
              SecTrustSetPolicies(trust, SecPolicyCreateBasicX509()) == errSecSuccess,
              SecTrustSetAnchorCertificates(trust, [leaf] as CFArray) == errSecSuccess,
              SecTrustSetAnchorCertificatesOnly(trust, true) == errSecSuccess,
              SecTrustEvaluateWithError(trust, nil) else {
            completionHandler(.cancelAuthenticationChallenge, nil)
            return
        }
        completionHandler(.useCredential, URLCredential(trust: trust))
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
        completionHandler(nil)
    }
}
