import AppKit
import Foundation
import Observation

/// Sole owner of manual GitHub Releases update checks. The DMG itself is downloaded by the default
/// browser: every file this sandboxed app writes carries a sandbox quarantine flag that the app cannot
/// remove, and an app copied out of such a DMG is refused by macOS ("exec/open not allowed").
/// Never performs automatic startup requests.
@MainActor
@Observable
final class AppUpdateSession {
    enum State: Equatable {
        case idle
        case checking
        case upToDate(latestTag: String?)
        case updateAvailable(MacOSUpdateCandidate)
        case handedToBrowser(MacOSUpdateCandidate)
        case error(message: String, fallbackURL: URL)
    }

    private(set) var state: State = .idle

    let currentVersion: String
    let currentBuild: String

    private var activeTask: Task<Void, Never>?

    init(bundle: Bundle = .main) {
        self.currentVersion = (bundle.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String) ?? "0.0.0"
        self.currentBuild = (bundle.object(forInfoDictionaryKey: "CFBundleVersion") as? String) ?? "0"
    }

    func checkForUpdates() {
        cancel()
        state = .checking
        Self.removeLegacyDownloads()
        let versionSnapshot = currentVersion
        activeTask = Task { [weak self] in
            do {
                let data = try await Self.fetchAllowedHTTPSData(
                    url: ReleaseUpdateSelector.releasesAPIURL,
                    accept: "application/vnd.github+json",
                    userAgent: "Falema-macOS/\(versionSnapshot)"
                )
                try Task.checkCancellation()
                let releases = try ReleaseUpdateSelector.decodeReleases(from: data)
                let result = ReleaseUpdateSelector.selectLatestMacOSRelease(
                    from: releases,
                    currentVersionString: versionSnapshot
                )
                guard let self, !Task.isCancelled else { return }
                switch result {
                case let .updateAvailable(candidate):
                    self.state = .updateAvailable(candidate)
                case let .upToDate(_, latestTag):
                    self.state = .upToDate(latestTag: latestTag)
                }
            } catch is CancellationError {
                return
            } catch {
                guard let self, !Task.isCancelled else { return }
                self.state = .error(
                    message: Self.friendlyErrorMessage(error),
                    fallbackURL: ReleaseUpdateSelector.releasesPageURL
                )
            }
        }
    }

    /// Hands the verified-host DMG URL to the default browser, which downloads it with an ordinary
    /// quarantine so Gatekeeper can offer 「仍要打开」 for this ad-hoc signed app.
    func downloadInBrowser(_ candidate: MacOSUpdateCandidate) {
        guard ReleaseUpdateSelector.isAllowedDownloadURL(candidate.dmgDownloadURL) else {
            state = .error(message: UpdateError.disallowedHost.errorDescription ?? "", fallbackURL: candidate.htmlURL)
            return
        }
        cancel()
        NSWorkspace.shared.open(candidate.dmgDownloadURL)
        state = .handedToBrowser(candidate)
    }

    func openReleasePage(_ url: URL) {
        guard ReleaseUpdateSelector.isAllowedGitHubPageURLString(url.absoluteString) else { return }
        NSWorkspace.shared.open(url)
    }

    func cancel() {
        activeTask?.cancel()
        activeTask = nil
        if case .checking = state { state = .idle }
    }

    // MARK: - Private HTTPS Helpers

    private enum UpdateError: LocalizedError {
        case disallowedHost
        case httpStatus(Int)

        var errorDescription: String? {
            switch self {
            case .disallowedHost:
                return "拒绝访问非 GitHub 受信 HTTPS 地址"
            case .httpStatus(403):
                return "GitHub API 请求频率受限（HTTP 403），请稍后再试或使用浏览器打开"
            case .httpStatus(404):
                return "未找到公开的 GitHub Release（HTTP 404）"
            case let .httpStatus(code):
                return "服务器返回 HTTP \(code)"
            }
        }
    }

    /// v0.0.15–v0.0.18 downloaded DMGs into the container; those copies are unusable, so drop them.
    private static func removeLegacyDownloads() {
        let fm = FileManager.default
        guard let caches = fm.urls(for: .cachesDirectory, in: .userDomainMask).first else { return }
        try? fm.removeItem(at: caches.appendingPathComponent("Updates", isDirectory: true))
    }

    private nonisolated static func fetchAllowedHTTPSData(
        url: URL,
        accept: String,
        userAgent: String
    ) async throws -> Data {
        guard ReleaseUpdateSelector.isAllowedDownloadURL(url) else {
            throw UpdateError.disallowedHost
        }
        var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 15)
        request.setValue(accept, forHTTPHeaderField: "Accept")
        request.setValue(userAgent, forHTTPHeaderField: "User-Agent")

        let delegate = AllowedRedirectDelegate()
        let session = URLSession(configuration: .ephemeral, delegate: delegate, delegateQueue: nil)
        defer { session.finishTasksAndInvalidate() }

        let (data, response) = try await session.data(for: request)
        if let http = response as? HTTPURLResponse, !(200...299).contains(http.statusCode) {
            throw UpdateError.httpStatus(http.statusCode)
        }
        return data
    }

    private nonisolated static func friendlyErrorMessage(_ error: Error) -> String {
        if let updateErr = error as? UpdateError, let desc = updateErr.errorDescription {
            return desc
        }
        let nsError = error as NSError
        if nsError.domain == NSURLErrorDomain {
            switch nsError.code {
            case NSURLErrorTimedOut:
                return "连接 GitHub 超时，请检查网络或点击浏览器打开"
            case NSURLErrorNotConnectedToInternet, NSURLErrorCannotFindHost:
                return "无法连接 GitHub，请检查网络连接"
            default:
                break
            }
        }
        return "检查更新失败：\(error.localizedDescription)"
    }
}

private final class AllowedRedirectDelegate: NSObject, URLSessionTaskDelegate, @unchecked Sendable {
    func urlSession(
        _ session: URLSession,
        task: URLSessionTask,
        willPerformHTTPRedirection response: HTTPURLResponse,
        newRequest request: URLRequest
    ) async -> URLRequest? {
        guard let url = request.url, ReleaseUpdateSelector.isAllowedDownloadURL(url) else {
            return nil
        }
        return request
    }
}
