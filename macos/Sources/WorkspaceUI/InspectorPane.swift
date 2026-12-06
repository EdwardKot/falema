import SwiftUI

extension BackgroundColor {
    var swiftUIColor: Color { Color(red: red, green: green, blue: blue) }

    init?(swiftUIColor: Color) {
        guard let converted = NSColor(swiftUIColor).usingColorSpace(.sRGB) else { return nil }
        self.init(red: converted.redComponent, green: converted.greenComponent, blue: converted.blueComponent)
    }
}

struct InspectorPane: View {
    let composition: Composition
    let presets: CustomPresetLibrary
    let assets: [URL: PhotoAsset]
    let editing: WorkspaceEditing
    let colors: ColorAssist
    let pageTemplates: PageTemplateLibrary?
    @Environment(\.undoManager) private var undo

    var body: some View {
        let preset = composition.snapshot.preset
        let canvas = composition.snapshot.canvas
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                InspectorSection(title: "画布") {
                    CustomPresetControls(presets: presets, composition: composition)
                } content: {
                    presetSelector(active: preset)
                        .accessibilityIdentifier("preset")

                    HStack(spacing: WorkspaceTokens.unit + 2) {
                        Text("宽")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        TextField("输出宽度", value: Binding(
                            get: { canvas.width },
                            set: {
                                guard composition.snapshot.preset == preset else { return }
                                composition.setCanvasWidth($0, undo: undo)
                            }
                        ), format: .number.grouping(.never))
                        .labelsHidden()
                        .textFieldStyle(.roundedBorder)
                        .controlSize(.small)
                        .multilineTextAlignment(.trailing)
                        .monospacedDigit()
                        .frame(maxWidth: .infinity)
                        .id(preset)
                        .accessibilityIdentifier("outputWidth")

                        Text("×")
                            .font(.caption)
                            .foregroundStyle(.tertiary)

                        Text("高")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        if preset == .custom {
                            TextField("输出高度", value: Binding(
                                get: { canvas.height },
                                set: { composition.setCanvasHeight($0, undo: undo) }
                            ), format: .number.grouping(.never))
                            .labelsHidden()
                            .textFieldStyle(.roundedBorder)
                            .controlSize(.small)
                            .multilineTextAlignment(.trailing)
                            .monospacedDigit()
                            .frame(maxWidth: .infinity)
                            .accessibilityIdentifier("outputHeight")
                        } else {
                            Text(String(canvas.height))
                                .font(.callout)
                                .monospacedDigit()
                                .foregroundStyle(.secondary)
                                .frame(maxWidth: .infinity, alignment: .trailing)
                                .padding(.horizontal, 6)
                                .padding(.vertical, 2)
                                .background(.quaternary.opacity(0.45), in: RoundedRectangle(cornerRadius: 5, style: .continuous))
                                .accessibilityIdentifier("outputHeight")
                        }

                        Text("px")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                }

                InspectorDivider()

                PageTemplateControls(composition: composition, editing: editing, assets: assets, templates: pageTemplates)

                InspectorDivider()

                InspectorSection(title: "间距") {
                    spacing("上边距", \.topInset)
                    spacing("中缝", \.gap)
                    spacing("下边距", \.bottomInset)
                }
                .id(preset)

                InspectorDivider()

                InspectorSection(title: "背景") {
                    let sourcePage = editing.page
                    let placements = sourcePage.placements(in: composition.snapshot, assets: assets)
                    let photoIDs = sourcePage.slots.compactMap(\.assetID)
                    let colorAssets = photoIDs.compactMap { assets[$0] }
                    let colorContributions: [ColorAssist.Contribution] = zip(sourcePage.slots, placements).compactMap { slot, placement in
                        guard let assetID = slot.assetID, let asset = assets[assetID], let rect = placement.image else { return nil }
                        return ColorAssist.Contribution(asset: asset, area: Double(rect.width * rect.height))
                    }
                    let background = composition.snapshot.background

                    HStack(spacing: WorkspaceTokens.gap) {
                        ColorSwatchButton(
                            title: "浅灰白",
                            color: BackgroundColor.paper.swiftUIColor,
                            selected: background == .paper
                        ) { composition.setBackground(.paper, undo: undo) }

                        ColorSwatchButton(
                            title: "深炭灰",
                            color: BackgroundColor.charcoal.swiftUIColor,
                            selected: background == .charcoal
                        ) { composition.setBackground(.charcoal, undo: undo) }

                        ColorPicker("自定义颜色", selection: Binding(
                            get: { background.swiftUIColor },
                            set: { color in
                                if let parsed = BackgroundColor(swiftUIColor: color) {
                                    composition.setBackground(parsed, undo: undo)
                                }
                            }
                        ), supportsOpacity: false)
                        .labelsHidden()
                        .help("自定义颜色")

                        Spacer(minLength: 0)

                        PhotoBackgroundControl(contributions: colorContributions, hasPhotos: !photoIDs.isEmpty, colors: colors) { color in
                            editing.applyPhotoBackground(color, from: sourcePage, replacing: background, undo: undo)
                        }
                        .frame(maxWidth: 108)
                        .id(sourcePage)

                        Button {
                            editing.pickingColor.toggle()
                        } label: {
                            Image(systemName: "eyedropper")
                                .foregroundStyle(editing.pickingColor ? Color.accentColor : .primary)
                        }
                        .controlSize(.small)
                        .disabled(colorAssets.isEmpty)
                        .help(editing.pickingColor ? "退出画布取色" : "从画布取色")
                        .accessibilityLabel(editing.pickingColor ? "取消取色" : "从画布取色")
                    }

                    PaperMaterialControls(composition: composition)
                }

                InspectorDivider()

                InspectorSection(title: "输出") {
                    HStack {
                        Text("保留 HDR")
                            .font(.callout)
                        Spacer(minLength: 0)
                        Toggle("保留 HDR", isOn: Binding(
                            get: { composition.snapshot.preservesHDR },
                            set: { composition.setPreservesHDR($0, undo: undo) }
                        ))
                        .labelsHidden()
                        .toggleStyle(.switch)
                        .controlSize(.small)
                        .accessibilityIdentifier("preserveHDR")
                    }
                }
            }
            .padding(.vertical, WorkspaceTokens.unit)
        }
        .scrollEdgeEffectStyle(.soft, for: .vertical)
        .sidebarMaterial()
    }

    private func presetSelector(active: PublicationPreset) -> some View {
        HStack(spacing: WorkspaceTokens.gap) {
            presetTile(.xiaohongshu, title: "小红书", ratio: "3:4", frameSize: CGSize(width: 12, height: 16), active: active)
            presetTile(.moments, title: "朋友圈", ratio: "1:1", frameSize: CGSize(width: 14, height: 14), active: active)
            presetTile(.custom, title: "自定义", ratio: "自由", frameSize: nil, active: active)
        }
    }

    private func presetTile(
        _ preset: PublicationPreset,
        title: String,
        ratio: String,
        frameSize: CGSize?,
        active: PublicationPreset
    ) -> some View {
        let selected = active == preset
        return SelectableTile(selected: selected) {
            composition.setPreset(preset, undo: undo)
        } content: {
            VStack(spacing: 4) {
                Group {
                    if let frameSize {
                        RoundedRectangle(cornerRadius: 2.5, style: .continuous)
                            .strokeBorder(selected ? Color.accentColor : Color.secondary, lineWidth: 1.5)
                            .frame(width: frameSize.width, height: frameSize.height)
                    } else {
                        Image(systemName: "slider.horizontal.3")
                            .font(.caption.weight(.medium))
                            .foregroundStyle(selected ? Color.accentColor : .secondary)
                    }
                }
                .frame(height: 16)

                Text(title)
                    .font(.caption.weight(selected ? .semibold : .medium))
                    .foregroundStyle(.primary)
                    .lineLimit(1)

                Text(ratio)
                    .font(.caption2)
                    .monospacedDigit()
                    .foregroundStyle(selected ? Color.accentColor : .secondary)
            }
            .padding(.vertical, 6)
            .padding(.horizontal, 4)
        }
        .accessibilityLabel("\(preset.title) \(ratio)")
        .accessibilityAddTraits(selected ? .isSelected : [])
    }

    private func spacing(_ label: String, _ key: WritableKeyPath<Arrangement, Double>) -> some View {
        let canvas = composition.snapshot.canvas
        let height = Double(canvas.height)
        let pixels = Binding(
            get: {
                let snapshot = composition.snapshot
                return (snapshot.arrangement[keyPath: key] * Double(snapshot.canvas.height)).rounded()
            },
            set: { value in
                guard composition.snapshot.canvas == canvas else { return }
                WorkspaceMotion.withoutAnimation {
                    composition.setSpacing(key, pixels: value, undo: undo)
                }
            }
        )
        return HStack(spacing: WorkspaceTokens.gap) {
            Text(label)
                .font(.caption)
                .foregroundStyle(.secondary)
                .frame(width: 40, alignment: .leading)
            Slider(value: pixels, in: 0...(PageLayout.maxSpacing * height).rounded(.down), step: 1) {
                Text(label)
            } onEditingChanged: { isEditing in
                composition.spacingGesture(isEditing, undo: undo)
            }
            .labelsHidden()
            .controlSize(.small)
            .frame(maxWidth: .infinity)
            TextField(label, value: pixels, format: .number.precision(.fractionLength(0)).grouping(.never))
                .labelsHidden()
                .textFieldStyle(.roundedBorder)
                .controlSize(.small)
                .multilineTextAlignment(.trailing)
                .monospacedDigit()
                .frame(width: 46)
            Text("px")
                .font(.caption)
                .foregroundStyle(.secondary)
        }
    }
}
