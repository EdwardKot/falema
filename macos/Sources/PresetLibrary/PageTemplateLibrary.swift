import Foundation
import Observation

struct SavedPageTemplate: Codable, Identifiable {
    let id: UUID
    let name: String
    let definition: PageTemplateDefinition
    /// Canvas proportion and background carried by an imported layout; `nil` for layouts saved here,
    /// which only rearrange the page.
    var canvas: TemplateCanvas? = nil

    var isValid: Bool { definition.isValid && canvas?.isValid != false }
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
        }?.filter(\.isValid) ?? []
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

    /// Saves an imported layout as a free-layout template (same name updates, like local saves).
    @discardableResult
    func save(imported document: LayoutExchange.Document, name: String) throws -> SavedPageTemplate? {
        let name = String(name.trimmingCharacters(in: .whitespacesAndNewlines).prefix(LayoutExchange.maxNameLength))
        guard !name.isEmpty else { return nil }
        let template = SavedPageTemplate(
            id: templates.first { $0.name == name }?.id ?? UUID(),
            name: name,
            definition: PageTemplateDefinition(layout: .free, frames: document.frames),
            canvas: document.canvas
        )
        guard template.isValid else { return nil }
        var next = templates
        if let index = next.firstIndex(where: { $0.id == template.id }) {
            next[index] = template
        } else {
            next.append(template)
        }
        try commit(next)
        return template
    }

    func remove(_ id: UUID) throws {
        try commit(templates.filter { $0.id != id })
    }

    private func commit(_ next: [SavedPageTemplate]) throws {
        defaults.set(try JSONEncoder().encode(next), forKey: Self.key)
        templates = next
    }
}
