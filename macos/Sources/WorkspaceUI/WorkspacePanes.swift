import SwiftUI

struct WorkspacePanes<Library: View, Editor: View, Inspector: View, Staging: View>: View {
    let showsLibrary: Bool
    let showsInspector: Bool
    var hasStagedPages: Bool = false
    @ViewBuilder let library: () -> Library
    @ViewBuilder let editor: () -> Editor
    @ViewBuilder let inspector: () -> Inspector
    @ViewBuilder let staging: () -> Staging

    @AppStorage("workspace.libraryWidth") private var libraryWidth: Double = WorkspacePaneWidths.defaultLibraryWidth
    @AppStorage("workspace.inspectorWidth") private var inspectorWidth: Double = WorkspacePaneWidths.defaultInspectorWidth
    @AppStorage("workspace.inspectorSplitRatio.v2") private var inspectorHeightRatio: Double = WorkspacePaneWidths.defaultInspectorHeightRatio
    @State private var userAdjustedWhileEmpty = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        GeometryReader { proxy in
            let widths = WorkspacePaneWidths(
                window: proxy.size.width,
                library: showsLibrary ? CGFloat(libraryWidth) : nil,
                inspector: showsInspector ? CGFloat(inspectorWidth) : nil
            )
            HStack(spacing: 0) {
                if showsLibrary {
                    library()
                        .frame(width: widths.library)
                        .clipped()
                        .transition(reduceMotion ? .opacity : .move(edge: .leading).combined(with: .opacity))
                    PaneDivider(
                        axis: .horizontal,
                        label: "调整素材栏宽度",
                        size: widths.library,
                        bounds: widths.libraryBounds,
                        direction: 1,
                        defaultSize: CGFloat(WorkspacePaneWidths.defaultLibraryWidth)
                    ) { libraryWidth = Double($0) }
                }
                editor().frame(maxWidth: .infinity, maxHeight: .infinity)
                if showsInspector {
                    PaneDivider(
                        axis: .horizontal,
                        label: "调整右栏宽度",
                        size: widths.inspector,
                        bounds: widths.inspectorBounds,
                        direction: -1,
                        defaultSize: CGFloat(WorkspacePaneWidths.defaultInspectorWidth)
                    ) { inspectorWidth = Double($0) }
                    rightPane(height: proxy.size.height)
                        .frame(width: widths.inspector)
                        .transition(reduceMotion ? .opacity : .move(edge: .trailing).combined(with: .opacity))
                }
            }
            .animation(WorkspaceMotion.snappy(reduceMotion: reduceMotion), value: showsLibrary)
            .animation(WorkspaceMotion.snappy(reduceMotion: reduceMotion), value: showsInspector)
            .onChange(of: hasStagedPages) { _, hasPages in
                if !hasPages { userAdjustedWhileEmpty = false }
            }
        }
        .frame(minWidth: WorkspacePaneWidths.minimumWindowWidth, minHeight: 540)
    }

    private func rightPane(height: CGFloat) -> some View {
        let split = WorkspaceRightSplit(
            totalHeight: height,
            hasStagedPages: hasStagedPages,
            userAdjustedWhileEmpty: userAdjustedWhileEmpty,
            savedRatio: inspectorHeightRatio
        )
        return VStack(spacing: 0) {
            inspector()
                .frame(height: split.inspectorHeight)
                .clipped()
            PaneDivider(
                axis: .vertical,
                label: "调整待渲染区高度",
                size: split.inspectorHeight,
                bounds: split.bounds,
                direction: 1,
                defaultSize: split.defaultInspectorHeight
            ) { newHeight in
                if !hasStagedPages { userAdjustedWhileEmpty = true }
                inspectorHeightRatio = Double(newHeight / split.usableHeight)
            }
            staging()
                .frame(maxHeight: .infinity)
                .clipped()
        }
        .animation(WorkspaceMotion.snappy(reduceMotion: reduceMotion), value: hasStagedPages)
    }
}

/// Pure vertical split calculator for the right sidebar so Inspector sections stay fully visible
/// when the staging queue is empty, and expand smoothly once staged pages exist.
struct WorkspaceRightSplit {
    static let minimumInspectorHeight: CGFloat = 220
    static let emptyStagingHeight: CGFloat = 120
    static let minimumPopulatedStagingHeight: CGFloat = 168

    let usableHeight: CGFloat
    let bounds: ClosedRange<CGFloat>
    let defaultInspectorHeight: CGFloat
    let inspectorHeight: CGFloat

    init(
        totalHeight: CGFloat,
        hasStagedPages: Bool,
        userAdjustedWhileEmpty: Bool,
        savedRatio: Double
    ) {
        let usable = max(1, totalHeight - PaneDivider.thickness)
        let minStaging = hasStagedPages ? Self.minimumPopulatedStagingHeight : Self.emptyStagingHeight
        let upperLimit = max(Self.minimumInspectorHeight, usable - minStaging)
        let clampBounds = Self.minimumInspectorHeight...upperLimit

        let defaultHeight: CGFloat
        if !hasStagedPages {
            defaultHeight = upperLimit
        } else {
            defaultHeight = min(upperLimit, max(Self.minimumInspectorHeight, usable * CGFloat(WorkspacePaneWidths.defaultInspectorHeightRatio)))
        }

        let resolved: CGFloat
        if !hasStagedPages && !userAdjustedWhileEmpty {
            resolved = upperLimit
        } else {
            resolved = min(upperLimit, max(Self.minimumInspectorHeight, usable * CGFloat(savedRatio)))
        }

        self.usableHeight = usable
        self.bounds = clampBounds
        self.defaultInspectorHeight = defaultHeight
        self.inspectorHeight = resolved
    }
}

struct WorkspacePaneWidths {
    static let defaultLibraryWidth: Double = 250
    static let defaultInspectorWidth: Double = 304
    /// Keeps all inspector sections comfortably visible even when the staging queue has items.
    static let defaultInspectorHeightRatio: Double = 0.70
    static let minimumEditorWidth: CGFloat = 355
    private static let minimumLibraryWidth: CGFloat = 216
    private static let minimumInspectorWidth: CGFloat = 270
    static let minimumWindowWidth = minimumEditorWidth + minimumLibraryWidth + minimumInspectorWidth + 2 * PaneDivider.thickness

    let library: CGFloat
    let inspector: CGFloat
    let libraryBounds: ClosedRange<CGFloat>
    let inspectorBounds: ClosedRange<CGFloat>

    init(window: CGFloat, library requestedLibrary: CGFloat?, inspector requestedInspector: CGFloat?) {
        let visibleLibraryMinimum = requestedLibrary == nil ? 0 : Self.minimumLibraryWidth
        let dividerCount: CGFloat = (requestedLibrary == nil ? 0 : 1) + (requestedInspector == nil ? 0 : 1)
        let sideSpace = window - Self.minimumEditorWidth - dividerCount * PaneDivider.thickness

        let inspectorLimit = max(Self.minimumInspectorWidth, min(440, sideSpace - visibleLibraryMinimum))
        inspectorBounds = Self.minimumInspectorWidth...inspectorLimit
        inspector = requestedInspector.map { min(inspectorLimit, max(Self.minimumInspectorWidth, $0)) } ?? 0

        let libraryLimit = max(Self.minimumLibraryWidth, min(430, sideSpace - inspector))
        libraryBounds = Self.minimumLibraryWidth...libraryLimit
        library = requestedLibrary.map { min(libraryLimit, max(Self.minimumLibraryWidth, $0)) } ?? 0
    }
}
