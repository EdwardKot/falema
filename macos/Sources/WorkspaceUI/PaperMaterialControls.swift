import SwiftUI

struct PaperMaterialControls: View {
    let composition: Composition
    let page: CollagePage
    @Environment(\.undoManager) private var undo
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var expanded = false

    private let columns = [
        GridItem(.flexible(), spacing: WorkspaceTokens.gap),
        GridItem(.flexible(), spacing: WorkspaceTokens.gap),
    ]

    var body: some View {
        let current = composition.snapshot.material
        let background = composition.snapshot.background(for: page)
        let strengthValue = composition.snapshot.textureStrength

        VStack(alignment: .leading, spacing: WorkspaceTokens.gap) {
            Button {
                withAnimation(WorkspaceMotion.snappy(reduceMotion: reduceMotion)) {
                    expanded.toggle()
                }
            } label: {
                HStack(spacing: WorkspaceTokens.unit + 2) {
                    Text("纸张纹理")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    Spacer(minLength: 0)
                    Text(summaryText(material: current, strength: strengthValue))
                        .font(.caption)
                        .monospacedDigit()
                        .foregroundStyle(current == .plain ? .tertiary : .secondary)
                    Image(systemName: "chevron.right")
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(.tertiary)
                        .rotationEffect(.degrees(expanded ? 90 : 0))
                }
                .padding(.vertical, 3)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel("纸张纹理，当前\(current.rawValue)")

            if expanded {
                LazyVGrid(columns: columns, spacing: WorkspaceTokens.gap) {
                    ForEach(CanvasMaterial.allCases, id: \.self) { material in
                        SelectableTile(selected: current == material) {
                            composition.setMaterial(material, undo: undo)
                        } content: {
                            HStack(spacing: WorkspaceTokens.gap) {
                                CanvasBackgroundView(
                                    color: background,
                                    backdrop: composition.snapshot.backdrop(for: page),
                                    canvasSize: PixelSize(width: 128, height: 128),
                                    material: material,
                                    strength: material == .plain ? 0 : max(0.65, strengthValue)
                                )
                                .frame(width: 24, height: 24)
                                .miniPaperElevation(cornerRadius: 4)

                                Text(material.rawValue)
                                    .font(.caption.weight(current == material ? .medium : .regular))
                                    .foregroundStyle(.primary)
                                    .lineLimit(1)
                                Spacer(minLength: 0)
                            }
                            .padding(.horizontal, WorkspaceTokens.gap)
                            .padding(.vertical, 5)
                        }
                    }
                }
                .transition(.opacity)

                if current != .plain {
                    let strength = Binding(
                        get: { composition.snapshot.textureStrength },
                        set: { value in
                            WorkspaceMotion.withoutAnimation {
                                composition.setTextureStrength(value, undo: undo)
                            }
                        }
                    )
                    HStack(spacing: WorkspaceTokens.gap) {
                        Text("强度")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .frame(width: 40, alignment: .leading)
                        StudioSlider(
                            value: strength,
                            bounds: 0...1,
                            step: 0.01,
                            label: "纹理强度",
                            valueText: strength.wrappedValue.formatted(.percent.precision(.fractionLength(0)))
                        ) { active in
                            composition.adjust(.paper, editing: active, undo: undo)
                        }
                        .frame(maxWidth: .infinity)
                        Text(strength.wrappedValue.formatted(.percent.precision(.fractionLength(0))))
                            .font(.caption)
                            .monospacedDigit()
                            .foregroundStyle(.secondary)
                            .frame(width: 36, alignment: .trailing)
                    }
                    .transition(.opacity)
                }
            }
        }
    }

    private func summaryText(material: CanvasMaterial, strength: Double) -> String {
        guard material != .plain else { return material.rawValue }
        let percent = strength.formatted(.percent.precision(.fractionLength(0)))
        return "\(material.rawValue) · \(percent)"
    }
}
