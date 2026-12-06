import SwiftUI

/// 1pt hairline divider with 9pt hit area, boundary-aware native resize pointer,
/// 80ms hover grip pill, zero-lag 120Hz dragging, and double-click reset.
struct PaneDivider: View {
    nonisolated static let thickness: CGFloat = 1
    nonisolated static let hitThickness: CGFloat = 9

    let axis: Axis
    let label: String
    let size: CGFloat
    let bounds: ClosedRange<CGFloat>
    let direction: CGFloat
    var defaultSize: CGFloat? = nil
    let resize: (CGFloat) -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var initialSize: CGFloat?
    @State private var showsGrip = false
    @State private var hoverTask: Task<Void, Never>?
    @GestureState private var isResizing = false

    var body: some View {
        Rectangle()
            .fill(isResizing ? Color.accentColor : Color(nsColor: .separatorColor))
            .frame(
                width: axis == .horizontal ? Self.thickness : nil,
                height: axis == .vertical ? Self.thickness : nil
            )
            .overlay {
                ZStack {
                    Color.clear
                    if showsGrip || isResizing {
                        Capsule()
                            .fill(isResizing ? Color.accentColor : Color.secondary.opacity(0.55))
                            .frame(
                                width: axis == .horizontal ? 2.5 : 28,
                                height: axis == .horizontal ? 28 : 2.5
                            )
                            .transition(.opacity)
                    }
                }
                .frame(
                    width: axis == .horizontal ? Self.hitThickness : nil,
                    height: axis == .vertical ? Self.hitThickness : nil
                )
                .contentShape(Rectangle())
                .pointerStyle(resizePointerStyle)
                .onHover(perform: handleHover)
                .onTapGesture(count: 2) {
                    guard let defaultSize else { return }
                    let clamped = min(bounds.upperBound, max(bounds.lowerBound, defaultSize))
                    withAnimation(WorkspaceMotion.snappy(reduceMotion: reduceMotion)) {
                        resize(clamped)
                    }
                }
                .gesture(
                    DragGesture(minimumDistance: 1, coordinateSpace: .global)
                        .updating($isResizing) { _, active, _ in active = true }
                        .onChanged { value in
                            let start = initialSize ?? size
                            initialSize = start
                            let offset = axis == .horizontal ? value.translation.width : value.translation.height
                            WorkspaceMotion.withoutAnimation {
                                adjust(start + offset * direction)
                            }
                        }
                        .onEnded { _ in initialSize = nil }
                )
            }
            .zIndex(4)
            .animation(WorkspaceMotion.snappy(reduceMotion: reduceMotion), value: showsGrip)
            .animation(WorkspaceMotion.snappy(reduceMotion: reduceMotion), value: isResizing)
            .onChange(of: isResizing) {
                if !isResizing { initialSize = nil }
            }
            .onDisappear { hoverTask?.cancel() }
            .accessibilityLabel(label)
            .accessibilityValue("\(Int(size)) 点")
            .accessibilityAdjustableAction { change in
                switch change {
                case .increment: adjust(size + 16)
                case .decrement: adjust(size - 16)
                @unknown default: break
                }
            }
    }

    private var resizePointerStyle: PointerStyle {
        let atLower = size <= bounds.lowerBound + 0.5
        let atUpper = size >= bounds.upperBound - 0.5
        if axis == .horizontal {
            if atLower && !atUpper {
                return .columnResize(directions: direction > 0 ? .trailing : .leading)
            }
            if atUpper && !atLower {
                return .columnResize(directions: direction > 0 ? .leading : .trailing)
            }
            return .columnResize
        } else {
            if atLower && !atUpper {
                return .rowResize(directions: direction > 0 ? .down : .up)
            }
            if atUpper && !atLower {
                return .rowResize(directions: direction > 0 ? .up : .down)
            }
            return .rowResize
        }
    }

    private func handleHover(_ hovering: Bool) {
        hoverTask?.cancel()
        hoverTask = nil
        if hovering {
            hoverTask = Task {
                try? await Task.sleep(for: .milliseconds(80))
                guard !Task.isCancelled else { return }
                showsGrip = true
            }
        } else {
            showsGrip = false
        }
    }

    private func adjust(_ value: CGFloat) {
        resize(min(bounds.upperBound, max(bounds.lowerBound, value)))
    }
}
