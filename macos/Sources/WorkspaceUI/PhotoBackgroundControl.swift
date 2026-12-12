import SwiftUI

struct PhotoBackgroundControl: View {
    let photoIDs: [URL]
    let canGenerate: Bool
    let isActive: Bool
    let generating: Bool
    let generate: () -> Void

    var body: some View {
        Button {
            generate()
        } label: {
            Label(generating ? "生成中…" : "智能填充", systemImage: "wand.and.stars")
                .foregroundStyle(isActive ? Color.accentColor : .primary)
                .frame(maxWidth: .infinity)
        }
        .controlSize(.small)
        .disabled(!canGenerate || generating)
        .help(helpText)
        .accessibilityLabel("从照片智能填充背景")
        .accessibilityAddTraits(isActive ? .isSelected : [])
        .accessibilityIdentifier("averageBackground")
    }

    private var helpText: String {
        if !canGenerate {
            return !photoIDs.isEmpty ? "无法读取画布上的照片" : "放入照片后可使用智能填充"
        }
        return "按照片的色调和边缘颜色自动填充背景"
    }
}
