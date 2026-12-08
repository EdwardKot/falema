import SwiftUI
import UniformTypeIdentifiers

@MainActor
struct ProjectMenuActions {
    let busy: Bool
    let missingAssets: [URL]
    let missingFolders: [URL]
    let openProject: () -> Void
    let saveProject: () -> Void
    let saveProjectAs: () -> Void
    let relinkFolder: (URL) -> Void
    let relinkPhoto: (URL) -> Void
}

private struct ProjectMenuActionsKey: FocusedValueKey {
    typealias Value = ProjectMenuActions
}

extension FocusedValues {
    var projectMenuActions: ProjectMenuActions? {
        get { self[ProjectMenuActionsKey.self] }
        set { self[ProjectMenuActionsKey.self] = newValue }
    }
}

/// Hosts project open/save/relink operations, Finder `.flmproject` incoming URL handling,
/// confirmation dialogs, and File-menu commands without cluttering the window toolbar.
struct ProjectSessionHost: ViewModifier {
    let project: ProjectSession
    let composition: Composition
    let library: AssetLibrary
    let editing: WorkspaceEditing
    @Environment(\.undoManager) private var undo
    @State private var confirmOpen = false
    @State private var pendingURL: URL?
    @State private var operation: Task<Void, Never>?

    private var missing: [URL] {
        composition.snapshot.referencedAssets.filter { library.assets[$0] == nil }
            .sorted { $0.path < $1.path }
    }

    func body(content: Content) -> some View {
        let missingAssets = missing
        let missingFolders = missingAssets.isEmpty ? [] : library.missingFolders(for: Set(missingAssets))
        let actions = ProjectMenuActions(
            busy: project.busy,
            missingAssets: missingAssets,
            missingFolders: missingFolders,
            openProject: { requestOpen(nil) },
            saveProject: { save(asNew: false) },
            saveProjectAs: { save(asNew: true) },
            relinkFolder: { relinkFolder($0) },
            relinkPhoto: { relink($0) }
        )

        content
            .focusedSceneValue(\.projectMenuActions, actions)
            .confirmationDialog("当前内容有未保存的修改", isPresented: $confirmOpen) {
                Button("放弃修改并打开", role: .destructive) { open(pendingURL) }
                Button("取消", role: .cancel) {}
            }
            .alert("工程", isPresented: Binding(
                get: { project.error != nil },
                set: { if !$0 { project.error = nil } }
            )) {
                Button("好") { project.error = nil }
            } message: {
                Text(project.error ?? "")
            }
            .onChange(of: project.incomingURL, initial: true) { handleIncoming() }
            .onChange(of: project.busy) { handleIncoming() }
            .onDisappear { operation?.cancel() }
    }

    private func handleIncoming() {
        guard !project.busy, let url = project.incomingURL else { return }
        project.incomingURL = nil
        requestOpen(url)
    }

    private func requestOpen(_ url: URL?) {
        guard !project.busy else { return }
        if project.isDirty(composition.snapshot, folders: library.folders) {
            pendingURL = url
            confirmOpen = true
        } else {
            open(url)
        }
    }

    private func open(_ source: URL?) {
        if let source {
            load(source)
            return
        }
        let picker = NSOpenPanel()
        picker.canChooseFiles = true
        picker.canChooseDirectories = false
        picker.allowedContentTypes = [Self.projectType]
        picker.prompt = "打开"
        present(picker, completion: load)
    }

    private func load(_ url: URL) {
        operation?.cancel()
        operation = Task {
            await project.open(url, composition: composition, library: library, editing: editing, undo: undo)
        }
    }

    private func save(asNew: Bool) {
        if let url = project.fileURL, !asNew {
            save(to: url)
            return
        }
        let picker = NSSavePanel()
        picker.allowedContentTypes = [Self.projectType]
        picker.nameFieldStringValue = project.fileURL?.deletingPathExtension().lastPathComponent ?? "未命名拼图"
        picker.canCreateDirectories = true
        picker.prompt = "保存"
        present(picker) { save(to: $0) }
    }

    private func save(to url: URL) {
        let snapshot = composition.snapshot
        let page = editing.page.id
        operation?.cancel()
        operation = Task { await project.save(to: url, snapshot: snapshot, page: page, library: library) }
    }

    private func relink(_ source: URL) {
        let picker = NSOpenPanel()
        picker.canChooseFiles = true
        picker.canChooseDirectories = false
        picker.allowedContentTypes = [.image]
        picker.prompt = "定位照片"
        present(picker) { url in
            operation = Task {
                guard let photo = await library.bookmarkReader.readPhoto(url) else {
                    project.error = "无法读取选中的照片。"
                    return
                }
                guard !Task.isCancelled, composition.snapshot.referencedAssets.contains(source),
                      library.assets[source] == nil else { return }
                library.addRelocated(photo)
                composition.relink(source, to: photo.id, undo: undo)
            }
        }
    }

    private func relinkFolder(_ original: URL) {
        FolderPanel.present(title: "选择素材的新位置", action: "定位文件夹") { url in
            let expected = composition.snapshot
            let targets = Set(missing)
            operation?.cancel()
            operation = Task {
                do {
                    let result = try await library.resolveRelocatedFolder(url, replacing: original, missing: targets)
                    guard !Task.isCancelled, composition.snapshot == expected else { return }
                    guard !result.originalIDs.isEmpty else {
                        project.error = "新文件夹下找不到原有照片。请确认子目录和文件名，或单独定位照片。"
                        return
                    }
                    library.open(url)
                    for photo in result.photos.values { library.addRelocated(photo) }
                    composition.relink(result.originalIDs, undo: undo)
                } catch is CancellationError {
                    return
                } catch {
                    project.error = error.localizedDescription
                }
            }
        }
    }

    private static let projectType = UTType(exportedAs: "local.collage.workspace.project", conformingTo: .json)

    private func present(_ panel: NSSavePanel, completion: @escaping (URL) -> Void) {
        let result: (NSApplication.ModalResponse) -> Void = { response in
            if response == .OK, let url = panel.url { completion(url) }
        }
        if let window = NSApp.keyWindow {
            panel.beginSheetModal(for: window, completionHandler: result)
        } else {
            panel.begin(completionHandler: result)
        }
    }
}

extension View {
    @ViewBuilder
    func projectSessionHost(
        _ project: ProjectSession?,
        composition: Composition,
        library: AssetLibrary,
        editing: WorkspaceEditing
    ) -> some View {
        if let project {
            modifier(ProjectSessionHost(project: project, composition: composition, library: library, editing: editing))
        } else {
            self
        }
    }
}
