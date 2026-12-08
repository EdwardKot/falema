import Foundation
import Testing
@testable import CollageWorkspace

/// The same fixtures are used by Android `LayoutExchangeTest`, so both clients read a layout identically.
struct LayoutExchangeTests {
    static let specExample = """
    {
      "format": "flm-layout",
      "version": 1,
      "name": "三图杂志",
      "canvas": { "aspectRatio": [3, 4] },
      "photos": [
        { "x": 0.06, "y": 0.05, "width": 0.88, "height": 0.42 },
        { "x": 0.06, "y": 0.5, "width": 0.43, "height": 0.45 },
        { "x": 0.51, "y": 0.5, "width": 0.43, "height": 0.45, "rotation": 0 }
      ],
      "background": { "color": "#F7F3EC", "paper": "plain", "paperStrength": 1 }
    }
    """

    static let chattyAIReply = """
    好的，这是我分析出的版式：
    ```json
    {"canvas":{"aspectRatio":[1,1],"grid":true},"photos":[
      {"x":-0.01,"y":0.1,"width":0.5,"height":0.8,"rotation":12,"shadow":true},
      {"x":0.52,"y":0.1,"width":0.49,"height":0.8,"fit":"cover"}],
     "background":{"color":"teal","paper":"cotton","paperStrength":0.4},"mood":"calm"}
    ```
    希望对你有帮助！
    """

    @Test func readsTheSpecExampleExactly() throws {
        let imported = try LayoutExchange.decode(Self.specExample)
        let document = imported.document
        #expect(imported.notices.isEmpty)
        #expect(document.name == "三图杂志")
        #expect(document.canvas.aspect == CanvasAspect(width: 3, height: 4))
        #expect(document.frames == [
            FreePhotoFrame(x: 0.06, y: 0.05, width: 0.88, height: 0.42),
            FreePhotoFrame(x: 0.06, y: 0.5, width: 0.43, height: 0.45),
            FreePhotoFrame(x: 0.51, y: 0.5, width: 0.43, height: 0.45),
        ])
        #expect(LayoutExchange.hex(try #require(document.canvas.background)) == "#F7F3EC")
        #expect(document.canvas.material == .plain)
        #expect(document.canvas.paperStrength == 1)
    }

    @Test func toleratesProseReservedFieldsAndSmallOvershoot() throws {
        let imported = try LayoutExchange.decode(Self.chattyAIReply)
        let document = imported.document
        #expect(document.name == LayoutExchange.defaultName)
        #expect(document.canvas.aspect.ratio == 1)
        #expect(document.frames[0].x == 0 && abs(document.frames[0].width - 0.49) < 1e-9)
        #expect(abs(document.frames[1].width - 0.48) < 1e-9)
        #expect(document.canvas.background == nil)
        #expect(document.canvas.material == .cotton && document.canvas.paperStrength == 0.4)
        #expect(imported.notices == [
            "第 1、2 个照片框略超出画布，已收回画布内。",
            "第 1 个照片框带旋转，暂不支持，已按 0° 导入。",
            "第 2 个照片框要求裁切填满，暂按完整显示。",
            "以下内容暂不支持或无法识别，已忽略：mood、canvas.grid、photos[].shadow、background.color。",
        ])
    }

    @Test func rejectsWhatCannotBeLaidOut() {
        let cases: [(String, String)] = [
            ("没有括号", "没有找到版式内容"),
            ("{ \"canvas\": ", "没有找到版式内容"),
            ("{ \"canvas\": [ }", "不是有效的 JSON"),
            (#"{"format":"other","canvas":{"aspectRatio":[1,1]},"photos":[{"x":0,"y":0,"width":1,"height":1}]}"#, "不是「发了吗」的版式"),
            (#"{"version":2,"canvas":{"aspectRatio":[1,1]},"photos":[{"x":0,"y":0,"width":1,"height":1}]}"#, "第 2 版"),
            (#"{"photos":[{"x":0,"y":0,"width":1,"height":1}]}"#, "缺少 canvas.aspectRatio"),
            (#"{"canvas":{"aspectRatio":[1,5]},"photos":[{"x":0,"y":0,"width":1,"height":1}]}"#, "超出支持范围"),
            (#"{"canvas":{"aspectRatio":[1,1]},"photos":[]}"#, "1 到 12 个照片框"),
            (#"{"canvas":{"aspectRatio":[1,1]},"photos":[{"x":0,"y":0,"width":1}]}"#, "缺少有效的 height"),
            (#"{"canvas":{"aspectRatio":[1,1]},"photos":[{"x":0.5,"y":0,"width":0.6,"height":1}]}"#, "超出画布"),
            (#"{"canvas":{"aspectRatio":[1,1]},"photos":[{"x":0,"y":0,"width":0.005,"height":1}]}"#, "太小"),
        ]
        for (text, expected) in cases {
            #expect(throws: LayoutExchange.ImportError.self) { try LayoutExchange.decode(text) }
            do {
                _ = try LayoutExchange.decode(text)
            } catch {
                #expect(error.localizedDescription.contains(expected), "\(text) → \(error.localizedDescription)")
            }
        }
    }

    @MainActor @Test func exportRoundTripsAndApplyingIsOneUndoableStep() throws {
        let model = Composition()
        let page = model.snapshot.draft
        #expect(model.setTemplate(.free, page: page.id, undo: nil))
        let photo = URL(fileURLWithPath: "/sample.jpg")
        model.place(photo, page: page.id, slot: model.snapshot.draft.slots[0].id, undo: nil)

        // Exported text reads back as the same layout.
        let exported = LayoutExchange.document(for: model.snapshot.draft, in: model.snapshot, assets: [:], name: "我的版式")
        #expect(exported.canvas.aspect == CanvasAspect(width: 3, height: 4))
        let reread = try LayoutExchange.decode(LayoutExchange.encode(exported))
        #expect(reread.notices.isEmpty)
        #expect(reread.document.name == "我的版式")
        #expect(reread.document.canvas == exported.canvas)
        for (a, b) in zip(reread.document.frames, exported.frames) {
            #expect(abs(a.x - b.x) < 1e-4 && abs(a.y - b.y) < 1e-4 && abs(a.width - b.width) < 1e-4 && abs(a.height - b.height) < 1e-4)
        }

        // A square imported layout switches the 3:4 canvas to a 1920 × 1920 custom canvas.
        let suite = UUID().uuidString
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        let library = PageTemplateLibrary(defaults: defaults)
        let square = try LayoutExchange.decode(Self.chattyAIReply.replacingOccurrences(of: "\"teal\"", with: "\"#202428\""))
        let template = try #require(try library.save(imported: square.document, name: "方形双拼"))
        #expect(PageTemplateLibrary(defaults: defaults).templates.first?.canvas == square.document.canvas)

        let before = model.snapshot
        let undo = UndoManager()
        undo.groupsByEvent = false
        undo.beginUndoGrouping()
        model.applyPageTemplate(template.definition, canvas: template.canvas, to: model.snapshot.draft, undo: undo)
        undo.endUndoGrouping()
        #expect(undo.undoActionName == "应用版式")
        #expect(model.snapshot.preset == .custom)
        #expect(model.snapshot.canvas == PixelSize(width: 1920, height: 1920))
        #expect(LayoutExchange.hex(model.snapshot.background) == "#202428")
        #expect(model.snapshot.material == .cotton && model.snapshot.paperStrength == 0.4)
        #expect(model.snapshot.draft.template == .free && model.snapshot.draft.slots.count == 2)
        #expect(model.snapshot.draft.slots[0].assetID == photo)
        undo.undo()
        #expect(model.snapshot == before)

        // The same proportion keeps the publication preset.
        let tall = try LayoutExchange.decode(Self.specExample)
        model.applyPageTemplate(
            PageTemplateDefinition(layout: .free, frames: tall.document.frames), canvas: tall.document.canvas,
            to: model.snapshot.draft, undo: nil
        )
        #expect(model.snapshot.preset == .xiaohongshu && model.snapshot.canvas == before.canvas)
    }
}
