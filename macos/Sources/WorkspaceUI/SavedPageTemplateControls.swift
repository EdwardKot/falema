import SwiftUI

struct SavedPageTemplateControls: View {
    let library: PageTemplateLibrary
    let composition: Composition
    let editing: WorkspaceEditing

    @Environment(\.undoManager) private var undo
    @State private var saving = false
    @State private var name = ""
    @State private var error: String?

    var body: some View {
        Menu("版式模板", systemImage: "rectangle.on.rectangle") {
            Button("存储当前版式…") {
                name = ""
                saving = true
            }
            if !library.templates.isEmpty {
                Divider()
                ForEach(library.templates) { template in
                    Button(template.name) { composition.applyPageTemplate(template.definition, to: editing.page, undo: undo) }
                        .disabled(editing.page.slots.lazy.compactMap(\.assetID).count > template.definition.frames.count)
                }
                Menu("移除本机模板") {
                    ForEach(library.templates) { template in
                        Button(template.name, role: .destructive) {
                            perform { try library.remove(template.id) }
                        }
                    }
                }
            }
        }
        .menuStyle(.borderlessButton)
        .fixedSize()
        .help("保存照片位、位置和叠放顺序，可用于其他工程。同名模板会更新。")
        .alert("存储版式模板", isPresented: $saving) {
            TextField("模板名称", text: $name)
            Button("取消", role: .cancel) {}
            Button("存储") { perform { try library.save(name, page: editing.page, snapshot: composition.snapshot) } }
                .disabled(name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
        } message: {
            Text("保存照片位与排法。同名模板会更新。")
        }
        .alert("无法写入版式模板", isPresented: Binding(
            get: { error != nil }, set: { if !$0 { error = nil } }
        )) {
            Button("好", role: .cancel) {}
        } message: { Text(error ?? "") }
    }

    private func perform(_ action: () throws -> Void) {
        do { try action() } catch { self.error = error.localizedDescription }
    }
}
