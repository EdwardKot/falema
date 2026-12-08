package local.collage.workspace

import local.collage.workspace.composition.CollagePage
import local.collage.workspace.composition.PhotoSlot
import local.collage.workspace.export.AgentHandoffPrompt
import local.collage.workspace.layout.PixelSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentHandoffPromptTest {
    @Test
    fun photosFollowSlotOrderOnceAndSkipUnknown() {
        val page = CollagePage(
            slots = listOf(
                PhotoSlot(assetId = "b"), PhotoSlot(), PhotoSlot(assetId = "a"),
                PhotoSlot(assetId = "b"), PhotoSlot(assetId = "gone"),
            ),
        )
        assertEquals(listOf("b", "a"), AgentHandoffPrompt.photoIds(page) { it != "gone" })
    }

    @Test
    fun textNamesSkillSizeAndPhotosInOrder() {
        val text = AgentHandoffPrompt.text(listOf("IMG_0412.HEIC", "海边 1.jpg"), PixelSize(1440, 1920), "小红书")
        assertTrue(text.startsWith("请用 `\$photo-editing-desk`（照片选片台）skill，把我附上的 2 张照片"))
        assertTrue(text.contains("只输出一张 1440 × 1920 的 JPEG（小红书）"))
        assertTrue(text.contains("照片（按重要程度，请按文件名对应附件）：\n1. IMG_0412.HEIC\n2. 海边 1.jpg\n"))
        assertTrue(text.endsWith("不要用生成的照片代替。"))
        assertTrue(text.lines().none { it.trimStart().startsWith("|") })
    }
}
