import CoreGraphics
import Foundation

struct PixelSize: Codable, Hashable, Sendable {
    let width: Int
    let height: Int

    var clamped: Self {
        Self(width: min(6144, max(64, width)), height: min(6144, max(64, height)))
    }
}

struct Arrangement: Codable, Equatable, Sendable {
    var topInset: Double
    var bottomInset: Double
    var gap: Double
}

enum PageLayout {
    struct Slot: Sendable {
        let id: UUID
        let imageSize: PixelSize?
        var freeFrame: FreePhotoFrame? = nil
    }

    struct Placement: Identifiable {
        let id: UUID
        let slot: CGRect
        let image: CGRect?
        let guide: CGRect
    }

    // Normalized against canvas height. Leave room for every slot.
    static let maxSpacing = 0.3

    static func placements(
        in size: PixelSize, arrangement: Arrangement, slots: [Slot], template: PageTemplate = .stacked
    ) -> [Placement] {
        guard !slots.isEmpty, size.width > 0, size.height > 0 else { return [] }
        let width = Double(size.width)
        let height = Double(size.height)
        let top = normalized(arrangement.topInset) * height
        let bottom = normalized(arrangement.bottomInset) * height
        let columns = template == .grid || template == .free ? min(2, slots.count) : 1
        let rows = (slots.count + columns - 1) / columns
        let gaps = max(0, rows - 1)
        let gap = min(normalized(arrangement.gap), maxSpacing / Double(max(1, gaps))) * height
        let columnGap = columns == 1 ? 0 : min(gap, width * maxSpacing)
        let rowHeight = (height - top - bottom - gap * Double(gaps)) / Double(rows)
        let columnWidth = (width - columnGap * Double(columns - 1)) / Double(columns)
        return slots.enumerated().map { index, slot in
            let cell = CGRect(x: Double(index % columns) * (columnWidth + columnGap),
                              y: top + Double(index / columns) * (rowHeight + gap),
                              width: columnWidth, height: rowHeight)
            let frame = template == .free ? slot.freeFrame.flatMap { $0.isValid ? $0.rect(in: size) : nil } ?? cell : cell
            func aligned(_ pixels: PixelSize) -> CGRect? {
                guard let rect = fit(pixels, in: frame) else { return nil }
                guard template == .staggered else { return rect }
                let inset = min(width * (100.0 / 1920), (width - rect.width) / 2)
                let x = index == 0 ? inset : width - inset - rect.width
                return CGRect(x: x, y: rect.minY, width: rect.width, height: rect.height)
            }
            return Placement(id: slot.id, slot: frame, image: slot.imageSize.flatMap(aligned),
                             guide: aligned(PixelSize(width: 4, height: 3)) ?? frame)
        }
    }

    private static func fit(_ size: PixelSize, in row: CGRect) -> CGRect? {
        guard size.width > 0, size.height > 0 else { return nil }
        let ratio = min(row.width / Double(size.width), row.height / Double(size.height))
        let width = Double(size.width) * ratio
        let height = Double(size.height) * ratio
        return CGRect(x: row.midX - width / 2, y: row.midY - height / 2, width: width, height: height)
    }

    private static func normalized(_ value: Double) -> Double {
        value.isFinite ? min(max(0, value), maxSpacing) : 0
    }
}
