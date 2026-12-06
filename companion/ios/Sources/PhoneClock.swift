import Foundation

enum PhoneClock {
    static func localMinute(at date: Date, calendar: Calendar = .current) -> Int {
        let time = calendar.dateComponents([.hour, .minute], from: date)
        return (time.hour ?? 0) * 60 + (time.minute ?? 0)
    }

    static func pattern(_ choice: String, hoursOnly: Bool = false) -> String {
        let use24Hours: Bool
        if choice == "system" {
            let cycle = Locale.autoupdatingCurrent.hourCycle
            use24Hours = cycle == .zeroToTwentyThree || cycle == .oneToTwentyFour
        } else {
            use24Hours = choice == "24"
        }
        if hoursOnly { return use24Hours ? "HH" : "h a" }
        return use24Hours ? "HH:mm" : "h:mm a"
    }
}
