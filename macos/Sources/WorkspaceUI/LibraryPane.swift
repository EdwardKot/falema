import SwiftUI

struct LibraryPane: View {
    private static let defaultFolderHeight: Double = 142

    let library: AssetLibrary
    let images: PreviewImages
    let usage: StagedPhotoUsage
    let dragSession: PhotoDragSession
    let openFolder: () -> Void
    let place: (URL) -> Void
    let showPage: (UUID) -> Void
    @Binding var selection: URL?
    @State private var filter = GalleryFilter()
    @AppStorage("workspace.folderHeight") private var folderHeight: Double = Self.defaultFolderHeight

    var body: some View {
        GeometryReader { proxy in
            let limit = max(84, proxy.size.height - 147)
            let height = min(CGFloat(folderHeight), limit)
            VStack(spacing: 0) {
                folders.frame(height: height)
                PaneDivider(
                    axis: .vertical,
                    label: "调整文件夹区域高度",
                    size: height,
                    bounds: 84...limit,
                    direction: 1,
                    defaultSize: CGFloat(Self.defaultFolderHeight)
                ) { folderHeight = Double($0) }
                gallery.frame(maxHeight: .infinity)
            }
        }
        .sidebarMaterial()
        .accessibilityIdentifier("library")
    }

    private var folders: some View {
        VStack(spacing: 0) {
            PaneHeader(title: "文件夹") {
                Button(action: openFolder) { Image(systemName: "folder.badge.plus") }
                    .help("打开素材文件夹")
                    .accessibilityLabel("打开素材文件夹")
                    .accessibilityIdentifier("openFolder")
                Button { library.refresh() } label: { Image(systemName: "arrow.clockwise") }
                    .help("刷新文件夹")
                    .accessibilityLabel("刷新文件夹")
                    .disabled(library.selectedFolder == nil || library.loadingFolder != nil)
            }
            .buttonStyle(.borderless)

            FolderTree(library: library) { folder in
                selection = nil
                library.select(folder)
            }
        }
    }

    private var gallery: some View {
        let shownAssets = filter.apply(to: library.visibleAssets, counts: usage.counts, tones: nil)
        let isLoading = library.loadingFolder != nil
        return VStack(spacing: 0) {
            PaneHeader(title: "素材", countText: isLoading ? nil : "\(shownAssets.count) 张") {
                if isLoading {
                    ProgressView().controlSize(.small).accessibilityLabel("正在载入素材")
                } else if !library.visibleAssets.isEmpty {
                    Picker("使用状态", selection: $filter.usage) {
                        ForEach(GalleryFilter.Usage.allCases, id: \.self) { Text($0.rawValue).tag($0) }
                    }
                    .labelsHidden()
                    .controlSize(.small)
                    .fixedSize()
                    .accessibilityLabel("按使用状态筛选")
                }
            }

            if let error = library.error {
                Text(error).font(.caption).foregroundStyle(.secondary).padding(.horizontal, WorkspaceTokens.sectionGap)
            }

            if library.visibleAssets.isEmpty {
                VStack {
                    Spacer()
                    if library.selectedFolder == nil {
                        Button("打开文件夹…", systemImage: "folder", action: openFolder)
                    } else if library.loadingFolder == nil {
                        Text("这个文件夹没有可读取的照片").foregroundStyle(.secondary).font(.callout)
                    }
                    Spacer()
                }
                .frame(maxWidth: .infinity)
            } else if shownAssets.isEmpty {
                ContentUnavailableView("没有匹配的照片", systemImage: "photo.on.rectangle")
                    .font(.caption)
            } else {
                LibraryGrid(assets: shownAssets, images: images, usage: usage, dragSession: dragSession,
                            place: place, showPage: showPage, selection: $selection)
            }
        }
    }
}
