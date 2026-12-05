import Foundation
import MiqatKit
import OSLog
import SwiftUI

struct PhoneOnlinePrayer: View {
    @Environment(\.scenePhase) private var scenePhase
    let preferences: PhonePreferences
    let schedule: PrayerSchedule
    @State private var request: Task<Void, Never>?
    @State private var report: PhonePrayerReport?
    @State private var context: String?
    @State private var failed = false

    var body: some View {
        List {
            if !preferences.locationConfirmed {
                Text(preferences.text("phone_location_needed"))
            } else {
                if let context { Text(context) }
                if request != nil { ProgressView(preferences.text("onlineLoading")) }
                if failed { Text(preferences.text("onlineUnavailable")) }
                if let report {
                    Section {
                        ForEach(preferences.prayerNames().indices, id: \.self) { index in
                            prayerRow(index, report: report)
                        }
                    } footer: {
                        Text(preferences.text("onlineAdvisory"))
                    }
                }
                Section {
                    Text(preferences.text("phone_online_disclosure")).foregroundStyle(.secondary)
                    Button(preferences.text("checkOnline"), action: compare)
                        .accessibilityIdentifier("phone.online.compare")
                        .disabled(request != nil)
                }
            }
        }
        .navigationTitle(PhoneUi.bindPrayerOnline().title(preferences))
        .onDisappear(perform: clear)
        .onChange(of: scenePhase) { _, phase in if phase == .background { clear() } }
    }

    private func prayerRow(_ index: Int, report: PhonePrayerReport) -> some View {
        let difference = report.differences.get(index: Int32(index))
        return VStack(alignment: .leading, spacing: 6) {
            Text(preferences.prayerNames()[index]).font(.headline)
            let calculated = Date(timeIntervalSince1970: report.calculated.get(index: Int32(index)) / 1000)
            let reference = Date(timeIntervalSince1970: report.reference.get(index: Int32(index)) / 1000)
            LabeledContent(preferences.text("onlineCalculated"), value: preferences.time(calculated))
            LabeledContent(preferences.text("onlineReference"), value: preferences.time(reference))
            let minutes = preferences.displayDigits((difference > 0 ? "+" : "") + String(difference))
            LabeledContent(preferences.text("onlineDifference"), value: "\u{2066}\(minutes)\u{2069}")
        }
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("phone.online.prayer.\(index)")
    }

    private func clear() {
        request?.cancel()
        request = nil
        report = nil
        context = nil
        failed = false
    }

    private func compare() {
        guard request == nil, preferences.locationConfirmed else { return }
        let wasFailed = failed
        clear()
        let now = Date.now
        let civil = PrayerSchedule.civilCalendar(preferences).dateComponents([.year, .month, .day], from: now)
        var utc = Calendar(identifier: .gregorian)
        utc.timeZone = TimeZone(secondsFromGMT: 0)!
        let methodID = preferences.effectiveMethod
        guard let year = civil.year, (2000...9999).contains(year), let month = civil.month, let day = civil.day,
              let noon = utc.date(from: DateComponents(year: year, month: month, day: day, hour: 12)),
              let calculated = schedule.day(at: now, prefs: preferences),
              let method = PhoneData.methods.first(where: { $0.id == methodID }) else {
            failed = true
            return
        }
        let date = String(format: "%04d-%02d-%02d", year, month, day)
        let coordinates = preferences.coordinates
        let snapshot = PhonePrayerReference(civilDay: date, noonUtc: noon.timeIntervalSince1970 * 1000,
            latitude: coordinates.latitude, longitude: coordinates.longitude,
            authority: PrayerComparison.shared.aladhanMethod(method: method.id), hanafi: preferences.hanafi,
            highLatitude: preferences.highLatitude, calculated: PrayerSchedule.kotlinTimes(calculated))
        let name = preferences.city.name(preferences.arabic)
        let location = preferences.custom == nil ? name : preferences.text("phone_custom_location") + " · " + name
        let school = PhoneData.list("asrSchools", arabic: preferences.arabic)[preferences.hanafi ? 1 : 0]
        let methodName = preferences.arabic ? method.ar : method.en
        context = "\(location) · \(preferences.displayDigits(date)) · \(preferences.zone.identifier)\n\(methodName) · \(school) · AlAdhan"
        request = Task { @MainActor in
            do {
                let result = try await PhoneReferenceClient.load(snapshot, afterFailure: wasFailed)
                guard !Task.isCancelled else { return }
                report = result
                request = nil
            } catch {
                guard !Task.isCancelled else { return }
                Logger(subsystem: "tv.miqat.ios", category: "Prayer comparison")
                    .warning("Could not load reference: \(String(describing: type(of: error)), privacy: .public)")
                failed = true
                request = nil
            }
        }
    }
}

private enum PhoneReferenceClient {
    private enum InvalidReference: Error { case response }

    private struct Response: Decodable {
        struct Payload: Decodable {
            struct Day: Decodable {
                struct Gregorian: Decodable { let date: String }
                let gregorian: Gregorian
            }
            struct Metadata: Decodable {
                struct Method: Decodable {
                    struct Parameters: Decodable { let shafaq: String? }
                    let id: Int32
                    let params: Parameters?
                }
                let latitude: Double
                let longitude: Double
                let method: Method
                let school: String
                let latitudeAdjustmentMethod: String
                let timezone: String
            }
            let date: Day
            let meta: Metadata
            let timings: [String: String]
        }
        let code: Int32
        let data: Payload
    }

    private final class RefuseRedirects: NSObject, URLSessionTaskDelegate, @unchecked Sendable {
        func urlSession(_ session: URLSession, task: URLSessionTask,
                        willPerformHTTPRedirection response: HTTPURLResponse,
                        newRequest request: URLRequest) async -> URLRequest? {
            nil
        }
    }

    @MainActor
    static func load(_ snapshot: PhonePrayerReference, afterFailure: Bool) async throws -> PhonePrayerReport {
        #if DEBUG
        if let city = ProcessInfo.processInfo.arguments.lazy.compactMap(ReferenceFixture.init(rawValue:)).first {
            return try parse(afterFailure ? fixture(snapshot, city: city) : Data("{}".utf8), for: snapshot)
        }
        #endif
        guard let url = URL(string: snapshot.url) else { throw InvalidReference.response }
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 6
        config.timeoutIntervalForResource = 12
        config.urlCache = nil
        config.urlCredentialStorage = nil
        config.httpCookieStorage = nil
        config.httpShouldSetCookies = false
        config.requestCachePolicy = .reloadIgnoringLocalCacheData
        let session = URLSession(configuration: config)
        defer { session.invalidateAndCancel() }
        var request = URLRequest(url: url)
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.setValue("identity", forHTTPHeaderField: "Accept-Encoding")
        let (bytes, response) = try await session.bytes(for: request, delegate: RefuseRedirects())
        guard let http = response as? HTTPURLResponse, http.statusCode == 200,
              http.mimeType?.lowercased() == "application/json",
              http.expectedContentLength <= 32768 else { throw InvalidReference.response }
        var body = Data()
        for try await byte in bytes {
            try Task.checkCancellation()
            guard body.count < 32768 else { throw InvalidReference.response }
            body.append(byte)
        }
        return try parse(body, for: snapshot)
    }

    private static let names = ["Fajr", "Sunrise", "Dhuhr", "Asr", "Maghrib", "Isha"]

    private static func parse(_ body: Data, for snapshot: PhonePrayerReference) throws -> PhonePrayerReport {
        let response = try JSONDecoder().decode(Response.self, from: body)
        let data = response.data
        let meta = data.meta
        guard snapshot.matches(code: response.code, date: data.date.gregorian.date,
                               latitude: meta.latitude, longitude: meta.longitude,
                               authority: meta.method.id, school: meta.school, adjustment: meta.latitudeAdjustmentMethod,
                               shafaq: meta.method.params?.shafaq, timezone: meta.timezone) else { throw InvalidReference.response }
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = [.withInternetDateTime]
        let times = try names.enumerated().map { index, name in
            guard let raw = data.timings[name], snapshot.acceptsTime(value: raw, index: Int32(index)),
                  let time = formatter.date(from: raw) else { throw InvalidReference.response }
            return time
        }
        guard let report = snapshot.compare(reference: PrayerSchedule.kotlinTimes(times)) else { throw InvalidReference.response }
        return report
    }

    #if DEBUG
    private enum ReferenceFixture: String {
        case london = "--miqat-comparison-london"
        case cairo = "--miqat-comparison-cairo"
    }

    private static func fixture(_ snapshot: PhonePrayerReference, city: ReferenceFixture) throws -> Data {
        let day = snapshot.civilDay
        let wireDay = day.split(separator: "-").reversed().joined(separator: "-")
        let reference: (latitude: Double, longitude: Double, method: Int, zone: String, offset: String)
        switch city {
        case .london: reference = (51.5074, -0.1278, 3, "Europe/London", "+00:00")
        case .cairo: reference = (30.0501, 31.2401, 5, "Africa/Cairo", "+02:00")
        }
        let times = Dictionary(uniqueKeysWithValues: zip(names, ["05", "06", "12", "15", "18", "19"]).map {
            ($0.0, "\(day)T\($0.1):00:00\(reference.offset)")
        })
        let metadata: [String: Any] = [
            "latitude": reference.latitude, "longitude": reference.longitude,
            "method": ["id": reference.method], "school": "STANDARD",
            "latitudeAdjustmentMethod": "MIDDLE_OF_THE_NIGHT", "timezone": reference.zone,
        ]
        let payload: [String: Any] = [
            "date": ["gregorian": ["date": wireDay]],
            "meta": metadata,
            "timings": times,
        ]
        return try JSONSerialization.data(withJSONObject: ["code": 200, "data": payload] as [String: Any])
    }
    #endif
}
