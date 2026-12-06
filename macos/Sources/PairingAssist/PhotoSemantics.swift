import Foundation
import Vision

struct PhotoSemantics: Sendable {
    enum Framing: Sendable {
        case environment, medium, detail, unknown

        init(faceHeight: CGFloat?, subjectCoverage: CGFloat?, hasScene: Bool) {
            if let faceHeight {
                if faceHeight >= 0.26 { self = .detail }
                else if faceHeight >= 0.095 { self = .medium }
                else { self = hasScene ? .environment : .unknown }
            } else if let subjectCoverage, subjectCoverage >= 0.34 {
                self = .detail
            } else if hasScene, (subjectCoverage ?? 0) < 0.12 {
                self = .environment
            } else {
                self = subjectCoverage == nil ? .unknown : .medium
            }
        }
    }

    let subjects: Set<String>
    let scenes: Set<String>
    let framing: Framing

    static func analyze(_ handler: VNImageRequestHandler) -> Self {
        let classification = VNClassifyImageRequest()
        let faces = VNDetectFaceRectanglesRequest()
        let attention = VNGenerateAttentionBasedSaliencyImageRequest()
        try? handler.perform([classification, faces, attention])

        let labels = (classification.results ?? [])
            .filter { $0.confidence >= 0.18 }.prefix(8)
            .flatMap { $0.identifier.lowercased().split(separator: ",").map {
                $0.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: "_", with: " ")
            } }
        let subjects = topics(labels, dictionary: subjectWords)
        let scenes = topics(labels, dictionary: sceneWords)
        let faceHeight = faces.results?.map(\.boundingBox.height).max()
        let coverage = subjects.isEmpty ? nil : attention.results?.first?.salientObjects?.map {
            $0.boundingBox.width * $0.boundingBox.height
        }.max()
        return Self(
            subjects: faceHeight == nil ? subjects : subjects.union(["人物"]),
            scenes: scenes,
            framing: Framing(faceHeight: faceHeight, subjectCoverage: coverage, hasScene: !scenes.isEmpty)
        )
    }

    private static func topics(
        _ labels: [String], dictionary: [String: Set<String>]
    ) -> Set<String> {
        Set(dictionary.compactMap { topic, words in
            labels.contains { label in
                let tokens = Set(label.split(separator: " ").map(String.init))
                return words.contains(label) || !words.isDisjoint(with: tokens)
            } ? topic : nil
        })
    }

    private static let subjectWords: [String: Set<String>] = [
        "人物": ["human", "person", "people", "portrait", "man", "woman", "child"],
        "动物": ["animal", "bird", "cat", "dog", "wildlife", "mammal", "insect", "fish", "horse", "reptile"],
        "植物": ["plant", "flower", "tree", "foliage", "vegetation", "blossom", "garden", "grass", "moss"],
        "食物": ["food", "cuisine", "meal", "bread", "dessert", "fruit", "coffee", "pastry"],
        "建筑": ["building", "architecture", "architectural", "church", "tower", "facade", "skyscraper", "bridge", "monument"],
        "交通": ["vehicle", "car", "train", "boat", "airplane", "bicycle", "motorcycle", "bus", "truck"]
    ]

    private static let sceneWords: [String: Set<String>] = [
        "城市": ["city", "urban", "street", "town", "skyline", "downtown", "alley", "cityscape"],
        "风景": ["landscape", "mountain", "forest", "field", "countryside", "valley", "hill"],
        "水边": ["coast", "beach", "harbor", "river", "lake", "ocean", "seascape", "shore", "water body"],
        "室内": ["indoor", "indoors", "interior", "room", "restaurant", "cafe", "nightclub"]
    ]
}

