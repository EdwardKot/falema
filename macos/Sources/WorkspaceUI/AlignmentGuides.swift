import SwiftUI

struct AlignmentGuides: View {
    let vertical: CGFloat?
    let horizontal: CGFloat?

    var body: some View {
        GeometryReader { proxy in
            Path { path in
                if let vertical {
                    path.move(to: CGPoint(x: vertical, y: 0))
                    path.addLine(to: CGPoint(x: vertical, y: proxy.size.height))
                }
                if let horizontal {
                    path.move(to: CGPoint(x: 0, y: horizontal))
                    path.addLine(to: CGPoint(x: proxy.size.width, y: horizontal))
                }
            }
            .stroke(Color.accentColor, style: StrokeStyle(lineWidth: 1, dash: [4, 3]))
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}
