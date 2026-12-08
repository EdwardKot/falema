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

    /// Restarts background pre-analysis when the folder (or its contents) changes, and pauses it
    /// while a smart pairing click runs so the two never compete for Vision.
    private struct PrewarmKey: Equatable {
        let folder: URL?
        let ready: Bool
        let count: Int
        let paused: Bool
    }

    private var prewarmKey: PrewarmKey {
        PrewarmKey(
            folder: library.selectedFolder,
            ready: library.loadingFolder == nil,
            count: library.visibleAssets.count,
            paused: task != nil
        )
    }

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
        .task(id: prewarmKey, priority: .utility) { await prewarm(prewarmKey) }
    }

    /// Analyse the folder while the user browses, so the first click is (nearly) instant.
    private func prewarm(_ key: PrewarmKey) async {
        guard key.ready, !key.paused, key.count > 1 else { return }
        // Let the thumbnail grid decode first; a folder switch within this window cancels us.
        try? await Task.sleep(for: .seconds(1.5))
        guard !Task.isCancelled else { return }
        let usage = composition.usage
        // Unused photos first: those are the smart pairing candidates.
        let ordered = library.visibleAssets.enumerated().sorted { lhs, rhs in
            let l = usage[lhs.element.id, default: 0] > 0
            let r = usage[rhs.element.id, default: 0] > 0
            return l == r ? lhs.offset < rhs.offset : !l
        }.map(\.element)
        await pairing.prewarm(ordered)
    }

    private var pool: SmartPairingPool {
        let slots = editing.page.slots
        let kept = editing.keptSlot
        let locked = slots.first { $0.id == kept }?.assetID.flatMap { library.assets[$0] }
        let placed = slots.compactMap(\.assetID)
        return SmartPairingPool(
            photos: library.visibleAssets, used: composition.usage, locked: locked,
            hasLock: kept != nil, preferred: editing.assetID, current: Set(placed),
            sole: placed.count == 1 ? library.assets[placed[0]] : nil
        )
    }

    private var help: String {
        if task != nil { return "正在本机分析，点击取消" }
        if editing.page.slots.count != 2 { return "智能配对适用于两个照片位" }
        if pool.lockedButUnavailable { return "保留的照片已加入待渲染或暂不可读取，请先解除保留" }
        if !pool.canPair { return "当前文件夹中未加入待渲染的照片不足" }
        if failed { return "无法分析这组照片" }
        return "比较当前文件夹全部未待渲染的照片，结合主体、景别、画面和色调挑选。分析过的照片直接复用，新照片每次最多分析 \(PhotoPairing.freshAnalysisLimit) 张。"
    }

    private func suggest() {
        let page = editing.page
        let folder = library.selectedFolder
        let randomRequestID = editing.randomRequestID
        let selected = editing.assetID
        let kept = editing.keptSlot
        let pool = self.pool
        guard let anchor = pool.chooseAnchor(),
              let lead = page.slots.first(where: { $0.id == kept })
                ?? page.slots.first(where: { $0.assetID == anchor.id }) ?? page.slots.first,
              let next = page.slots.first(where: { $0.id != lead.id }) else { return }
        let partners = pool.partners(for: anchor)
        failed = false
        processed = 0
        total = partners.count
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
            // Describe the order actually shown: a pinned photo keeps its slot, which may be the second one.
            let anchorSlot = shouldReorder ? next.id : lead.id
            let anchorFirst = page.slots.firstIndex { $0.id == anchorSlot } == 0
            editing.applyPair(photos, to: page, reason: match.reason(anchorFirst: anchorFirst), undo: undo)
        }
    }

    private func cancel() {
        task?.cancel()
        task = nil
        failed = false
    }
}
