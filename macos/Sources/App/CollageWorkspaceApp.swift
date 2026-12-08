import SwiftUI

@main
struct CollageWorkspaceApp: App {
    @State private var presets = CustomPresetLibrary()
    @State private var pageTemplates = PageTemplateLibrary()
    @State private var updater = AppUpdateSession()

    private var title: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleDisplayName") as? String
            ?? ProcessInfo.processInfo.processName
    }

    var body: some Scene {
        WindowGroup(title) {
            WorkspaceWindow(presets: presets, pageTemplates: pageTemplates)
        }
        .windowToolbarStyle(.unified(showsTitle: true))
        .defaultSize(width: 1260, height: 820)
        .commands {
            AppUpdateCommands()
            ProjectFileCommands()
        }

        Window("检查更新", id: AppUpdateWindowID.id) {
            UpdateWindowView(updater: updater)
        }
        .windowResizability(.contentSize)
        .defaultPosition(.center)
    }
}

private enum AppUpdateWindowID {
    static let id = "app-update"
}

private struct AppUpdateCommands: Commands {
    @Environment(\.openWindow) private var openWindow

    var body: some Commands {
        CommandGroup(after: .appInfo) {
            Button("检查更新…") {
                openWindow(id: AppUpdateWindowID.id)
            }
        }
    }
}

private struct ProjectFileCommands: Commands {
    @FocusedValue(\.projectMenuActions) private var actions

    var body: some Commands {
        CommandGroup(after: .newItem) {
            Button("打开工程…") { actions?.openProject() }
                .keyboardShortcut("o")
                .disabled(actions == nil || actions?.busy == true)
        }
        CommandGroup(replacing: .saveItem) {
            Button("保存工程") { actions?.saveProject() }
                .keyboardShortcut("s")
                .disabled(actions == nil || actions?.busy == true)
            Button("另存为…") { actions?.saveProjectAs() }
                .keyboardShortcut("s", modifiers: [.command, .shift])
                .disabled(actions == nil || actions?.busy == true)
            if let actions, !actions.missingAssets.isEmpty {
                Divider()
                if !actions.missingFolders.isEmpty {
                    Menu("重新定位素材文件夹") {
                        ForEach(actions.missingFolders, id: \.self) { root in
                            Button(root.lastPathComponent) { actions.relinkFolder(root) }
                        }
                    }
                }
                Menu("重新定位缺失照片") {
                    ForEach(actions.missingAssets, id: \.self) { source in
                        Button(source.lastPathComponent) { actions.relinkPhoto(source) }
                    }
                }
            }
        }
    }
}

private struct WorkspaceWindow: View {
    @State private var library: AssetLibrary
    @State private var composition: Composition
    @State private var editing: WorkspaceEditing
    @State private var images: PreviewImages
    @State private var colors: ColorAssist
    @State private var pairing: PhotoPairing
    let presets: CustomPresetLibrary
    let pageTemplates: PageTemplateLibrary
    @State private var export = ExportSession()
    @State private var project = ProjectSession()

    init(presets: CustomPresetLibrary, pageTemplates: PageTemplateLibrary) {
        self.presets = presets
        self.pageTemplates = pageTemplates
        let images = PreviewImages()
        _images = State(initialValue: images)
        let colors = ColorAssist(images: images)
        _colors = State(initialValue: colors)
        _pairing = State(initialValue: PhotoPairing())
        let library = AssetLibrary()
        let composition = Composition()
        _library = State(initialValue: library)
        _composition = State(initialValue: composition)
        _editing = State(initialValue: WorkspaceEditing(composition: composition, library: library))
    }

    var body: some View {
        WorkspaceView(library: library, composition: composition, images: images, export: export, presets: presets, colors: colors, pageTemplates: pageTemplates, pairing: pairing, project: project, editing: editing)
    }
}
