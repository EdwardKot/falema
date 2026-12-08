import SwiftUI

enum WorkspaceTokens {
    static let unit: CGFloat = 4
    static let gap: CGFloat = unit * 2
    static let sectionGap: CGFloat = unit * 3
    static let inset: CGFloat = unit * 4
    static let canvasInset: CGFloat = unit * 5
    static let bottomBarHeight: CGFloat = 44
    static let folderRowHeight: CGFloat = 28

    static let microRadius: CGFloat = unit
    static let thumbRadius: CGFloat = unit * 2
    static let cardRadius: CGFloat = 10

    /// Desk faithfully follows system light/dark appearance without artificial darkening.
    static let desk = Color(nsColor: .underPageBackgroundColor)
    static let panel = Color(nsColor: .windowBackgroundColor)
    static let sidebar = Color(nsColor: .controlBackgroundColor)

    static func relativeLuminance(red: Double, green: Double, blue: Double) -> Double {
        0.299 * red + 0.587 * green + 0.114 * blue
    }

    static func isLightSurface(red: Double, green: Double, blue: Double) -> Bool {
        relativeLuminance(red: red, green: green, blue: blue) >= 0.5
    }
}

private struct PaperElevationModifier: ViewModifier {
    @Environment(\.colorScheme) private var colorScheme

    func body(content: Content) -> some View {
        let isDark = colorScheme == .dark
        content
            // Cast shadows from a solid opaque backing rectangle so CoreAnimation uses
            // a fast rectangular shadowPath instead of offscreen-rasterizing the live photo tree.
            .background {
                Rectangle()
                    .fill(Color(nsColor: .windowBackgroundColor))
                    .shadow(
                        color: Color.black.opacity(isDark ? 0.34 : 0.08),
                        radius: 2,
                        x: 0,
                        y: 1
                    )
                    .shadow(
                        color: Color.black.opacity(isDark ? 0.32 : 0.11),
                        radius: isDark ? 24 : 18,
                        x: 0,
                        y: isDark ? 10 : 8
                    )
            }
            .overlay {
                Rectangle()
                    .strokeBorder(
                        isDark ? Color.white.opacity(0.14) : Color.black.opacity(0.10),
                        lineWidth: 0.5
                    )
                    .allowsHitTesting(false)
            }
    }
}

private struct MiniPaperElevationModifier: ViewModifier {
    let cornerRadius: CGFloat
    @Environment(\.colorScheme) private var colorScheme

    func body(content: Content) -> some View {
        let isDark = colorScheme == .dark
        let shape = RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
        content
            .clipShape(shape)
            .background {
                shape
                    .fill(Color(nsColor: .windowBackgroundColor))
                    .shadow(
                        color: Color.black.opacity(isDark ? 0.32 : 0.10),
                        radius: 3,
                        x: 0,
                        y: 1
                    )
            }
            .overlay {
                shape
                    .strokeBorder(
                        isDark ? Color.white.opacity(0.14) : Color.black.opacity(0.11),
                        lineWidth: 0.5
                    )
                    .allowsHitTesting(false)
            }
    }
}

private struct DragLiftElevationModifier: ViewModifier {
    let cornerRadius: CGFloat
    @Environment(\.colorScheme) private var colorScheme

    func body(content: Content) -> some View {
        let isDark = colorScheme == .dark
        content
            .clipShape(RoundedRectangle(cornerRadius: cornerRadius, style: .continuous))
            .overlay {
                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .strokeBorder(Color.white.opacity(isDark ? 0.38 : 0.85), lineWidth: 1)
                    .allowsHitTesting(false)
            }
            .shadow(color: Color.black.opacity(isDark ? 0.45 : 0.22), radius: 14, x: 0, y: 7)
            .shadow(color: Color.black.opacity(isDark ? 0.30 : 0.10), radius: 2, x: 0, y: 1)
    }
}

private struct HairlineBorderModifier: ViewModifier {
    let cornerRadius: CGFloat
    let highlighted: Bool
    @Environment(\.colorScheme) private var colorScheme

    func body(content: Content) -> some View {
        let isDark = colorScheme == .dark
        let baseOpacity = isDark ? 0.14 : 0.10
        let hoverOpacity = isDark ? 0.34 : 0.26
        content.overlay {
            RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                .strokeBorder(
                    (isDark ? Color.white : Color.black).opacity(highlighted ? hoverOpacity : baseOpacity),
                    lineWidth: highlighted ? 1 : 0.5
                )
                .allowsHitTesting(false)
        }
    }
}

extension View {
    /// Three-tier physical paper elevation for the central canvas.
    func paperElevation() -> some View {
        modifier(PaperElevationModifier())
    }

    /// Subtle paper border and shadow for staged thumbnails and batch review cards.
    func miniPaperElevation(cornerRadius: CGFloat = WorkspaceTokens.microRadius) -> some View {
        modifier(MiniPaperElevationModifier(cornerRadius: cornerRadius))
    }

    /// Elevated floating preview styling for cross-pane photo drags.
    func dragLiftElevation(cornerRadius: CGFloat = WorkspaceTokens.thumbRadius) -> some View {
        modifier(DragLiftElevationModifier(cornerRadius: cornerRadius))
    }

    /// Neutral hairline stroke separating light/dark thumbnails from translucent sidebars.
    func thumbnailHairlineBorder(
        cornerRadius: CGFloat = WorkspaceTokens.thumbRadius,
        highlighted: Bool = false
    ) -> some View {
        modifier(HairlineBorderModifier(cornerRadius: cornerRadius, highlighted: highlighted))
    }

    /// Native macOS 27.2 translucent sidebar background material.
    func sidebarMaterial() -> some View {
        background(.ultraThinMaterial)
    }
}
