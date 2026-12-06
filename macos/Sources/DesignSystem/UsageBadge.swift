import SwiftUI

struct UsageBadge: View {
    let count: Int
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        Text(count, format: .number)
            .font(.system(.caption2, design: .monospaced, weight: .semibold))
            .contentTransition(.numericText())
            .foregroundStyle(.primary)
            .padding(.horizontal, 5)
            .frame(minWidth: 17, minHeight: 17)
            .background(.regularMaterial, in: .capsule)
            .overlay(Capsule().strokeBorder(.primary.opacity(0.15), lineWidth: 0.5))
            .animation(WorkspaceMotion.snappy(reduceMotion: reduceMotion), value: count)
            .accessibilityHidden(true)
    }
}
