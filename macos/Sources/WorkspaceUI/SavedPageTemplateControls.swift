import AppKit
import SwiftUI

struct SavedPageTemplateControls: View {
    let library: PageTemplateLibrary
    let composition: Composition
    let editing: WorkspaceEditing
    let assets: [URL: PhotoAsset]

    @Environment(\.undoManager) private var undo
    @State private var saving = false
    @State private var name = ""
    @State private var error: String?
    @State private var importing: ImportItem?

    var body: some View {
        let placed = editing.page.slots.lazy.compactMap(\.assetID).count
        Menu("版式模板", systemImage: "rectangle.on.rectangle") {
            Button("存储当前版式…") {
                name = ""
                saving = true
            }
            if !library.templates.isEmpty {
                Divider()
                ForEach(library.templates) { template in
                    Button(template.name) {
                        composition.applyPageTemplate(template.definition, canvas: template.canvas, to: editing.page, undo: undo)
                    }
                    .disabled(placed > template.definition.frames.count)
                }
                Menu("移除本机模板") {
                    ForEach(library.templates) { template in
                        Button(template.name, role: .destructive) {
                            perform { try library.remove(template.id) }
                        }
                    }
                }
            }
            if LayoutExchange.menuEnabled {
                Divider()
                Button("拷贝当前版式", systemImage: "doc.on.doc") { copyCurrentLayout() }
                Button("从剪贴板导入版式…", systemImage: "square.and.arrow.down") { importFromPasteboard() }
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
        .alert("无法处理版式", isPresented: Binding(
            get: { error != nil }, set: { if !$0 { error = nil } }
        )) {
            Button("好", role: .cancel) {}
        } message: { Text(error ?? "") }
        .sheet(item: $importing) { item in
            LayoutImportSheet(imported: item.imported, placedPhotos: placed) { name, apply in
                save(item.imported.document, name: name, apply: apply)
            }
        }
    }

    private func copyCurrentLayout() {
        let document = LayoutExchange.document(
            for: editing.page, in: composition.snapshot, assets: assets, name: "我的版式"
        )
        let pasteboard = NSPasteboard.general
        pasteboard.clearContents()
        pasteboard.setString(LayoutExchange.encode(document), forType: .string)
        editing.flash("已拷贝当前版式，可粘贴给他人或 AI 工具")
    }

    private func importFromPasteboard() {
        guard let text = NSPasteboard.general.string(forType: .string), !text.isEmpty else {
            error = "剪贴板里没有文字。请先拷贝版式文字。"
            return
        }
        do {
            importing = ImportItem(imported: try LayoutExchange.decode(text))
        } catch {
            self.error = error.localizedDescription
        }
    }

    private func save(_ document: LayoutExchange.Document, name: String, apply: Bool) {
        perform {
            guard let template = try library.save(imported: document, name: name) else { return }
            if apply {
                composition.applyPageTemplate(template.definition, canvas: template.canvas, to: editing.page, undo: undo)
            }
            editing.flash(apply ? "已应用版式「\(template.name)」" : "已存为版式模板「\(template.name)」")
        }
    }

    private func perform(_ action: () throws -> Void) {
        do { try action() } catch { self.error = error.localizedDescription }
    }

    private struct ImportItem: Identifiable {
        let id = UUID()
        let imported: LayoutExchange.Imported
    }
}
