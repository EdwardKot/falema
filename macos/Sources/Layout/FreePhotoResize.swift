import CoreGraphics
import Foundation

/// Pure aspect-preserving resize & nudge geometry for free-layout photos.
enum FreePhotoResize {
    enum Corner: CaseIterable, Hashable, Sendable {
        case topLeading
        case topTrailing
        case bottomLeading
        case bottomTrailing
    }

    struct SnapResult: Equatable, Sendable {
        let frame: CGRect
        let vertical: CGFloat?
        let horizontal: CGFloat?
    }

    /// Resizes a photo proportionally by dragging one corner while anchoring the opposite corner.
    /// Guarantees full uncropped aspect ratio and stays strictly within `bounds`.
    static func resize(
        photo: CGRect,
        corner: Corner,
        delta: CGSize,
        in bounds: CGRect,
        minSide: CGFloat = 48
    ) -> CGRect {
        resizeWithSnap(photo: photo, corner: corner, delta: delta, in: bounds, near: [], tolerance: 0, minSide: minSide).frame
    }

    /// Aspect-preserving corner resize with edge/center snap guides against `bounds` and sibling `others`.
    static func resizeWithSnap(
        photo: CGRect,
        corner: Corner,
        delta: CGSize,
        in bounds: CGRect,
        near others: [CGRect],
        tolerance: CGFloat,
        minSide: CGFloat = 48
    ) -> SnapResult {
        guard photo.width > 0, photo.height > 0, bounds.width > 0, bounds.height > 0 else {
            return SnapResult(frame: photo, vertical: nil, horizontal: nil)
        }

        let anchorX: CGFloat
        let anchorY: CGFloat
        let draggedX: CGFloat
        let draggedY: CGFloat
        let growsRight: Bool
        let growsDown: Bool

        switch corner {
        case .topLeading:
            anchorX = photo.maxX; anchorY = photo.maxY
            draggedX = photo.minX + delta.width; draggedY = photo.minY + delta.height
            growsRight = false; growsDown = false
        case .topTrailing:
            anchorX = photo.minX; anchorY = photo.maxY
            draggedX = photo.maxX + delta.width; draggedY = photo.minY + delta.height
            growsRight = true; growsDown = false
        case .bottomLeading:
            anchorX = photo.maxX; anchorY = photo.minY
            draggedX = photo.minX + delta.width; draggedY = photo.maxY + delta.height
            growsRight = false; growsDown = true
        case .bottomTrailing:
            anchorX = photo.minX; anchorY = photo.minY
            draggedX = photo.maxX + delta.width; draggedY = photo.maxY + delta.height
            growsRight = true; growsDown = true
        }

        let dx = growsRight ? (draggedX - anchorX) : (anchorX - draggedX)
        let dy = growsDown ? (draggedY - anchorY) : (anchorY - draggedY)
        let denom = photo.width * photo.width + photo.height * photo.height
        let projectedScale = (dx * photo.width + dy * photo.height) / denom

        let maxWidth = max(1, growsRight ? (bounds.maxX - anchorX) : (anchorX - bounds.minX))
        let maxHeight = max(1, growsDown ? (bounds.maxY - anchorY) : (anchorY - bounds.minY))
        let maxScale = min(maxWidth / photo.width, maxHeight / photo.height)
        let minScale = min(maxScale, max(minSide / photo.width, minSide / photo.height))
        var chosenScale = min(maxScale, max(minScale, projectedScale))

        var snappedVertical: CGFloat?
        var snappedHorizontal: CGFloat?

        if tolerance > 0 {
            let targets = [bounds] + others
            let verticalTargets = targets.flatMap { [$0.minX, $0.midX, $0.maxX] }
            let horizontalTargets = targets.flatMap { [$0.minY, $0.midY, $0.maxY] }

            let baseMovingX = growsRight ? (anchorX + photo.width * chosenScale) : (anchorX - photo.width * chosenScale)
            let baseMovingY = growsDown ? (anchorY + photo.height * chosenScale) : (anchorY - photo.height * chosenScale)

            var bestError = tolerance
            var candidateScale: CGFloat?

            for targetX in verticalTargets {
                let error = abs(targetX - baseMovingX)
                guard error < bestError else { continue }
                let spanX = growsRight ? (targetX - anchorX) : (anchorX - targetX)
                let scale = spanX / photo.width
                if scale >= minScale && scale <= maxScale {
                    bestError = error
                    candidateScale = scale
                }
            }

            for targetY in horizontalTargets {
                let error = abs(targetY - baseMovingY)
                guard error < bestError else { continue }
                let spanY = growsDown ? (targetY - anchorY) : (anchorY - targetY)
                let scale = spanY / photo.height
                if scale >= minScale && scale <= maxScale {
                    bestError = error
                    candidateScale = scale
                }
            }

            if let candidateScale {
                chosenScale = candidateScale
                let finalX = growsRight ? (anchorX + photo.width * chosenScale) : (anchorX - photo.width * chosenScale)
                let finalY = growsDown ? (anchorY + photo.height * chosenScale) : (anchorY - photo.height * chosenScale)
                let matchEpsilon: CGFloat = 0.5
                snappedVertical = verticalTargets.min(by: { abs($0 - finalX) < abs($1 - finalX) })
                    .flatMap { abs($0 - finalX) <= matchEpsilon ? $0 : nil }
                snappedHorizontal = horizontalTargets.min(by: { abs($0 - finalY) < abs($1 - finalY) })
                    .flatMap { abs($0 - finalY) <= matchEpsilon ? $0 : nil }
            }
        }

        let newWidth = photo.width * chosenScale
        let newHeight = photo.height * chosenScale
        let originX = growsRight ? anchorX : (anchorX - newWidth)
        let originY = growsDown ? anchorY : (anchorY - newHeight)
        return SnapResult(
            frame: CGRect(x: originX, y: originY, width: newWidth, height: newHeight),
            vertical: snappedVertical,
            horizontal: snappedHorizontal
        )
    }

    /// Scales a photo proportionally around its center (used for trackpad pinch and step zoom).
    static func scaleCentered(
        photo: CGRect,
        by factor: CGFloat,
        in bounds: CGRect,
        minSide: CGFloat = 48
    ) -> CGRect {
        guard photo.width > 0, photo.height > 0, bounds.width > 0, bounds.height > 0, factor.isFinite else { return photo }

        let maxScale = min(bounds.width / photo.width, bounds.height / photo.height)
        let minScale = min(maxScale, max(minSide / photo.width, minSide / photo.height))
        let clampedScale = min(maxScale, max(minScale, factor))

        let newWidth = photo.width * clampedScale
        let newHeight = photo.height * clampedScale
        let originX = min(max(bounds.minX, photo.midX - newWidth / 2), max(bounds.minX, bounds.maxX - newWidth))
        let originY = min(max(bounds.minY, photo.midY - newHeight / 2), max(bounds.minY, bounds.maxY - newHeight))
        return CGRect(x: originX, y: originY, width: newWidth, height: newHeight)
    }

    /// Nudges a photo frame by `(dx, dy)` canvas pixels while keeping it strictly inside `bounds`.
    static func nudge(photo: CGRect, by delta: CGSize, in bounds: CGRect) -> CGRect {
        guard photo.width > 0, photo.height > 0, bounds.width > 0, bounds.height > 0 else { return photo }
        let clampedX = min(max(bounds.minX, photo.minX + delta.width), max(bounds.minX, bounds.maxX - photo.width))
        let clampedY = min(max(bounds.minY, photo.minY + delta.height), max(bounds.minY, bounds.maxY - photo.height))
        return CGRect(x: clampedX, y: clampedY, width: photo.width, height: photo.height)
    }
}
