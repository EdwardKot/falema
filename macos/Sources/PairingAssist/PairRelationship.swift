import Foundation

struct PairRelationship: Equatable, Sendable {
    private enum Story: Equatable, Sendable {
        case sequence(shared: String, anchorIsWide: Bool)
        case subject(String)
        case scene(String)
        case visual
    }

    let bonus: Float
    let partnerFirst: Bool
    private let story: Story
    private let sameTone: Bool

    init(anchor: PhotoSemantics, partner: PhotoSemantics, sameTone: Bool) {
        let subject = anchor.subjects.intersection(partner.subjects).sorted().first
        let scene = anchor.scenes.intersection(partner.scenes).sorted().first
        let anchorWide = anchor.framing == .environment && partner.framing == .detail
        let partnerWide = partner.framing == .environment && anchor.framing == .detail
        let toneBonus: Float = sameTone ? 0.055 : 0
        self.sameTone = sameTone
        if let shared = subject ?? scene, anchorWide || partnerWide {
            bonus = 0.24 + toneBonus
            story = .sequence(shared: shared, anchorIsWide: anchorWide)
            partnerFirst = partnerWide
        } else if let subject {
            bonus = 0.14 + toneBonus
            story = .subject(subject)
            partnerFirst = false
        } else if let scene {
            bonus = 0.09 + toneBonus
            story = .scene(scene)
            partnerFirst = false
        } else {
            bonus = toneBonus
            story = .visual
            partnerFirst = false
        }
    }

    /// Reason for the preferred order (environment shot first when the story supports it).
    var reason: String { reason(anchorFirst: !partnerFirst) }

    /// Reason matching the order actually shown, e.g. when a pinned photo keeps its slot.
    func reason(anchorFirst: Bool) -> String {
        let tone = sameTone ? "，色调一致" : ""
        switch story {
        case let .sequence(shared, anchorIsWide):
            return anchorIsWide == anchorFirst
                ? "\(shared) · 可用环境照开场，再接近景细节"
                : "\(shared) · 近景细节开场，再用环境照交代场景"
        case let .subject(subject):
            return "\(subject)主题相近" + tone
        case let .scene(scene):
            return "\(scene)场景相近" + tone
        case .visual:
            return sameTone ? "画面特征接近，色调相近" : "画面特征接近"
        }
    }
}
