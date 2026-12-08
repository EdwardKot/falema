package local.collage.workspace.export

import local.collage.workspace.composition.CollagePage
import local.collage.workspace.layout.PixelSize

internal data class AgentPrompt(val text: String, val photoCount: Int)

/**
 * Android 「交给 AI」: the button copies this text and the user attaches the photos themselves
 * in an agent app that has the `photo-editing-desk` (照片选片台) skill. Same rules as the macOS
 * `brief.md` (`AgentHandoff.swift`), worded for attachments instead of a `photos/` folder.
 */
internal object AgentHandoffPrompt {
    const val SKILL = "photo-editing-desk"
    const val SKILL_TITLE = "照片选片台"

    /** Each distinct photo once, in slot order; ids the library no longer knows are skipped. */
    fun photoIds(page: CollagePage, known: (String) -> Boolean): List<String> =
        page.slots.mapNotNull { it.assetId }.distinct().filter(known)

    fun text(photoNames: List<String>, canvas: PixelSize, presetTitle: String): String {
        val list = photoNames.mapIndexed { index, name -> "${index + 1}. $name" }.joinToString("\n")
        return """
            |请用 `${'$'}$SKILL`（$SKILL_TITLE）skill，把我附上的 ${photoNames.size} 张照片做成一张真实的选片台 / 相纸散落场景。
            |
            |要求：
            |- 只输出一张 ${canvas.width} × ${canvas.height} 的 JPEG（$presetTitle）。
            |- 只使用我附上的原片：不要让生图模型重画、替换或增删照片内容，每张原片最多出现一次。
            |- 顺序代表重要程度：第 1 张尽量完整可见，靠后的可以部分遮挡。
            |- 按 skill 的流程：先生成带洋红占位的场景底片，再用 skill 自带脚本把原片合成进去；在手机尺寸和全尺寸各检查一遍。
            |- 完成后简短说明：哪些照片完整可见，哪些被有意遮挡。
            |
            |照片（按重要程度，请按文件名对应附件）：
            |$list
            |
            |如果附件的数量或文件名对不上，先问我，不要用生成的照片代替。
        """.trimMargin()
    }
}
