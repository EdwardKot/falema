package local.collage.workspace.presetlibrary

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import local.collage.workspace.composition.BackgroundColor
import local.collage.workspace.composition.CanvasMaterial
import local.collage.workspace.composition.CollagePage
import local.collage.workspace.composition.CompositionSnapshot
import local.collage.workspace.composition.TemplateCanvas
import local.collage.workspace.layout.Arrangement
import local.collage.workspace.layout.FreePhotoFrame
import local.collage.workspace.layout.PageTemplate
import local.collage.workspace.layout.PageTemplateDefinition
import local.collage.workspace.layout.PixelSize
import java.io.File
import java.util.UUID

@Serializable
data class CustomPreset(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val canvas: PixelSize,
    val arrangement: Arrangement,
    val background: BackgroundColor,
    val material: CanvasMaterial = CanvasMaterial.Plain,
    val paperStrength: Double? = null,
)

@Serializable
data class SavedPageTemplate(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val definition: PageTemplateDefinition,
    /** Canvas proportion and background of an imported layout; `null` for layouts saved here. */
    val canvas: TemplateCanvas? = null,
) {
    val isValid: Boolean
        get() = definition.isValid && canvas?.isValid != false
}

/**
 * Sole owner of reusable custom canvas presets and saved page layout templates.
 * All disk I/O runs asynchronously on Dispatchers.IO with atomic temp-file writes (zero main-thread I/O).
 */
class PresetLibraryStore(
    context: Context,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val filesDir = context.applicationContext.filesDir
    private val presetsFile = File(filesDir, "custom_presets_v1.json")
    private val templatesFile = File(filesDir, "page_templates_v1.json")
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeMutex = Mutex()

    private val _customPresets = MutableStateFlow<List<CustomPreset>>(emptyList())
    val customPresets: StateFlow<List<CustomPreset>> = _customPresets.asStateFlow()

    private val _pageTemplates = MutableStateFlow<List<SavedPageTemplate>>(emptyList())
    val pageTemplates: StateFlow<List<SavedPageTemplate>> = _pageTemplates.asStateFlow()

    init {
        ioScope.launch {
            _customPresets.value = loadPresetsFromDisk()
            _pageTemplates.value = loadTemplatesFromDisk()
        }
    }

    fun saveCustomPreset(name: String, snapshot: CompositionSnapshot) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val existing = _customPresets.value.firstOrNull { it.name == trimmed }
        val preset = CustomPreset(
            id = existing?.id ?: UUID.randomUUID().toString(),
            name = trimmed,
            canvas = snapshot.canvas.clamped,
            arrangement = snapshot.arrangement,
            background = snapshot.background.clamped(),
            material = snapshot.material,
            paperStrength = snapshot.paperStrength,
        )
        val next = _customPresets.value.filterNot { it.id == preset.id } + preset
        _customPresets.value = next
        persistPresetsAsync(next)
    }

    fun removeCustomPreset(id: String) {
        val next = _customPresets.value.filterNot { it.id == id }
        _customPresets.value = next
        persistPresetsAsync(next)
    }

    fun savePageTemplate(name: String, page: CollagePage, snapshot: CompositionSnapshot): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return false
        val frames: List<FreePhotoFrame?> = if (page.template == PageTemplate.Free) {
            page.placements(snapshot.canvas, snapshot.arrangement, emptyMap())
                .map { FreePhotoFrame.fromRect(it.slot, snapshot.canvas) }
        } else {
            page.slots.map { null }
        }
        val definition = PageTemplateDefinition(layout = page.template, frames = frames)
        if (!definition.isValid) return false

        val existing = _pageTemplates.value.firstOrNull { it.name == trimmed }
        val saved = SavedPageTemplate(
            id = existing?.id ?: UUID.randomUUID().toString(),
            name = trimmed,
            definition = definition,
        )
        val next = _pageTemplates.value.filterNot { it.id == saved.id } + saved
        _pageTemplates.value = next
        persistTemplatesAsync(next)
        return true
    }

    /** Saves an imported layout as a free-layout template (same name updates, like local saves). */
    fun saveImportedTemplate(document: LayoutExchange.Document, name: String): SavedPageTemplate? {
        val trimmed = name.trim().take(LayoutExchange.MAX_NAME_LENGTH)
        if (trimmed.isEmpty()) return null
        val saved = SavedPageTemplate(
            id = _pageTemplates.value.firstOrNull { it.name == trimmed }?.id ?: UUID.randomUUID().toString(),
            name = trimmed,
            definition = PageTemplateDefinition(layout = PageTemplate.Free, frames = document.frames),
            canvas = document.canvas,
        )
        if (!saved.isValid) return null
        val next = _pageTemplates.value.filterNot { it.id == saved.id } + saved
        _pageTemplates.value = next
        persistTemplatesAsync(next)
        return saved
    }

    fun removePageTemplate(id: String) {
        val next = _pageTemplates.value.filterNot { it.id == id }
        _pageTemplates.value = next
        persistTemplatesAsync(next)
    }

    private fun loadPresetsFromDisk(): List<CustomPreset> = runCatching {
        if (!presetsFile.exists()) return emptyList()
        json.decodeFromString<List<CustomPreset>>(presetsFile.readText())
            .filter { (it.paperStrength ?: 1.0) in 0.0..1.0 }
    }.getOrDefault(emptyList())

    private fun persistPresetsAsync(next: List<CustomPreset>) {
        ioScope.launch {
            writeMutex.withLock {
                atomicWrite(presetsFile, json.encodeToString(next))
            }
        }
    }

    private fun loadTemplatesFromDisk(): List<SavedPageTemplate> = runCatching {
        if (!templatesFile.exists()) return emptyList()
        json.decodeFromString<List<SavedPageTemplate>>(templatesFile.readText())
            .filter { it.isValid }
    }.getOrDefault(emptyList())

    private fun persistTemplatesAsync(next: List<SavedPageTemplate>) {
        ioScope.launch {
            writeMutex.withLock {
                atomicWrite(templatesFile, json.encodeToString(next))
            }
        }
    }

    private fun atomicWrite(target: File, content: String) {
        runCatching {
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.writeText(content, Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.writeText(content, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }
}
