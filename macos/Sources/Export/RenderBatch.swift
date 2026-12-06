import Foundation

struct RenderBatch {
    struct Issue {
        let page: UUID
        let message: String
    }

    let snapshot: CompositionSnapshot
    let assets: [URL: PhotoAsset]

    var blockingIssue: Issue? {
        pages.lazy.compactMap { issue(for: $0) }.first
    }

    func issue(for item: ExportPage) -> Issue? {
        let page = item.page
        if !page.isComplete {
            return Issue(page: page.id, message: "第 \(item.number) 张拼图还缺照片。")
        }
        if page.slots.compactMap(\.assetID).contains(where: { assets[$0] == nil }) {
            return Issue(page: page.id, message: "第 \(item.number) 张拼图有素材缺失。")
        }
        return nil
    }

    var pages: [ExportPage] {
        snapshot.stagedPages.enumerated().map { ExportPage(number: $0.offset + 1, page: $0.element) }
    }
}
