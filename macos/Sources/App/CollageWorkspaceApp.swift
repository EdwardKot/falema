import SwiftUI

@main
struct CollageWorkspaceApp: App {
    @State private var presets = CustomPresetLibrary()
    @State private var pageTemplates = PageTemplateLibrary()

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
        _pairing = State(initialValue: PhotoPairing(colors: colors))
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
