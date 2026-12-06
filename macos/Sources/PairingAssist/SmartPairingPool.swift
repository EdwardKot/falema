import Foundation

struct SmartPairingPool {
    let available: [PhotoAsset]
    let fixed: PhotoAsset?
    let lockedButUnavailable: Bool
    private let preferred: URL?
    private let current: Set<URL>

    init(
        photos: [PhotoAsset], used: [URL: Int], locked: PhotoAsset?, hasLock: Bool,
        preferred: URL?, current: Set<URL>
    ) {
        available = photos.filter { used[$0.id, default: 0] == 0 }
        fixed = locked.flatMap { used[$0.id, default: 0] == 0 ? $0 : nil }
        lockedButUnavailable = hasLock && fixed == nil
        self.preferred = preferred
        self.current = current
    }

    var canPair: Bool {
        guard !lockedButUnavailable else { return false }
        if let fixed { return available.contains { $0.id != fixed.id } }
        return available.count >= 2
    }

    func chooseAnchor() -> PhotoAsset? {
        guard canPair else { return nil }
        if let fixed { return fixed }
        if let preferred, let selected = available.first(where: { $0.id == preferred }) { return selected }
        let fresh = available.filter { !current.contains($0.id) }
        return (fresh.isEmpty ? available : fresh).randomElement()
    }

    func partners(for anchor: PhotoAsset) -> [PhotoAsset] {
        let eligible = available.filter { $0.id != anchor.id }
        let fresh = eligible.filter { !current.contains($0.id) }
        return fresh.isEmpty ? eligible : fresh
    }
}
