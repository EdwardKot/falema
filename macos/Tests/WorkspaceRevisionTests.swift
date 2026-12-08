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
            pairing: PhotoPairing(), project: ProjectSession(),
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
        model.setBackground(.charcoal, page: model.snapshot.draft.id, undo: undo)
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

    @MainActor @Test func delayedPhotoBackgroundOnlyLandsOnTheUnchangedSourcePage() {
        let model = Composition()
        let editing = WorkspaceEditing(composition: model, library: AssetLibrary())
        let photo = URL(fileURLWithPath: "/sample.jpg")
        for slot in model.snapshot.draft.slots {
            model.place(photo, page: model.snapshot.draft.id, slot: slot.id, undo: nil)
        }
        let source = model.snapshot.draft
        model.stageDraft(undo: nil)
        let sampled = PhotoBackground(color: BackgroundColor(red: 0.3, green: 0.4, blue: 0.5))

        // The user moved on to the new draft before sampling finished.
        editing.applyPhotoBackground(sampled, from: source, undo: nil)
        #expect(model.snapshot.page(source.id)?.photoBackground == nil)
        editing.choosePage(source.id)
        editing.applyPhotoBackground(sampled, from: source, undo: nil)
        #expect(model.snapshot.page(source.id)?.photoBackground == sampled)
        #expect(model.snapshot.background(for: model.snapshot.page(source.id)!) == sampled.color)
        #expect(model.snapshot.background == .paper)

        // A swatch replaces the page's sampled colour; a stale sample cannot bring it back.
        let sampledPage = model.snapshot.page(source.id)!
        model.setBackground(.charcoal, page: source.id, undo: nil)
        #expect(model.snapshot.page(source.id)?.photoBackground == nil)
        editing.applyPhotoBackground(sampled, from: sampledPage, undo: nil)
        #expect(model.snapshot.page(source.id)?.photoBackground == nil)

        // Emptying a page drops whatever it derived from its photos.
        editing.applyPhotoBackground(sampled, from: model.snapshot.page(source.id)!, undo: nil)
        model.clearPage(source.id, undo: nil)
        #expect(model.snapshot.page(source.id)?.photoBackground == nil)
        model.setPhotoBackground(sampled, page: source.id, undo: nil)
        #expect(model.snapshot.page(source.id)?.photoBackground == nil)
    }

    @MainActor @Test func everyNewSetStartsOnTheBaseBackground() throws {
        let model = Composition()
        let first = URL(fileURLWithPath: "/a.jpg")
        let second = URL(fileURLWithPath: "/b.jpg")
        let draft = model.snapshot.draft
        for slot in draft.slots { model.place(first, page: draft.id, slot: slot.id, undo: nil) }
        let mat = PhotoBackground(
            color: BackgroundColor(red: 0.12, green: 0.1, blue: 0.09),
            backdrop: CanvasBackdrop(stops: [.charcoal, .paper], angle: 1, blobs: [])
        )
        model.setPhotoBackground(mat, page: draft.id, undo: nil)

        // Staging keeps the mat on the staged set and opens a plain draft for the next one.
        model.stageDraft(undo: nil)
        let staged = try #require(model.snapshot.stagedPages.first)
        #expect(staged.photoBackground == mat)
        #expect(model.snapshot.draft.photoBackground == nil)
        #expect(model.snapshot.backdrop(for: model.snapshot.draft) == nil)
        #expect(model.snapshot.background(for: model.snapshot.draft) == .paper)

        // Smart pairing or random pairing replacing the set also falls back to the base.
        let next = model.snapshot.draft
        for slot in next.slots { model.place(first, page: next.id, slot: slot.id, undo: nil) }
        model.setPhotoBackground(mat, page: next.id, undo: nil)
        let undo = UndoManager()
        undo.groupsByEvent = false
        undo.beginUndoGrouping()
        model.applyPair(Dictionary(uniqueKeysWithValues: next.slots.map { ($0.id, second) }),
                        to: next.id, action: "智能配对", undo: undo)
        undo.endUndoGrouping()
        #expect(model.snapshot.draft.photoBackground == nil)
        #expect(model.snapshot.page(staged.id)?.photoBackground == mat)
        undo.undo()
        #expect(model.snapshot.draft.photoBackground == mat)
    }

    @MainActor @Test func legacyProjectBackdropMovesOntoItsPages() throws {
        var state = CompositionSnapshot()
        let photo = URL(fileURLWithPath: "/a.jpg")
        for slot in state.draft.slots { state.setAsset(photo, at: SlotAddress(page: state.draft.id, slot: slot.id)) }
        var json = try #require(JSONSerialization.jsonObject(with: JSONEncoder().encode(state)) as? [String: Any])
        let fallback = BackgroundColor(red: 0.9, green: 0.88, blue: 0.85)
        let legacy = CanvasBackdrop(stops: [fallback, .paper], angle: 1, blobs: [])
        json["background"] = try JSONSerialization.jsonObject(with: JSONEncoder().encode(fallback))
        json["backdrop"] = try JSONSerialization.jsonObject(with: JSONEncoder().encode(legacy))
        var decoded = try JSONDecoder().decode(
            CompositionSnapshot.self, from: JSONSerialization.data(withJSONObject: json)
        )
        decoded.migrateLegacyBackdrop()
        #expect(decoded.background == .paper)
        #expect(decoded.draft.photoBackground == PhotoBackground(color: fallback, backdrop: legacy))
        let reencoded = try #require(
            JSONSerialization.jsonObject(with: JSONEncoder().encode(decoded)) as? [String: Any]
        )
        #expect(reencoded["backdrop"] == nil)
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
        model.setBackground(.charcoal, page: model.snapshot.draft.id, undo: nil)
        try library.save("横幅", from: model.snapshot)

        let restored = CustomPresetLibrary(defaults: defaults)
        let preset = try #require(restored.presets.first)
        model.setPreset(.moments, undo: nil)
        model.setBackground(.paper, page: model.snapshot.draft.id, undo: nil)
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
