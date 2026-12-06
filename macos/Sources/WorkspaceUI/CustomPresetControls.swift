import SwiftUI

struct CustomPresetControls: View {
    let presets: CustomPresetLibrary
    let composition: Composition
    @Environment(\.undoManager) private var undo
    @State private var showsSave = false
    @State private var showsError = false
    @State private var name = ""

    var body: some View {
        Menu {
            Button("存为预设…", systemImage: "plus") {
                name = ""
                showsSave = true
            }
            .accessibilityIdentifier("saveCustomPreset")

            if !presets.presets.isEmpty {
                Divider()
                ForEach(presets.presets) { preset in
                    Button(preset.name) { composition.applyPreset(preset, undo: undo) }
                }
                Divider()
                Menu("删除预设") {
                    ForEach(presets.presets) { preset in
                        Button(preset.name, role: .destructive) {
                            do { try presets.remove(preset) } catch { showsError = true }
                        }
                    }
                }
            }
        } label: {
            Text(presets.presets.isEmpty ? "存为预设" : "预设 (\(presets.presets.count))")
                .font(.caption)
                .monospacedDigit()
        }
        .menuStyle(.borderlessButton)
        .fixedSize()
        .controlSize(.small)
        .accessibilityIdentifier("loadCustomPreset")
        .alert("保存自定义预设", isPresented: $showsSave) {
            TextField("预设名称", text: $name)
            Button("取消", role: .cancel) {}
            Button("保存") {
                do { try presets.save(name, from: composition.snapshot) } catch { showsError = true }
            }
            .disabled(name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
        }
        .alert("无法更新自定义预设", isPresented: $showsError) {
            Button("好", role: .cancel) {}
        }
    }
}
