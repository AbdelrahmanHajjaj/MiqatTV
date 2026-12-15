import CryptoKit
import Foundation
import JavaScriptCore
import MiqatKit
import Security

extension TVPairingError {
    static func message(for error: Error, fallback: String) -> String {
        switch error as? Self {
        case .denied, .pairingChanged: "pairing_rejected"
        case let .protocolMismatch(peer):
            CompanionProtocol.shared.updateMessage(local: TVProtocol.current.version, peer: peer, localIsPhone: true)
        default: fallback
        }
    }
}

struct TVProtocol: Decodable {
    let version: Int32
    let port: Int
    let timeoutMillis: Int
    let pairWindowMillis: Int
    let maxQrBytes: Int
    let maxBodyBytes: Int
    let maxResponseBytes: Int
    let commands: [String]
    static let current: Self = PhoneData.load("lan")
}

struct TVEndpoint: Codable, Equatable {
    let url: URL
    let pin: String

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
    let url: URL
    let pin: String
    let token: String
    let certificate: String?

    var endpoint: TVEndpoint { .init(url: url, pin: pin) }

    static func decode(_ code: String) throws -> Self {
        guard code.utf8.count <= TVProtocol.current.maxQrBytes else { throw TVConnectionError.invalid }
        var data = Data(code.utf8)
        if code.hasPrefix("MIQ3:") {
            let js = JSContext()!
            js.evaluateScript(String(decoding: PhoneData.resource("PairingQr", "js"), as: UTF8.self))
            guard let decoded = js.objectForKeyedSubscript("PairingQr")?
                .invokeMethod("decode", withArguments: [code])?.toDictionary() else { throw TVConnectionError.invalid }
            data = try JSONSerialization.data(withJSONObject: decoded)
        }
        let pair = try JSONDecoder().decode(Self.self, from: data)
        let fields = (try JSONSerialization.jsonObject(with: data) as? [String: Any])?.keys.sorted()
        let expected = (["type", "version", "url", "pin", "token"] + (pair.version == 1 ? ["certificate"] : [])).sorted()
        guard fields == expected else { throw TVConnectionError.invalid }
        guard pair.type == "miqat-tv-pair", [1, 2, 3].contains(pair.version),
              (pair.version == 3) == code.hasPrefix("MIQ3:"),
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

struct PairedTV: Codable, Equatable, Identifiable {
    var endpoint: TVEndpoint
    let clientID: String
    let secret: String
    var name: String
    var profile: String
    var pending: Bool
    var issued: Int32?
    var acknowledged: Bool?
    var id: String { endpoint.pin }
    var credential: String { clientID + "." + secret }
}

enum TVKeychain {
    private static let attributes: [String: Any] = [
        kSecClass as String: kSecClassGenericPassword,
        kSecAttrService as String: "tv.miqat.ios.companion",
        kSecAttrAccount as String: "paired-tvs",
    ]

    static func load() throws -> [PairedTV] {
        guard let bytes = try read(attributes) else { return [] }
        return try JSONDecoder().decode([PairedTV].self, from: bytes)
    }

    private static func read(_ attributes: [String: Any]) throws -> Data? {
        var request = attributes
        request[kSecReturnData as String] = true
        request[kSecMatchLimit as String] = kSecMatchLimitOne
        var item: CFTypeRef?
        let status = SecItemCopyMatching(request as CFDictionary, &item)
        if status == errSecItemNotFound { return nil }
        if status == errSecDecode { throw TVConnectionError.invalid }
        guard status == errSecSuccess, let bytes = item as? Data else { throw TVConnectionError.credentialStorage }
        return bytes
    }

    struct PairRequest: Codable {
        let scope: String
        let nonce: String
        var started = false
    }

    private static let requestAccount = attributes.merging([kSecAttrAccount as String: "pair-request"]) { $1 }

    static func pairRequest(scope: String, nonce: String) throws -> PairRequest {
        do {
            if let bytes = try read(requestAccount) {
                let request = try JSONDecoder().decode(PairRequest.self, from: bytes)
                if request.scope == scope && TVPairQR.tokenShape(request.nonce) { return request }
            }
        } catch where error is DecodingError || error as? TVConnectionError == .invalid {
            TVConnectionError.report(error, action: "Read pairing request")
        }
        let request = PairRequest(scope: scope, nonce: nonce)
        try save(request)
        return request
    }

    static func save(_ request: PairRequest) throws {
        try write(JSONEncoder().encode(request), to: requestAccount)
    }

    private static func stage(_ tv: PairedTV) -> [String: Any] {
        attributes.merging([kSecAttrAccount as String: "replacement-" + tv.id + TVPairQR.hexHash(Data(tv.credential.utf8))]) { $1 }
    }

    static func hasReplacement(for tv: PairedTV) -> Bool {
        SecItemCopyMatching(stage(tv) as CFDictionary, nil) != errSecItemNotFound
    }

    static func replacement(for tv: PairedTV) throws -> PairedTV? {
        do {
            guard let bytes = try read(stage(tv)) else { return nil }
            let record = try JSONDecoder().decode(PairedTV.self, from: bytes)
            guard record.id == tv.id, record.endpoint.valid, record.pending, (record.issued ?? 0) > 0,
                  TVPairQR.tokenShape(record.clientID), TVPairQR.tokenShape(record.secret)
            else { throw TVConnectionError.invalid }
            return record
        } catch where error is DecodingError || error as? TVConnectionError == .invalid {
            TVConnectionError.report(error, action: "Decode pending replacement")
            try discardReplacement(for: tv)
            return nil
        }
    }

    static func discardReplacement(for tv: PairedTV) throws {
        let status = SecItemDelete(stage(tv) as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else { throw TVConnectionError.credentialStorage }
    }

    static func save(_ replacement: PairedTV, beside tv: PairedTV) throws {
        try write(JSONEncoder().encode(replacement), to: stage(tv))
    }

    static func save(_ value: [PairedTV]) throws {
        try write(JSONEncoder().encode(value), to: attributes)
    }

    private static func write(_ bytes: Data, to attributes: [String: Any]) throws {
        let data: [String: Any] = [kSecValueData as String: bytes]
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
    private let endpoint: TVEndpoint
    private let checkAccess: @MainActor () throws -> Void
    private var session: URLSession?
    @MainActor private var recordingProgress: [ObjectIdentifier: (Int) -> Void] = [:]

    @MainActor init(_ endpoint: TVEndpoint, checkAccess: @escaping @MainActor () throws -> Void = {}) throws {
        guard endpoint.valid else { throw TVConnectionError.invalid }
        self.endpoint = endpoint
        self.checkAccess = checkAccess
        super.init()
        session = makeSession(timeout: Double(TVProtocol.current.timeoutMillis) / 1000)
    }

    private func makeSession(timeout: TimeInterval) -> URLSession {
        let config = URLSessionConfiguration.ephemeral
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

    @MainActor private func pairedVersion(_ tv: PairedTV, remote: Bool) async throws -> Int32 {
        guard tv.endpoint == endpoint, !tv.pending else { throw TVPairingError.pairingChanged }
        let identity = try await exchange("info", as: TVIdentity.self, credential: tv.credential, expected: nil)
        return try identity.pairedVersion(profile: tv.profile, local: TVProtocol.current.version, remote: remote)
    }

    @MainActor func pairedRequest<Result: Decodable>(_ path: String, as type: Result.Type, tv: PairedTV,
                body: [String: Any]? = nil, recording: URL? = nil, progress: ((Int) -> Void)? = nil) async throws -> Result {
        guard recording == nil ? path == "settings" : ["adhan-default", "adhan-fajr"].contains(path) && body == nil
        else { throw TVConnectionError.invalid }
        let version = try await pairedVersion(tv, remote: false)
        return try await exchange(path, as: type, body: body, credential: tv.credential, expected: version,
                                  recording: recording, progress: progress)
    }

    @MainActor func remote(for tv: PairedTV) async throws -> TVRemoteState {
        let version = try await pairedVersion(tv, remote: true)
        return try await inventory(tv, version: version)
    }

    @MainActor private func inventory(_ tv: PairedTV, version: Int32) async throws -> TVRemoteState {
        do {
            let state = try await exchange("remote", as: TVRemoteState.self, credential: tv.credential, expected: version)
            guard let supported = state.supported(allowed: TVProtocol.current.commands) else { throw TVConnectionError.invalid }
            return supported
        } catch TVConnectionError.remoteUnavailable {
            TVConnectionError.report(TVConnectionError.remoteUnavailable, action: "Read remote inventory")
            return .unavailable
        }
    }

    @MainActor func command(_ id: String, value: String, on tv: PairedTV) async throws -> TVRemoteState.Result {
        let version = try await pairedVersion(tv, remote: true)
        let state = try await inventory(tv, version: version)
        guard state.permits(id, value: value, fresh: true, allowed: TVProtocol.current.commands)
        else { return .init(status: .unavailable) }
        return try await exchange("command", as: TVRemoteState.Result.self, body: ["id": id, "value": value],
                                  credential: tv.credential, expected: version)
    }

    @MainActor func request<Result: Decodable>(_ path: String, as type: Result.Type, body: [String: Any]? = nil,
                                               credential: String? = nil) async throws -> Result {
        guard ["pair", "pair-status", "pair-complete"].contains(path) else { throw TVConnectionError.invalid }
        return try await exchange(path, as: type, body: body, credential: credential, expected: TVProtocol.current.version)
    }

    @MainActor func identity(_ tv: PairedTV, scanned: Int32?) async throws -> TVIdentity {
        try await exchange("info", as: TVIdentity.self, credential: tv.credential, expected: scanned, pending: tv.pending)
    }

    @MainActor private func exchange<Result: Decodable>(_ path: String, as type: Result.Type, body: [String: Any]? = nil,
                credential: String?, expected: Int32?, pending: Bool = false, recording: URL? = nil, progress: ((Int) -> Void)? = nil) async throws -> Result {
        try Task.checkCancellation()
        try checkAccess()
        guard let session else { throw TVConnectionError.invalid }
        let wire = expected ?? TVProtocol.current.version
        let route = body == nil && recording == nil ? CompanionProtocol.shared.LEGACY_VERSION : wire
        var request = URLRequest(url: endpoint.url.appending(path: "v\(route)", directoryHint: .isDirectory)
            .appending(path: path, directoryHint: .notDirectory))
        request.setValue(String(wire), forHTTPHeaderField: CompanionProtocol.shared.HEADER)
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        if let credential {
            let tokens = credential.split(separator: ".", omittingEmptySubsequences: false)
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
        let (bytes, response) = try await connection.bytes(for: request)
        guard let http = response as? HTTPURLResponse else { throw TVConnectionError.unconfirmed }
        if pending && http.statusCode == 403 { throw TVGrantRecovery.forbidden }
        try TVPeerResponse.validate(http, path: path, limit: TVProtocol.current.maxResponseBytes)
        var result = Data()
        for try await byte in bytes {
            guard result.count < TVProtocol.current.maxResponseBytes else { throw TVConnectionError.invalid }
            result.append(byte)
        }
        try Task.checkCancellation()
        try checkAccess()
        return try TVPeerResponse.decode(result, http: http, path: path, local: TVProtocol.current.version, expected: expected, as: type)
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
