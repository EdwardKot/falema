import SwiftUI

struct PairSuggestionControl: View {
    let pairing: PhotoPairing
    let library: AssetLibrary
    let composition: Composition
    let editing: WorkspaceEditing

    @Environment(\.undoManager) private var undo
    @State private var task: Task<Void, Never>?
    @State private var failed = false
    @State private var processed = 0
    @State private var total = 0

    var body: some View {
        Button {
            if task == nil { suggest() } else { cancel() }
        } label: {
            Group {
                if task == nil {
                    Label("智能配对", systemImage: "sparkles")
                } else {
                    HStack(spacing: WorkspaceTokens.unit) {
                        ProgressView().controlSize(.small)
                        if total > 0 { Text("\(processed)/\(total)").monospacedDigit() }
                        Image(systemName: "xmark")
                    }
                    .accessibilityLabel("取消智能配对")
                    .accessibilityValue("已分析 \(processed) 张，共 \(total) 张候选")
                }
            }
            .frame(minWidth: 86)
        }
        .disabled(task == nil && (editing.page.slots.count != 2 || !pool.canPair))
        .help(help)
        .onChange(of: library.selectedFolder) { cancel() }
        .onChange(of: editing.page) { cancel() }
        .onChange(of: editing.assetID) { cancel() }
        .onChange(of: editing.randomRequestID) { cancel() }
        .onChange(of: editing.keptSlot) { cancel() }
        .onChange(of: composition.usage) { cancel() }
        .onDisappear { cancel() }
    }

    private var pool: SmartPairingPool {
        let slots = editing.page.slots
        let kept = editing.keptSlot
        let locked = slots.first { $0.id == kept }?.assetID.flatMap { library.assets[$0] }
        return SmartPairingPool(
            photos: library.visibleAssets, used: composition.usage, locked: locked,
            hasLock: kept != nil, preferred: editing.assetID, current: Set(slots.compactMap(\.assetID))
        )
    }

    private var help: String {
        if task != nil { return "正在本机分析，点击取消" }
        if editing.page.slots.count != 2 { return "智能配对适用于两个照片位" }
        if pool.lockedButUnavailable { return "保留的照片已加入待渲染或暂不可读取，请先解除保留" }
        if !pool.canPair { return "当前文件夹中未加入待渲染的照片不足" }
        if failed { return "无法分析这组照片" }
        return "从当前文件夹未待渲染的照片中，结合主体、景别、画面和色调挑选。每次最多分析 \(PhotoPairing.candidateLimit) 张候选。"
    }

    private func suggest() {
        let page = editing.page
        let folder = library.selectedFolder
        let randomRequestID = editing.randomRequestID
        let selected = editing.assetID
        let kept = editing.keptSlot
        let pool = self.pool
        guard let anchor = pool.chooseAnchor(),
              let lead = page.slots.first(where: { $0.id == kept }) ?? page.slots.first,
              let next = page.slots.first(where: { $0.id != lead.id }) else { return }
        let partners = pool.partners(for: anchor)
        failed = false
        processed = 0
        total = min(partners.count, PhotoPairing.candidateLimit)
        task = Task {
            let match = await pairing.match(anchor: anchor, candidates: partners) { done, count in
                await MainActor.run {
                    guard !Task.isCancelled else { return }
                    processed = done
                    total = count
                }
            }
            guard !Task.isCancelled else { return }
            task = nil
            guard editing.page == page, library.selectedFolder == folder, editing.randomRequestID == randomRequestID,
                  editing.assetID == selected, editing.keptSlot == kept else { return }
            guard let match, library.visibleAssets.contains(match.photo), library.assets[anchor.id] == anchor,
                  composition.usage[anchor.id, default: 0] == 0, composition.usage[match.photo.id, default: 0] == 0
            else { failed = true; return }
            let shouldReorder = kept == nil && match.partnerFirst
            let photos = [lead.id: shouldReorder ? match.photo.id : anchor.id,
                          next.id: shouldReorder ? anchor.id : match.photo.id]
            editing.applyPair(photos, to: page, reason: match.reason, undo: undo)
        }
    }

    private func cancel() {
        task?.cancel()
        task = nil
        failed = false
    }
}
