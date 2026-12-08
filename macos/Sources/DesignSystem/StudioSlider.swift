import SwiftUI

/// Sleek single-track studio slider without macOS NSSlider tick-mark artifacts.
/// Supports click-to-jump, 120Hz continuous drag, undo-coalescing lifecycle callbacks,
/// and VoiceOver adjustable actions.
struct StudioSlider: View {
    @Binding var value: Double
    let bounds: ClosedRange<Double>
    var step: Double? = nil
    let label: String
    var valueText: String? = nil
    var onEditingChanged: (Bool) -> Void = { _ in }

    @Environment(\.colorScheme) private var colorScheme
    @State private var isDragging = false
    @State private var isHovering = false

    private let trackHeight: CGFloat = 4
    private let thumbDiameter: CGFloat = 13

    var body: some View {
        let span = max(0.0001, bounds.upperBound - bounds.lowerBound)
        let fraction = min(1, max(0, (value - bounds.lowerBound) / span))
        let isDark = colorScheme == .dark

        GeometryReader { proxy in
            let width = max(thumbDiameter, proxy.size.width)
            let travel = max(1, width - thumbDiameter)
            let thumbCenterX = thumbDiameter / 2 + travel * CGFloat(fraction)

            ZStack(alignment: .leading) {
                Capsule()
                    .fill(isDark ? Color.white.opacity(0.16) : Color.black.opacity(0.11))
                    .frame(height: trackHeight)

                Capsule()
                    .fill(Color.accentColor)
                    .frame(width: max(trackHeight, thumbCenterX), height: trackHeight)

                Circle()
                    .fill(Color.white)
                    .frame(width: thumbDiameter, height: thumbDiameter)
                    .overlay {
                        Circle()
                            .strokeBorder(
                                (isDragging || isHovering)
                                    ? Color.accentColor
                                    : Color.accentColor.opacity(0.85),
                                lineWidth: isDragging ? 2.0 : 1.5
                            )
                    }
                    .shadow(color: Color.black.opacity(isDark ? 0.35 : 0.16), radius: 2, y: 1)
                    .scaleEffect(isDragging ? 1.08 : 1.0)
                    .position(x: thumbCenterX, y: proxy.size.height / 2)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .contentShape(Rectangle())
            .onHover { isHovering = $0 }
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { gesture in
                        if !isDragging {
                            isDragging = true
                            onEditingChanged(true)
                        }
                        let ratio = min(1, max(0, (gesture.location.x - thumbDiameter / 2) / travel))
                        let raw = bounds.lowerBound + Double(ratio) * (bounds.upperBound - bounds.lowerBound)
                        let next = quantize(raw)
                        if next != value {
                            WorkspaceMotion.withoutAnimation {
                                value = next
                            }
                        }
                    }
                    .onEnded { _ in
                        if isDragging {
                            isDragging = false
                            onEditingChanged(false)
                        }
                    }
            )
        }
        .frame(height: 20)
        .accessibilityElement()
        .accessibilityLabel(label)
        .accessibilityValue(valueText ?? "\(Int(value.rounded()))")
        .accessibilityAdjustableAction { direction in
            let delta = step ?? max(1, (bounds.upperBound - bounds.lowerBound) / 20)
            onEditingChanged(true)
            switch direction {
            case .increment:
                value = quantize(value + delta)
            case .decrement:
                value = quantize(value - delta)
            @unknown default:
                break
            }
            onEditingChanged(false)
        }
    }

    private func quantize(_ raw: Double) -> Double {
        let clamped = min(bounds.upperBound, max(bounds.lowerBound, raw))
        guard let step, step > 0 else { return clamped }
        let snapped = bounds.lowerBound + ((clamped - bounds.lowerBound) / step).rounded() * step
        return min(bounds.upperBound, max(bounds.lowerBound, snapped))
    }
}
