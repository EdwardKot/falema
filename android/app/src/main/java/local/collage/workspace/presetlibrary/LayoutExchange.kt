package local.collage.workspace.presetlibrary

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import local.collage.workspace.composition.BackgroundColor
import local.collage.workspace.composition.CanvasAspect
import local.collage.workspace.composition.CanvasMaterial
import local.collage.workspace.composition.CollagePage
import local.collage.workspace.composition.CompositionSnapshot
import local.collage.workspace.composition.TemplateCanvas
import local.collage.workspace.layout.FreePhotoFrame
import local.collage.workspace.layout.PageTemplate
import local.collage.workspace.layout.PixelSize
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Reads and writes the shared layout format (`LAYOUT_FORMAT.md`, version 1), the
 * interface through which users and external AI tools hand layouts to the app. Mirrors macOS
 * `LayoutExchange.swift` message for message, so both clients accept and reject the same text.
 */
object LayoutExchange {
    /**
     * The copy / import menu entries stay hidden until real-world examples have been tested
     * (phase 2 in the local LAYOUT_FORMAT.md). The format, storage and apply path are live.
     */
    const val MENU_ENABLED = false

    const val FORMAT_ID = "flm-layout"
    const val VERSION = 1
    const val DEFAULT_NAME = "导入的版式"
    const val MAX_NAME_LENGTH = 40
    private const val OVERSHOOT = 0.02
    private const val MIN_SIDE = 0.01

    data class Document(
        val name: String,
        val canvas: TemplateCanvas,
        val frames: List<FreePhotoFrame>,
    )

    data class Imported(
        val document: Document,
        /** Human-readable notes about values that were adjusted, reserved or ignored. */
        val notices: List<String>,
    )

    class ImportException(message: String) : Exception(message)

    private fun fail(message: String): Nothing = throw ImportException(message)

    // region Import

    fun decode(text: String): Imported {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) fail("没有找到版式内容。请粘贴以 { 开头、以 } 结尾的版式文字。")
        val root = runCatching { Json.parseToJsonElement(text.substring(start, end + 1)) }.getOrNull() as? JsonObject
            ?: fail("版式文字不是有效的 JSON，请检查括号、引号和逗号。")

        val ignored = ArrayList<String>()
        val notices = ArrayList<String>()
        ignored += unknownKeys(root, setOf("format", "version", "name", "canvas", "photos", "background"), "")

        root["format"]?.let { format ->
            if (string(format) != FORMAT_ID) fail("这不是「发了吗」的版式（format 应为 $FORMAT_ID）。")
        }
        root["version"]?.let { raw ->
            val version = integer(raw)
            if (version == null || version < 1) fail("version 无效，第 1 版请写 1。")
            if (version > VERSION) fail("这是第 $version 版的版式格式，请先更新 App。")
        }

        var name = DEFAULT_NAME
        root["name"]?.let { raw ->
            val trimmed = string(raw)?.trim().orEmpty()
            if (trimmed.isEmpty()) ignored += "name" else name = trimmed.take(MAX_NAME_LENGTH)
        }

        val canvas = root["canvas"] as? JsonObject ?: fail("缺少 canvas.aspectRatio（画布宽高比，如 [3, 4]）。")
        ignored += unknownKeys(canvas, setOf("aspectRatio"), "canvas.")
        val pair = canvas["aspectRatio"] as? JsonArray
        val width = pair?.takeIf { it.size == 2 }?.get(0)?.let(::number)
        val height = pair?.takeIf { it.size == 2 }?.get(1)?.let(::number)
        if (width == null || height == null || width <= 0.0 || height <= 0.0) {
            fail("canvas.aspectRatio 应为两个正数，如 [3, 4]。")
        }
        val aspect = CanvasAspect(width, height)
        if (!aspect.isValid) fail("画布比例 ${decimal(width)}:${decimal(height)} 超出支持范围（1:4 到 4:1）。")

        val photos = root["photos"] as? JsonArray ?: fail("缺少 photos（照片框列表）。")
        val limit = PageTemplate.Free.slotLimit
        if (photos.size !in 1..limit) fail("photos 需要 1 到 $limit 个照片框，当前是 ${photos.size} 个。")
        val frames = ArrayList<FreePhotoFrame>()
        val clamped = ArrayList<Int>()
        val rotated = ArrayList<Int>()
        val covered = ArrayList<Int>()
        photos.forEachIndexed { offset, raw ->
            val index = offset + 1
            val photo = raw as? JsonObject ?: fail("第 $index 个照片框格式不对，应为包含 x、y、width、height 的对象。")
            ignored += unknownKeys(photo, setOf("x", "y", "width", "height", "rotation", "fit"), "photos[].")
            val values = listOf("x", "y", "width", "height").map { key ->
                photo[key]?.let(::number) ?: fail("第 $index 个照片框缺少有效的 $key。")
            }
            val (x, y, w, h) = values
            if (w < MIN_SIDE || h < MIN_SIDE) fail("第 $index 个照片框太小（宽、高至少 0.01）。")
            if (x < -OVERSHOOT || y < -OVERSHOOT || x + w > 1 + OVERSHOOT || y + h > 1 + OVERSHOOT) {
                fail("第 $index 个照片框超出画布，坐标应在 0 到 1 之间。")
            }
            if (x < 0.0 || y < 0.0 || x + w > 1.0 || y + h > 1.0) {
                // Recompute only when clamping, so exact values keep their exact decimals.
                val minX = max(0.0, x)
                val minY = max(0.0, y)
                val maxX = min(1.0, x + w)
                val maxY = min(1.0, y + h)
                if (maxX - minX < MIN_SIDE || maxY - minY < MIN_SIDE) fail("第 $index 个照片框几乎都在画布外。")
                clamped += index
                frames += FreePhotoFrame(minX, minY, maxX - minX, maxY - minY)
            } else {
                frames += FreePhotoFrame(x, y, w, h)
            }

            photo["rotation"]?.let { rawRotation ->
                val rotation = number(rawRotation)
                if (rotation == null) ignored += "photos[].rotation" else if (abs(rotation % 360.0) > 0.01) rotated += index
            }
            photo["fit"]?.let { rawFit ->
                when (string(rawFit)) {
                    "contain" -> Unit
                    "cover" -> covered += index
                    else -> ignored += "photos[].fit"
                }
            }
        }
        if (clamped.isNotEmpty()) notices += "${ordinal(clamped)}照片框略超出画布，已收回画布内。"
        if (rotated.isNotEmpty()) notices += "${ordinal(rotated)}照片框带旋转，暂不支持，已按 0° 导入。"
        if (covered.isNotEmpty()) notices += "${ordinal(covered)}照片框要求裁切填满，暂按完整显示。"

        var look = TemplateCanvas(aspect = aspect)
        root["background"]?.let { rawBackground ->
            val background = rawBackground as? JsonObject
            if (background == null) {
                ignored += "background"
                return@let
            }
            ignored += unknownKeys(background, setOf("color", "paper", "paperStrength"), "background.")
            background["color"]?.let { raw ->
                val color = string(raw)?.let(::colorFromHex)
                if (color != null) look = look.copy(background = color) else ignored += "background.color"
            }
            background["paper"]?.let { raw ->
                val material = string(raw)?.let(::materialFromId)
                if (material != null) look = look.copy(material = material) else ignored += "background.paper"
            }
            background["paperStrength"]?.let { raw ->
                val strength = number(raw)
                if (strength != null) {
                    look = look.copy(paperStrength = strength.coerceIn(0.0, 1.0))
                } else {
                    ignored += "background.paperStrength"
                }
            }
        }
        if (look.material == null && look.paperStrength != null) look = look.copy(material = CanvasMaterial.Paper)

        val unique = ignored.distinct()
        if (unique.isNotEmpty()) notices += "以下内容暂不支持或无法识别，已忽略：${unique.joinToString("、")}。"
        return Imported(Document(name = name, canvas = look, frames = frames), notices)
    }

    // endregion

    // region Export

    /**
     * The page as the layout it actually renders: free-layout boxes, or the area each photo occupies
     * in the fixed layouts.
     */
    fun document(
        page: CollagePage,
        snapshot: CompositionSnapshot,
        assetSizes: Map<String, PixelSize>,
        name: String,
    ): Document {
        val canvas = snapshot.canvas
        val divisor = max(1, gcd(canvas.width, canvas.height))
        val frames = page.placements(canvas, snapshot.arrangement, assetSizes).map { placement ->
            val rect = if (page.template == PageTemplate.Free) placement.slot else placement.image ?: placement.slot
            val frame = FreePhotoFrame.fromRect(rect, canvas)
            val x = frame.x.coerceIn(0.0, 1.0)
            val y = frame.y.coerceIn(0.0, 1.0)
            FreePhotoFrame(x, y, min(1.0 - x, frame.width), min(1.0 - y, frame.height))
        }
        return Document(
            name = name,
            canvas = TemplateCanvas(
                aspect = CanvasAspect((canvas.width / divisor).toDouble(), (canvas.height / divisor).toDouble()),
                background = snapshot.backgroundFor(page),
                material = snapshot.material,
                paperStrength = snapshot.textureStrength,
            ),
            frames = frames,
        )
    }

    fun encode(document: Document): String {
        val lines = ArrayList<String>()
        lines += "{"
        lines += "  \"format\": \"$FORMAT_ID\","
        lines += "  \"version\": $VERSION,"
        lines += "  \"name\": ${JsonPrimitive(document.name)},"
        lines += "  \"canvas\": { \"aspectRatio\": [${decimal(document.canvas.aspect.width)}, ${decimal(document.canvas.aspect.height)}] },"
        lines += "  \"photos\": ["
        document.frames.forEachIndexed { index, frame ->
            val comma = if (index == document.frames.lastIndex) "" else ","
            lines += "    { \"x\": ${decimal(frame.x)}, \"y\": ${decimal(frame.y)}, " +
                "\"width\": ${decimal(frame.width)}, \"height\": ${decimal(frame.height)} }$comma"
        }
        val background = ArrayList<String>()
        document.canvas.background?.let { background += "\"color\": \"${hex(it)}\"" }
        document.canvas.material?.let { background += "\"paper\": \"${materialId(it)}\"" }
        document.canvas.paperStrength?.let { background += "\"paperStrength\": ${decimal(it)}" }
        if (background.isEmpty()) {
            lines += "  ]"
        } else {
            lines += "  ],"
            lines += "  \"background\": { ${background.joinToString(", ")} }"
        }
        lines += "}"
        return lines.joinToString("\n")
    }

    // endregion

    // region Helpers

    fun colorFromHex(text: String): BackgroundColor? {
        val digits = text.trim().removePrefix("#")
        if (digits.length != 6) return null
        val value = digits.toIntOrNull(16) ?: return null
        return BackgroundColor(
            red = ((value shr 16) and 0xFF) / 255.0,
            green = ((value shr 8) and 0xFF) / 255.0,
            blue = (value and 0xFF) / 255.0,
        )
    }

    fun hex(color: BackgroundColor): String {
        fun channel(value: Double) = Math.round(value.coerceIn(0.0, 1.0) * 255.0).toInt()
        return String.format(Locale.US, "#%02X%02X%02X", channel(color.red), channel(color.green), channel(color.blue))
    }

    private fun materialFromId(id: String): CanvasMaterial? = when (id) {
        "plain" -> CanvasMaterial.Plain
        "paper" -> CanvasMaterial.Paper
        "cotton" -> CanvasMaterial.Cotton
        "laid" -> CanvasMaterial.Laid
        else -> null
    }

    private fun materialId(material: CanvasMaterial): String = when (material) {
        CanvasMaterial.Plain -> "plain"
        CanvasMaterial.Paper -> "paper"
        CanvasMaterial.Cotton -> "cotton"
        CanvasMaterial.Laid -> "laid"
    }

    private fun string(element: JsonElement): String? =
        (element as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun number(element: JsonElement): Double? {
        val primitive = element as? JsonPrimitive ?: return null
        if (primitive.isString || primitive.booleanOrNull != null) return null
        return primitive.doubleOrNull?.takeIf { it.isFinite() }
    }

    private fun integer(element: JsonElement): Int? {
        val value = number(element) ?: return null
        return if (value == floor(value) && abs(value) < 1_000_000) value.toInt() else null
    }

    private fun unknownKeys(element: JsonObject, known: Set<String>, prefix: String): List<String> =
        element.keys.filterNot { it in known }.sorted().map { prefix + it }

    private fun ordinal(indices: List<Int>): String = "第 " + indices.joinToString("、") + " 个"

    /** Up to four decimals, without trailing zeros, so the text stays short and readable. */
    private fun decimal(value: Double): String {
        val rounded = Math.round(value * 10_000.0) / 10_000.0
        if (rounded == floor(rounded)) return rounded.toLong().toString()
        return String.format(Locale.US, "%.4f", rounded).trimEnd('0')
    }

    private fun gcd(a: Int, b: Int): Int {
        var x = abs(a)
        var y = abs(b)
        while (y != 0) {
            val t = x % y
            x = y
            y = t
        }
        return x
    }

    // endregion
}
