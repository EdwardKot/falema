import SwiftUI

struct BatchReview: View {
    let batch: RenderBatch
    let images: PreviewImages
    let selectedPage: UUID
    let choose: (UUID) -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        VStack(spacing: 0) {
            HStack {
                Text("批量审阅").font(.headline)
                Text("\(batch.pages.count) 张 · 按渲染顺序")
                    .monospacedDigit()
                    .foregroundStyle(.secondary)
                Spacer()
                Button("关闭") { dismiss() }.keyboardShortcut(.cancelAction)
            }
            .padding(WorkspaceTokens.inset)
            Divider()
            ScrollView {
                LazyVGrid(
                    columns: [GridItem(.adaptive(minimum: 168), spacing: WorkspaceTokens.inset)],
                    spacing: WorkspaceTokens.inset
                ) {
                    ForEach(batch.pages, id: \.page.id) { item in card(item) }
                }
                .padding(WorkspaceTokens.inset)
            }
            .scrollEdgeEffectStyle(.soft, for: .vertical)
            .background(WorkspaceTokens.desk)
        }
        .frame(minWidth: 620, idealWidth: 780, minHeight: 420, idealHeight: 645)
    }

    private func card(_ item: ExportPage) -> some View {
        let page = item.page
        let canvas = batch.snapshot.canvas
        let scale = min(160 / CGFloat(canvas.width), 176 / CGFloat(canvas.height))
        let issue = batch.issue(for: item)
        return Button {
            choose(page.id)
        } label: {
            VStack(spacing: WorkspaceTokens.gap) {
                PageThumbnail(page: page, batch: batch, placements: page.placements(in: batch.snapshot, assets: batch.assets),
                              images: images, scale: scale, imagePixels: 360)
                    .miniPaperElevation(cornerRadius: WorkspaceTokens.microRadius)
                    .frame(width: 160, height: 176)
                HStack {
                    Text("第 \(item.number) 张")
                        .font(.callout.weight(.medium))
                        .monospacedDigit()
                    if issue != nil { Image(systemName: "exclamationmark.circle").foregroundStyle(.secondary) }
                }
            }
            .padding(WorkspaceTokens.gap)
            .background {
                RoundedRectangle(cornerRadius: WorkspaceTokens.thumbRadius, style: .continuous)
                    .fill(page.id == selectedPage ? Color.accentColor.opacity(0.15) : WorkspaceTokens.panel)
            }
        }
        .buttonStyle(.plain)
        .help(issue?.message ?? "返回画布编辑这一页")
        .accessibilityLabel("编辑第 \(item.number) 张")
        .accessibilityValue(issue?.message ?? "")
        .accessibilityAddTraits(page.id == selectedPage ? .isSelected : [])
    }
}
