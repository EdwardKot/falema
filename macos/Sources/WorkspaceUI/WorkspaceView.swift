import SwiftUI

struct WorkspaceView: View {
    let library: AssetLibrary
    let composition: Composition
    let images: PreviewImages
    let export: ExportSession
    let presets: CustomPresetLibrary
    let colors: ColorAssist
    var pageTemplates: PageTemplateLibrary? = nil
    var pairing: PhotoPairing? = nil
    var project: ProjectSession? = nil
    @Bindable var editing: WorkspaceEditing

    @Environment(\.undoManager) private var undo
    @State private var showsLibrary = true
    @State private var showsInspector = true

    var body: some View {
        WorkspacePanes(
            showsLibrary: showsLibrary,
            showsInspector: showsInspector,
            hasStagedPages: !composition.snapshot.stagedPages.isEmpty
        ) {
            LibraryPane(
                library: library, images: images, usage: composition.stagedUsage, dragSession: editing.dragSession,
                openFolder: openFolder, place: { editing.placeAsset($0, undo: undo) },
                showPage: { editing.choosePage($0) }, selection: $editing.assetID
            )
        } editor: {
            WorkspaceEditor(composition: composition, library: library, images: images, editing: editing, colors: colors, pairing: pairing)
        } inspector: {
            InspectorPane(
                composition: composition, presets: presets, assets: library.assets,
                editing: editing, colors: colors, pageTemplates: pageTemplates
            )
        } staging: {
            StagingPane(
                batch: batch, export: export, images: images, selectedPage: editing.page.id,
                choose: { editing.choosePage($0) }, render: renderBatch,
                move: { composition.movePage($0, offset: $1, undo: undo) },
                remove: { composition.deletePage($0, undo: undo) },
                clear: {
                    if !editing.isDraft { editing.choosePage(nil) }
                    composition.clearStaging(undo: undo)
                },
                dragSession: editing.dragSession,
                drop: { editing.receive($0, page: $1, slot: $2, undo: undo) }
            )
        }
        .overlay {
            PhotoDragPreview(session: editing.dragSession, library: library, images: images)
        }
        .disabled(project?.busy == true)
        .toolbar {
            ToolbarItem(placement: .navigation) {
                Button(showsLibrary ? "收起素材栏" : "展开素材栏", systemImage: "sidebar.left") {
                    showsLibrary.toggle()
                }
                .accessibilityIdentifier("toggleLibrary")
            }
            if let project {
                ToolbarItem(placement: .automatic) {
                    ProjectControls(project: project, composition: composition, library: library, editing: editing)
                }
            }
            ToolbarSpacer(.flexible)
            ToolbarItem(placement: .primaryAction) {
                Button(showsInspector ? "收起右栏" : "展开右栏", systemImage: "sidebar.right") {
                    showsInspector.toggle()
                }
                .accessibilityIdentifier("toggleInspector")
            }
        }
        .onOpenURL { url in
            if url.isFileURL && url.pathExtension.lowercased() == "flmproject" {
                project?.incomingURL = url
            }
        }
        .onChange(of: editing.page) { editing.dragSession.clear() }
        .onChange(of: library.selectedFolder) {
            editing.dragSession.clear()
            editing.assetID = nil
            editing.resetPairing()
        }
        .onExitCommand {
            editing.pickingColor = false
            editing.dragSession.clear()
            editing.resetPairing()
        }
        .onDisappear {
            editing.dragSession.clear()
            library.cancelScan()
            export.cancel()
        }
    }

    private var batch: RenderBatch { RenderBatch(snapshot: composition.snapshot, assets: library.assets) }

    private func openFolder() {
        FolderPanel.present(title: "选择素材文件夹", action: "打开") { library.open($0) }
    }

    private func renderBatch() {
        let reviewed = batch
        guard reviewed.blockingIssue == nil, !reviewed.pages.isEmpty else { return }
        FolderPanel.present(title: "渲染 \(reviewed.pages.count) 张拼图", action: "渲染全部", create: true) {
            export.start(reviewed, to: $0)
        }
    }
}
