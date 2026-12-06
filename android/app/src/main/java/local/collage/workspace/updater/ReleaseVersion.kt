package local.collage.workspace.updater

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URI

/**
 * Pure Kotlin semantic version & GitHub Release selector for Android APK updates.
 * Zero android.* dependencies so it runs in millisecond JVM unit tests.
 */
data class SemanticVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preRelease: String? = null,
) : Comparable<SemanticVersion> {
    override fun compareTo(other: SemanticVersion): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)
        return when {
            preRelease == null && other.preRelease == null -> 0
            preRelease == null -> 1
            other.preRelease == null -> -1
            else -> preRelease.compareTo(other.preRelease)
        }
    }

    override fun toString(): String =
        if (preRelease.isNullOrBlank()) "$major.$minor.$patch" else "$major.$minor.$patch-$preRelease"

    companion object {
        private val VERSION_REGEX = Regex("""(\d+)\.(\d+)(?:\.(\d+))?(?:-([0-9A-Za-z.-]+))?""")

        fun parse(raw: String): SemanticVersion? {
            val match = VERSION_REGEX.find(raw.trim()) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].toIntOrNull() ?: return null
            val patch = match.groupValues[3].ifBlank { "0" }.toIntOrNull() ?: return null
            val pre = match.groupValues[4].ifBlank { null }
            return SemanticVersion(major, minor, patch, pre)
        }
    }
}

@Serializable
data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String = "",
    val name: String = "",
    val body: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    @SerialName("published_at") val publishedAt: String = "",
    val assets: List<GitHubAssetDto> = emptyList(),
)

@Serializable
data class GitHubAssetDto(
    val name: String = "",
    @SerialName("browser_download_url") val browserDownloadUrl: String = "",
    val size: Long = 0L,
)

data class AndroidUpdateCandidate(
    val version: SemanticVersion,
    val tagName: String,
    val title: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkName: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long,
    val sha256AssetUrl: String?,
    val inlineSha256: String?,
)

sealed interface ReleaseCheckResult {
    data class UpdateAvailable(val candidate: AndroidUpdateCandidate) : ReleaseCheckResult
    data class UpToDate(val latestVersion: SemanticVersion?, val latestTag: String?) : ReleaseCheckResult
}

object ReleaseSelector {
    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val HEX_64_REGEX = Regex("""\b([0-9a-fA-F]{64})\b""")
    private val SHA_LINE_REGEX = Regex("""(?i)sha-?256[^0-9a-fA-F]{0,24}([0-9a-fA-F]{64})""")

    fun parseReleasesJson(rawJson: String): List<GitHubReleaseDto> =
        json.decodeFromString(rawJson)

    /**
     * Filters a dual-platform (macOS + Android) GitHub Releases list down to the highest
     * stable Android APK release and compares it against [currentVersionName].
     */
    fun selectLatestAndroidRelease(
        releases: List<GitHubReleaseDto>,
        currentVersionName: String,
    ): ReleaseCheckResult {
        val current = SemanticVersion.parse(currentVersionName)
            ?: SemanticVersion(0, 0, 0)

        val candidates = releases.mapNotNull { release ->
            if (release.draft || release.prerelease) return@mapNotNull null
            if (release.tagName.startsWith("macos-", ignoreCase = true)) return@mapNotNull null

            val apkAssets = release.assets.filter { asset ->
                asset.name.endsWith(".apk", ignoreCase = true) &&
                    isAllowedDownloadUrl(asset.browserDownloadUrl)
            }
            if (apkAssets.isEmpty()) return@mapNotNull null

            val chosenApk = apkAssets.firstOrNull { it.name.contains("arm64", ignoreCase = true) }
                ?: apkAssets.first()

            val version = SemanticVersion.parse(release.tagName)
                ?: SemanticVersion.parse(chosenApk.name)
                ?: return@mapNotNull null

            val expectedSidecarName = "${chosenApk.name}.sha256"
            val shaAsset = release.assets.firstOrNull {
                it.name.equals(expectedSidecarName, ignoreCase = true) &&
                    isAllowedDownloadUrl(it.browserDownloadUrl)
            } ?: release.assets.singleOrNull {
                it.name.endsWith(".sha256", ignoreCase = true) &&
                    isAllowedDownloadUrl(it.browserDownloadUrl)
            }

            val inlineSha = extractSha256FromBody(release.body)
            val safeHtmlUrl = release.htmlUrl.takeIf(::isAllowedGitHubPageUrl)
                ?: "https://github.com/EdwardKot/falema/releases"

            AndroidUpdateCandidate(
                version = version,
                tagName = release.tagName,
                title = release.name.ifBlank { release.tagName },
                releaseNotes = release.body.trim(),
                htmlUrl = safeHtmlUrl,
                apkName = chosenApk.name,
                apkDownloadUrl = chosenApk.browserDownloadUrl,
                apkSizeBytes = chosenApk.size,
                sha256AssetUrl = shaAsset?.browserDownloadUrl,
                inlineSha256 = inlineSha,
            )
        }

        val latest = candidates.maxByOrNull { it.version }
            ?: return ReleaseCheckResult.UpToDate(latestVersion = null, latestTag = null)

        return if (latest.version > current) {
            ReleaseCheckResult.UpdateAvailable(latest)
        } else {
            ReleaseCheckResult.UpToDate(latestVersion = latest.version, latestTag = latest.tagName)
        }
    }

    fun isAllowedDownloadUrl(rawUrl: String): Boolean {
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        val host = uri.host?.lowercase() ?: return false
        return host == "github.com" ||
            host == "api.github.com" ||
            host.endsWith(".githubusercontent.com")
    }

    fun isAllowedGitHubPageUrl(rawUrl: String): Boolean {
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        val host = uri.host?.lowercase() ?: return false
        return host == "github.com"
    }

    fun parseSha256Text(text: String): String? =
        HEX_64_REGEX.find(text.trim())?.groupValues?.get(1)?.lowercase()

    fun extractSha256FromBody(body: String): String? =
        SHA_LINE_REGEX.find(body)?.groupValues?.get(1)?.lowercase()
}
