import Foundation

struct StagedPhotoUsage {
    struct Location: Identifiable {
        let id: UUID
        let number: Int
        let count: Int
    }

    var counts: [URL: Int] = [:]
    var locations: [URL: [Location]] = [:]

    init(pages: [CollagePage] = []) {
        for (index, page) in pages.enumerated() {
            let uses = page.slots.reduce(into: [URL: Int]()) { pageCounts, slot in
                if let asset = slot.assetID { pageCounts[asset, default: 0] += 1 }
            }
            for (asset, count) in uses {
                counts[asset, default: 0] += count
                locations[asset, default: []].append(Location(id: page.id, number: index + 1, count: count))
            }
        }
    }
}
