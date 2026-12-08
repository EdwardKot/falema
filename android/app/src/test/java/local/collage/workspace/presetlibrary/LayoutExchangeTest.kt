package local.collage.workspace.presetlibrary

import local.collage.workspace.composition.CanvasAspect
import local.collage.workspace.composition.CanvasMaterial
import local.collage.workspace.composition.CompositionStore
import local.collage.workspace.composition.PublicationPreset
import local.collage.workspace.layout.FreePhotoFrame
import local.collage.workspace.layout.PageTemplate
import local.collage.workspace.layout.PageTemplateDefinition
import local.collage.workspace.layout.PixelSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.math.abs

/** Same fixtures and expectations as macOS `LayoutExchangeTests`, so both clients read a layout identically. */
class LayoutExchangeTest {
    private val specExample = """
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
    """.trimIndent()

    private val chattyAIReply = """
        好的，这是我分析出的版式：
        ```json
        {"canvas":{"aspectRatio":[1,1],"grid":true},"photos":[
          {"x":-0.01,"y":0.1,"width":0.5,"height":0.8,"rotation":12,"shadow":true},
          {"x":0.52,"y":0.1,"width":0.49,"height":0.8,"fit":"cover"}],
         "background":{"color":"teal","paper":"cotton","paperStrength":0.4},"mood":"calm"}
        ```
        希望对你有帮助！
    """.trimIndent()

    @Test
    fun readsTheSpecExampleExactly() {
        val imported = LayoutExchange.decode(specExample)
        val document = imported.document
        assertTrue(imported.notices.isEmpty())
        assertEquals("三图杂志", document.name)
        assertEquals(CanvasAspect(3.0, 4.0), document.canvas.aspect)
        assertEquals(
            listOf(
                FreePhotoFrame(0.06, 0.05, 0.88, 0.42),
                FreePhotoFrame(0.06, 0.5, 0.43, 0.45),
                FreePhotoFrame(0.51, 0.5, 0.43, 0.45),
            ),
            document.frames,
        )
        assertEquals("#F7F3EC", LayoutExchange.hex(document.canvas.background!!))
        assertEquals(CanvasMaterial.Plain, document.canvas.material)
        assertEquals(1.0, document.canvas.paperStrength!!, 0.0)
    }

    @Test
    fun toleratesProseReservedFieldsAndSmallOvershoot() {
        val imported = LayoutExchange.decode(chattyAIReply)
        val document = imported.document
        assertEquals(LayoutExchange.DEFAULT_NAME, document.name)
        assertEquals(1.0, document.canvas.aspect.ratio, 0.0)
        assertEquals(0.0, document.frames[0].x, 0.0)
        assertEquals(0.49, document.frames[0].width, 1e-9)
        assertEquals(0.48, document.frames[1].width, 1e-9)
        assertNull(document.canvas.background)
        assertEquals(CanvasMaterial.Cotton, document.canvas.material)
        assertEquals(0.4, document.canvas.paperStrength!!, 0.0)
        assertEquals(
            listOf(
                "第 1、2 个照片框略超出画布，已收回画布内。",
                "第 1 个照片框带旋转，暂不支持，已按 0° 导入。",
                "第 2 个照片框要求裁切填满，暂按完整显示。",
                "以下内容暂不支持或无法识别，已忽略：mood、canvas.grid、photos[].shadow、background.color。",
            ),
            imported.notices,
        )
    }

    @Test
    fun rejectsWhatCannotBeLaidOut() {
        val cases = listOf(
            "没有括号" to "没有找到版式内容",
            "{ \"canvas\": " to "没有找到版式内容",
            "{ \"canvas\": [ }" to "不是有效的 JSON",
            """{"format":"other","canvas":{"aspectRatio":[1,1]},"photos":[{"x":0,"y":0,"width":1,"height":1}]}""" to "不是「发了吗」的版式",
            """{"version":2,"canvas":{"aspectRatio":[1,1]},"photos":[{"x":0,"y":0,"width":1,"height":1}]}""" to "第 2 版",
            """{"photos":[{"x":0,"y":0,"width":1,"height":1}]}""" to "缺少 canvas.aspectRatio",
            """{"canvas":{"aspectRatio":[1,5]},"photos":[{"x":0,"y":0,"width":1,"height":1}]}""" to "超出支持范围",
            """{"canvas":{"aspectRatio":[1,1]},"photos":[]}""" to "1 到 12 个照片框",
            """{"canvas":{"aspectRatio":[1,1]},"photos":[{"x":0,"y":0,"width":1}]}""" to "缺少有效的 height",
            """{"canvas":{"aspectRatio":[1,1]},"photos":[{"x":0.5,"y":0,"width":0.6,"height":1}]}""" to "超出画布",
            """{"canvas":{"aspectRatio":[1,1]},"photos":[{"x":0,"y":0,"width":0.005,"height":1}]}""" to "太小",
        )
        for ((text, expected) in cases) {
            try {
                LayoutExchange.decode(text)
                fail("Expected rejection for $text")
            } catch (error: LayoutExchange.ImportException) {
                assertTrue("$text → ${error.message}", error.message!!.contains(expected))
            }
        }
    }

    @Test
    fun exportRoundTripsAndApplyingIsOneUndoableStep() {
        val store = CompositionStore()
        val pageId = store.current.draft.id
        assertTrue(store.setTemplate(PageTemplate.Free, pageId))
        store.place("photo", pageId, store.current.draft.slots[0].id)

        val exported = LayoutExchange.document(store.current.draft, store.current, emptyMap(), "我的版式")
        assertEquals(CanvasAspect(3.0, 4.0), exported.canvas.aspect)
        val reread = LayoutExchange.decode(LayoutExchange.encode(exported))
        assertTrue(reread.notices.isEmpty())
        assertEquals("我的版式", reread.document.name)
        assertEquals(exported.canvas, reread.document.canvas)
        reread.document.frames.zip(exported.frames).forEach { (a, b) ->
            assertTrue(abs(a.x - b.x) < 1e-4 && abs(a.y - b.y) < 1e-4 && abs(a.width - b.width) < 1e-4 && abs(a.height - b.height) < 1e-4)
        }

        // A square imported layout switches the 3:4 canvas to a 1920 × 1920 custom canvas.
        val square = LayoutExchange.decode(chattyAIReply.replace("\"teal\"", "\"#202428\"")).document
        val before = store.current
        assertTrue(
            store.applyPageTemplate(PageTemplateDefinition(PageTemplate.Free, square.frames), pageId, square.canvas),
        )
        assertEquals("应用版式", store.undoState.value.undoActionName)
        assertEquals(PublicationPreset.Custom, store.current.preset)
        assertEquals(PixelSize(1920, 1920), store.current.canvas)
        assertEquals("#202428", LayoutExchange.hex(store.current.background))
        assertEquals(CanvasMaterial.Cotton, store.current.material)
        assertEquals(0.4, store.current.paperStrength!!, 0.0)
        assertEquals(PageTemplate.Free, store.current.draft.template)
        assertEquals(2, store.current.draft.slots.size)
        assertEquals("photo", store.current.draft.slots[0].assetId)
        assertTrue(store.undo())
        assertEquals(before, store.current)

        // The same proportion keeps the publication preset.
        val tall = LayoutExchange.decode(specExample).document
        assertTrue(store.applyPageTemplate(PageTemplateDefinition(PageTemplate.Free, tall.frames), pageId, tall.canvas))
        assertEquals(PublicationPreset.Xiaohongshu, store.current.preset)
        assertEquals(before.canvas, store.current.canvas)
    }
}
