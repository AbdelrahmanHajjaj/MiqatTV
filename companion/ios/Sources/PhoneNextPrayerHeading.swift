import SwiftUI

struct PhoneNextPrayerHeading: View {
    let preferences: PhonePreferences
    let prayer: Int
    let tomorrow: Bool

    var body: some View {
        Text(preferences.text(prayer == 1 ? "phone_fajr_ends" : "phone_next") + (tomorrow ? " · " + preferences.text("phone_tomorrow") : ""))
            .font(.subheadline)
    }
}
