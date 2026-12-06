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
import java.io.File

class MainActivity : ComponentActivity() {
    private val container: AppContainer by lazy(LazyThreadSafetyMode.NONE) {
        AppContainer(applicationContext)
    }

    private var pendingInstallApk: File? = null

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
            container.workspaceController.startPendingSafExport(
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
                    onInstallUpdateApk = ::installUpdateApk,
                    onOpenExternalUrl = ::openExternalUrl,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        container.assetLibrary.refreshAllFilesAccessStatus()
        val pending = pendingInstallApk
        if (pending != null && pending.exists() && container.appUpdateManager.canRequestPackageInstalls()) {
            pendingInstallApk = null
            launchApkInstaller(pending)
        }
    }

    private fun openAllFilesAccessSettings() {
        val appSpecific = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
            data = Uri.parse("package:$packageName")
        }
        val fallback = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
        runCatching { startActivity(appSpecific) }
            .onFailure { runCatching { startActivity(fallback) } }
    }

    private fun installUpdateApk(apkFile: File) {
        if (!apkFile.exists()) {
            container.workspaceController.showBanner("安装包已清理，请重新下载")
            return
        }
        if (!container.appUpdateManager.canRequestPackageInstalls()) {
            pendingInstallApk = apkFile
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:$packageName")
            }
            runCatching { startActivity(intent) }
                .onSuccess {
                    container.workspaceController.showBanner("请先允许此应用安装更新包，返回后自动继续")
                }
                .onFailure {
                    pendingInstallApk = null
                    container.workspaceController.showBanner("无法打开系统安装授权页面")
                }
            return
        }
        launchApkInstaller(apkFile)
    }

    private fun launchApkInstaller(apkFile: File) {
        runCatching {
            startActivity(container.appUpdateManager.buildInstallIntent(apkFile))
        }.onFailure {
            container.workspaceController.showBanner("无法调起系统安装器：${it.message ?: "请尝试从浏览器下载"}")
        }
    }

    private fun openExternalUrl(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        runCatching { startActivity(intent) }
            .onFailure { container.workspaceController.showBanner("无法打开浏览器") }
    }
}
