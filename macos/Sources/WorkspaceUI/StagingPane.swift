import SwiftUI

struct StagingPane: View {
    let batch: RenderBatch
    let export: ExportSession
    let images: PreviewImages
    let selectedPage: UUID
    let choose: (UUID) -> Void
    let render: () -> Void
    let move: (UUID, Int) -> Void
    let remove: (UUID) -> Void
    let clear: () -> Void
    let dragSession: PhotoDragSession
    let drop: (PhotoDrag, CollagePage, UUID) -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var reviewing = false
    @State private var visibleListFrame = CGRect.null

    var body: some View {
        let count = batch.snapshot.stagedPages.count
        VStack(spacing: 0) {
            PaneHeader(title: "待渲染", countText: "\(count) 张", countIdentifier: "stagedCount") {
                Button("批量审阅", systemImage: "square.grid.3x3", action: { reviewing = true })
                    .labelStyle(.iconOnly)
                    .help("按输出顺序审阅全部拼图")
                    .disabled(batch.pages.isEmpty)
                Button("清空", systemImage: "trash", action: clear)
                    .labelStyle(.iconOnly)
                    .help("清空待渲染，可撤销")
                    .accessibilityLabel("清空待渲染")
                    .accessibilityIdentifier("clearStaging")
                    .disabled(batch.pages.isEmpty)
            }
            .buttonStyle(.borderless)

            if batch.snapshot.stagedPages.isEmpty {
                VStack {
                    Spacer(minLength: 2)
                    Text("完成拼图后，可加入待渲染。")
                        .foregroundStyle(.secondary)
                        .font(.caption)
                    Spacer(minLength: 2)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                ScrollView {
                    LazyVStack(spacing: WorkspaceTokens.gap) {
                        ForEach(batch.pages, id: \.page.id) { item in
                            StagedPageCard(
                                item: item,
                                totalCount: count,
                                batch: batch,
                                images: images,
                                isSelected: selectedPage == item.page.id,
                                dragSession: dragSession,
                                visibleListFrame: visibleListFrame,
                                choose: { choose(item.page.id) },
                                moveUp: { move(item.page.id, -1) },
                                moveDown: { move(item.page.id, 1) },
                                remove: { remove(item.page.id) },
                                drop: drop
                            )
                        }
                    }
                    .padding(.horizontal, WorkspaceTokens.sectionGap)
                    .padding(.bottom, WorkspaceTokens.gap)
                    .animation(
                        WorkspaceMotion.interactive(reduceMotion: reduceMotion),
                        value: batch.pages.map(\.page.id)
                    )
                }
                .scrollEdgeEffectStyle(.soft, for: .vertical)
                .onGeometryChange(for: CGRect.self, of: { $0.frame(in: .global) }) {
                    visibleListFrame = $0
                }
                .accessibilityIdentifier("stagedPages")
            }

            Rectangle()
                .fill(Color(nsColor: .separatorColor))
                .frame(height: 0.5)
            renderControls
        }
        .sidebarMaterial()
        .sheet(isPresented: $reviewing) {
            BatchReview(batch: batch, images: images, selectedPage: selectedPage,
                        choose: { id in
                            reviewing = false
                            choose(id)
                        })
        }
    }

    private var renderControls: some View {
        let count = batch.snapshot.stagedPages.count
        let title = count > 0 ? "渲染全部（\(count) 张）…" : "渲染全部…"
        let showsCompletedButton = export.isCompleted
            && export.completedSnapshot == batch.snapshot
            && count > 0
            && batch.blockingIssue == nil
        let showsAuxiliaryStatus = export.progress != nil || (export.message != nil && !export.isCompleted)
        return VStack(alignment: .leading, spacing: WorkspaceTokens.gap) {
            if let issue = batch.blockingIssue {
                Button(issue.message) { choose(issue.page) }.buttonStyle(.link)
            }
            if showsAuxiliaryStatus {
                ExportStatus(export: export)
                    .transition(.opacity)
            }
            if showsCompletedButton {
                Button {
                    export.acknowledgeCompletion()
                } label: {
                    Label(export.completedSummary ?? "已完成", systemImage: "checkmark.circle.fill")
                        .lineLimit(2)
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.bordered)
                .tint(.green)
                .accessibilityHint("确认后恢复渲染按钮")
                .accessibilityIdentifier("renderBatchCompleted")
            } else {
                Button(action: render) {
                    Label(title, systemImage: "square.and.arrow.up")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent)
                .keyboardShortcut("e", modifiers: .command)
                .disabled(batch.snapshot.stagedPages.isEmpty || batch.blockingIssue != nil || export.progress != nil)
                .accessibilityIdentifier("renderBatch")
            }
        }
        .animation(WorkspaceMotion.snappy(reduceMotion: reduceMotion), value: export.progress != nil)
        .animation(WorkspaceMotion.snappy(reduceMotion: reduceMotion), value: showsCompletedButton)
        .onChange(of: batch.snapshot) { _, updated in
            if export.isCompleted && export.completedSnapshot != updated {
                export.acknowledgeCompletion()
            }
        }
        .onChange(of: export.completedSnapshot) { _, completed in
            if let completed, completed != batch.snapshot {
                export.acknowledgeCompletion()
            }
        }
        .padding(.horizontal, WorkspaceTokens.sectionGap)
        .padding(.vertical, WorkspaceTokens.gap + 2)
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

private struct StagedPageCard: View {
    let item: ExportPage
    let totalCount: Int
    let batch: RenderBatch
    let images: PreviewImages
    let isSelected: Bool
    let dragSession: PhotoDragSession
    let visibleListFrame: CGRect
    let choose: () -> Void
    let moveUp: () -> Void
    let moveDown: () -> Void
    let remove: () -> Void
    let drop: (PhotoDrag, CollagePage, UUID) -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var hovering = false

    var body: some View {
        let page = item.page
        let canMoveUp = item.number > 1
        let canMoveDown = item.number < totalCount
        HStack(spacing: WorkspaceTokens.sectionGap) {
            Button(action: choose) {
                HStack(spacing: WorkspaceTokens.sectionGap) {
                    StagedThumbnail(
                        page: page, batch: batch, images: images, session: dragSession,
                        visibleListFrame: visibleListFrame, drop: drop
                    )
                    VStack(alignment: .leading, spacing: WorkspaceTokens.unit) {
                        Text("第 \(item.number) 张")
                            .font(.callout.weight(.medium))
                            .monospacedDigit()
                        if let issue = batch.issue(for: item) {
                            Label(issue.message, systemImage: "exclamationmark.circle")
                                .font(.caption2)
                                .foregroundStyle(.secondary)
                        }
                    }
                    Spacer(minLength: 0)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            if hovering {
                HStack(spacing: 2) {
                    Button(action: moveUp) {
                        Image(systemName: "chevron.up")
                            .frame(width: 20, height: 20)
                    }
                    .disabled(!canMoveUp)
                    .help("前移")
                    .accessibilityLabel("前移第 \(item.number) 张")

                    Button(action: moveDown) {
                        Image(systemName: "chevron.down")
                            .frame(width: 20, height: 20)
                    }
                    .disabled(!canMoveDown)
                    .help("后移")
                    .accessibilityLabel("后移第 \(item.number) 张")

                    Button(role: .destructive, action: remove) {
                        Image(systemName: "trash")
                            .frame(width: 20, height: 20)
                    }
                    .help("移出待渲染")
                    .accessibilityLabel("移出第 \(item.number) 张")
                }
                .buttonStyle(.borderless)
                .font(.caption)
                .foregroundStyle(.secondary)
                .transition(.opacity)
            }
        }
        .padding(WorkspaceTokens.gap)
        .background {
            RoundedRectangle(cornerRadius: WorkspaceTokens.thumbRadius, style: .continuous)
                .fill(
                    isSelected
                        ? Color.accentColor.opacity(0.15)
                        : (hovering ? Color.primary.opacity(0.065) : Color.primary.opacity(0.032))
                )
        }
        .overlay {
            if isSelected {
                RoundedRectangle(cornerRadius: WorkspaceTokens.thumbRadius, style: .continuous)
                    .strokeBorder(Color.accentColor.opacity(0.45), lineWidth: 1)
                    .allowsHitTesting(false)
            }
        }
        .animation(WorkspaceMotion.snappy(reduceMotion: reduceMotion), value: hovering)
        .onHover { hovering = $0 }
        .accessibilityLabel("第 \(item.number) 张待渲染")
        .accessibilityIdentifier("stagedPage-\(item.number)")
        .accessibilityAddTraits(isSelected ? .isSelected : [])
        .contextMenu {
            Button("前移", action: moveUp).disabled(!canMoveUp)
            Button("后移", action: moveDown).disabled(!canMoveDown)
            Divider()
            Button("移出待渲染", role: .destructive, action: remove)
        }
        .accessibilityAction(named: Text("前移"), moveUp)
        .accessibilityAction(named: Text("后移"), moveDown)
        .accessibilityAction(named: Text("移出待渲染"), remove)
    }
}
