import AppKit
import SwiftUI

/// Footer button for 「交给 AI」: writes the current canvas's photos plus a brief into a folder
/// the user picks, then reveals it in Finder for Claude / Codex to pick up.
struct AgentHandoffButton: View {
    let page: CollagePage
    let library: AssetLibrary
    let composition: Composition
    @State private var writing: Task<Void, Never>?
    @State private var failure: String?

    var body: some View {
        let photos = AgentHandoff.photos(on: page, assets: library.assets)
        Button {
            choose(photos)
        } label: {
            if writing == nil {
                Label("交给 AI", systemImage: "paperplane")
            } else {
                Label {
                    Text("正在打包…")
                } icon: {
                    ProgressView().controlSize(.small)
                }
            }
        }
        .disabled(photos.isEmpty || writing != nil)
        .help("把这张画布的照片和说明打包成文件夹，交给 Claude / Codex 用「\(AgentHandoff.skillTitle)」拼成实拍场景")
        .accessibilityIdentifier("agentHandoff")
        .alert("无法打包", isPresented: Binding(
            get: { failure != nil },
            set: { if !$0 { failure = nil } }
        )) {
            Button("好") { failure = nil }
        } message: {
            Text(failure ?? "")
        }
        .onDisappear { writing?.cancel() }
    }

    private func choose(_ photos: [PhotoAsset]) {
        let canvas = composition.snapshot.canvas
        let preset = composition.snapshot.preset
        FolderPanel.present(title: "交给 AI：选择存放位置", action: "打包到这里", create: true) { parent in
            writing = Task {
                let result = await Task.detached(priority: .userInitiated) {
                    Result { try AgentHandoff.write(photos: photos, canvas: canvas, preset: preset, into: parent) }
                }.value
                writing = nil
                switch result {
                case let .success(folder):
                    NSWorkspace.shared.activateFileViewerSelecting([folder])
                case let .failure(error):
                    guard !(error is CancellationError) else { return }
                    failure = error.localizedDescription
                }
            }
        }
    }
}
