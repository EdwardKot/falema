import Foundation

struct GalleryFilter {
    enum Usage: String, CaseIterable {
        case all = "全部素材"
        case unused = "未使用"
        case used = "已使用"
    }

    var search = ""
    var usage = Usage.all
    var tone: PhotoTone?

    func apply(to assets: [PhotoAsset], counts: [URL: Int], tones: [URL: PhotoTone]?) -> [PhotoAsset] {
        let query = search.trimmingCharacters(in: .whitespacesAndNewlines)
        if query.isEmpty, usage == .all, tone == nil || tones == nil { return assets }
        return assets.filter { asset in
            let count = counts[asset.id, default: 0]
            if (usage == .unused && count > 0) || (usage == .used && count == 0) { return false }
            if let tone, let tones, tones[asset.id] != tone { return false }
            return query.isEmpty || asset.name.localizedStandardContains(query)
        }
    }
}
