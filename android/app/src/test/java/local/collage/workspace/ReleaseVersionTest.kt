package local.collage.workspace

import local.collage.workspace.updater.GitHubAssetDto
import local.collage.workspace.updater.GitHubReleaseDto
import local.collage.workspace.updater.ReleaseCheckResult
import local.collage.workspace.updater.ReleaseSelector
import local.collage.workspace.updater.SemanticVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseVersionTest {
    @Test
    fun parsesAndComparesSemanticVersions() {
        val v010 = SemanticVersion.parse("android-v0.1.0")
        val v011 = SemanticVersion.parse("android-v0.1.1")
        val v011Rc = SemanticVersion.parse("android-v0.1.1-rc.1")
        val v020 = SemanticVersion.parse("v0.2.0")

        assertNotNull(v010)
        assertNotNull(v011)
        assertNotNull(v011Rc)
        assertNotNull(v020)
        assertTrue(v010!! < v011Rc!!)
        assertTrue(v011Rc < v011!!)
        assertTrue(v011 < v020!!)
    }

    @Test
    fun ignoresMacOsDraftAndPrereleaseAndSelectsLatestAndroidApk() {
        val sha = "0be0a2fcaebd4c879999743828007de2822907398e98d10dbeeb19beccbbb150"
        val releases = listOf(
            GitHubReleaseDto(
                tagName = "macos-v0.9.0",
                name = "macOS v0.9.0",
                htmlUrl = "https://github.com/EdwardKot/falema/releases/tag/macos-v0.9.0",
                assets = listOf(
                    GitHubAssetDto(
                        name = "FLM-v0.9.0.dmg",
                        browserDownloadUrl = "https://github.com/EdwardKot/falema/releases/download/macos-v0.9.0/FLM-v0.9.0.dmg",
                        size = 3_200_000L,
                    ),
                ),
            ),
            GitHubReleaseDto(
                tagName = "android-v0.2.0-beta.1",
                prerelease = true,
                assets = listOf(
                    GitHubAssetDto(
                        name = "FLM-Android-v0.2.0-beta.1.apk",
                        browserDownloadUrl = "https://github.com/EdwardKot/falema/releases/download/android-v0.2.0-beta.1/FLM-Android-v0.2.0-beta.1.apk",
                        size = 3_100_000L,
                    ),
                ),
            ),
            GitHubReleaseDto(
                tagName = "android-v0.1.1",
                name = "Android v0.1.1",
                body = "修复若干问题\nSHA-256: $sha",
                htmlUrl = "https://github.com/EdwardKot/falema/releases/tag/android-v0.1.1",
                assets = listOf(
                    GitHubAssetDto(
                        name = "FLM-Android-v0.1.1.apk",
                        browserDownloadUrl = "https://github.com/EdwardKot/falema/releases/download/android-v0.1.1/FLM-Android-v0.1.1.apk",
                        size = 3_150_000L,
                    ),
                    GitHubAssetDto(
                        name = "FLM-Android-v0.1.1.apk.sha256",
                        browserDownloadUrl = "https://github.com/EdwardKot/falema/releases/download/android-v0.1.1/FLM-Android-v0.1.1.apk.sha256",
                        size = 90L,
                    ),
                ),
            ),
            GitHubReleaseDto(
                tagName = "android-v0.1.0",
                assets = listOf(
                    GitHubAssetDto(
                        name = "FLM-Android-v0.1.0.apk",
                        browserDownloadUrl = "https://github.com/EdwardKot/falema/releases/download/android-v0.1.0/FLM-Android-v0.1.0.apk",
                        size = 3_050_000L,
                    ),
                ),
            ),
        )

        val update = ReleaseSelector.selectLatestAndroidRelease(releases, currentVersionName = "0.1.0")
        assertTrue(update is ReleaseCheckResult.UpdateAvailable)
        val candidate = (update as ReleaseCheckResult.UpdateAvailable).candidate
        assertEquals("android-v0.1.1", candidate.tagName)
        assertEquals("FLM-Android-v0.1.1.apk", candidate.apkName)
        assertEquals(sha, candidate.inlineSha256)
        assertNotNull(candidate.sha256AssetUrl)

        val upToDate = ReleaseSelector.selectLatestAndroidRelease(releases, currentVersionName = "0.1.1")
        assertTrue(upToDate is ReleaseCheckResult.UpToDate)
        assertEquals("android-v0.1.1", (upToDate as ReleaseCheckResult.UpToDate).latestTag)
    }

    @Test
    fun enforcesHttpsGitHubHostAllowlist() {
        assertTrue(ReleaseSelector.isAllowedDownloadUrl("https://github.com/EdwardKot/falema/releases/download/android-v0.1.0/a.apk"))
        assertTrue(ReleaseSelector.isAllowedDownloadUrl("https://objects.githubusercontent.com/github-production-release-asset/123"))
        assertFalse(ReleaseSelector.isAllowedDownloadUrl("http://github.com/EdwardKot/falema/releases/download/android-v0.1.0/a.apk"))
        assertFalse(ReleaseSelector.isAllowedDownloadUrl("https://evil.example.com/FLM.apk"))
        assertFalse(ReleaseSelector.isAllowedDownloadUrl("https://github.com.evil.com/FLM.apk"))
    }
}
