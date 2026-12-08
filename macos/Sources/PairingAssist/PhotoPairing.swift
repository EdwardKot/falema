import Foundation
import Vision

actor PhotoPairing {
    /// New (uncached) photos analysed per click. Everything already analysed is always compared,
    /// so each click covers more of a large folder until every photo takes part.
    static let freshAnalysisLimit = 120
    /// Vision requests running at once for uncached photos.
    static let analysisConcurrency = 4
    /// Background pre-analysis runs gentler so thumbnails and editing stay smooth.
    static let prewarmConcurrency = 2
    /// Photos pre-analysed per folder (half the cache, so large folders don't evict everything).
    static let prewarmLimit = 512
    private static let cacheCapacity = 1024

    /// Vision observations are immutable after the request finishes.
    private struct Analysis: @unchecked Sendable {
        let feature: VNFeaturePrintObservation
        let semantics: PhotoSemantics
        /// Read from the same decoded image, so tone costs no second decode.
        let tone: PhotoTone?
    }

    /// Which candidates one click compares: every cached photo plus a random batch of uncached ones.
    struct Plan: Equatable, Sendable {
        let cached: [PhotoAsset]
        let fresh: [PhotoAsset]
        var total: Int { cached.count + fresh.count }
        /// Uncached photos left for a later click.
        let deferred: Int
    }

    static func plan(candidates: [PhotoAsset], excluding anchor: PhotoAsset, isCached: (PhotoAsset) -> Bool) -> Plan {
        let pool = candidates.filter { $0.id != anchor.id }
        let cached = pool.filter(isCached)
        let uncached = pool.filter { !isCached($0) }
        let fresh = Array(uncached.shuffled().prefix(freshAnalysisLimit))
        return Plan(cached: cached, fresh: fresh, deferred: uncached.count - fresh.count)
    }

    /// Candidate counts for the progress label before analysis starts.
    func plan(anchor: PhotoAsset, candidates: [PhotoAsset]) -> Plan {
        Self.plan(candidates: candidates, excluding: anchor) { analyses[$0] != nil }
    }

    private var analyses: [PhotoAsset: Analysis] = [:]
    private var cacheOrder: [PhotoAsset] = []

    /// Vision feature-print distance below which two photos are near-duplicates (burst frames,
    /// the same shot re-exported). Measured on real travel sets: duplicates sit at 0.32–0.37,
    /// "same place, different shot" pairs start around 0.46, unrelated photos around 0.9.
    static let duplicateDistance: Float = 0.42

    struct Match: Sendable {
        let photo: PhotoAsset
        let relationship: PairRelationship?
        var partnerFirst: Bool { relationship?.partnerFirst ?? false }
        var reason: String { relationship?.reason ?? "画面特征接近" }

        init(photo: PhotoAsset, relationship: PairRelationship?) {
            self.photo = photo
            self.relationship = relationship
        }

        func reason(anchorFirst: Bool) -> String {
            relationship?.reason(anchorFirst: anchorFirst) ?? reason
        }
    }

    /// Lower is better. Similar content is rewarded, but near-duplicates are pushed behind every real pair.
    static func score(distance: Float, bonus: Float) -> Float {
        let similarity = distance / (1 + distance) - bonus
        return distance < duplicateDistance ? similarity + 1 : similarity
    }

    init() {}

    func match(
        anchor: PhotoAsset, candidates: [PhotoAsset],
        progress: @Sendable (Int, Int) async -> Void = { _, _ in }
    ) async -> Match? {
        let plan = plan(anchor: anchor, candidates: candidates)
        guard plan.total > 0 else { return nil }
        let reference: Analysis
        if let cached = analyses[anchor] {
            reference = cached
        } else {
            guard let computed = await Self.analyze(anchor) else { return nil }
            store(computed, for: anchor)
            reference = computed
        }
        let anchorTone = reference.tone
        var ranked: [(match: Match, score: Float)] = []
        var done = 0

        func evaluate(_ photo: PhotoAsset, _ candidate: Analysis) {
            var distance: Float = 0
            guard (try? reference.feature.computeDistance(&distance, to: candidate.feature)) != nil,
                  distance.isFinite else { return }
            let relation = PairRelationship(
                anchor: reference.semantics, partner: candidate.semantics,
                sameTone: anchorTone != nil && anchorTone == candidate.tone
            )
            ranked.append((Match(photo: photo, relationship: relation), Self.score(distance: distance, bonus: relation.bonus)))
        }

        await progress(0, plan.total)
        // Cached photos cost only a distance computation; report them in a few steps.
        for photo in plan.cached {
            guard !Task.isCancelled else { return nil }
            if let candidate = analyses[photo] { evaluate(photo, candidate) }
            done += 1
            if done % 24 == 0 { await progress(done, plan.total) }
        }
        await progress(done, plan.total)

        // Uncached photos: decode and run Vision a few at a time off this actor.
        let analysed = await analyzeConcurrently(plan.fresh, concurrency: Self.analysisConcurrency) { _ in
            done += 1
            await progress(done, plan.total)
        }
        for (photo, analysis) in analysed { evaluate(photo, analysis) }
        guard !Task.isCancelled else { return nil }
        return Self.closeMatches(ranked).randomElement()
    }

    /// Keep a small pool of close scores so random selection stays within comparable matches.
    static func closeMatches(_ ranked: [(match: Match, score: Float)]) -> [Match] {
        let sorted = ranked.sorted { $0.score < $1.score }
        guard let best = sorted.first?.score else { return [] }
        let limit = best + max(0.06, best * 0.25)
        return sorted.prefix(5).prefix { $0.score <= limit }.map(\.match)
    }

    /// Analyses the folder in the background (call from a low-priority task) so the first smart
    /// pairing click only compares cached results. Cancel it freely: finished photos stay cached.
    /// Returns how many photos are cached afterwards among those requested.
    @discardableResult
    func prewarm(_ photos: [PhotoAsset]) async -> Int {
        let todo = Array(photos.lazy.filter { self.analyses[$0] == nil }.prefix(Self.prewarmLimit))
        if !todo.isEmpty {
            _ = await analyzeConcurrently(todo, concurrency: Self.prewarmConcurrency) { _ in }
        }
        return photos.reduce(0) { $0 + (analyses[$1] == nil ? 0 : 1) }
    }

    /// Runs Vision on `photos`, `concurrency` at a time, storing each result as it lands.
    private func analyzeConcurrently(
        _ photos: [PhotoAsset], concurrency: Int, onEach: (PhotoAsset) async -> Void
    ) async -> [(PhotoAsset, Analysis)] {
        await withTaskGroup(of: (PhotoAsset, Analysis?).self) { group in
            var results: [(PhotoAsset, Analysis)] = []
            var queue = photos.makeIterator()
            func enqueue() {
                guard let photo = queue.next() else { return }
                group.addTask {
                    guard !Task.isCancelled else { return (photo, nil) }
                    return (photo, await Self.analyze(photo))
                }
            }
            for _ in 0..<max(1, concurrency) { enqueue() }
            while let (photo, analysis) = await group.next() {
                if Task.isCancelled {
                    group.cancelAll()
                    continue
                }
                if let analysis {
                    store(analysis, for: photo)
                    results.append((photo, analysis))
                }
                await onEach(photo)
                enqueue()
            }
            return results
        }
    }

    private func store(_ analysis: Analysis, for asset: PhotoAsset) {
        guard analyses[asset] == nil else { return }
        if cacheOrder.count >= Self.cacheCapacity { analyses.removeValue(forKey: cacheOrder.removeFirst()) }
        analyses[asset] = analysis
        cacheOrder.append(asset)
    }

    private nonisolated static func analyze(_ asset: PhotoAsset) async -> Analysis? {
        guard !Task.isCancelled, let image = ImageDecoder.decode(asset, maxPixels: 384) else { return nil }
        let handler = VNImageRequestHandler(cgImage: image)
        let request = VNGenerateImageFeaturePrintRequest()
        request.imageCropAndScaleOption = .scaleFit
        guard (try? handler.perform([request])) != nil,
              let feature = request.results?.first, !Task.isCancelled else { return nil }
        return Analysis(
            feature: feature, semantics: PhotoSemantics.analyze(handler),
            tone: ColorAssist.analyze(image).map(ColorAssist.tone(of:))
        )
    }
}
