import SwiftUI

/// Shared selectable tile primitive for high-frequency Inspector choices (presets, layouts, textures).
struct SelectableTile<Content: View>: View {
    let selected: Bool
    var disabled: Bool = false
    let action: () -> Void
    @ViewBuilder let content: () -> Content

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var hovering = false

    var body: some View {
        Button(action: action) {
            content()
                .frame(maxWidth: .infinity)
                .background {
                    RoundedRectangle(cornerRadius: WorkspaceTokens.thumbRadius, style: .continuous)
                        .fill(backgroundColor)
                }
                .overlay {
                    RoundedRectangle(cornerRadius: WorkspaceTokens.thumbRadius, style: .continuous)
                        .strokeBorder(borderColor, lineWidth: selected ? 1.5 : 0.5)
                        .allowsHitTesting(false)
                }
                .contentShape(RoundedRectangle(cornerRadius: WorkspaceTokens.thumbRadius, style: .continuous))
        }
        .buttonStyle(.plain)
        .disabled(disabled)
        .opacity(disabled ? 0.42 : 1)
        .onHover { hovering = $0 }
        .animation(WorkspaceMotion.snappy(reduceMotion: reduceMotion), value: selected)
        .animation(WorkspaceMotion.snappy(reduceMotion: reduceMotion), value: hovering)
    }

    private var backgroundColor: Color {
        if selected {
            return Color.accentColor.opacity(colorScheme == .dark ? 0.24 : 0.14)
        }
        if hovering && !disabled {
            return Color.primary.opacity(colorScheme == .dark ? 0.09 : 0.065)
        }
        return Color.primary.opacity(colorScheme == .dark ? 0.05 : 0.032)
    }

    private var borderColor: Color {
        if selected { return Color.accentColor.opacity(0.75) }
        return Color.primary.opacity(hovering && !disabled ? 0.20 : 0.09)
    }
}
