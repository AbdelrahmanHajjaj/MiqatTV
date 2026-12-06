import AppIntents
import SwiftUI

struct PrayerWidgetScene: AppEntity {
    static let typeDisplayRepresentation = TypeDisplayRepresentation(name: "Background scene")
    static let defaultQuery = PrayerWidgetSceneQuery()
    static let plain = Self(id: "plain", name: "")
    static let phone = Self(id: "app", name: "")

    let id: String
    let name: String

    var displayRepresentation: DisplayRepresentation {
        switch id {
        case Self.plain.id: DisplayRepresentation(title: "Plain background")
        case Self.phone.id: DisplayRepresentation(title: "Use phone background")
        default: DisplayRepresentation(title: "\(name)")
        }
    }
}

struct PrayerWidgetSceneQuery: EntityQuery {
    private func choices() -> [PrayerWidgetScene] {
        let scenes = WidgetSnapshot.load()?.scenes ?? []
        return [.plain, .phone] + scenes.map { .init(id: $0.id, name: $0.name) }
    }

    func suggestedEntities() async throws -> [PrayerWidgetScene] { choices() }

    func entities(for identifiers: [String]) async throws -> [PrayerWidgetScene] {
        let available = choices()
        return identifiers.compactMap { id in available.first { $0.id == id } }
    }

    func defaultResult() async -> PrayerWidgetScene? { .plain }
}

struct PrayerWidgetBackdrop: View {
    let artwork: WidgetSnapshot.Artwork?
    let phoneColors: [String: String]
    let ground: Color
    let opacity: Double
    let contrast: WidgetSnapshot.Contrast?

    var body: some View {
        Group {
            if contrast != nil {
                backdrop.drawingGroup(opaque: true, colorMode: .nonLinear)
            } else {
                backdrop
            }
        }
        .opacity(opacity)
        .accessibilityHidden(true)
    }

    private var backdrop: some View {
        GeometryReader { geometry in
            ZStack {
                ground
                if opacity > 0, let image = image {
                    Image(uiImage: image)
                        .resizable().scaledToFill()
                        .frame(width: geometry.size.width, height: geometry.size.height)
                        .clipped()
                    let shade = Double(contrast?.shade ?? 153) / 255
                    LinearGradient(colors: [ground.opacity(shade), ground.opacity(max(shade, 0.9))],
                                   startPoint: .top, endPoint: .bottom)
                }
            }
        }
    }

    private var image: UIImage? {
        switch artwork {
        case let .daylight(theme, minute):
            PhoneBackgroundImage.composite("daylight", theme: theme, colors: phoneColors, maxPixelSize: 480, minute: minute)
        case let .saved(data):
            UIImage(data: data)
        case let .scene(id):
            if id.range(of: "^[a-z_]+$", options: .regularExpression) != nil {
                PhoneBackgroundImage.thumbnail(id, ext: "jpg", directory: "backgrounds", maxPixelSize: 768)
            } else { nil }
        case nil: nil
        }
    }
}
