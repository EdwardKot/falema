import AppKit

@MainActor
enum FolderPanel {
    static func present(title: String, action: String, create: Bool = false, onSelect: @escaping (URL) -> Void) {
        let panel = NSOpenPanel()
        panel.title = title
        panel.prompt = action
        panel.canChooseDirectories = true
        panel.canChooseFiles = false
        panel.canCreateDirectories = create
        let completion: (NSApplication.ModalResponse) -> Void = { response in
            if response == .OK, let url = panel.url { onSelect(url) }
        }
        if let window = NSApp.keyWindow {
            panel.beginSheetModal(for: window, completionHandler: completion)
        } else {
            panel.begin(completionHandler: completion)
        }
    }
}
