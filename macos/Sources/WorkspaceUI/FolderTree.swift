import SwiftUI

struct FolderTree: View {
    let library: AssetLibrary
    let choose: (URL) -> Void
    @State private var collapsed: Set<URL> = []

    var body: some View {
        ScrollView {
            VStack(spacing: 2) {
                ForEach(library.folders, id: \.self) { folder in
                    FolderBranch(
                        folder: folder,
                        depth: 0,
                        library: library,
                        collapsed: $collapsed,
                        choose: choose
                    )
                }
            }
            .padding(.horizontal, WorkspaceTokens.gap)
            .padding(.bottom, WorkspaceTokens.gap)
        }
        .scrollEdgeEffectStyle(.soft, for: .vertical)
    }
}

private struct FolderBranch: View {
    let folder: URL
    let depth: Int
    let library: AssetLibrary
    @Binding var collapsed: Set<URL>
    let choose: (URL) -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var hovering = false

    private var children: [URL] { library.children[folder, default: []] }
    private var expanded: Bool { !collapsed.contains(folder) }
    private var selected: Bool { folder == library.selectedFolder }

    var body: some View {
        VStack(spacing: 2) {
            HStack(spacing: WorkspaceTokens.unit) {
                Group {
                    if children.isEmpty {
                        Color.clear
                    } else {
                        Button {
                            withAnimation(WorkspaceMotion.snappy(reduceMotion: reduceMotion)) {
                                if expanded { collapsed.insert(folder) } else { collapsed.remove(folder) }
                            }
                        } label: {
                            Image(systemName: "chevron.right")
                                .font(.caption2.weight(.semibold))
                                .foregroundStyle(.secondary)
                                .rotationEffect(.degrees(expanded ? 90 : 0))
                                .frame(width: 14, height: WorkspaceTokens.folderRowHeight)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(expanded ? "折叠子文件夹" : "展开子文件夹")
                    }
                }
                .frame(width: 14)

                Button {
                    choose(folder)
                } label: {
                    HStack(spacing: WorkspaceTokens.unit + 2) {
                        Image(systemName: selected ? "folder.fill" : "folder")
                            .font(.callout)
                            .foregroundStyle(selected ? Color.accentColor : .secondary)
                        Text(folder.lastPathComponent)
                            .font(.callout)
                            .foregroundStyle(selected ? Color.primary : Color.primary.opacity(0.88))
                            .lineLimit(1)
                        Spacer(minLength: WorkspaceTokens.gap)
                        Text(library.count(in: folder), format: .number)
                            .font(.caption)
                            .monospacedDigit()
                            .foregroundStyle(.secondary)
                    }
                    .padding(.horizontal, WorkspaceTokens.gap)
                    .frame(height: WorkspaceTokens.folderRowHeight)
                    .background {
                        if selected {
                            RoundedRectangle(cornerRadius: WorkspaceTokens.thumbRadius, style: .continuous)
                                .fill(Color.accentColor.opacity(0.15))
                        } else if hovering {
                            RoundedRectangle(cornerRadius: WorkspaceTokens.thumbRadius, style: .continuous)
                                .fill(Color.primary.opacity(0.055))
                        }
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .onHover { hovering = $0 }
                .help(folder.path)
            }
            .padding(.leading, CGFloat(depth) * WorkspaceTokens.sectionGap)

            if expanded {
                ForEach(children, id: \.self) { child in
                    FolderBranch(
                        folder: child,
                        depth: depth + 1,
                        library: library,
                        collapsed: $collapsed,
                        choose: choose
                    )
                }
            }
        }
    }
}
