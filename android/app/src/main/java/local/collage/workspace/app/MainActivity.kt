package local.collage.workspace.app

import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import local.collage.workspace.designsystem.CollageWorkspaceTheme
import local.collage.workspace.export.ExportDestination
import local.collage.workspace.workspaceui.WorkspaceScreen

class MainActivity : ComponentActivity() {
    private val container: AppContainer by lazy(LazyThreadSafetyMode.NONE) {
        AppContainer(applicationContext)
    }

    // 1. System Gallery multi-photo import (Android Photo Picker — zero broad storage permission needed)
    private val pickSystemGalleryLauncher = registerForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 50),
    ) { uris ->
        if (uris.isNotEmpty()) {
            container.assetLibrary.importFromSystemGallery(uris, append = true)
            container.workspaceController.showBanner("已从系统图库导入 ${uris.size} 张照片")
        }
    }

    // 2. SAF Folder Tree import (local folders or USB-C SD card reader)
    private val openSafFolderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri ->
        if (treeUri != null) {
            container.assetLibrary.openSafTree(treeUri, takePermission = true)
        }
    }

    // 3. SAF Folder output destination for batch export
    private val openExportFolderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri ->
        if (treeUri != null) {
            val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
            val label = docId?.substringAfterLast(':')?.substringAfterLast('/')?.ifBlank { null }
            container.workspaceController.startExport(
                ExportDestination.SafFolder(treeUri = treeUri, displayName = label),
            )
        }
    }

    // 4. Save .flmproject
    private val saveProjectLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            container.workspaceController.saveProjectToUri(uri)
        }
    }

    // 5. Open .flmproject
    private val openProjectLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            container.workspaceController.loadProjectFromUri(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.colorMode = ActivityInfo.COLOR_MODE_HDR

        setContent {
            CollageWorkspaceTheme {
                WorkspaceScreen(
                    controller = container.workspaceController,
                    imageCache = container.previewImageCache,
                    onRequestAllFilesAccess = ::openAllFilesAccessSettings,
                    onPickSystemGallery = {
                        pickSystemGalleryLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                    onPickSafFolder = {
                        openSafFolderLauncher.launch(null)
                    },
                    onPickSafExportFolder = {
                        openExportFolderLauncher.launch(null)
                    },
                    onSaveProject = {
                        saveProjectLauncher.launch("collage.flmproject")
                    },
                    onOpenProject = {
                        openProjectLauncher.launch(arrayOf("application/json", "application/octet-stream", "*/*"))
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        container.assetLibrary.refreshAllFilesAccessStatus()
    }

    private fun openAllFilesAccessSettings() {
        val appSpecific = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
            data = Uri.parse("package:$packageName")
        }
        val fallback = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
        runCatching { startActivity(appSpecific) }
            .onFailure { runCatching { startActivity(fallback) } }
    }
}
