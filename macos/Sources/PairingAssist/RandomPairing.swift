import Foundation

enum RandomPairing {
    /// Prefer unused photos, then fill from the other candidates without repeating within a page.
    static func propose(
        slots: [PhotoSlot], keeping: UUID?, candidates: [URL], usage: [URL: Int],
        excluding previous: [UUID: URL] = [:]
    ) -> [UUID: URL]? {
        let targets = slots.filter { $0.id != keeping }
        let fixed = slots.first { $0.id == keeping }?.assetID
        let available = Set(candidates).subtracting(fixed.map { [$0] } ?? [])
        guard !targets.isEmpty, available.count >= targets.count else { return nil }
        let current = Set(previous.values)
        func priority(_ id: URL) -> Int {
            (usage[id, default: 0] > 0 ? 2 : 0) + (current.contains(id) ? 1 : 0)
        }
        let sorted = available.shuffled().sorted { priority($0) < priority($1) }
        return Dictionary(uniqueKeysWithValues: zip(targets.map(\.id), sorted))
    }
}
