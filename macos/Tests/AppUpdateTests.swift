import Foundation
import Testing
@testable import CollageWorkspace

@Suite("AppUpdate")
struct AppUpdateTests {
    @Test("语义版本解析与排序")
    func parsesAndComparesVersions() {
        let v0015 = SemanticVersion.parse("macos-v0.0.15")
        let v0016Rc = SemanticVersion.parse("macos-v0.0.16-rc.1")
        let v0016 = SemanticVersion.parse("macos-v0.0.16")
        let v010 = SemanticVersion.parse("v0.1.0")

        #expect(v0015 != nil)
        #expect(v0016Rc != nil)
        #expect(v0016 != nil)
        #expect(v010 != nil)
        #expect(v0015! < v0016Rc!)
        #expect(v0016Rc! < v0016!)
        #expect(v0016! < v010!)
    }

    @Test("筛选最新 macOS DMG 并忽略 Android、草稿和预发布")
    func selectsLatestMacOSDMG() {
        let sha = "f0d7805dd258fadcc72c7967cdb3de505181020a0fe134343d7b0694d1c680f7"
        let releases = [
            GitHubRelease(
                tagName: "android-v0.9.0",
                name: "Android v0.9.0",
                htmlURL: "https://github.com/EdwardKot/falema/releases/tag/android-v0.9.0",
                assets: [
                    GitHubReleaseAsset(
                        name: "FLM-Android-v0.9.0.apk",
                        browserDownloadURL: "https://github.com/EdwardKot/falema/releases/download/android-v0.9.0/FLM-Android-v0.9.0.apk",
                        size: 3_100_000
                    )
                ]
            ),
            GitHubRelease(
                tagName: "macos-v0.1.0-beta.1",
                prerelease: true,
                assets: [
                    GitHubReleaseAsset(
                        name: "FLM-v0.1.0-beta.1.dmg",
                        browserDownloadURL: "https://github.com/EdwardKot/falema/releases/download/macos-v0.1.0-beta.1/FLM-v0.1.0-beta.1.dmg",
                        size: 3_200_000
                    )
                ]
            ),
            GitHubRelease(
                tagName: "macos-v0.0.16",
                name: "macOS v0.0.16",
                body: "新增手动检查更新\nSHA-256: \(sha)",
                htmlURL: "https://github.com/EdwardKot/falema/releases/tag/macos-v0.0.16",
                assets: [
                    GitHubReleaseAsset(
                        name: "FLM-v0.0.16.dmg",
                        browserDownloadURL: "https://github.com/EdwardKot/falema/releases/download/macos-v0.0.16/FLM-v0.0.16.dmg",
                        size: 3_120_000
                    ),
                    GitHubReleaseAsset(
                        name: "FLM-v0.0.16.dmg.sha256",
                        browserDownloadURL: "https://github.com/EdwardKot/falema/releases/download/macos-v0.0.16/FLM-v0.0.16.dmg.sha256",
                        size: 84
                    )
                ]
            )
        ]

        let result = ReleaseUpdateSelector.selectLatestMacOSRelease(from: releases, currentVersionString: "0.0.15")
        if case let .updateAvailable(candidate) = result {
            #expect(candidate.tagName == "macos-v0.0.16")
            #expect(candidate.dmgName == "FLM-v0.0.16.dmg")
            #expect(candidate.inlineSHA256 == sha)
            #expect(candidate.sha256AssetURL != nil)
        } else {
            Issue.record("Expected updateAvailable for macOS v0.0.16")
        }

        let same = ReleaseUpdateSelector.selectLatestMacOSRelease(from: releases, currentVersionString: "0.0.16")
        #expect(same == .upToDate(latestVersion: SemanticVersion(major: 0, minor: 0, patch: 16), latestTag: "macos-v0.0.16"))
    }

    @Test("仅允许 GitHub HTTPS 下载域名")
    func enforcesGitHubHTTPSAllowlist() {
        #expect(ReleaseUpdateSelector.isAllowedDownloadURLString("https://github.com/EdwardKot/falema/releases/download/macos-v0.0.15/FLM-v0.0.15.dmg"))
        #expect(ReleaseUpdateSelector.isAllowedDownloadURLString("https://objects.githubusercontent.com/github-production-release-asset/123"))
        #expect(!ReleaseUpdateSelector.isAllowedDownloadURLString("http://github.com/EdwardKot/falema/releases/download/macos-v0.0.15/FLM-v0.0.15.dmg"))
        #expect(!ReleaseUpdateSelector.isAllowedDownloadURLString("https://evil.example.com/FLM.dmg"))
        #expect(!ReleaseUpdateSelector.isAllowedDownloadURLString("https://github.com.evil.com/FLM.dmg"))
    }
}
