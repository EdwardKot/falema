import Foundation

struct SemanticVersion: Comparable, Hashable, Sendable, CustomStringConvertible {
    let major: Int
    let minor: Int
    let patch: Int
    let preRelease: String?

    init(major: Int, minor: Int, patch: Int, preRelease: String? = nil) {
        self.major = major
        self.minor = minor
        self.patch = patch
        self.preRelease = preRelease?.isEmpty == true ? nil : preRelease
    }

    var description: String {
        if let preRelease, !preRelease.isEmpty {
            return "\(major).\(minor).\(patch)-\(preRelease)"
        }
        return "\(major).\(minor).\(patch)"
    }

    static func < (lhs: SemanticVersion, rhs: SemanticVersion) -> Bool {
        if lhs.major != rhs.major { return lhs.major < rhs.major }
        if lhs.minor != rhs.minor { return lhs.minor < rhs.minor }
        if lhs.patch != rhs.patch { return lhs.patch < rhs.patch }
        switch (lhs.preRelease, rhs.preRelease) {
        case (nil, nil): return false
        case (nil, _): return false
        case (_, nil): return true
        case let (l?, r?): return l < r
        }
    }

    static func parse(_ raw: String) -> SemanticVersion? {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let range = trimmed.range(
            of: #"(\d+)\.(\d+)(?:\.(\d+))?(?:-([0-9A-Za-z.-]+))?"#,
            options: .regularExpression
        ) else {
            return nil
        }
        let matched = String(trimmed[range])
        let parts = matched.split(separator: "-", maxSplits: 1, omittingEmptySubsequences: false)
        let numeric = parts[0].split(separator: ".")
        guard numeric.count >= 2,
              let major = Int(numeric[0]),
              let minor = Int(numeric[1])
        else {
            return nil
        }
        let patch = numeric.count >= 3 ? (Int(numeric[2]) ?? 0) : 0
        let pre = parts.count == 2 ? String(parts[1]) : nil
        return SemanticVersion(major: major, minor: minor, patch: patch, preRelease: pre)
    }
}

struct GitHubReleaseAsset: Codable, Sendable, Equatable {
    let name: String
    let browserDownloadURL: String
    let size: Int64

    enum CodingKeys: String, CodingKey {
        case name
        case browserDownloadURL = "browser_download_url"
        case size
    }
}

struct GitHubRelease: Codable, Sendable, Equatable {
    let tagName: String
    let name: String
    let body: String
    let htmlURL: String
    let draft: Bool
    let prerelease: Bool
    let assets: [GitHubReleaseAsset]

    enum CodingKeys: String, CodingKey {
        case tagName = "tag_name"
        case name
        case body
        case htmlURL = "html_url"
        case draft
        case prerelease
        case assets
    }

    init(
        tagName: String,
        name: String = "",
        body: String = "",
        htmlURL: String = "",
        draft: Bool = false,
        prerelease: Bool = false,
        assets: [GitHubReleaseAsset] = []
    ) {
        self.tagName = tagName
        self.name = name
        self.body = body
        self.htmlURL = htmlURL
        self.draft = draft
        self.prerelease = prerelease
        self.assets = assets
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        tagName = try c.decodeIfPresent(String.self, forKey: .tagName) ?? ""
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        body = try c.decodeIfPresent(String.self, forKey: .body) ?? ""
        htmlURL = try c.decodeIfPresent(String.self, forKey: .htmlURL) ?? ""
        draft = try c.decodeIfPresent(Bool.self, forKey: .draft) ?? false
        prerelease = try c.decodeIfPresent(Bool.self, forKey: .prerelease) ?? false
        assets = try c.decodeIfPresent([GitHubReleaseAsset].self, forKey: .assets) ?? []
    }
}

struct MacOSUpdateCandidate: Sendable, Equatable {
    let version: SemanticVersion
    let tagName: String
    let title: String
    let releaseNotes: String
    let htmlURL: URL
    let dmgName: String
    let dmgDownloadURL: URL
    let dmgSizeBytes: Int64
    let sha256AssetURL: URL?
    let inlineSHA256: String?
}

enum MacOSReleaseCheckResult: Sendable, Equatable {
    case updateAvailable(MacOSUpdateCandidate)
    case upToDate(latestVersion: SemanticVersion?, latestTag: String?)
}

enum ReleaseUpdateSelector {
    static let releasesPageURL = URL(string: "https://github.com/EdwardKot/falema/releases")!
    static let releasesAPIURL = URL(string: "https://api.github.com/repos/EdwardKot/falema/releases?per_page=10")!

    static func decodeReleases(from data: Data) throws -> [GitHubRelease] {
        try JSONDecoder().decode([GitHubRelease].self, from: data)
    }

    static func selectLatestMacOSRelease(
        from releases: [GitHubRelease],
        currentVersionString: String
    ) -> MacOSReleaseCheckResult {
        let current = SemanticVersion.parse(currentVersionString) ?? SemanticVersion(major: 0, minor: 0, patch: 0)

        let candidates: [MacOSUpdateCandidate] = releases.compactMap { release in
            guard !release.draft, !release.prerelease else { return nil }
            if release.tagName.lowercased().hasPrefix("android-") { return nil }

            let dmgAssets = release.assets.filter { asset in
                asset.name.lowercased().hasSuffix(".dmg") && isAllowedDownloadURLString(asset.browserDownloadURL)
            }
            guard let chosenDMG = dmgAssets.first(where: { $0.name.lowercased().contains("arm64") }) ?? dmgAssets.first,
                  let dmgURL = URL(string: chosenDMG.browserDownloadURL)
            else {
                return nil
            }

            guard let version = SemanticVersion.parse(release.tagName) ?? SemanticVersion.parse(chosenDMG.name) else {
                return nil
            }

            let expectedSidecar = "\(chosenDMG.name).sha256".lowercased()
            let shaAsset = release.assets.first(where: {
                $0.name.lowercased() == expectedSidecar && isAllowedDownloadURLString($0.browserDownloadURL)
            }) ?? {
                let shaFiles = release.assets.filter {
                    $0.name.lowercased().hasSuffix(".sha256") && isAllowedDownloadURLString($0.browserDownloadURL)
                }
                return shaFiles.count == 1 ? shaFiles.first : nil
            }()

            let htmlURL: URL = {
                if isAllowedGitHubPageURLString(release.htmlURL), let u = URL(string: release.htmlURL) {
                    return u
                }
                return releasesPageURL
            }()

            return MacOSUpdateCandidate(
                version: version,
                tagName: release.tagName,
                title: release.name.isEmpty ? release.tagName : release.name,
                releaseNotes: release.body.trimmingCharacters(in: .whitespacesAndNewlines),
                htmlURL: htmlURL,
                dmgName: chosenDMG.name,
                dmgDownloadURL: dmgURL,
                dmgSizeBytes: chosenDMG.size,
                sha256AssetURL: shaAsset.flatMap { URL(string: $0.browserDownloadURL) },
                inlineSHA256: extractSHA256FromBody(release.body)
            )
        }

        guard let latest = candidates.max(by: { $0.version < $1.version }) else {
            return .upToDate(latestVersion: nil, latestTag: nil)
        }

        if latest.version > current {
            return .updateAvailable(latest)
        }
        return .upToDate(latestVersion: latest.version, latestTag: latest.tagName)
    }

    static func isAllowedDownloadURL(_ url: URL) -> Bool {
        guard url.scheme?.lowercased() == "https",
              let host = url.host?.lowercased(), !host.isEmpty
        else {
            return false
        }
        return host == "github.com" ||
            host == "api.github.com" ||
            host.hasSuffix(".githubusercontent.com")
    }

    static func isAllowedDownloadURLString(_ raw: String) -> Bool {
        guard let url = URL(string: raw.trimmingCharacters(in: .whitespacesAndNewlines)) else {
            return false
        }
        return isAllowedDownloadURL(url)
    }

    static func isAllowedGitHubPageURLString(_ raw: String) -> Bool {
        guard let url = URL(string: raw.trimmingCharacters(in: .whitespacesAndNewlines)),
              url.scheme?.lowercased() == "https",
              url.host?.lowercased() == "github.com"
        else {
            return false
        }
        return true
    }

    static func parseSHA256Text(_ text: String) -> String? {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let range = trimmed.range(of: #"\b[0-9a-fA-F]{64}\b"#, options: .regularExpression) else {
            return nil
        }
        return String(trimmed[range]).lowercased()
    }

    static func extractSHA256FromBody(_ body: String) -> String? {
        guard let range = body.range(
            of: #"(?i)sha-?256[^0-9a-fA-F]{0,24}([0-9a-fA-F]{64})"#,
            options: .regularExpression
        ) else {
            return nil
        }
        return parseSHA256Text(String(body[range]))
    }
}
