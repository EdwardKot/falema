import CoreGraphics

enum SnapGuides {
    struct Result {
        let frame: CGRect
        let vertical: CGFloat?
        let horizontal: CGFloat?
    }

    /// Compensate for preview zoom before comparing the photo edges and centers.
    static func move(
        frame: CGRect, photo: CGRect, by delta: CGSize, in bounds: CGRect,
        near others: [CGRect], tolerance: CGFloat
    ) -> Result {
        let xLimits = (bounds.minX - frame.minX)...max(bounds.minX - frame.minX, bounds.maxX - frame.maxX)
        let yLimits = (bounds.minY - frame.minY)...max(bounds.minY - frame.minY, bounds.maxY - frame.maxY)
        let x = min(xLimits.upperBound, max(xLimits.lowerBound, delta.width))
        let y = min(yLimits.upperBound, max(yLimits.lowerBound, delta.height))
        let targets = [bounds] + others
        let sx = snap([photo.minX, photo.midX, photo.maxX], to: targets.flatMap { [$0.minX, $0.midX, $0.maxX] },
                      offset: x, limits: xLimits, tolerance: tolerance)
        let sy = snap([photo.minY, photo.midY, photo.maxY], to: targets.flatMap { [$0.minY, $0.midY, $0.maxY] },
                      offset: y, limits: yLimits, tolerance: tolerance)
        return Result(frame: frame.offsetBy(dx: sx.0, dy: sy.0), vertical: sx.1, horizontal: sy.1)
    }

    private static func snap(
        _ anchors: [CGFloat], to targets: [CGFloat], offset: CGFloat, limits: ClosedRange<CGFloat>,
        tolerance: CGFloat
    ) -> (CGFloat, CGFloat?) {
        var result: (CGFloat, CGFloat?) = (offset, nil)
        var closest = tolerance
        for anchor in anchors {
            for target in targets {
                let proposed = target - anchor
                let difference = abs(proposed - offset)
                if difference < closest && limits.contains(proposed) {
                    result = (proposed, target)
                    closest = difference
                }
            }
        }
        return result
    }
}
