import SwiftUI

struct PhoneNextPrayerHeading: View {
    let preferences: PhonePreferences
    let tomorrow: Bool

    var body: some View {
        Text(preferences.text("phone_next") + (tomorrow ? " · " + preferences.text("phone_tomorrow") : ""))
            .font(.subheadline)
    }
}
