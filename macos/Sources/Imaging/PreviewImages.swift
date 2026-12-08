import CoreGraphics
import Foundation
import os

struct PreviewRequest: Hashable, Sendable {
    let asset: PhotoAsset
    let pixels: Int
}

/// Concurrent, byte-bounded image preview cache with separate thumbnail and canvas lanes.
/// - Cache hits return immediately without waiting behind active decodes.
/// - Identical concurrent requests share one in-flight decode task with consumer ref-counting:
///   cancelling one off-screen tile keeps the decode alive while another consumer still needs it,
///   and cancels the decode as soon as the last consumer leaves.
final class PreviewImages: Sendable {
    typealias Decoder = @Sendable (PreviewRequest) -> CGImage?

    static let thumbnailMaxPixels = 360

    // Separate caches & concurrency gates keep a scrolling library from delaying canvas previews.
    private let thumbnails: ImageCache
    private let canvas: ImageCache

    init(
        thumbnailByteBudget: Int = 80 * 1024 * 1024,
        canvasByteBudget: Int = 96 * 1024 * 1024,
        thumbnailConcurrency: Int = 5,
        canvasConcurrency: Int = 2,
        decoder: @escaping Decoder = PreviewImages.defaultDecode
    ) {
        self.thumbnails = ImageCache(
            byteBudget: thumbnailByteBudget,
            maxConcurrency: thumbnailConcurrency,
            priority: .utility,
            decoder: decoder
        )
        self.canvas = ImageCache(
            byteBudget: canvasByteBudget,
            maxConcurrency: canvasConcurrency,
            priority: .userInitiated,
            decoder: decoder
        )
    }

    func cachedImage(for request: PreviewRequest) -> CGImage? {
        let lane = request.pixels <= Self.thumbnailMaxPixels ? thumbnails : canvas
        return lane.cachedImage(for: request)
    }

    func image(for request: PreviewRequest) async -> CGImage? {
        let lane = request.pixels <= Self.thumbnailMaxPixels ? thumbnails : canvas
        return await lane.image(for: request)
    }

    private static func defaultDecode(_ request: PreviewRequest) -> CGImage? {
        ImageDecoder.decode(
            request.asset,
            maxPixels: request.pixels,
            preferEmbeddedThumbnail: request.pixels <= thumbnailMaxPixels
        )
    }
}

private final class ImageCache: Sendable {
    private final class Key: NSObject {
        let request: PreviewRequest
        init(_ request: PreviewRequest) { self.request = request }
        override var hash: Int { request.hashValue }
        override func isEqual(_ object: Any?) -> Bool { (object as? Key)?.request == request }
    }

    private struct InFlight {
        let attemptID: UUID
        let task: Task<CGImage?, Never>
        var consumers: Set<UUID>
    }

    private struct CacheBox: @unchecked Sendable {
        let storage = NSCache<Key, CGImage>()
        var inFlight: [PreviewRequest: InFlight] = [:]
    }

    private let state: OSAllocatedUnfairLock<CacheBox>
    private let gate: ConcurrencyGate
    private let priority: TaskPriority
    private let decoder: PreviewImages.Decoder

    init(byteBudget: Int, maxConcurrency: Int, priority: TaskPriority, decoder: @escaping PreviewImages.Decoder) {
        let box = CacheBox()
        box.storage.totalCostLimit = byteBudget
        self.state = OSAllocatedUnfairLock(initialState: box)
        self.gate = ConcurrencyGate(limit: maxConcurrency)
        self.priority = priority
        self.decoder = decoder
    }

    func cachedImage(for request: PreviewRequest) -> CGImage? {
        state.withLock { $0.storage.object(forKey: Key(request)) }
    }

    func image(for request: PreviewRequest) async -> CGImage? {
        guard !Task.isCancelled else { return nil }
        let consumerID = UUID()

        enum Lookup {
            case hit(CGImage)
            case joined(Task<CGImage?, Never>)
        }

        let lookup: Lookup = state.withLock { box in
            if let cached = box.storage.object(forKey: Key(request)) {
                return .hit(cached)
            }
            if var existing = box.inFlight[request] {
                existing.consumers.insert(consumerID)
                box.inFlight[request] = existing
                return .joined(existing.task)
            }
            let attemptID = UUID()
            let task = Task.detached(priority: priority) { [weak self, gate, decoder] () -> CGImage? in
                let acquired = await gate.acquire()
                guard acquired else {
                    self?.finishAttempt(request: request, attemptID: attemptID, image: nil)
                    return nil
                }
                defer {
                    Task { await gate.release() }
                }
                guard !Task.isCancelled else {
                    self?.finishAttempt(request: request, attemptID: attemptID, image: nil)
                    return nil
                }
                let decoded = decoder(request)
                let published = Task.isCancelled ? nil : decoded
                self?.finishAttempt(request: request, attemptID: attemptID, image: published)
                return published
            }
            box.inFlight[request] = InFlight(attemptID: attemptID, task: task, consumers: [consumerID])
            return .joined(task)
        }

        switch lookup {
        case .hit(let image):
            return image
        case .joined(let task):
            let result = await withTaskCancellationHandler {
                await task.value
            } onCancel: {
                self.removeConsumer(consumerID, for: request)
            }
            removeConsumer(consumerID, for: request)
            return Task.isCancelled ? nil : result
        }
    }

    private func finishAttempt(request: PreviewRequest, attemptID: UUID, image: CGImage?) {
        state.withLock { box in
            if let image {
                box.storage.setObject(image, forKey: Key(request), cost: image.bytesPerRow * image.height)
            }
            if box.inFlight[request]?.attemptID == attemptID {
                box.inFlight.removeValue(forKey: request)
            }
        }
    }

    private func removeConsumer(_ consumerID: UUID, for request: PreviewRequest) {
        let taskToCancel: Task<CGImage?, Never>? = state.withLock { box in
            guard var entry = box.inFlight[request] else { return nil }
            guard entry.consumers.remove(consumerID) != nil else { return nil }
            if entry.consumers.isEmpty {
                box.inFlight.removeValue(forKey: request)
                return entry.task
            }
            box.inFlight[request] = entry
            return nil
        }
        taskToCancel?.cancel()
    }
}

private actor ConcurrencyGate {
    private var available: Int
    private var waiters: [(id: UUID, continuation: CheckedContinuation<Bool, Never>)] = []

    init(limit: Int) {
        self.available = max(1, limit)
    }

    func acquire() async -> Bool {
        if Task.isCancelled { return false }
        if available > 0 {
            available -= 1
            return true
        }
        let id = UUID()
        return await withTaskCancellationHandler {
            await withCheckedContinuation { continuation in
                if Task.isCancelled {
                    continuation.resume(returning: false)
                } else if available > 0 {
                    available -= 1
                    continuation.resume(returning: true)
                } else {
                    waiters.append((id, continuation))
                }
            }
        } onCancel: {
            Task { await self.cancelWaiter(id: id) }
        }
    }

    func release() {
        if !waiters.isEmpty {
            let next = waiters.removeFirst()
            next.continuation.resume(returning: true)
            return
        }
        available += 1
    }

    private func cancelWaiter(id: UUID) {
        if let index = waiters.firstIndex(where: { $0.id == id }) {
            let waiter = waiters.remove(at: index)
            waiter.continuation.resume(returning: false)
        }
    }
}
