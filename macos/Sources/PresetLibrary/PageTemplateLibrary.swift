import Foundation
import Observation

struct SavedPageTemplate: Codable, Identifiable {
    let id: UUID
    let name: String
    let definition: PageTemplateDefinition
}

@MainActor @Observable
final class PageTemplateLibrary {
    private static let key = "workspace.pageTemplates.v1"
    private let defaults: UserDefaults
    private(set) var templates: [SavedPageTemplate]

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        templates = defaults.data(forKey: Self.key).flatMap {
            try? JSONDecoder().decode([SavedPageTemplate].self, from: $0)
        }?.filter { $0.definition.isValid } ?? []
    }

    func save(_ name: String, page: CollagePage, snapshot: CompositionSnapshot) throws {
        let name = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !name.isEmpty else { return }
        let id = templates.first { $0.name == name }?.id ?? UUID()
        let frames: [FreePhotoFrame?] = page.template == .free
            ? page.placements(in: snapshot, assets: [:]).map { FreePhotoFrame(rect: $0.slot, canvas: snapshot.canvas) }
            : page.slots.map { _ in nil }
        let definition = PageTemplateDefinition(layout: page.template, frames: frames)
        guard definition.isValid else { return }
        let template = SavedPageTemplate(id: id, name: name, definition: definition)
        var next = templates
        if let index = next.firstIndex(where: { $0.id == id }) {
            next[index] = template
        } else {
            next.append(template)
        }
        try commit(next)
    }

    func remove(_ id: UUID) throws {
        try commit(templates.filter { $0.id != id })
    }

    private func commit(_ next: [SavedPageTemplate]) throws {
        defaults.set(try JSONEncoder().encode(next), forKey: Self.key)
        templates = next
    }
}
