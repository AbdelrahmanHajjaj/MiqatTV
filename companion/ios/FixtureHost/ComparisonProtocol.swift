import Foundation

final class ComparisonProtocol: URLProtocol {
    private static let lock = NSLock()
    private static var first = true

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let url = request.url, url.scheme == "https", url.host == "api.aladhan.com",
              url.pathComponents.dropLast() == ["/", "v1", "timings"],
              let response = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1",
                                             headerFields: ["Content-Type": "application/json"]) else {
            client?.urlProtocol(self, didFailWithError: URLError(.badURL))
            return
        }
        let fail = Self.lock.withLock {
            defer { Self.first = false }
            return Self.first
        }
        do {
            let body = fail ? Data("{}".utf8) : try payload(for: url)
            client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: body)
            client?.urlProtocolDidFinishLoading(self)
        } catch {
            NSLog("Comparison fixture failed for %@: %@", url.lastPathComponent, error.localizedDescription)
            client?.urlProtocol(self, didFailWithError: error)
        }
    }

    override func stopLoading() {}

    private func payload(for url: URL) throws -> Data {
        let city: (latitude: Double, longitude: Double, method: Int, zone: String, offset: String)
        switch ProcessInfo.processInfo.environment["MIQAT_REFERENCE_CITY"] {
        case "london": city = (51.5074, -0.1278, 3, "Europe/London", "+00:00")
        case "cairo": city = (30.0501, 31.2401, 5, "Africa/Cairo", "+02:00")
        default: throw URLError(.resourceUnavailable)
        }
        let query = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems ?? []
        func value(_ key: String) -> String? { query.first { $0.name == key }?.value }
        guard value("latitude").flatMap(Double.init) == city.latitude,
              value("longitude").flatMap(Double.init) == city.longitude,
              value("method") == String(city.method), value("school") == "0",
              value("latitudeAdjustmentMethod") == "1", value("shafaq") == "general",
              value("iso8601") == "true" else { throw URLError(.badURL) }
        let date = url.lastPathComponent
        let day = date.split(separator: "-").reversed().joined(separator: "-")
        let names = ["Fajr", "Sunrise", "Dhuhr", "Asr", "Maghrib", "Isha"]
        let times = Dictionary(uniqueKeysWithValues: zip(names, ["05", "06", "12", "15", "18", "19"]).map {
            ($0.0, "\(day)T\($0.1):00:00\(city.offset)")
        })
        let metadata: [String: Any] = [
            "latitude": city.latitude, "longitude": city.longitude, "method": ["id": city.method],
            "school": "STANDARD", "latitudeAdjustmentMethod": "MIDDLE_OF_THE_NIGHT", "timezone": city.zone,
        ]
        let data: [String: Any] = ["date": ["gregorian": ["date": date]], "meta": metadata, "timings": times]
        return try JSONSerialization.data(withJSONObject: ["code": 200, "data": data] as [String: Any])
    }
}
