import SwiftUI

struct PhotoBackgroundControl: View {
    let contributions: [ColorAssist.Contribution]
    let hasPhotos: Bool
    let colors: ColorAssist
    let apply: (BackgroundColor) -> Void
    @State private var task: Task<Void, Never>?
    @State private var failed = false

    var body: some View {
        Button {
            generate()
        } label: {
            Label(task == nil ? "柔和底色" : "取色中…", systemImage: "wand.and.stars")
                .frame(maxWidth: .infinity)
        }
        .controlSize(.small)
        .disabled(contributions.isEmpty || task != nil)
        .help(helpText)
        .accessibilityLabel("从照片生成柔和底色")
        .accessibilityIdentifier("averageBackground")
        .onChange(of: contributions) { invalidate() }
        .onDisappear { invalidate() }
    }

    private var helpText: String {
        if failed { return "无法读取画布上的照片" }
        if contributions.isEmpty {
            return hasPhotos ? "无法读取画布上的照片" : "放入照片后可生成柔和底色"
        }
        return "从照片生成柔和底色"
    }

    private func generate() {
        failed = false
        let items = contributions
        task = Task {
            let color = await colors.mutedAverage(weighted: items)
            guard !Task.isCancelled else { return }
            if let color { apply(color) } else { failed = true }
            task = nil
        }
    }

    private func invalidate() {
        task?.cancel()
        task = nil
        failed = false
    }
}
