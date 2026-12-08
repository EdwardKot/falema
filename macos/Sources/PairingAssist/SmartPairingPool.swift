import Foundation

struct SmartPairingPool {
    let available: [PhotoAsset]
    let fixed: PhotoAsset?
    let lockedButUnavailable: Bool
    private let preferred: URL?
    private let current: Set<URL>
    /// The only photo already on an unpinned page: smart pairing finds it a partner instead of replacing it.
    private let sole: PhotoAsset?

    init(
        photos: [PhotoAsset], used: [URL: Int], locked: PhotoAsset?, hasLock: Bool,
        preferred: URL?, current: Set<URL>, sole: PhotoAsset? = nil
    ) {
        available = photos.filter { used[$0.id, default: 0] == 0 }
        fixed = locked.flatMap { used[$0.id, default: 0] == 0 ? $0 : nil }
        lockedButUnavailable = hasLock && fixed == nil
        self.preferred = preferred
        self.current = current
        self.sole = hasLock ? nil : sole.flatMap { used[$0.id, default: 0] == 0 ? $0 : nil }
    }

    var canPair: Bool {
        guard !lockedButUnavailable else { return false }
        if let anchor = fixed ?? sole { return available.contains { $0.id != anchor.id } }
        return available.count >= 2
    }

    func chooseAnchor() -> PhotoAsset? {
        guard canPair else { return nil }
        if let fixed { return fixed }
        if let sole { return sole }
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
