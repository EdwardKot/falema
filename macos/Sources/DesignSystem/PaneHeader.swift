import SwiftUI

struct PaneHeader<Trailing: View>: View {
    let title: String
    var countText: String? = nil
    var countIdentifier: String? = nil
    @ViewBuilder let trailing: () -> Trailing

    var body: some View {
        HStack(spacing: WorkspaceTokens.gap) {
            Text(title)
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(.primary)
            if let countText {
                Text(countText)
                    .font(.caption)
                    .monospacedDigit()
                    .foregroundStyle(.secondary)
                    .accessibilityIdentifier(countIdentifier ?? "")
            }
            Spacer(minLength: WorkspaceTokens.unit)
            trailing()
        }
        .padding(.horizontal, WorkspaceTokens.sectionGap)
        .padding(.vertical, WorkspaceTokens.gap + 2)
    }
}

/// Clean Apple-native flat inspector section separated by hairlines (no nested gray card clutter).
struct InspectorSection<Accessory: View, Content: View>: View {
    let title: String
    @ViewBuilder let accessory: () -> Accessory
    @ViewBuilder let content: () -> Content

    var body: some View {
        VStack(alignment: .leading, spacing: WorkspaceTokens.unit + 2) {
            HStack(alignment: .center, spacing: WorkspaceTokens.gap) {
                Text(title)
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.secondary)
                Spacer(minLength: 0)
                accessory()
            }
            VStack(alignment: .leading, spacing: WorkspaceTokens.unit + 2) {
                content()
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.horizontal, WorkspaceTokens.sectionGap + 2)
        .padding(.vertical, WorkspaceTokens.gap + 1)
    }
}

extension InspectorSection where Accessory == EmptyView {
    init(title: String, @ViewBuilder content: @escaping () -> Content) {
        self.init(title: title, accessory: { EmptyView() }, content: content)
    }
}

struct InspectorDivider: View {
    var body: some View {
        Rectangle()
            .fill(Color(nsColor: .separatorColor).opacity(0.65))
            .frame(height: 0.5)
            .padding(.horizontal, WorkspaceTokens.sectionGap + 2)
    }
}
