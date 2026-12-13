import Foundation

final class LGIdentityProtocol: URLProtocol {
    static let manageApps = ProcessInfo.processInfo.environment["MIQAT_MANAGE_APPS"] == "1"
    static let tv = PairedTV(endpoint: TVEndpoint(url: URL(string: "https://192.168.1.254:45761")!,
                                                  pin: String(repeating: "a", count: 64)),
                             clientID: String(repeating: "c", count: 43), secret: String(repeating: "s", count: 43),
                             name: "Fixture TV", profile: manageApps ? "android" : "lg", pending: false)
    @MainActor static let pairings: PairedTVs = {
        let store = PairedTVs()
        store.load { [tv] }
        return store
    }()
    private static let lock = NSLock()
    private static var requestCount = 0

    static func configuration() -> URLSessionConfiguration {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [LGIdentityProtocol.self]
        return configuration
    }

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let url = request.url, url == Self.tv.endpoint.url.appendingPathComponent("v1/info"),
              request.httpMethod == "GET", request.value(forHTTPHeaderField: "Authorization") == "Bearer " + Self.tv.credential else {
            client?.urlProtocol(self, didFailWithError: URLError(.badURL))
            return
        }
        let attempt = Self.lock.withLock {
            Self.requestCount += 1
            return Self.requestCount
        }
        let status: Int
        switch attempt {
        case 1 where Self.manageApps:
            client?.urlProtocol(self, didFailWithError: URLError(.timedOut))
            return
        case 1: status = 503
        case 2...4: status = 200
        default:
            if ProcessInfo.processInfo.environment["MIQAT_VERIFICATION_REJECTION"] == "certificate" {
                client?.urlProtocol(self, didFailWithError: URLError(.serverCertificateUntrusted))
                return
            }
            status = 403
        }
        let body = Data(#"{"protocol":1,"profile":"\#(Self.tv.profile)","name":"Fixture TV"}"#.utf8)
        let headers = ["Content-Type": "application/json", "Content-Length": String(body.count)]
        guard let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: "HTTP/1.1", headerFields: headers) else {
            client?.urlProtocol(self, didFailWithError: URLError(.badServerResponse))
            return
        }
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        if attempt == 3 {
            client?.urlProtocol(self, didLoad: body.prefix(body.count / 2))
            client?.urlProtocol(self, didFailWithError: URLError(.networkConnectionLost))
            return
        }
        client?.urlProtocol(self, didLoad: body)
        client?.urlProtocolDidFinishLoading(self)
    }

    override func stopLoading() {}
}
