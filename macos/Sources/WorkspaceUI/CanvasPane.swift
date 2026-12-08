import SwiftUI

struct CanvasPane: View {
    let page: CollagePage
    let snapshot: CompositionSnapshot
    let assets: [URL: PhotoAsset]
    let images: PreviewImages
    let dragSession: PhotoDragSession
    let selectedSlots: Set<UUID>
    var keptSlot: UUID? = nil
    let select: (UUID) -> Void
    let place: (UUID) -> Void
    let drop: @MainActor (PhotoDrag, UUID) -> Void
    let remove: (UUID) -> Void
    let removeSelected: () -> Void
    let nudgeSelected: (CGFloat, CGFloat) -> Void
    let clear: () -> Void
    let move: (UUID, FreePhotoFrame) -> Void
    let freeDrop: (PhotoDrag, CGPoint) -> Void
    let pickingColor: Bool
    let sample: (PhotoAsset, CGPoint) -> Void

    private struct ActiveResize {
        let slot: UUID
        let rect: CGRect
        let verticalGuide: CGFloat?
        let horizontalGuide: CGFloat?
    }

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @FocusState private var canvasFocused: Bool
    @State private var canvasFrame = CGRect.null
    @State private var activeResize: ActiveResize?
    @State private var resizeOrigin: CGRect?
    @State private var pinchOrigin: (slot: UUID, rect: CGRect)?

    var body: some View {
        GeometryReader { proxy in
            let canvas = snapshot.canvas
            let canvasBounds = CGRect(x: 0, y: 0, width: canvas.width, height: canvas.height)
            let scale = max(0, min(
                (proxy.size.width - WorkspaceTokens.canvasInset * 2) / CGFloat(canvas.width),
                (proxy.size.height - WorkspaceTokens.canvasInset * 2) / CGFloat(canvas.height)
            ))
            let placements = page.placements(in: snapshot, assets: assets)
            let isDragging = dragSession.activePhoto != nil
            let motion = (isDragging && activeResize == nil) ? dragSession.active.flatMap { movement($0, placements: placements, scale: scale) } : nil
            let pageBackground = snapshot.background(for: page)
            let isLightCanvas = WorkspaceTokens.isLightSurface(
                red: pageBackground.red, green: pageBackground.green, blue: pageBackground.blue
            )
            let resizableSelection: (slot: UUID, imageRect: CGRect)? = {
                guard page.template == .free, !pickingColor, motion == nil, selectedSlots.count == 1,
                      let selectedID = selectedSlots.first,
                      let placement = placements.first(where: { $0.id == selectedID }),
                      let baseRect = placement.image else { return nil }
                let rect = activeResize?.slot == selectedID ? (activeResize?.rect ?? baseRect) : baseRect
                return (selectedID, rect)
            }()
            let activeVerticalGuide = motion?.snap.vertical ?? activeResize?.verticalGuide
            let activeHorizontalGuide = motion?.snap.horizontal ?? activeResize?.horizontalGuide

            ZStack(alignment: .topLeading) {
                CanvasBackgroundView(
                    color: pageBackground,
                    backdrop: snapshot.backdrop(for: page),
                    canvasSize: canvas,
                    lightFrames: snapshot.backdrop(for: page)?.lightFrames(page: page, placements: placements) ?? [],
                    material: snapshot.material,
                    strength: snapshot.textureStrength,
                    canvasScale: scale
                )
                let targeted = (isDragging && motion == nil && activeResize == nil)
                    ? dragSession.active.flatMap { slot(at: $0.point, placements: placements, scale: scale) }
                    : nil
                ForEach(Array(placements.enumerated()), id: \.element.id) { index, placement in
                    let asset = page.slots[index].assetID.flatMap { assets[$0] }
                    let resizingThis = activeResize?.slot == placement.id ? activeResize?.rect : nil
                    let slotFrame = resizingThis ?? placement.slot
                    let imageFrame = resizingThis ?? placement.image
                    CanvasSlot(
                        asset: asset, hasReference: page.slots[index].assetID != nil,
                        images: images,
                        rect: imageFrame.map {
                            transform($0.offsetBy(dx: -slotFrame.minX, dy: -slotFrame.minY), scale: scale)
                        },
                        guide: transform(placement.guide.offsetBy(
                            dx: -slotFrame.minX, dy: -slotFrame.minY
                        ), scale: scale),
                        size: transform(slotFrame, scale: scale).size,
                        title: "照片 \(index + 1)",
                        selected: selectedSlots.contains(placement.id),
                        pinned: keptSlot == placement.id,
                        isLightCanvas: isLightCanvas,
                        tightSelectionFrame: page.template == .free,
                        drag: asset.map { PhotoDrag(asset: $0.id, origin: .slot(page: page.id, slot: placement.id),
                                                    showsFloatingPreview: page.template != .free) },
                        dragSession: dragSession,
                        select: {
                            canvasFocused = true
                            select(placement.id)
                        },
                        place: { place(placement.id) },
                        remove: { remove(placement.id) },
                        clear: clear,
                        canClear: canClear,
                        targeted: targeted == placement.id
                    )
                    .offset(
                        x: (motion?.slot == placement.id ? motion?.snap.frame.minX ?? slotFrame.minX : slotFrame.minX) * scale,
                        y: (motion?.slot == placement.id ? motion?.snap.frame.minY ?? slotFrame.minY : slotFrame.minY) * scale
                    )
                }

                if let target = resizableSelection, scale > 0 {
                    let siblings = placements.filter { $0.id != target.slot }.compactMap(\.image)
                    resizeHandles(
                        slot: target.slot,
                        rect: target.imageRect,
                        siblings: siblings,
                        scale: scale,
                        canvas: canvas,
                        bounds: canvasBounds
                    )
                    .zIndex(2.5)
                }

                if activeVerticalGuide != nil || activeHorizontalGuide != nil {
                    AlignmentGuides(
                        vertical: activeVerticalGuide.map { $0 * scale },
                        horizontal: activeHorizontalGuide.map { $0 * scale }
                    )
                    .zIndex(2)
                    .transition(.opacity)
                }
                if pickingColor {
                    Rectangle().fill(.clear).contentShape(Rectangle())
                        .pointerStyle(.rectSelection)
                        .gesture(SpatialTapGesture().onEnded {
                            pick(at: $0.location, placements: placements, scale: scale)
                        })
                        .zIndex(3)
                }
            }
            .frame(width: CGFloat(canvas.width) * scale, height: CGFloat(canvas.height) * scale)
            .contentShape(Rectangle())
            .simultaneousGesture(
                MagnifyGesture()
                    .onChanged { value in
                        guard page.template == .free, !pickingColor, selectedSlots.count == 1,
                              let selectedID = selectedSlots.first else { return }
                        let base: CGRect
                        if let existing = pinchOrigin, existing.slot == selectedID {
                            base = existing.rect
                        } else if let current = placements.first(where: { $0.id == selectedID })?.image {
                            pinchOrigin = (selectedID, current)
                            base = current
                        } else {
                            return
                        }
                        let scaled = FreePhotoResize.scaleCentered(photo: base, by: value.magnification, in: canvasBounds)
                        WorkspaceMotion.withoutAnimation {
                            activeResize = ActiveResize(slot: selectedID, rect: scaled, verticalGuide: nil, horizontalGuide: nil)
                        }
                    }
                    .onEnded { value in
                        defer {
                            pinchOrigin = nil
                            activeResize = nil
                        }
                        guard let origin = pinchOrigin else { return }
                        let finalRect = FreePhotoResize.scaleCentered(photo: origin.rect, by: value.magnification, in: canvasBounds)
                        move(origin.slot, FreePhotoFrame(rect: finalRect, canvas: canvas))
                    }
            )
            .onGeometryChange(for: CGRect.self, of: { $0.frame(in: .global) }) {
                canvasFrame = $0
            }
            .onChange(of: page.id) {
                activeResize = nil
                resizeOrigin = nil
                pinchOrigin = nil
            }
            .onChange(of: dragSession.released) { _, released in
                guard let released, activeResize == nil, canvasFrame.contains(released.point) else { return }
                if let motion = movement(released, placements: placements, scale: scale),
                   dragSession.acceptRelease(released.id) {
                    move(motion.slot, FreePhotoFrame(rect: motion.snap.frame, canvas: canvas))
                } else if let hit = slot(at: released.point, placements: placements, scale: scale),
                          dragSession.acceptRelease(released.id) {
                    drop(released.photo, hit)
                } else if page.template == .free, released.photo.origin == .library,
                          scale > 0, dragSession.acceptRelease(released.id) {
                    freeDrop(released.photo, CGPoint(x: (released.point.x - canvasFrame.minX) / canvasFrame.width,
                                                      y: (released.point.y - canvasFrame.minY) / canvasFrame.height))
                }
            }
            .contextMenu { Button("清空画布", role: .destructive, action: clear).disabled(!canClear) }
            .paperElevation()
            .animation(
                (motion == nil && activeResize == nil) ? WorkspaceMotion.interactive(reduceMotion: reduceMotion) : nil,
                value: CanvasTransitionKey(canvas: canvas, template: page.template, slotCount: page.slots.count)
            )
            .animation(WorkspaceMotion.gentle(reduceMotion: reduceMotion), value: activeVerticalGuide != nil || activeHorizontalGuide != nil)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .background(WorkspaceTokens.desk)
        .focusable()
        .focusEffectDisabled()
        .focused($canvasFocused)
        .onKeyPress(keys: [.delete, .deleteForward]) { _ in
            guard !selectedSlots.isEmpty else { return .ignored }
            removeSelected()
            return .handled
        }
        .onKeyPress(keys: [.upArrow, .downArrow, .leftArrow, .rightArrow]) { press in
            guard page.template == .free, !selectedSlots.isEmpty else { return .ignored }
            let step: CGFloat = press.modifiers.contains(.shift) ? 10 : 1
            switch press.key {
            case .upArrow: nudgeSelected(0, -step)
            case .downArrow: nudgeSelected(0, step)
            case .leftArrow: nudgeSelected(-step, 0)
            case .rightArrow: nudgeSelected(step, 0)
            default: return .ignored
            }
            return .handled
        }
        .accessibilityIdentifier("canvas")
    }

    @ViewBuilder
    private func resizeHandles(
        slot: UUID,
        rect: CGRect,
        siblings: [CGRect],
        scale: CGFloat,
        canvas: PixelSize,
        bounds: CGRect
    ) -> some View {
        let tolerance = 6 / scale
        ForEach(FreePhotoResize.Corner.allCases, id: \.self) { corner in
            let point = cornerPoint(corner, of: rect, scale: scale)
            ZStack {
                Color.clear
                Circle()
                    .fill(Color.white)
                    .frame(width: 9, height: 9)
                    .overlay(Circle().strokeBorder(Color.accentColor, lineWidth: 1.5))
                    .shadow(color: .black.opacity(0.22), radius: 2, y: 1)
            }
            .frame(width: 20, height: 20)
            .contentShape(Rectangle())
            .pointerStyle(.frameResize(position: resizePosition(for: corner)))
            .position(x: point.x, y: point.y)
            .highPriorityGesture(
                DragGesture(minimumDistance: 1, coordinateSpace: .global)
                    .onChanged { value in
                        let start = resizeOrigin ?? rect
                        if resizeOrigin == nil { resizeOrigin = start }
                        let delta = CGSize(
                            width: value.translation.width / scale,
                            height: value.translation.height / scale
                        )
                        let snapped = FreePhotoResize.resizeWithSnap(
                            photo: start,
                            corner: corner,
                            delta: delta,
                            in: bounds,
                            near: siblings,
                            tolerance: tolerance
                        )
                        WorkspaceMotion.withoutAnimation {
                            activeResize = ActiveResize(
                                slot: slot,
                                rect: snapped.frame,
                                verticalGuide: snapped.vertical,
                                horizontalGuide: snapped.horizontal
                            )
                        }
                    }
                    .onEnded { value in
                        let start = resizeOrigin ?? rect
                        let delta = CGSize(
                            width: value.translation.width / scale,
                            height: value.translation.height / scale
                        )
                        let finalRect = FreePhotoResize.resizeWithSnap(
                            photo: start,
                            corner: corner,
                            delta: delta,
                            in: bounds,
                            near: siblings,
                            tolerance: tolerance
                        ).frame
                        resizeOrigin = nil
                        activeResize = nil
                        move(slot, FreePhotoFrame(rect: finalRect, canvas: canvas))
                    }
            )
            .accessibilityLabel("缩放照片控制点")
        }
    }

    private func cornerPoint(_ corner: FreePhotoResize.Corner, of rect: CGRect, scale: CGFloat) -> CGPoint {
        switch corner {
        case .topLeading: CGPoint(x: rect.minX * scale, y: rect.minY * scale)
        case .topTrailing: CGPoint(x: rect.maxX * scale, y: rect.minY * scale)
        case .bottomLeading: CGPoint(x: rect.minX * scale, y: rect.maxY * scale)
        case .bottomTrailing: CGPoint(x: rect.maxX * scale, y: rect.maxY * scale)
        }
    }

    private func resizePosition(for corner: FreePhotoResize.Corner) -> FrameResizePosition {
        switch corner {
        case .topLeading: .topLeading
        case .topTrailing: .topTrailing
        case .bottomLeading: .bottomLeading
        case .bottomTrailing: .bottomTrailing
        }
    }

    private struct CanvasTransitionKey: Equatable {
        let canvas: PixelSize
        let template: PageTemplate
        let slotCount: Int
    }

    private var canClear: Bool { page.slots.contains { $0.assetID != nil } }

    private func slot(at point: CGPoint, placements: [PageLayout.Placement], scale: CGFloat) -> UUID? {
        guard canvasFrame.contains(point), scale > 0 else { return nil }
        let local = CGPoint(x: (point.x - canvasFrame.minX) / scale, y: (point.y - canvasFrame.minY) / scale)
        if page.template == .free {
            return placements.reversed().first { ($0.image ?? $0.guide).contains(local) }?.id
        }
        return placements.reversed().first { $0.slot.contains(local) }?.id
    }

    private func pick(at point: CGPoint, placements: [PageLayout.Placement], scale: CGFloat) {
        guard scale > 0 else { return }
        let local = CGPoint(x: point.x / scale, y: point.y / scale)
        for placement in placements.reversed() {
            guard let image = placement.image, image.contains(local),
                  let assetID = page.slots.first(where: { $0.id == placement.id })?.assetID,
                  let asset = assets[assetID] else { continue }
            sample(asset, CGPoint(x: (local.x - image.minX) / image.width, y: (local.y - image.minY) / image.height))
            return
        }
    }

    private func movement(
        _ drag: PhotoDragSession.Sample, placements: [PageLayout.Placement], scale: CGFloat
    ) -> (slot: UUID, snap: SnapGuides.Result)? {
        guard page.template == .free, !pickingColor, scale > 0,
              canvasFrame.contains(drag.startPoint),
              case .slot(let pageID, let slot) = drag.photo.origin, pageID == page.id,
              let source = placements.first(where: { $0.id == slot }), let photo = source.image else { return nil }
        let delta = CGSize(width: (drag.point.x - drag.startPoint.x) / scale,
                           height: (drag.point.y - drag.startPoint.y) / scale)
        let bounds = CGRect(x: 0, y: 0, width: snapshot.canvas.width, height: snapshot.canvas.height)
        let others = placements.filter { $0.id != slot }.compactMap(\.image)
        return (slot, SnapGuides.move(frame: source.slot, photo: photo, by: delta,
                                     in: bounds, near: others, tolerance: 6 / scale))
    }

    private func transform(_ rect: CGRect, scale: CGFloat) -> CGRect {
        CGRect(x: rect.minX * scale, y: rect.minY * scale, width: rect.width * scale, height: rect.height * scale)
    }
}
