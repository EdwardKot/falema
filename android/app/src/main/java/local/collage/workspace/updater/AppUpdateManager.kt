package local.collage.workspace.updater

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

data class AppVersionInfo(
    val versionName: String,
    val versionCode: Long,
)

sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    data object Checking : AppUpdateState
    data class UpToDate(val latestTag: String?) : AppUpdateState
    data class UpdateAvailable(val candidate: AndroidUpdateCandidate) : AppUpdateState
    data class Downloading(
        val candidate: AndroidUpdateCandidate,
        val bytesRead: Long,
        val totalBytes: Long,
    ) : AppUpdateState
    data class Verifying(val candidate: AndroidUpdateCandidate) : AppUpdateState
    data class ReadyToInstall(
        val candidate: AndroidUpdateCandidate,
        val apkFile: File,
        val sha256Verified: Boolean,
    ) : AppUpdateState
    data class Error(
        val message: String,
        val fallbackUrl: String = RELEASES_PAGE_URL,
    ) : AppUpdateState

    companion object {
        const val RELEASES_PAGE_URL = "https://github.com/EdwardKot/falema/releases"
    }
}

/**
 * Sole owner of manual GitHub Releases update checking, APK downloading into cacheDir/updates,
 * SHA-256 verification, and FileProvider install intent creation.
 * Never performs automatic startup or background network requests.
 */
class AppUpdateManager(
    context: Context,
    private val releasesApiUrl: String = DEFAULT_RELEASES_API_URL,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val currentVersion: AppVersionInfo = readInstalledVersion(appContext)

    private val _state = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()

    private var activeJob: Job? = null

    fun checkForUpdates() {
        activeJob?.cancel()
        _state.value = AppUpdateState.Checking
        activeJob = scope.launch {
            try {
                val body = withContext(Dispatchers.IO) {
                    fetchHttpsText(releasesApiUrl, accept = "application/vnd.github+json")
                }
                val releases = ReleaseSelector.parseReleasesJson(body)
                when (val result = ReleaseSelector.selectLatestAndroidRelease(releases, currentVersion.versionName)) {
                    is ReleaseCheckResult.UpdateAvailable -> {
                        _state.value = AppUpdateState.UpdateAvailable(result.candidate)
                    }
                    is ReleaseCheckResult.UpToDate -> {
                        _state.value = AppUpdateState.UpToDate(result.latestTag)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.value = AppUpdateState.Error(
                    message = friendlyErrorMessage(e),
                    fallbackUrl = AppUpdateState.RELEASES_PAGE_URL,
                )
            }
        }
    }

    fun downloadUpdate(candidate: AndroidUpdateCandidate) {
        activeJob?.cancel()
        _state.value = AppUpdateState.Downloading(
            candidate = candidate,
            bytesRead = 0L,
            totalBytes = candidate.apkSizeBytes,
        )
        activeJob = scope.launch {
            try {
                val (apkFile, sha256Verified) = withContext(Dispatchers.IO) {
                    downloadAndVerifyApk(candidate)
                }
                _state.value = AppUpdateState.ReadyToInstall(
                    candidate = candidate,
                    apkFile = apkFile,
                    sha256Verified = sha256Verified,
                )
            } catch (e: CancellationException) {
                _state.value = AppUpdateState.UpdateAvailable(candidate)
                throw e
            } catch (e: Throwable) {
                _state.value = AppUpdateState.Error(
                    message = friendlyErrorMessage(e),
                    fallbackUrl = candidate.htmlUrl,
                )
            }
        }
    }

    fun cancelActiveTask() {
        activeJob?.cancel()
        activeJob = null
        val cur = _state.value
        _state.value = when (cur) {
            is AppUpdateState.Downloading -> AppUpdateState.UpdateAvailable(cur.candidate)
            is AppUpdateState.Verifying -> AppUpdateState.UpdateAvailable(cur.candidate)
            AppUpdateState.Checking -> AppUpdateState.Idle
            else -> cur
        }
    }

    fun onDiskCacheCleared() {
        val cur = _state.value
        if (cur is AppUpdateState.ReadyToInstall && !cur.apkFile.exists()) {
            _state.value = AppUpdateState.UpdateAvailable(cur.candidate)
        }
    }

    fun canRequestPackageInstalls(): Boolean =
        appContext.packageManager.canRequestPackageInstalls()

    fun buildInstallIntent(apkFile: File): Intent {
        val contentUri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            apkFile,
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private suspend fun downloadAndVerifyApk(candidate: AndroidUpdateCandidate): Pair<File, Boolean> {
        if (!ReleaseSelector.isAllowedDownloadUrl(candidate.apkDownloadUrl)) {
            throw IOException("安装包下载地址不在 GitHub 受信域名内")
        }

        val updatesDir = File(appContext.cacheDir, UPDATES_SUBDIR).apply { mkdirs() }
        // Clean previous APKs / partial downloads to keep disk cache bounded
        updatesDir.listFiles()?.forEach { runCatching { it.delete() } }

        val safeName = candidate.apkName.replace(Regex("""[^A-Za-z0-9._-]"""), "_")
            .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }
        val partFile = File(updatesDir, "$safeName.part")
        val targetFile = File(updatesDir, safeName)

        val expectedSha256 = resolveExpectedSha256(candidate)

        val digest = MessageDigest.getInstance("SHA-256")
        val conn = openAllowedHttpsConnection(candidate.apkDownloadUrl, accept = "application/octet-stream")
        try {
            val totalBytes = conn.contentLengthLong.takeIf { it > 0L } ?: candidate.apkSizeBytes
            var bytesRead = 0L
            var lastUiEmitMs = 0L

            conn.inputStream.use { input ->
                FileOutputStream(partFile).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        bytesRead += count

                        val now = System.currentTimeMillis()
                        if (now - lastUiEmitMs >= 100L || (totalBytes > 0L && bytesRead >= totalBytes)) {
                            lastUiEmitMs = now
                            _state.value = AppUpdateState.Downloading(
                                candidate = candidate,
                                bytesRead = bytesRead,
                                totalBytes = totalBytes,
                            )
                        }
                    }
                    output.fd.sync()
                }
            }
        } catch (t: Throwable) {
            runCatching { partFile.delete() }
            throw t
        } finally {
            conn.disconnect()
        }

        _state.value = AppUpdateState.Verifying(candidate)
        val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
        val verified = if (expectedSha256 != null) {
            if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
                runCatching { partFile.delete() }
                throw IOException("安装包 SHA-256 校验未通过，已自动删除损坏或异常文件")
            }
            true
        } else {
            false
        }

        if (targetFile.exists()) targetFile.delete()
        if (!partFile.renameTo(targetFile)) {
            partFile.copyTo(targetFile, overwrite = true)
            partFile.delete()
        }
        return targetFile to verified
    }

    private fun resolveExpectedSha256(candidate: AndroidUpdateCandidate): String? {
        candidate.sha256AssetUrl?.let { url ->
            val sidecar = runCatching {
                fetchHttpsText(url, accept = "text/plain")
            }.getOrNull()
            sidecar?.let(ReleaseSelector::parseSha256Text)?.let { return it }
        }
        return candidate.inlineSha256
    }

    private fun fetchHttpsText(rawUrl: String, accept: String): String {
        val conn = openAllowedHttpsConnection(rawUrl, accept)
        return try {
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun openAllowedHttpsConnection(initialUrl: String, accept: String): HttpURLConnection {
        var currentUrl = initialUrl
        for (hop in 0..MAX_REDIRECTS) {
            if (!ReleaseSelector.isAllowedDownloadUrl(currentUrl)) {
                throw IOException("拒绝访问非 GitHub HTTPS 地址")
            }
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", accept)
                setRequestProperty("User-Agent", "Falema-Android/${currentVersion.versionName}")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IOException("下载重定向缺少目标地址（HTTP $code）")
                }
                currentUrl = URL(URL(currentUrl), location).toString()
                continue
            }
            if (code !in 200..299) {
                val detail = when (code) {
                    403 -> "GitHub API 请求频率受限（HTTP 403），请稍后再试或使用浏览器打开"
                    404 -> "未找到公开的 GitHub Release（HTTP 404）"
                    else -> "服务器返回 HTTP $code"
                }
                conn.disconnect()
                throw IOException(detail)
            }
            return conn
        }
        throw IOException("重定向次数过多")
    }

    private fun friendlyErrorMessage(t: Throwable): String {
        val msg = t.message?.takeIf { it.isNotBlank() }
        return when {
            msg != null && (msg.contains("HTTP") || msg.contains("SHA-256") || msg.contains("GitHub")) -> msg
            t is java.net.SocketTimeoutException -> "连接 GitHub 超时，请检查网络或点击浏览器打开"
            t is java.net.UnknownHostException -> "无法解析 GitHub 地址，请检查网络连接"
            else -> "检查更新失败：${msg ?: t.javaClass.simpleName}"
        }
    }

    private fun readInstalledVersion(context: Context): AppVersionInfo {
        return runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            AppVersionInfo(
                versionName = info.versionName ?: "0.1.0",
                versionCode = info.longVersionCode,
            )
        }.getOrElse {
            AppVersionInfo(versionName = "0.1.0", versionCode = 1L)
        }
    }

    companion object {
        const val DEFAULT_RELEASES_API_URL =
            "https://api.github.com/repos/EdwardKot/falema/releases?per_page=10"
        private const val UPDATES_SUBDIR = "updates"
        private const val MAX_REDIRECTS = 5
        private const val CONNECT_TIMEOUT_MS = 12_000
        private const val READ_TIMEOUT_MS = 25_000
    }
}
