import Foundation

enum PhotoAlignment: CaseIterable {
    case left, horizontalCenter, right, top, verticalCenter, bottom, horizontalGaps, verticalGaps

    var title: String {
        switch self {
        case .left: "左对齐"
        case .horizontalCenter: "水平居中"
        case .right: "右对齐"
        case .top: "顶对齐"
        case .verticalCenter: "垂直居中"
        case .bottom: "底对齐"
        case .horizontalGaps: "水平等距"
        case .verticalGaps: "垂直等距"
        }
    }

    var distributes: Bool { self == .horizontalGaps || self == .verticalGaps }

    /// Align the visible photos and translate their slots by the same amount.
    func frames(for selected: [PageLayout.Placement], canvas: PixelSize) -> [UUID: FreePhotoFrame]? {
        let horizontal = [.left, .horizontalCenter, .right, .horizontalGaps].contains(self)
        let items: [Item] = selected.compactMap { placement in
            guard let image = placement.image else { return nil }
            return Item(
                placement: placement, start: horizontal ? image.minX : image.minY,
                end: horizontal ? image.maxX : image.maxY,
                lowerDelta: horizontal ? -placement.slot.minX : -placement.slot.minY,
                upperDelta: horizontal ? Double(canvas.width) - placement.slot.maxX
                                       : Double(canvas.height) - placement.slot.maxY
            )
        }
        guard items.count >= (distributes ? 3 : 2),
              let offsets = distributes ? distribution(items) : alignment(items) else { return nil }
        return Dictionary(uniqueKeysWithValues: zip(offsets.items, offsets.deltas).map { item, delta in
            let rect = item.placement.slot.offsetBy(dx: horizontal ? delta : 0, dy: horizontal ? 0 : delta)
            return (item.placement.id, FreePhotoFrame(rect: rect, canvas: canvas))
        })
    }

    private struct Item {
        let placement: PageLayout.Placement
        let start: Double
        let end: Double
        let lowerDelta: Double
        let upperDelta: Double
        var center: Double { (start + end) / 2 }
    }

    private func alignment(_ items: [Item]) -> (items: [Item], deltas: [Double])? {
        let minEdge = items.map(\.start).min()!
        let maxEdge = items.map(\.end).max()!
        let anchors: [Double]
        let desired: Double
        switch self {
        case .left, .top: (anchors, desired) = (items.map(\.start), minEdge)
        case .right, .bottom: (anchors, desired) = (items.map(\.end), maxEdge)
        default: (anchors, desired) = (items.map(\.center), (minEdge + maxEdge) / 2)
        }
        let lower = zip(items, anchors).map { $0.lowerDelta + $1 }.max()!
        let upper = zip(items, anchors).map { $0.upperDelta + $1 }.min()!
        guard lower <= upper else { return nil }
        let target = min(upper, max(lower, desired))
        return (items, anchors.map { target - $0 })
    }

    private func distribution(_ items: [Item]) -> (items: [Item], deltas: [Double])? {
        let ordered = items.sorted { $0.center < $1.center }
        let start = ordered[0].start
        let end = ordered[ordered.count - 1].end
        let occupied = ordered.reduce(0.0) { $0 + $1.end - $1.start }
        let gap = (end - start - occupied) / Double(ordered.count - 1)
        guard gap >= -0.000001 else { return nil }
        var position = start
        var deltas: [Double] = []
        for item in ordered {
            let delta = position - item.start
            guard delta >= item.lowerDelta - 0.000001, delta <= item.upperDelta + 0.000001 else { return nil }
            deltas.append(min(max(delta, item.lowerDelta), item.upperDelta))
            position += item.end - item.start + max(0, gap)
        }
        return (ordered, deltas)
    }
}
