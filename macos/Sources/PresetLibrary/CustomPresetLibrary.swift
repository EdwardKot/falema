import Foundation
import Observation

struct CustomPreset: Codable, Identifiable {
    let id: UUID
    let name: String
    let canvas: PixelSize
    let arrangement: Arrangement
    let background: BackgroundColor
    var backdrop: CanvasBackdrop? = nil
    var material: CanvasMaterial?
    var paperStrength: Double?
}

/// Persists reusable layout parameters independently of any window or batch.
@MainActor @Observable
final class CustomPresetLibrary {
    private static let key = "workspace.customPresets.v1"
    private let defaults: UserDefaults
    private(set) var presets: [CustomPreset]

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        presets = defaults.data(forKey: Self.key).flatMap {
            try? JSONDecoder().decode([CustomPreset].self, from: $0)
        }?.filter { (0...1).contains($0.paperStrength ?? 1) } ?? []
    }

    func save(_ name: String, from snapshot: CompositionSnapshot) throws {
        let title = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !title.isEmpty else { return }
        let existing = presets.first { $0.name == title }
        let preset = CustomPreset(
            id: existing?.id ?? UUID(), name: title, canvas: snapshot.canvas,
            arrangement: snapshot.arrangement, background: snapshot.background, backdrop: snapshot.backdrop,
            material: snapshot.material, paperStrength: snapshot.paperStrength
        )
        var next = presets.filter { $0.id != preset.id }
        next.append(preset)
        try commit(next)
    }

    func remove(_ preset: CustomPreset) throws {
        try commit(presets.filter { $0.id != preset.id })
    }

    private func commit(_ next: [CustomPreset]) throws {
        defaults.set(try JSONEncoder().encode(next), forKey: Self.key)
        presets = next
    }
}
