import SwiftUI

struct PhotoBackgroundControl: View {
    let photoIDs: [URL]
    let canGenerate: Bool
    let isActive: Bool
    let canvasSize: PixelSize
    let resolveContributions: () -> [ColorAssist.Contribution]
    let colors: ColorAssist
    let apply: (ColorAssist.BackdropResult) -> Void
    @State private var task: Task<Void, Never>?
    @State private var failed = false
    /// Second and later clicks on an active backdrop alternate between airy light and deep mat.
    @State private var flipped = false

    var body: some View {
        Button {
            generate()
        } label: {
            Label(task == nil ? "智能填充" : "生成中…", systemImage: "wand.and.stars")
                .foregroundStyle(isActive ? Color.accentColor : .primary)
                .frame(maxWidth: .infinity)
        }
        .controlSize(.small)
        .disabled(!canGenerate || task != nil)
        .help(helpText)
        .accessibilityLabel(isActive ? "切换智能填充深浅" : "从照片智能填充背景")
        .accessibilityAddTraits(isActive ? .isSelected : [])
        .accessibilityIdentifier("averageBackground")
        .onChange(of: photoIDs) { invalidate() }
        .onDisappear { invalidate() }
    }

    private var helpText: String {
        if failed { return "无法读取画布上的照片" }
        if !canGenerate {
            return !photoIDs.isEmpty ? "无法读取画布上的照片" : "放入照片后可使用智能填充"
        }
        return isActive ? "再点一次切换浅色与深色渐变" : "按照片的色调和边缘颜色智能填充背景"
    }

    private func generate() {
        let items = resolveContributions()
        guard !items.isEmpty else {
            failed = true
            return
        }
        failed = false
        let variant = isActive ? !flipped : false
        task = Task {
            let generated = await colors.adaptiveBackdrop(weighted: items, canvas: canvasSize, flipped: variant)
            guard !Task.isCancelled else { return }
            if let generated {
                flipped = variant
                apply(generated)
            } else {
                failed = true
            }
            task = nil
        }
    }

    private func invalidate() {
        task?.cancel()
        task = nil
        failed = false
        flipped = false
    }
}
