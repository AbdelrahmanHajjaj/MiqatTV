import SwiftUI

/// The Miqat skyline, tinted by a theme's dark palette and the next prayer.
struct Stillwater: View {
    private struct Design: Decodable {
        let dome: String
        let tower: String
        let towers: [[CGFloat]]
        let ridges: [[CGFloat]]
    }

    private struct Skyline {
        let hills: [Path]
        let mosque: Path

        init(_ design: Design) {
            hills = design.ridges.map { ridge in
                var hill = Path()
                hill.move(to: CGPoint(x: 0, y: 720))
                for (index, height) in ridge.enumerated() {
                    hill.addLine(to: CGPoint(x: CGFloat(index * 4), y: height / 10))
                }
                hill.addLine(to: CGPoint(x: 1280, y: 720))
                hill.closeSubpath()
                return hill
            }
            let tower = TVMihrab.path(design.tower) { CGPoint(x: $0, y: $1) }
            var mosque = TVMihrab.path(design.dome) { CGPoint(x: $0, y: $1) }
            mosque.addRect(CGRect(x: -1, y: -93, width: 2, height: 21))
            for place in design.towers {
                mosque.addPath(tower, transform: CGAffineTransform(translationX: place[0], y: place[1])
                    .scaledBy(x: place[2], y: place[2]))
            }
            self.mosque = mosque
        }
    }

    private static let skyline = Skyline(PhoneData.load("skyline"))
    private static let sky: [Int32] = [0x4A577D, 0, 0xF9CE61, 0x33737B, 0x874862, 0x182953]
    private static let light: [Int32] = [0xFFB897, 0, 0xFFF2A0, 0xEDC28C, 0xFF995A, 0x645687]
    private static let mosquePlace = CGPoint(x: 985, y: 352)

    let colors: [String: String]
    let prayer: Int?

    var body: some View {
        let skyline = Self.skyline
        let place = Self.mosquePlace
        // The dawn sky stays until sunrise.
        let next = prayer.flatMap { $0 == 1 ? 0 : [0, 2, 3, 4, 5].contains($0) ? $0 : nil } ?? 3
        let ground = PhoneAppearance.rgb(colors["lapis-900"]) ?? 0
        let hill = PhoneAppearance.rgb(colors["lapis-800"]) ?? ground
        let gold = PhoneAppearance.rgb(colors["gold-400"]) ?? 0xFFFFFF
        let noon = next == 2
        let horizon = Self.mix(Self.light[next], gold, 16)
        let stops: [Gradient.Stop] = [
            .init(color: Self.color(ground), location: 0),
            .init(color: Self.color(Self.mix(ground, hill, 72)), location: 0.13),
            .init(color: Self.color(Self.mix(Self.sky[next], noon ? gold : hill, 28)), location: noon ? 0.34 : 0.27),
            .init(color: Self.color(horizon), location: 0.48),
            .init(color: Self.color(ground), location: 0.72),
        ]
        let hills = [Self.mix(hill, horizon, 33), Self.mix(hill, horizon, 14),
                     Self.mix(hill, ground, 48), Self.mix(hill, ground, 94)].map(Self.color)
        let mosque = Self.color(Self.mix(hill, ground, 27))
        let lamps = Self.color(Self.mix(hill, gold, 74))
        let veil = Self.color(ground).opacity(0.11)
        Canvas { context, size in
            var scene = context
            scene.scaleBy(x: size.width / 1280, y: size.height / 720)
            let page = Path(CGRect(x: 0, y: 0, width: 1280, height: 720))
            scene.fill(page, with: .linearGradient(Gradient(stops: stops), startPoint: .zero, endPoint: CGPoint(x: 0, y: 720)))
            if next == 0 || next == 5 {
                var stars = Path()
                for index in 1...(next == 0 ? 35 : 110) {
                    let radius: CGFloat = index % 3 == 0 ? 1.4 : 0.8
                    stars.addEllipse(in: CGRect(x: CGFloat(index * 431 % 1280) - radius,
                                                y: CGFloat(index * index * 73 % 245) - radius,
                                                width: radius * 2, height: radius * 2))
                }
                scene.fill(stars, with: .color(Color(red: 1, green: 0.96, blue: 0.83).opacity(0.53)))
            }
            for (index, path) in skyline.hills.enumerated() where hills.indices.contains(index) {
                if index == 2 {
                    var town = scene
                    town.translateBy(x: place.x, y: place.y)
                    town.fill(skyline.mosque, with: .color(mosque))
                    if next == 0 || next >= 4 {
                        for lamp in 0..<9 {
                            town.fill(Path(roundedRect: CGRect(x: lamp * 8 - 34, y: -20, width: 3, height: 9), cornerRadius: 1.5),
                                      with: .color(lamps))
                        }
                    }
                }
                scene.fill(path, with: .color(hills[index]))
            }
            scene.fill(page, with: .color(veil))
        }
    }

    private static func mix(_ first: Int32, _ second: Int32, _ percent: Int32) -> Int32 {
        func channel(_ shift: Int32) -> Int32 {
            let value = (((first >> shift) & 255) * (100 - percent) + ((second >> shift) & 255) * percent) / 100
            return value << shift
        }
        return channel(16) | channel(8) | channel(0)
    }

    private static func color(_ rgb: Int32) -> Color {
        Color(red: Double((rgb >> 16) & 255) / 255, green: Double((rgb >> 8) & 255) / 255, blue: Double(rgb & 255) / 255)
    }
}

/// Slow light above the skyline: a breathing horizon, and stars from dusk to dawn.
struct HomeSky: View {
    private struct Star {
        let x: CGFloat
        let y: CGFloat
        let size: CGFloat
        let seconds: Double
    }

    private static let stars: [Star] = [
        .init(x: 0.13, y: 0.10, size: 13, seconds: 3.7), .init(x: 0.27, y: 0.22, size: 7, seconds: 2.9),
        .init(x: 0.07, y: 0.31, size: 6, seconds: 4.3), .init(x: 0.40, y: 0.07, size: 6, seconds: 3.3),
        .init(x: 0.62, y: 0.06, size: 7, seconds: 4.1), .init(x: 0.74, y: 0.17, size: 12, seconds: 4.7),
        .init(x: 0.88, y: 0.09, size: 8, seconds: 3.1), .init(x: 0.93, y: 0.27, size: 6, seconds: 3.9),
        .init(x: 0.83, y: 0.36, size: 5, seconds: 2.7),
    ]

    let accent: Color
    let prayer: Int
    let moving: Bool

    var body: some View {
        let night = prayer <= 1 || prayer == 5
        let dusk = prayer == 4
        GeometryReader { area in
            EllipticalGradient(colors: [accent, accent.opacity(0.5), accent.opacity(0)])
                .frame(width: area.size.width * 1.24, height: area.size.height * 0.6)
                .position(x: area.size.width * 0.5, y: area.size.height * 0.47)
                .modifier(Breathing(low: night ? 0.10 : 0.16, high: night ? 0.30 : 0.46, seconds: 7, moving: moving))
            if night || dusk {
                ForEach(Self.stars.indices, id: \.self) { index in
                    if night || index % 3 == 0 {
                        let star = Self.stars[index]
                        Image(systemName: "sparkle")
                            .font(.system(size: star.size))
                            .foregroundStyle(Color(red: 1, green: 0.94, blue: 0.82))
                            .position(x: area.size.width * star.x, y: area.size.height * star.y)
                            .modifier(Breathing(low: 0.18, high: dusk ? 0.6 : 0.95, seconds: star.seconds, moving: moving))
                    }
                }
            }
        }
        .accessibilityHidden(true)
        .allowsHitTesting(false)
    }
}

private struct Breathing: ViewModifier {
    let low: Double
    let high: Double
    let seconds: Double
    let moving: Bool

    func body(content: Content) -> some View {
        if moving {
            content.phaseAnimator([low, high]) { view, opacity in
                view.opacity(opacity)
            } animation: { _ in
                .easeInOut(duration: seconds)
            }
        } else {
            content.opacity((low + high) / 2)
        }
    }
}

/// The bright arc is the time left: it runs from full to empty behind the dot.
struct CountdownDial: View {
    private static let sweep = 0.7222
    let progress: Double
    let ground: Color
    let accent: Color
    let counterclockwise: Bool
    let glowing: Bool

    var body: some View {
        let start = Self.sweep * min(1, max(0, progress))
        ZStack {
            Circle().fill(ground.opacity(0.44))
            Circle().trim(from: 0, to: Self.sweep)
                .stroke(accent.opacity(0.4), style: StrokeStyle(lineWidth: 2, lineCap: .round))
                .rotationEffect(.degrees(140))
            Circle().trim(from: start, to: Self.sweep)
                .stroke(accent, style: StrokeStyle(lineWidth: 2, lineCap: .round))
                .rotationEffect(.degrees(140))
            dot(at: start, width: 26).modifier(Breathing(low: 0.10, high: 0.43, seconds: 3.2, moving: glowing))
            dot(at: start, width: 10)
        }
        .scaleEffect(x: counterclockwise ? -1 : 1, y: 1)
        .aspectRatio(1, contentMode: .fit)
        .accessibilityHidden(true)
    }

    /// A round cap on an almost empty arc, so it needs no position of its own.
    private func dot(at place: Double, width: CGFloat) -> some View {
        Circle().trim(from: place, to: place + 0.0005)
            .stroke(accent, style: StrokeStyle(lineWidth: width, lineCap: .round))
            .rotationEffect(.degrees(140))
    }
}
