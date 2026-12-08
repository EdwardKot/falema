import Foundation
import Observation

@MainActor @Observable
final class ExportSession {
    private struct Job {
        let state: CompositionSnapshot
        let assets: [URL: PhotoAsset]
        let folder: URL
        var pending: [ExportPage]
        var savedHDR = 0
        var savedSDR = 0
    }

    private enum PageResult: Sendable {
        case succeeded(ExportPage, JPEGDynamicRange)
        case failed(ExportPage, String)
        case cancelled
    }

    /// Cap concurrent rasterization/encoding to keep peak memory bounded on Apple Silicon.
    static var defaultMaxConcurrency: Int {
        min(3, max(2, ProcessInfo.processInfo.activeProcessorCount / 3))
    }

    /// Scale concurrency down for high-megapixel canvases (e.g. 6144×6144 = 37.7 MP)
    /// so peak SDR/HDR working buffers stay bounded on unified memory.
    nonisolated static func concurrencyLimit(for canvas: PixelSize, pageCount: Int, baseLimit: Int) -> Int {
        let clamped = canvas.clamped
        let pixels = Int64(clamped.width) * Int64(clamped.height)
        let pixelBudgetCap: Int
        if pixels > 16_000_000 {
            pixelBudgetCap = 1
        } else if pixels > 6_000_000 {
            pixelBudgetCap = min(2, baseLimit)
        } else {
            pixelBudgetCap = baseLimit
        }
        return max(1, min(pixelBudgetCap, max(1, pageCount)))
    }

    private(set) var progress: Double?
    private(set) var message: String?
    private(set) var completedSummary: String?
    private(set) var completedSnapshot: CompositionSnapshot?
    var canRetry: Bool { progress == nil && job?.pending.isEmpty == false }
    var isCompleted: Bool { progress == nil && !canRetry && completedSummary != nil }
    @ObservationIgnored private let writer = JPEGWriter()
    @ObservationIgnored private let maxConcurrency: Int
    @ObservationIgnored private var task: Task<Void, Never>?
    private var job: Job?

    init(maxConcurrency: Int = ExportSession.defaultMaxConcurrency) {
        self.maxConcurrency = max(1, maxConcurrency)
    }

    func start(_ batch: RenderBatch, to folder: URL) {
        guard progress == nil, batch.blockingIssue == nil else { return }
        let pages = batch.pages
        guard !pages.isEmpty else { return }
        let name = ExportBatchName.make()
        let used = Set(pages.flatMap { $0.page.slots.compactMap(\.assetID) })
        job = Job(
            state: batch.snapshot, assets: batch.assets.filter { used.contains($0.key) },
            folder: folder, pending: pages.map {
                ExportPage(number: $0.number, page: $0.page, batchPrefix: name)
            }
        )
        retry()
    }

    func retry() {
        guard canRetry, let job else { return }
        let items = job.pending
        let state = job.state
        let assets = job.assets
        let folder = job.folder
        let limit = Self.concurrencyLimit(for: state.canvas, pageCount: items.count, baseLimit: maxConcurrency)

        message = nil
        completedSummary = nil
        completedSnapshot = nil
        progress = 0
        task = Task { [weak self, writer] in
            var firstFailure: (number: Int, message: String)?
            var completedCount = 0

            await withTaskGroup(of: PageResult.self) { group in
                var nextIndex = 0

                func enqueueNext() {
                    guard nextIndex < items.count, !Task.isCancelled else { return }
                    let item = items[nextIndex]
                    nextIndex += 1
                    group.addTask {
                        if Task.isCancelled { return .cancelled }
                        do {
                            let range = try await writer.write(item, using: state, assets: assets, to: folder)
                            return .succeeded(item, range)
                        } catch is CancellationError {
                            return .cancelled
                        } catch {
                            return .failed(item, "\(item.fileName) · \(error.localizedDescription)")
                        }
                    }
                }

                for _ in 0..<limit { enqueueNext() }

                for await result in group {
                    switch result {
                    case let .succeeded(item, range):
                        self?.record(range, page: item)
                        completedCount += 1
                        self?.progress = Double(completedCount) / Double(items.count)
                    case let .failed(item, description):
                        if firstFailure == nil || item.number < firstFailure!.number {
                            firstFailure = (item.number, description)
                        }
                        completedCount += 1
                        self?.progress = Double(completedCount) / Double(items.count)
                    case .cancelled:
                        break
                    }
                    if Task.isCancelled {
                        group.cancelAll()
                    } else {
                        enqueueNext()
                    }
                }
            }

            let remaining = self?.job?.pending.count ?? 0
            let hdr = self?.job?.savedHDR ?? 0
            let sdr = self?.job?.savedSDR ?? 0
            let modes = "HDR \(hdr) · SDR \(sdr)"
            if Task.isCancelled {
                self?.message = "已取消 · \(modes)，剩余 \(remaining) 张"
            } else if let firstFailure {
                self?.message = "\(modes)，\(remaining) 张失败。\(firstFailure.message)"
            } else {
                let total = hdr + sdr
                self?.message = "已渲染 \(total) 张到「\(folder.lastPathComponent)」 · \(modes)"
                let destination = folder.lastPathComponent
                self?.completedSummary = "已导出 \(total) 张至\(destination)"
                self?.completedSnapshot = state
            }
            self?.progress = nil
            self?.task = nil
        }
    }

    private func record(_ range: JPEGDynamicRange, page: ExportPage) {
        switch range {
        case .hdr: job?.savedHDR += 1
        case .sdr: job?.savedSDR += 1
        }
        job?.pending.removeAll { $0.id == page.id }
    }

    func cancel() { task?.cancel() }

    func acknowledgeCompletion() {
        guard progress == nil else { return }
        completedSummary = nil
        completedSnapshot = nil
        if !canRetry { message = nil }
    }
}
