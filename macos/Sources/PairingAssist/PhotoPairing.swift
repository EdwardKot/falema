import Foundation
import Vision

actor PhotoPairing {
    static let candidateLimit = 36

    private struct Analysis {
        let feature: VNFeaturePrintObservation
        let semantics: PhotoSemantics
    }

    private var analyses: [PhotoAsset: Analysis] = [:]
    private var cacheOrder: [PhotoAsset] = []
    private let colors: ColorAssist

    struct Match: Sendable {
        let photo: PhotoAsset
        let reason: String
        var partnerFirst = false
    }

    init(colors: ColorAssist) { self.colors = colors }

    func match(
        anchor: PhotoAsset, candidates: [PhotoAsset],
        progress: @Sendable (Int, Int) async -> Void = { _, _ in }
    ) async -> Match? {
        let sample = Array(candidates.filter { $0.id != anchor.id }.shuffled().prefix(Self.candidateLimit))
        guard !sample.isEmpty, let reference = analysis(for: anchor) else { return nil }
        let anchorTone = await colors.tone(of: anchor)
        var ranked: [(match: Match, score: Float)] = []
        await progress(0, sample.count)
        for (index, photo) in sample.enumerated() {
            guard !Task.isCancelled else { return nil }
            if let candidate = analysis(for: photo) {
                var distance: Float = 0
                if (try? reference.feature.computeDistance(&distance, to: candidate.feature)) != nil, distance.isFinite {
                    let tone = await colors.tone(of: photo)
                    let relation = PairRelationship(
                        anchor: reference.semantics, partner: candidate.semantics,
                        sameTone: anchorTone != nil && anchorTone == tone
                    )
                    let score = distance / (1 + distance) - relation.bonus
                    ranked.append((Match(photo: photo, reason: relation.reason, partnerFirst: relation.partnerFirst), score))
                }
            }
            await progress(index + 1, sample.count)
        }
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

    private func analysis(for asset: PhotoAsset) -> Analysis? {
        if let cached = analyses[asset] { return cached }
        guard !Task.isCancelled, let image = ImageDecoder.decode(asset, maxPixels: 384) else { return nil }
        let handler = VNImageRequestHandler(cgImage: image)
        let request = VNGenerateImageFeaturePrintRequest()
        request.imageCropAndScaleOption = .scaleFit
        guard (try? handler.perform([request])) != nil,
              let feature = request.results?.first, !Task.isCancelled else { return nil }
        let result = Analysis(feature: feature, semantics: PhotoSemantics.analyze(handler))
        if cacheOrder.count >= 512 { analyses.removeValue(forKey: cacheOrder.removeFirst()) }
        analyses[asset] = result
        cacheOrder.append(asset)
        return result
    }
}
