package local.collage.workspace.workspaceui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import local.collage.workspace.R
import local.collage.workspace.composition.BackgroundColor
import local.collage.workspace.composition.CompositionSnapshot
import local.collage.workspace.designsystem.ColorSwatchButton
import local.collage.workspace.designsystem.WorkspaceIcons
import local.collage.workspace.designsystem.WorkspaceTokens
import local.collage.workspace.export.ExportScope
import local.collage.workspace.imaging.CacheUsageSnapshot
import local.collage.workspace.imaging.PreviewImageCache
import local.collage.workspace.layout.PixelSize
import local.collage.workspace.updater.AndroidUpdateCandidate
import local.collage.workspace.updater.AppUpdateState
import local.collage.workspace.updater.AppVersionInfo
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Full-batch visual review grid in output order; tapping any page jumps straight to editing it.
 */
@Composable
fun BatchReviewDialog(
    snapshot: CompositionSnapshot,
    assetSizes: Map<String, PixelSize>,
    selectedPageId: String?,
    imageCache: PreviewImageCache,
    onSelectPage: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp,
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .fillMaxHeight(0.88f),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "批量审阅 · 共 ${snapshot.stagedPages.size} 张",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = "${snapshot.canvas.width} × ${snapshot.canvas.height} px · 点击卡片回编",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    IconButton(onClick = onDismiss) {
                        Icon(imageVector = WorkspaceIcons.Close, contentDescription = "关闭")
                    }
                }
                HorizontalDivider(thickness = WorkspaceTokens.Hairline)

                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 210.dp),
                    contentPadding = PaddingValues(20.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    itemsIndexed(snapshot.stagedPages, key = { _, p -> p.id }) { index, page ->
                        val active = page.id == selectedPageId
                        val shape = RoundedCornerShape(10.dp)
                        Column(
                            modifier = Modifier
                                .clip(shape)
                                .background(
                                    if (active) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerLow
                                    },
                                )
                                .border(
                                    width = if (active) 1.5.dp else WorkspaceTokens.Hairline,
                                    color = if (active) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    },
                                    shape = shape,
                                )
                                .clickable { onSelectPage(page.id) }
                                .padding(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            MiniPagePreview(
                                page = page,
                                snapshot = snapshot,
                                assetSizes = assetSizes,
                                imageCache = imageCache,
                                height = 190.dp,
                            )
                            Text(
                                text = "第 ${index + 1} 张 · ${page.template.title}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Export confirmation & target picker: System Gallery (Pictures/<app_name>) OR custom SAF folder.
 */
@Composable
fun ExportDestinationDialog(
    snapshot: CompositionSnapshot,
    scope: ExportScope,
    onExportToGallery: () -> Unit,
    onChooseSafFolder: () -> Unit,
    onDismiss: () -> Unit,
) {
    val appName = stringResource(R.string.app_name)
    val titleText = when (scope) {
        ExportScope.CurrentPage -> "导出当前画布（1 张）"
        ExportScope.StagedBatch -> "渲染全部（${snapshot.stagedPages.size} 张）"
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(titleText) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "${snapshot.preset.title} · ${snapshot.canvas.width} × ${snapshot.canvas.height} px · ${if (snapshot.preserveHdr) "保留 HDR（支持 Ultra HDR）" else "SDR JPEG"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (scope == ExportScope.CurrentPage) {
                    Text(
                        text = "仅导出当前画布的这一张拼图，不影响待渲染队列。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Button(
                    onClick = onExportToGallery,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = WorkspaceIcons.PhotoGallery,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("导出到系统相册（Pictures/$appName）")
                }
                OutlinedButton(
                    onClick = onChooseSafFolder,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = WorkspaceIcons.Folder,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("选择导出文件夹…")
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/**
 * Settings dialog: manual GitHub Releases update checker, All Files Access permission manager,
 * and transient cache manager.
 */
@Composable
fun StorageAndCacheDialog(
    currentVersion: AppVersionInfo,
    updateState: AppUpdateState,
    hasAllFilesAccess: Boolean,
    cacheUsage: CacheUsageSnapshot,
    onCheckUpdates: () -> Unit,
    onDownloadUpdate: (AndroidUpdateCandidate) -> Unit,
    onCancelUpdate: () -> Unit,
    onInstallUpdateApk: (File) -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onRequestAllFilesAccess: () -> Unit,
    onRescanLocalFolders: () -> Unit,
    onClearCaches: () -> Unit,
    onDismiss: () -> Unit,
) {
    var autoLaunchedApkPath by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(updateState) {
        if (updateState is AppUpdateState.ReadyToInstall) {
            val path = updateState.apkFile.absolutePath
            if (autoLaunchedApkPath != path) {
                autoLaunchedApkPath = path
                onInstallUpdateApk(updateState.apkFile)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("设置") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // 1. Manual GitHub Releases Update
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "应用更新",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "v${currentVersion.versionName} (${currentVersion.versionCode})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    when (updateState) {
                        AppUpdateState.Idle -> {
                            Text(
                                text = "仅在手动点击时从 GitHub Releases 检查新版本，平时完全离线运行。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(
                                onClick = onCheckUpdates,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(WorkspaceIcons.Refresh, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("检查更新")
                            }
                        }

                        AppUpdateState.Checking -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                )
                                Text(
                                    text = "正在连接 GitHub 检查最新版本…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(
                                onClick = onCancelUpdate,
                                modifier = Modifier.align(Alignment.End),
                            ) {
                                Text("取消")
                            }
                        }

                        is AppUpdateState.UpToDate -> {
                            val tagSuffix = updateState.latestTag?.let { "（$it）" } ?: ""
                            Text(
                                text = "已是最新版本$tagSuffix。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            OutlinedButton(
                                onClick = onCheckUpdates,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(WorkspaceIcons.Refresh, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("重新检查更新")
                            }
                        }

                        is AppUpdateState.UpdateAvailable -> {
                            val c = updateState.candidate
                            val sizeLabel = if (c.apkSizeBytes > 0L) " · ${formatBytes(c.apkSizeBytes)}" else ""
                            Text(
                                text = "发现新版本 v${c.version}$sizeLabel",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            if (c.releaseNotes.isNotBlank()) {
                                Text(
                                    text = c.releaseNotes,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    onClick = { onDownloadUpdate(c) },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("下载并安装")
                                }
                                OutlinedButton(
                                    onClick = { onOpenExternalUrl(c.htmlUrl) },
                                ) {
                                    Text("浏览器")
                                }
                            }
                        }

                        is AppUpdateState.Downloading -> {
                            val progress = if (updateState.totalBytes > 0L) {
                                (updateState.bytesRead.toFloat() / updateState.totalBytes.toFloat()).coerceIn(0f, 1f)
                            } else {
                                null
                            }
                            val pctText = if (progress != null) {
                                "${(progress * 100f).roundToInt()}% · ${formatBytes(updateState.bytesRead)} / ${formatBytes(updateState.totalBytes)}"
                            } else {
                                "已下载 ${formatBytes(updateState.bytesRead)}"
                            }
                            Text(
                                text = "正在下载 v${updateState.candidate.version}（$pctText）",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (progress != null) {
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                            TextButton(
                                onClick = onCancelUpdate,
                                modifier = Modifier.align(Alignment.End),
                            ) {
                                Text("取消下载")
                            }
                        }

                        is AppUpdateState.Verifying -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                )
                                Text(
                                    text = "正在校验安装包完整性…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        is AppUpdateState.ReadyToInstall -> {
                            val verifyHint = if (updateState.sha256Verified) "SHA-256 校验通过" else "下载完成"
                            Text(
                                text = "v${updateState.candidate.version} 已就绪（$verifyHint）",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Button(
                                onClick = { onInstallUpdateApk(updateState.apkFile) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("安装更新")
                            }
                        }

                        is AppUpdateState.Error -> {
                            Text(
                                text = updateState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = onCheckUpdates,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("重试")
                                }
                                TextButton(
                                    onClick = { onOpenExternalUrl(updateState.fallbackUrl) },
                                ) {
                                    Text("打开 Release")
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(thickness = WorkspaceTokens.Hairline)

                // 2. All Files Access Permission
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "所有文件访问权限",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (hasAllFilesAccess) {
                            "已授予 · 可直接高速浏览本机 DCIM、Pictures、Download 等照片目录。"
                        } else {
                            "未授予 · 授权后无需逐个目录授权即可直接高速读取本机照片目录（仍可随时使用系统图库与 SAF）。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (hasAllFilesAccess) {
                        OutlinedButton(
                            onClick = onRescanLocalFolders,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(WorkspaceIcons.Refresh, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("重新扫描本机相册目录")
                        }
                    } else {
                        Button(
                            onClick = onRequestAllFilesAccess,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(WorkspaceIcons.StorageDrive, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("一键前往授予所有文件权限")
                        }
                    }
                }

                HorizontalDivider(thickness = WorkspaceTokens.Hairline)

                // 3. Cache Management
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "缓存管理",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "内存图像缓存（${cacheUsage.memoryImageCount} 张）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = formatBytes(cacheUsage.memoryImageBytes),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "色彩特征缓存",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "${cacheUsage.colorProfileCount} 张",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "磁盘临时缓存",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = formatBytes(cacheUsage.diskCacheBytes),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    Text(
                        text = "清理缓存会一并删除已下载的临时更新包，不会影响自定义预设、版式模板或原照片。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FilledTonalButton(
                        onClick = onClearCaches,
                        enabled = !cacheUsage.isCleaning,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(WorkspaceIcons.Trash, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (cacheUsage.isCleaning) "正在清理…" else "清理图像与磁盘缓存")
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("完成") }
        },
    )
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.1f MB", mb)
}

/**
 * Interactive HSV + gallery swatch color picker dialog for custom canvas background.
 */
@Composable
fun CustomColorPickerDialog(
    initial: BackgroundColor,
    onApply: (BackgroundColor) -> Unit,
    onDismiss: () -> Unit,
) {
    val initHsv = remember(initial) { rgbToHsv(initial.red, initial.green, initial.blue) }
    var hue by remember { mutableFloatStateOf(initHsv.first) }
    var sat by remember { mutableFloatStateOf(initHsv.second) }
    var value by remember { mutableFloatStateOf(initHsv.third) }

    val preview = remember(hue, sat, value) { hsvToBg(hue, sat, value) }

    val quickMats = listOf(
        "纯白纸" to BackgroundColor(1.0, 1.0, 1.0),
        "浅灰白" to BackgroundColor.Paper,
        "暖米纸" to BackgroundColor.WarmSand,
        "雾蓝灰" to BackgroundColor.MistSlate,
        "深炭灰" to BackgroundColor.Charcoal,
        "夜墨蓝" to BackgroundColor(0.11, 0.13, 0.17),
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("自定义背景色") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(preview.toComposeColor())
                        .border(WorkspaceTokens.Hairline, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    val hex = String.format(
                        "#%02X%02X%02X",
                        (preview.red * 255).roundToInt(),
                        (preview.green * 255).roundToInt(),
                        (preview.blue * 255).roundToInt(),
                    )
                    Text(
                        text = hex,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (preview.isDark) Color.White else Color.Black,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    quickMats.forEach { (name, bg) ->
                        ColorSwatchButton(
                            color = bg.toComposeColor(),
                            selected = false,
                            label = name,
                            onClick = {
                                val (h, s, v) = rgbToHsv(bg.red, bg.green, bg.blue)
                                hue = h
                                sat = s
                                value = v
                            },
                        )
                    }
                }

                ColorSlider("色相", hue, 0f..360f, "${hue.roundToInt()}°") { hue = it }
                ColorSlider("饱和", sat, 0f..1f, "${(sat * 100).roundToInt()}%") { sat = it }
                ColorSlider("明度", value, 0f..1f, "${(value * 100).roundToInt()}%") { value = it }
            }
        },
        confirmButton = {
            Button(onClick = { onApply(preview) }) { Text("应用") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun ColorSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    readout: String,
    onChange: (Float) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(34.dp))
        Slider(value = value, onValueChange = onChange, valueRange = range, modifier = Modifier.weight(1f))
        Text(readout, style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(40.dp))
    }
}

@Composable
fun NameInputDialog(
    title: String,
    placeholder: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text(placeholder) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(text.trim()) },
                enabled = text.trim().isNotEmpty(),
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

private fun rgbToHsv(r: Double, g: Double, b: Double): Triple<Float, Float, Float> {
    val maxC = max(r, max(g, b))
    val minC = min(r, min(g, b))
    val delta = maxC - minC
    val v = maxC.toFloat()
    val s = if (maxC > 0.0) (delta / maxC).toFloat() else 0f
    var h = 0.0
    if (delta > 0.0) {
        h = when (maxC) {
            r -> ((g - b) / delta) % 6.0
            g -> (b - r) / delta + 2.0
            else -> (r - g) / delta + 4.0
        } * 60.0
        if (h < 0.0) h += 360.0
    }
    return Triple(h.toFloat(), s, v)
}

private fun hsvToBg(hueDeg: Float, sat: Float, value: Float): BackgroundColor {
    val h = ((hueDeg % 360f) + 360f) % 360f / 60f
    val c = value * sat
    val x = c * (1f - abs((h % 2f) - 1f))
    val m = value - c
    val (r1, g1, b1) = when (h.toInt()) {
        0 -> Triple(c, x, 0f)
        1 -> Triple(x, c, 0f)
        2 -> Triple(0f, c, x)
        3 -> Triple(0f, x, c)
        4 -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return BackgroundColor(
        red = (r1 + m).toDouble(),
        green = (g1 + m).toDouble(),
        blue = (b1 + m).toDouble(),
    ).clamped()
}
