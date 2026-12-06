import Foundation

struct PairRelationship: Equatable {
    let bonus: Float
    let reason: String
    let partnerFirst: Bool

    init(anchor: PhotoSemantics, partner: PhotoSemantics, sameTone: Bool) {
        let subject = anchor.subjects.intersection(partner.subjects).sorted().first
        let scene = anchor.scenes.intersection(partner.scenes).sorted().first
        let anchorWide = anchor.framing == .environment && partner.framing == .detail
        let partnerWide = partner.framing == .environment && anchor.framing == .detail
        let toneBonus: Float = sameTone ? 0.055 : 0
        if let shared = subject ?? scene, anchorWide || partnerWide {
            bonus = 0.24 + toneBonus
            reason = "\(shared) · 可用环境照开场，再接近景细节"
            partnerFirst = partnerWide
        } else if let subject {
            bonus = 0.14 + toneBonus
            reason = "\(subject)主题相近" + (sameTone ? "，色调一致" : "")
            partnerFirst = false
        } else if let scene {
            bonus = 0.09 + toneBonus
            reason = "\(scene)场景相近" + (sameTone ? "，色调一致" : "")
            partnerFirst = false
        } else {
            bonus = toneBonus
            reason = sameTone ? "画面特征接近，色调相近" : "画面特征接近"
            partnerFirst = false
        }
    }
}
