import MiqatKit
import SwiftUI

/// The next prayer as Home shows it, in the colours being tried.
struct AppearanceSample: View {
    let preferences: PhonePreferences
    /// The saved settings, so trying colours never recalculates the timetable.
    let saved: PhonePreferences
    let schedule: PrayerSchedule

    var body: some View {
        let next = saved.locationConfirmed ? schedule.current(at: .now, prefs: saved).selection(at: .now).next : nil
        let tone = PhoneAppearance.tone(preferences, over: preferences.background)
        HStack(alignment: .firstTextBaseline) {
            VStack(alignment: .leading, spacing: 4) {
                Text(saved.text(next?.next == 1 ? "phone_fajr_ends" : "phone_next")).font(.caption)
                    .foregroundStyle(PhoneAppearance.color("mist-400", preferences: tone))
                Text(saved.prayerNames()[next.map { Int($0.next) } ?? 3]).font(.title2.weight(.semibold))
                    .foregroundStyle(PhoneAppearance.color("gold-400", preferences: tone))
            }
            Spacer()
            if let next {
                Text(saved.time(Date(timeIntervalSince1970: next.nextTime / 1000))).font(.title2.monospacedDigit())
                    .foregroundStyle(PhoneAppearance.color("plaster-100", preferences: tone))
            }
        }
        .padding(16)
        .background { PhoneBackdrop(preferences: tone, scene: preferences.background, shade: 0.6, portrait: false) }
        .clipShape(.rect(cornerRadius: 16))
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("appearance.sample")
    }
}

/// Home in small: the countdown ring over the theme's scene, then its prayer list.
struct ThemeMiniature: View {
    let preferences: PhonePreferences

    var body: some View {
        let tone = PhoneAppearance.tone(preferences, over: preferences.background)
        let ring = PhoneAppearance.color("gold-400", preferences: tone)
        VStack(spacing: 0) {
            ZStack {
                PhoneBackdrop(preferences: tone, scene: preferences.background, shade: 0, portrait: false, maxPixelSize: 320)
                Circle().stroke(ring.opacity(0.4), lineWidth: 3).frame(width: 34, height: 34)
                Circle().trim(from: 0, to: 0.7).stroke(ring, style: StrokeStyle(lineWidth: 3, lineCap: .round))
                    .rotationEffect(.degrees(-90)).frame(width: 34, height: 34)
            }
            .frame(height: 54)
            .clipped()
            VStack(spacing: 4) {
                ForEach(["gold-400", "plaster-100", "mist-400"], id: \.self) { role in
                    HStack {
                        Capsule().frame(width: 30, height: 4)
                        Spacer(minLength: 0)
                        Capsule().frame(width: 18, height: 4)
                    }
                    .foregroundStyle(PhoneAppearance.color(role, preferences: preferences))
                }
            }
            .padding(8)
            .background(PhoneAppearance.color("lapis-800", preferences: preferences), in: .rect(cornerRadius: 6))
            .padding(6)
        }
        .frame(height: 98, alignment: .top)
        .background(PhoneAppearance.color("lapis-900", preferences: preferences))
    }
}

/// A theme's colours alone: picking them leaves the background as it is.
struct ThemeSwatches: View {
    let preferences: PhonePreferences

    var body: some View {
        HStack(spacing: 4) {
            ForEach(["gold-400", "plaster-100", "mist-400"], id: \.self) { role in
                RoundedRectangle(cornerRadius: 6).fill(PhoneAppearance.color(role, preferences: preferences))
                    .frame(height: 18)
            }
        }
        .padding(.horizontal, 8)
        .frame(height: 42)
        .background(PhoneAppearance.color("lapis-900", preferences: preferences))
    }
}

/// Swatches and a hue slider for a custom theme, drawn in the colour the page will show.
struct PalettePickers: View {
    let preferences: PhonePreferences
    let change: (PhoneCustomTheme) -> Void
    @State private var rejected = false

    var body: some View {
        let theme = PhoneAppearance.editable(preferences)
        let colors = theme.colors ?? [:]
        VStack(alignment: .leading, spacing: 20) {
            ForEach(PaletteTone.allCases, id: \.self) { tone in
                PalettePicker(preferences: preferences, tone: tone, colors: colors) { value in
                    guard let next = PhoneAppearance.recolored(theme, colors: tone.palette(colors, value: value)) else {
                        rejected = true
                        return
                    }
                    rejected = false
                    change(next)
                }
            }
            if rejected { Text(preferences.text("phone_theme_colors_invalid")).foregroundStyle(.secondary) }
        }
    }
}

private enum PaletteTone: String, CaseIterable {
    case accent, page

    var label: String { self == .accent ? "paletteAccent" : "palettePage" }
    var names: String { self == .accent ? "accentNames" : "pageNames" }
    var role: String { self == .accent ? "gold-400" : "lapis-700" }
    var choices: [String] { self == .accent ? CustomPalette.shared.accents : CustomPalette.shared.backgrounds }

    func value(hue: Double) -> String {
        let hue = Int32(hue.rounded())
        return self == .accent ? CustomPalette.shared.accentOf(hue: hue) : CustomPalette.shared.backgroundOf(hue: hue)
    }

    func palette(_ colors: [String: String], value: String) -> [String: String] {
        self == .accent ? CustomPalette.shared.withAccent(colors: colors, accent: value)
            : CustomPalette.shared.withBackground(colors: colors, background: value)
    }

    func shown(_ palette: [String: String], light: Bool) -> Color {
        let colors = light ? PhoneAppearance.lightColors(palette, theme: "custom") : palette
        return PhoneAppearance.color(colors[role]) ?? .clear
    }
}

private struct PalettePicker: View {
    let preferences: PhonePreferences
    let tone: PaletteTone
    let colors: [String: String]
    let pick: (String) -> Void
    @State private var hue: Double?
    @State private var dragging = false

    var body: some View {
        let title = preferences.text(tone.label)
        let names = PhoneData.list(tone.names, arabic: preferences.arabic)
        let ink = PhoneAppearance.color("plaster-100", preferences: preferences)
        let saved = Double(CustomPalette.shared.hue(color: colors[tone.role] ?? tone.choices[0]))
        VStack(alignment: .leading, spacing: 8) {
            Text(title).font(.subheadline).accessibilityHidden(true)
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 44), spacing: 4)], alignment: .leading, spacing: 4) {
                ForEach(tone.choices.indices, id: \.self) { index in
                    let palette = tone.palette(colors, value: tone.choices[index])
                    let selected = palette[tone.role]?.uppercased() == colors[tone.role]?.uppercased()
                    Button { pick(tone.choices[index]) } label: {
                        Circle().fill(tone.shown(palette, light: preferences.light))
                            .overlay { Circle().strokeBorder(ink.opacity(selected ? 1 : 0.3), lineWidth: selected ? 3 : 1) }
                            .frame(width: 34, height: 34)
                            .frame(width: 44, height: 44)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(names.indices.contains(index) ? title + ", " + names[index] : title)
                    .accessibilityAddTraits(selected ? .isSelected : [])
                    .accessibilityIdentifier("theme.\(tone.rawValue).\(index)")
                }
            }
            HStack(spacing: 12) {
                Slider(value: Binding(get: { hue ?? saved }, set: { value in
                    hue = value
                    if !dragging { commit() }
                }), in: 0...359) {
                    Text(title)
                } onEditingChanged: { active in
                    dragging = active
                    if !active { commit() }
                }
                .tint(.clear)
                .background { PaletteSpectrum(tone: tone, colors: colors, light: preferences.light) }
                .accessibilityIdentifier("theme.\(tone.rawValue).hue")
                Circle()
                    .fill(tone.shown(hue.map { tone.palette(colors, value: tone.value(hue: $0)) } ?? colors, light: preferences.light))
                    .overlay { Circle().strokeBorder(ink, lineWidth: 3) }
                    .frame(width: 26, height: 26)
                    .accessibilityHidden(true)
            }
        }
    }

    private func commit() {
        guard let hue else { return }
        self.hue = nil
        pick(tone.value(hue: hue))
    }
}

/// Its own view, so a drag never recalculates it. Cells mirror with the layout.
private struct PaletteSpectrum: View {
    let tone: PaletteTone
    let colors: [String: String]
    let light: Bool

    var body: some View {
        HStack(spacing: 0) {
            ForEach(0..<24, id: \.self) { cell in
                tone.shown(tone.palette(colors, value: tone.value(hue: Double(cell * 15))), light: light)
            }
        }
        .frame(height: 12)
        .clipShape(Capsule())
        .accessibilityHidden(true)
    }
}
