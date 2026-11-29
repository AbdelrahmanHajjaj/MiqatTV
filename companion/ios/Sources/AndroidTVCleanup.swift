import Foundation

enum AndroidTVCleanup {
    struct Candidate: Identifiable, Sendable {
        let id: String
        let kind: String
        let suggested: Bool
        var en: String? = nil
        var ar: String? = nil

        func label(arabic: Bool) -> String {
            if let name = arabic ? ar : en, !name.isEmpty, name != id { return name }
            return AndroidTVCleanup.packageLabel(id)
        }
    }

    static func packageLabel(_ id: String) -> String {
        return id.split(separator: ".").last.map {
            String($0).replacingOccurrences(of: "_", with: " ")
                .replacingOccurrences(of: "(?<=[a-z])(?=[A-Z])", with: " ", options: .regularExpression)
                .capitalized
        } ?? id
    }

    struct Review: Sendable {
        let candidates: [Candidate]
        let disabledEarlier: [String]
    }

    static let firmwareQuery = "getprop ro.product.device && getprop ro.build.id && getprop ro.build.version.incremental"

    static let bundled: String = {
        guard let file = Bundle.main.url(forResource: "android-clean-catalog", withExtension: "tsv"),
              let text = try? String(contentsOf: file, encoding: .utf8) else { return "" }
        return text
    }()

    struct Catalog {
        let apps: [Candidate]
        let keepEnabled: Set<String>
    }

    static func catalog(_ text: String, firmware: String) -> Catalog {
        let kinds = Set(["tracking", "ads", "demo", "launcher", "apps", "background"])
        let recommended = Set(["tracking", "ads", "demo"])
        let lines = text.split(whereSeparator: \.isNewline)
        var keepEnabled = Set<String>()
        var profile = [String: String]()
        for line in lines where line.hasPrefix("# profile\t") {
            let parts = line.split(separator: "\t", omittingEmptySubsequences: false)
            guard parts.count == 6, parts[1...3].joined(separator: "\n") == firmware,
                  safePackage(String(parts[5])) else { continue }
            let name = String(parts[5])
            if parts[4] == "keep" { keepEnabled.insert(name) }
            else if recommended.contains(String(parts[4])) { profile[name] = String(parts[4]) }
        }
        var names = Set<String>()
        let apps = lines.compactMap { line -> Candidate? in
            guard !line.hasPrefix("#") else { return nil }
            let parts = line.split(separator: "\t", maxSplits: 4, omittingEmptySubsequences: false)
            guard parts.count >= 4, let count = Int(parts[1]), let kept = Int(parts[2]), count >= 0,
                  kept >= 0, kinds.contains(String(parts[3])) else { return nil }
            let name = String(parts[0])
            guard safePackage(name), !keepEnabled.contains(name), names.insert(name).inserted else { return nil }
            let specificKind = count > 0 && kept == 0 ? profile[name] : nil
            return Candidate(id: name, kind: specificKind ?? String(parts[3]), suggested: specificKind != nil)
        }
        return Catalog(apps: apps, keepEnabled: keepEnabled)
    }

    static func safePackage(_ name: String) -> Bool {
        guard recoverablePackage(name) else { return false }
        let lower = name.lowercased()
        let protected = #"^(?:android\.ext\.(?:services|shared)|com\.android\.location\.fused|com\.(?:google\.)?android\.sdksandbox|com\.cltv\.mal|com\.mediatek\.(?:tis|tv\.service|tv\.agent|backgrounddetection))$"#
        return !lower.hasPrefix("tv.miqat.") && lower.range(of: protected, options: .regularExpression) == nil
            && !["factory", "hkcfac"].contains(where: { lower.contains($0) })
    }

    static func recoverablePackage(_ name: String) -> Bool {
        guard name.utf8.count <= 255,
              name.range(of: #"\A[A-Za-z_][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)+\z"#, options: .regularExpression) != nil,
              name != AndroidTVPackage.packageID else { return false }
        let protected = #"^(?:com\.android\.(?:systemui|shell|phone|settings|tv\.settings|vending|externalstorage|providers\..*|inputmethod\..*|networkstack.*)|com\.(?:google\.)?android\.(?:permissioncontroller|packageinstaller|ext\.services|ext\.shared|modulemetadata|overlay\.modules.*|gms|gsf|inputmethod\..*|tv\.remote\.service))$"#
        let lower = name.lowercased()
        return name.range(of: protected, options: .regularExpression) == nil && !lower.hasPrefix("com.cvte.")
            && !["bluetooth", "inputmethod", "networkstack"].contains(where: { lower.contains($0) })
    }
}
