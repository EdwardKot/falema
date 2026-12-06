import AppKit
import CryptoKit
import Foundation
import Observation

/// Sole owner of manual GitHub Releases update checks, DMG downloads, SHA-256 verification,
/// and opening the verified DMG in Finder. Never performs automatic startup requests.
@MainActor
@Observable
final class AppUpdateSession {
    enum State: Equatable {
        case idle
        case checking
        case upToDate(latestTag: String?)
        case updateAvailable(MacOSUpdateCandidate)
        case downloading(candidate: MacOSUpdateCandidate, bytesWritten: Int64, totalBytes: Int64)
        case verifying(MacOSUpdateCandidate)
        case ready(candidate: MacOSUpdateCandidate, fileURL: URL, sha256Verified: Bool)
        case error(message: String, fallbackURL: URL)
    }

    private(set) var state: State = .idle

    let currentVersion: String
    let currentBuild: String

    private var activeTask: Task<Void, Never>?
    private var activeDownloadTask: URLSessionDownloadTask?

    init(bundle: Bundle = .main) {
        self.currentVersion = (bundle.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String) ?? "0.0.0"
        self.currentBuild = (bundle.object(forInfoDictionaryKey: "CFBundleVersion") as? String) ?? "0"
    }

    func checkForUpdates() {
        cancel()
        state = .checking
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

    func downloadAndOpen(_ candidate: MacOSUpdateCandidate) {
        cancel()
        state = .downloading(candidate: candidate, bytesWritten: 0, totalBytes: candidate.dmgSizeBytes)
        let versionSnapshot = currentVersion

        activeTask = Task { [weak self] in
            do {
                guard ReleaseUpdateSelector.isAllowedDownloadURL(candidate.dmgDownloadURL) else {
                    throw UpdateError.disallowedHost
                }

                let expectedSHA256 = await Self.resolveExpectedSHA256(
                    candidate: candidate,
                    userAgent: "Falema-macOS/\(versionSnapshot)"
                )
                try Task.checkCancellation()

                let downloadedURL = try await Self.downloadDMG(
                    candidate: candidate,
                    userAgent: "Falema-macOS/\(versionSnapshot)",
                    onTaskCreated: { [weak self] task in
                        Task { @MainActor in self?.activeDownloadTask = task }
                    },
                    onProgress: { [weak self] written, total in
                        Task { @MainActor in
                            guard let self, case .downloading = self.state else { return }
                            self.state = .downloading(
                                candidate: candidate,
                                bytesWritten: written,
                                totalBytes: total > 0 ? total : candidate.dmgSizeBytes
                            )
                        }
                    }
                )

                try Task.checkCancellation()
                await MainActor.run { self?.state = .verifying(candidate) }

                let verified = try await Task.detached(priority: .userInitiated) {
                    try Self.verifyAndMoveDMG(
                        tempURL: downloadedURL,
                        fileName: candidate.dmgName,
                        expectedSHA256: expectedSHA256
                    )
                }.value

                guard let self, !Task.isCancelled else { return }
                self.activeDownloadTask = nil
                self.state = .ready(
                    candidate: candidate,
                    fileURL: verified.destinationURL,
                    sha256Verified: verified.sha256Verified
                )
                NSWorkspace.shared.open(verified.destinationURL)
            } catch is CancellationError {
                guard let self else { return }
                self.activeDownloadTask = nil
                self.state = .updateAvailable(candidate)
            } catch {
                guard let self, !Task.isCancelled else { return }
                self.activeDownloadTask = nil
                self.state = .error(
                    message: Self.friendlyErrorMessage(error),
                    fallbackURL: candidate.htmlURL
                )
            }
        }
    }

    func openDownloadedInstaller(_ fileURL: URL) {
        NSWorkspace.shared.open(fileURL)
    }

    func openReleasePage(_ url: URL) {
        guard ReleaseUpdateSelector.isAllowedGitHubPageURLString(url.absoluteString) else { return }
        NSWorkspace.shared.open(url)
    }

    func cancel() {
        activeTask?.cancel()
        activeTask = nil
        activeDownloadTask?.cancel()
        activeDownloadTask = nil
        switch state {
        case .checking:
            state = .idle
        case let .downloading(candidate, _, _), let .verifying(candidate):
            state = .updateAvailable(candidate)
        default:
            break
        }
    }

    // MARK: - Private HTTPS & Verification Helpers

    private enum UpdateError: LocalizedError {
        case disallowedHost
        case httpStatus(Int)
        case sha256Mismatch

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
            case .sha256Mismatch:
                return "安装包 SHA-256 校验未通过，已自动删除异常文件"
            }
        }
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

    private nonisolated static func resolveExpectedSHA256(
        candidate: MacOSUpdateCandidate,
        userAgent: String
    ) async -> String? {
        if let shaURL = candidate.sha256AssetURL,
           let data = try? await fetchAllowedHTTPSData(url: shaURL, accept: "text/plain", userAgent: userAgent),
           let text = String(data: data, encoding: .utf8),
           let parsed = ReleaseUpdateSelector.parseSHA256Text(text) {
            return parsed
        }
        return candidate.inlineSHA256
    }

    private nonisolated static func downloadDMG(
        candidate: MacOSUpdateCandidate,
        userAgent: String,
        onTaskCreated: @escaping @Sendable (URLSessionDownloadTask) -> Void,
        onProgress: @escaping @Sendable (Int64, Int64) -> Void
    ) async throws -> URL {
        var request = URLRequest(url: candidate.dmgDownloadURL, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 60)
        request.setValue("application/octet-stream", forHTTPHeaderField: "Accept")
        request.setValue(userAgent, forHTTPHeaderField: "User-Agent")

        return try await withCheckedThrowingContinuation { continuation in
            let delegate = DMGDownloadDelegate(
                onProgress: onProgress,
                onFinish: { result in
                    continuation.resume(with: result)
                }
            )
            let session = URLSession(configuration: .ephemeral, delegate: delegate, delegateQueue: nil)
            let task = session.downloadTask(with: request)
            delegate.session = session
            onTaskCreated(task)
            task.resume()
        }
    }

    private nonisolated static func verifyAndMoveDMG(
        tempURL: URL,
        fileName: String,
        expectedSHA256: String?
    ) throws -> (destinationURL: URL, sha256Verified: Bool) {
        let fm = FileManager.default
        defer { try? fm.removeItem(at: tempURL) }

        let actualSHA256 = try computeSHA256(fileURL: tempURL)
        let verified: Bool
        if let expectedSHA256 {
            guard actualSHA256.caseInsensitiveCompare(expectedSHA256) == .orderedSame else {
                throw UpdateError.sha256Mismatch
            }
            verified = true
        } else {
            verified = false
        }

        let cachesDir = fm.urls(for: .cachesDirectory, in: .userDomainMask).first ?? fm.temporaryDirectory
        let updatesDir = cachesDir.appendingPathComponent("Updates", isDirectory: true)
        try fm.createDirectory(at: updatesDir, withIntermediateDirectories: true)

        // Clean older downloaded DMGs to keep local cache tidy
        if let existing = try? fm.contentsOfDirectory(at: updatesDir, includingPropertiesForKeys: nil) {
            for item in existing {
                try? fm.removeItem(at: item)
            }
        }

        let safeName = fileName.replacingOccurrences(
            of: #"[^A-Za-z0-9._-]"#,
            with: "_",
            options: .regularExpression
        )
        let finalName = safeName.lowercased().hasSuffix(".dmg") ? safeName : "\(safeName).dmg"
        let destinationURL = updatesDir.appendingPathComponent(finalName)
        if fm.fileExists(atPath: destinationURL.path) {
            try fm.removeItem(at: destinationURL)
        }
        try fm.copyItem(at: tempURL, to: destinationURL)
        return (destinationURL, verified)
    }

    private nonisolated static func computeSHA256(fileURL: URL) throws -> String {
        let handle = try FileHandle(forReadingFrom: fileURL)
        defer { try? handle.close() }
        var hasher = SHA256()
        while let chunk = try handle.read(upToCount: 64 * 1024), !chunk.isEmpty {
            hasher.update(data: chunk)
        }
        return hasher.finalize().map { String(format: "%02x", $0) }.joined()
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

private final class DMGDownloadDelegate: NSObject, URLSessionDownloadDelegate, @unchecked Sendable {
    private let onProgress: @Sendable (Int64, Int64) -> Void
    private let lock = NSLock()
    private var onFinish: ((Result<URL, Error>) -> Void)?
    weak var session: URLSession?

    init(
        onProgress: @escaping @Sendable (Int64, Int64) -> Void,
        onFinish: @escaping (Result<URL, Error>) -> Void
    ) {
        self.onProgress = onProgress
        self.onFinish = onFinish
    }

    private func complete(_ result: Result<URL, Error>) {
        lock.lock()
        let callback = onFinish
        onFinish = nil
        lock.unlock()
        session?.finishTasksAndInvalidate()
        callback?(result)
    }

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

    func urlSession(
        _ session: URLSession,
        downloadTask: URLSessionDownloadTask,
        didWriteData bytesWritten: Int64,
        totalBytesWritten: Int64,
        totalBytesExpectedToWrite: Int64
    ) {
        onProgress(totalBytesWritten, totalBytesExpectedToWrite)
    }

    func urlSession(
        _ session: URLSession,
        downloadTask: URLSessionDownloadTask,
        didFinishDownloadingTo location: URL
    ) {
        if let http = downloadTask.response as? HTTPURLResponse, !(200...299).contains(http.statusCode) {
            complete(.failure(NSError(
                domain: "AppUpdateSession",
                code: http.statusCode,
                userInfo: [NSLocalizedDescriptionKey: "下载失败（HTTP \(http.statusCode)）"]
            )))
            return
        }
        let tempCopy = FileManager.default.temporaryDirectory
            .appendingPathComponent("flm-update-\(UUID().uuidString).dmg")
        do {
            try FileManager.default.copyItem(at: location, to: tempCopy)
            complete(.success(tempCopy))
        } catch {
            complete(.failure(error))
        }
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        if let error {
            let ns = error as NSError
            if ns.domain == NSURLErrorDomain && ns.code == NSURLErrorCancelled {
                complete(.failure(CancellationError()))
            } else {
                complete(.failure(error))
            }
        }
    }
}
