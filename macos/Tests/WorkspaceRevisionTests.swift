import AppKit
import Foundation
import SwiftUI
import Testing
@testable import CollageWorkspace

struct WorkspaceRevisionTests {
    @MainActor @Test func workspaceHostingViewLaysOutInAnOffscreenAppKitWindow() {
        let library = AssetLibrary()
        let composition = Composition()
        let images = PreviewImages()
        let colors = ColorAssist(images: images)
        let workspace = WorkspaceView(
            library: library, composition: composition, images: images, export: ExportSession(),
            presets: CustomPresetLibrary(), colors: colors,
            pairing: PhotoPairing(colors: colors), project: ProjectSession(),
            editing: WorkspaceEditing(composition: composition, library: library)
        )
        let window = NSWindow(
            contentRect: NSRect(x: 0, y: 0, width: 1260, height: 820),
            styleMask: [.titled, .resizable], backing: .buffered, defer: true
        )
        window.isReleasedWhenClosed = false
        window.isRestorable = false
        defer { window.close() }
        let host = NSHostingController(rootView: workspace)
        window.contentViewController = host

        let sizes = [
            NSSize(width: WorkspacePaneWidths.minimumWindowWidth, height: 540),
            NSSize(width: 1260, height: 820),
            NSSize(width: 1440, height: 660),
        ]
        for _ in 0..<4 {
            for size in sizes {
                window.setContentSize(size)
                host.view.updateConstraintsForSubtreeIfNeeded()
                host.view.layoutSubtreeIfNeeded()
                #expect(host.view.bounds.size == size)
            }
        }
    }

    @Test func windowResizeKeepsRoomForTheEditorWithEitherSidebar() {
        let minimum = WorkspacePaneWidths.minimumWindowWidth
        let visibility: [CGFloat?] = [nil, 0, 320, 900]

        for width in [minimum, minimum + 100, minimum + 700] {
            for library in visibility {
                for inspector in visibility {
                    let widths = WorkspacePaneWidths(window: width, library: library, inspector: inspector)
                    let dividers = (library == nil ? 0 : PaneDivider.thickness) + (inspector == nil ? 0 : PaneDivider.thickness)
                    #expect(width - widths.library - widths.inspector - dividers >= WorkspacePaneWidths.minimumEditorWidth)
                    #expect(library == nil ? widths.library == 0 : widths.libraryBounds.contains(widths.library))
                    #expect(inspector == nil ? widths.inspector == 0 : widths.inspectorBounds.contains(widths.inspector))
                }
            }
        }

        let compact = WorkspacePaneWidths(window: minimum, library: 310, inspector: 350)
        let expanded = WorkspacePaneWidths(window: minimum + 300, library: 310, inspector: 350)
        #expect(compact.library == 216 && compact.inspector == 270)
        #expect(expanded.library == 310 && expanded.inspector == 350)
    }

    @MainActor @Test func clearCanvasAndBatchUndoIndependently() {
        let model = Composition()
        let undo = UndoManager()
        undo.groupsByEvent = false
        let photo = URL(fileURLWithPath: "/sample.jpg")
        let page = model.snapshot.draft
        for slot in page.slots { model.place(photo, page: page.id, slot: slot.id, undo: nil) }
        model.stageDraft(undo: nil)
        let staged = model.snapshot.stagedPages[0]
        let draft = model.snapshot.draft
        model.place(photo, page: draft.id, slot: draft.slots[0].id, undo: nil)

        undo.beginUndoGrouping()
        model.clearPage(staged.id, undo: undo)
        undo.endUndoGrouping()
        #expect(model.usage.isEmpty)
        #expect(model.snapshot.stagedPages[0].id == staged.id)
        #expect(model.snapshot.draft.slots[0].assetID == photo)
        undo.undo()
        #expect(model.snapshot.stagedPages == [staged])
        #expect(model.usage[photo] == 2)

        undo.beginUndoGrouping()
        model.clearStaging(undo: undo)
        undo.endUndoGrouping()
        #expect(model.snapshot.stagedPages.isEmpty)
        #expect(model.usage.isEmpty)
        #expect(model.snapshot.draft.slots[0].assetID == photo)
        undo.undo()
        #expect(model.snapshot.stagedPages == [staged])
        #expect(model.usage[photo] == 2)
    }

    @MainActor @Test func endingAnInterruptedSpacingDragDoesNotRegisterAStaleBatchUndo() {
        let model = Composition()
        let undo = UndoManager()
        undo.groupsByEvent = false
        let photo = URL(fileURLWithPath: "/sample.jpg")
        for slot in model.snapshot.draft.slots {
            model.place(photo, page: model.snapshot.draft.id, slot: slot.id, undo: nil)
        }
        model.stageDraft(undo: nil)
        let original = model.snapshot

        model.spacingGesture(true, undo: undo)
        model.setSpacing(\.gap, pixels: 48, undo: undo)
        undo.beginUndoGrouping()
        model.clearStaging(undo: undo)
        undo.endUndoGrouping()
        let cleared = model.snapshot
        undo.beginUndoGrouping()
        model.spacingGesture(false, undo: undo)
        model.setBackground(.charcoal, undo: undo)
        undo.endUndoGrouping()

        #expect(undo.undoActionName == "背景色")
        undo.undo()
        #expect(model.snapshot == cleared)
        #expect(undo.undoActionName == "清空待渲染")
        undo.undo()
        #expect(model.snapshot == original)
        undo.redo()
        #expect(model.snapshot == cleared)
        #expect(model.usage.isEmpty)
    }

    @MainActor @Test func delayedBackgroundColorRespectsTheActivePageAndManualSelection() {
        let model = Composition()
        let editing = WorkspaceEditing(composition: model, library: AssetLibrary())
        let photo = URL(fileURLWithPath: "/sample.jpg")
        for slot in model.snapshot.draft.slots {
            model.place(photo, page: model.snapshot.draft.id, slot: slot.id, undo: nil)
        }
        let source = model.snapshot.draft
        model.stageDraft(undo: nil)
        let sampled = BackgroundColor(red: 0.3, green: 0.4, blue: 0.5)

        editing.applyPhotoBackground(sampled, from: source, replacing: .paper, undo: nil)
        #expect(model.snapshot.background == .paper)
        editing.choosePage(source.id)
        model.setBackground(.charcoal, undo: nil)
        editing.applyPhotoBackground(sampled, from: source, replacing: .paper, undo: nil)
        #expect(model.snapshot.background == .charcoal)

        model.clearPage(source.id, undo: nil)
        editing.applyPhotoBackground(sampled, from: source, replacing: .charcoal, undo: nil)
        #expect(model.snapshot.background == .charcoal)
        for slot in source.slots { model.place(photo, page: source.id, slot: slot.id, undo: nil) }
        editing.applyPhotoBackground(sampled, from: source, replacing: .charcoal, undo: nil)
        #expect(model.snapshot.background == sampled)

        let otherPhoto = URL(fileURLWithPath: "/suggested.jpg")
        model.place(otherPhoto, page: source.id, slot: source.slots[0].id, undo: nil)
        editing.applyPhotoBackground(.paper, from: source, replacing: sampled, undo: nil)
        #expect(model.snapshot.background == sampled)
    }

    @MainActor @Test func customPresetsPersistAndRestoreEditableParameters() throws {
        let model = Composition()
        let suite = UUID().uuidString
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        let library = CustomPresetLibrary(defaults: defaults)
        model.setPreset(.custom, undo: nil)
        #expect(model.snapshot.canvas == PublicationPreset.xiaohongshu.canvas)
        model.setCanvasWidth(1600, undo: nil)
        model.setCanvasHeight(1000, undo: nil)
        model.setSpacing(\.gap, pixels: 42, undo: nil)
        model.setBackground(.charcoal, undo: nil)
        try library.save("横幅", from: model.snapshot)

        let restored = CustomPresetLibrary(defaults: defaults)
        let preset = try #require(restored.presets.first)
        model.setPreset(.moments, undo: nil)
        model.setBackground(.paper, undo: nil)
        model.applyPreset(preset, undo: nil)
        #expect(model.snapshot.preset == .custom)
        #expect(model.snapshot.canvas == PixelSize(width: 1600, height: 1000))
        #expect(model.snapshot.arrangement.gap == 0.042)
        #expect(model.snapshot.background == .charcoal)
        try library.save("横幅", from: model.snapshot)
        #expect(library.presets.map(\.id) == [preset.id])
    }

    @Test func separateBatchNamesEvenWithinOneMillisecond() {
        let instant = Date(timeIntervalSince1970: 0.123)
        let first = ExportBatchName.make(at: instant)
        let second = ExportBatchName.make(at: instant)
        #expect(first != second)
        #expect(first.hasPrefix("19700101-000000-123-"))
        let page = CollagePage.empty(slotCount: 2)
        #expect(ExportPage(number: 7, page: page, batchPrefix: first).fileName == "\(first)-07.jpg")
    }

    @Test func hairlineDividerAndLuminanceTokensMatchDesignPlan() {
        #expect(PaneDivider.thickness == 1)
        #expect(PaneDivider.hitThickness >= 9)
        #expect(WorkspaceTokens.isLightSurface(
            red: BackgroundColor.paper.red,
            green: BackgroundColor.paper.green,
            blue: BackgroundColor.paper.blue
        ))
        #expect(!WorkspaceTokens.isLightSurface(
            red: BackgroundColor.charcoal.red,
            green: BackgroundColor.charcoal.green,
            blue: BackgroundColor.charcoal.blue
        ))

        // Empty staging queue stays compact so all inspector sections remain visible without clipping.
        let emptyDefault = WorkspaceRightSplit(
            totalHeight: 760,
            hasStagedPages: false,
            userAdjustedWhileEmpty: false,
            savedRatio: 0.54
        )
        #expect(emptyDefault.inspectorHeight >= 600)
        #expect(emptyDefault.usableHeight - emptyDefault.inspectorHeight == WorkspaceRightSplit.emptyStagingHeight)

        // Populated staging queue reserves comfortable space for cards while keeping inspector visible.
        let populated = WorkspaceRightSplit(
            totalHeight: 760,
            hasStagedPages: true,
            userAdjustedWhileEmpty: false,
            savedRatio: WorkspacePaneWidths.defaultInspectorHeightRatio
        )
        #expect(populated.inspectorHeight >= 500)
        #expect(populated.usableHeight - populated.inspectorHeight >= WorkspaceRightSplit.minimumPopulatedStagingHeight)
    }
}
