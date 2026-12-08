import SwiftUI

/// Preview of a pasted layout before it is saved as a template.
struct LayoutImportSheet: View {
    let imported: LayoutExchange.Imported
    let placedPhotos: Int
    let save: (_ name: String, _ apply: Bool) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var name: String

    init(imported: LayoutExchange.Imported, placedPhotos: Int, save: @escaping (String, Bool) -> Void) {
        self.imported = imported
        self.placedPhotos = placedPhotos
        self.save = save
        _name = State(initialValue: imported.document.name)
    }

    private var document: LayoutExchange.Document { imported.document }
    private var canApply: Bool { placedPhotos <= document.frames.count }
    private var trimmedName: String { name.trimmingCharacters(in: .whitespacesAndNewlines) }

    var body: some View {
        VStack(alignment: .leading, spacing: WorkspaceTokens.sectionGap) {
            Text("导入版式").font(.headline)

            LayoutPreview(document: document)
                .frame(maxWidth: .infinity, maxHeight: 240)

            Text(summary)
                .font(.caption)
                .foregroundStyle(.secondary)

            TextField("模板名称", text: $name)
                .textFieldStyle(.roundedBorder)

            if !imported.notices.isEmpty {
                VStack(alignment: .leading, spacing: WorkspaceTokens.unit) {
                    ForEach(imported.notices, id: \.self) { notice in
                        Label(notice, systemImage: "info.circle")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
            }
            if !canApply {
                Text("当前页已放 \(placedPhotos) 张照片，多于这个版式的 \(document.frames.count) 个照片框，只能先存为模板。")
                    .font(.caption)
                    .foregroundStyle(.orange)
                    .fixedSize(horizontal: false, vertical: true)
            }

            HStack {
                Button("取消", role: .cancel) { dismiss() }
                Spacer()
                Button("存为模板") {
                    save(trimmedName, false)
                    dismiss()
                }
                .disabled(trimmedName.isEmpty)
                Button("存为模板并应用") {
                    save(trimmedName, true)
                    dismiss()
                }
                .keyboardShortcut(.defaultAction)
                .disabled(trimmedName.isEmpty || !canApply)
            }
        }
        .padding(WorkspaceTokens.inset)
        .frame(width: 380)
    }

    private var summary: String {
        let aspect = document.canvas.aspect
        func short(_ value: Double) -> String {
            value == value.rounded() ? String(Int(value)) : String(format: "%.2f", value)
        }
        var parts = ["画布 \(short(aspect.width)):\(short(aspect.height))", "\(document.frames.count) 个照片框"]
        if let color = document.canvas.background { parts.append("底色 \(LayoutExchange.hex(color))") }
        if let material = document.canvas.material, material != .plain { parts.append(material.rawValue) }
        return parts.joined(separator: " · ")
    }
}

private struct LayoutPreview: View {
    let document: LayoutExchange.Document

    var body: some View {
        let aspect = document.canvas.aspect.ratio
        GeometryReader { proxy in
            let size = proxy.size
            ZStack(alignment: .topLeading) {
                Rectangle().fill((document.canvas.background ?? .paper).swiftUIColor)
                ForEach(Array(document.frames.enumerated()), id: \.offset) { index, frame in
                    RoundedRectangle(cornerRadius: 2, style: .continuous)
                        .fill(Color.secondary.opacity(0.28))
                        .overlay {
                            RoundedRectangle(cornerRadius: 2, style: .continuous)
                                .strokeBorder(Color.primary.opacity(0.35), lineWidth: 0.75)
                        }
                        .overlay {
                            Text("\(index + 1)").font(.caption2.weight(.medium)).foregroundStyle(.secondary)
                        }
                        .frame(width: frame.width * size.width, height: frame.height * size.height)
                        .offset(x: frame.x * size.width, y: frame.y * size.height)
                }
            }
        }
        .aspectRatio(aspect, contentMode: .fit)
        .clipShape(RoundedRectangle(cornerRadius: WorkspaceTokens.microRadius, style: .continuous))
        .overlay {
            RoundedRectangle(cornerRadius: WorkspaceTokens.microRadius, style: .continuous)
                .strokeBorder(Color.primary.opacity(0.15), lineWidth: 0.5)
        }
        .frame(maxWidth: .infinity)
        .accessibilityLabel("版式预览，\(document.frames.count) 个照片框")
    }
}
