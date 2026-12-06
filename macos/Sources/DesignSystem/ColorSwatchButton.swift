import SwiftUI

struct ColorSwatchButton: View {
    let title: String
    let color: Color
    let selected: Bool
    let action: () -> Void

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var hovering = false

    var body: some View {
        Button(action: action) {
            ZStack {
                Circle()
                    .fill(color)
                    .frame(width: 20, height: 20)
                    .overlay {
                        Circle()
                            .strokeBorder(
                                (colorScheme == .dark ? Color.white : Color.black).opacity(0.18),
                                lineWidth: 0.5
                            )
                    }
                if selected {
                    Circle()
                        .strokeBorder(Color.accentColor, lineWidth: 2)
                        .frame(width: 26, height: 26)
                } else if hovering {
                    Circle()
                        .strokeBorder(Color.primary.opacity(0.24), lineWidth: 1)
                        .frame(width: 25, height: 25)
                }
            }
            .frame(width: 26, height: 26)
            .contentShape(Circle())
            .scaleEffect(hovering && !selected ? 1.06 : 1.0)
            .animation(WorkspaceMotion.snappy(reduceMotion: reduceMotion), value: hovering)
            .animation(WorkspaceMotion.snappy(reduceMotion: reduceMotion), value: selected)
        }
        .buttonStyle(.plain)
        .onHover { hovering = $0 }
        .help(title)
        .accessibilityLabel(title)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}
