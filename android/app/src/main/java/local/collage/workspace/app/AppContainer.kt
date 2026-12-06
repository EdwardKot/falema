package local.collage.workspace.app

import android.content.Context
import local.collage.workspace.assetlibrary.AssetLibraryStore
import local.collage.workspace.colorassist.ColorAssistEngine
import local.collage.workspace.composition.CompositionStore
import local.collage.workspace.export.ExportSession
import local.collage.workspace.imaging.CacheManager
import local.collage.workspace.imaging.PageRasterizer
import local.collage.workspace.imaging.PreviewImageCache
import local.collage.workspace.jpegencoding.JpegEncoder
import local.collage.workspace.pairingassist.SmartPairingEngine
import local.collage.workspace.presetlibrary.PresetLibraryStore
import local.collage.workspace.projectdocument.ProjectDocumentStore
import local.collage.workspace.updater.AppUpdateManager
import local.collage.workspace.workspaceui.WorkspaceController

/**
 * Manual composition root assembling single-owner modules without reflection or DI framework overhead.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val compositionStore: CompositionStore = CompositionStore()
    val assetLibrary: AssetLibraryStore = AssetLibraryStore(appContext)
    val previewImageCache: PreviewImageCache = PreviewImageCache(assetLibrary)
    val pageRasterizer: PageRasterizer = PageRasterizer(assetLibrary)
    val jpegEncoder: JpegEncoder = JpegEncoder(appContext, quality = 100)
    val colorAssist: ColorAssistEngine = ColorAssistEngine(previewImageCache)
    val smartPairing: SmartPairingEngine = SmartPairingEngine(colorAssist)
    val presetLibrary: PresetLibraryStore = PresetLibraryStore(appContext)
    val projectDocument: ProjectDocumentStore = ProjectDocumentStore(appContext)
    val cacheManager: CacheManager = CacheManager(
        context = appContext,
        imageCache = previewImageCache,
        colorAssist = colorAssist,
    )
    val appUpdateManager: AppUpdateManager = AppUpdateManager(appContext)
    val exportSession: ExportSession = ExportSession(
        context = appContext,
        assetLibrary = assetLibrary,
        rasterizer = pageRasterizer,
        encoder = jpegEncoder,
    )

    val workspaceController: WorkspaceController = WorkspaceController(
        compositionStore = compositionStore,
        assetLibrary = assetLibrary,
        colorAssist = colorAssist,
        smartPairing = smartPairing,
        presetLibrary = presetLibrary,
        projectDocument = projectDocument,
        exportSession = exportSession,
        cacheManager = cacheManager,
        appUpdateManager = appUpdateManager,
    )
}
