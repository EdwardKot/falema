import Foundation

enum PublicationPreset: String, CaseIterable, Identifiable, Codable, Sendable {
    case xiaohongshu
    case moments
    case custom

    var id: Self { self }

    var title: String {
        switch self {
        case .xiaohongshu: "小红书"
        case .moments: "微信朋友圈"
        case .custom: "自定义"
        }
    }

    private var aspect: PixelSize? {
        switch self {
        case .xiaohongshu: PixelSize(width: 3, height: 4)
        case .moments: PixelSize(width: 1, height: 1)
        case .custom: nil
        }
    }

    var ratio: String { aspect.map { "\($0.width):\($0.height)" } ?? "自由比例" }

    var canvas: PixelSize {
        canvas(width: self == .xiaohongshu ? 1440 : 1920)
    }

    /// Keep an exact pixel ratio and cap the working bitmap's longest edge.
    func canvas(width: Int) -> PixelSize {
        guard let aspect else { return PixelSize(width: width, height: 1920).clamped }
        let minimum = (64 + aspect.width - 1) / aspect.width
        let maximum = 6144 / max(aspect.width, aspect.height)
        let rounded = (Double(width) / Double(aspect.width)).rounded()
        let units = Int(min(max(rounded, Double(minimum)), Double(maximum)))
        return PixelSize(width: units * aspect.width, height: units * aspect.height)
    }

    var arrangement: Arrangement {
        let spacing = Double(self == .xiaohongshu ? 28 : 40) / Double(canvas.height)
        return Arrangement(topInset: spacing, bottomInset: spacing, gap: spacing)
    }

    var initialSlotCount: Int { 2 }
}
