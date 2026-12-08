import SwiftUI

struct StagedThumbnail: View {
    let page: CollagePage
    let batch: RenderBatch
    let images: PreviewImages
    let session: PhotoDragSession
    let visibleListFrame: CGRect
    let drop: (PhotoDrag, CollagePage, UUID) -> Void
    @State private var bounds = CGRect.null

    var body: some View {
        let state = batch.snapshot
        let size = state.canvas
        let scale = min(70 / CGFloat(size.width), 76 / CGFloat(size.height))
        let rows = page.placements(in: state, assets: batch.assets)
        let width = CGFloat(size.width) * scale
        let height = CGFloat(size.height) * scale
        ZStack(alignment: .topLeading) {
            PageThumbnail(page: page, batch: batch, placements: rows, images: images, scale: scale, imagePixels: 360)
            ForEach(Array(rows.enumerated()), id: \.element.id) { index, row in
                let asset = page.slots[index].assetID.flatMap { batch.assets[$0] }
                let content = Color.clear
                    .frame(width: row.slot.width * scale, height: row.slot.height * scale)
                    .contentShape(Rectangle())
                Group {
                    if let asset {
                        content.photoDrag(PhotoDrag(asset: asset.id, origin: .slot(page: page.id, slot: row.id)), session: session)
                    } else {
                        content
                    }
                }
                .offset(x: row.slot.minX * scale, y: row.slot.minY * scale)
            }
            if session.activePhoto != nil {
                StagedDropTargetOverlay(
                    page: page,
                    rows: rows,
                    scale: scale,
                    bounds: bounds,
                    visibleListFrame: visibleListFrame,
                    session: session
                )
            }
        }
        .frame(width: width, height: height)
        .miniPaperElevation(cornerRadius: WorkspaceTokens.microRadius)
        .onGeometryChange(for: CGRect.self, of: { $0.frame(in: .global) }) { bounds = $0 }
        .onChange(of: session.released) { _, released in
            guard let released, let slot = Self.hit(released.point, page: page, rows: rows, scale: scale, bounds: bounds, visibleListFrame: visibleListFrame),
                  session.acceptRelease(released.id) else { return }
            drop(released.photo, page, slot)
        }
        .frame(width: 76, height: 76)
        .accessibilityHidden(true)
    }

    static func hit(
        _ point: CGPoint,
        page: CollagePage,
        rows: [PageLayout.Placement],
        scale: CGFloat,
        bounds: CGRect,
        visibleListFrame: CGRect
    ) -> UUID? {
        guard bounds.intersection(visibleListFrame).contains(point), scale > 0 else { return nil }
        let local = CGPoint(x: (point.x - bounds.minX) / scale, y: (point.y - bounds.minY) / scale)
        if page.template == .free {
            return rows.reversed().first { ($0.image ?? $0.guide).contains(local) }?.id
        }
        return rows.reversed().first { $0.slot.contains(local) }?.id
    }
}

private struct StagedDropTargetOverlay: View {
    let page: CollagePage
    let rows: [PageLayout.Placement]
    let scale: CGFloat
    let bounds: CGRect
    let visibleListFrame: CGRect
    let session: PhotoDragSession

    var body: some View {
        let targeted = session.active.flatMap {
            StagedThumbnail.hit($0.point, page: page, rows: rows, scale: scale, bounds: bounds, visibleListFrame: visibleListFrame)
        }
        if let targeted, let row = rows.first(where: { $0.id == targeted }) {
            let highlight = row.image ?? row.guide
            Rectangle()
                .strokeBorder(Color.accentColor, lineWidth: 2)
                .frame(width: highlight.width * scale, height: highlight.height * scale)
                .offset(x: highlight.minX * scale, y: highlight.minY * scale)
                .allowsHitTesting(false)
        }
    }
}
