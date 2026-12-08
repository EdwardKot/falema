import Foundation
import Observation

struct PhotoDrag: Equatable {
    enum Origin: Equatable {
        case library
        case slot(page: UUID, slot: UUID)
    }

    let asset: URL
    let origin: Origin
    var showsFloatingPreview = true
}

@MainActor @Observable
final class PhotoDragSession {
    struct Sample: Equatable {
        let id: UUID
        let photo: PhotoDrag
        let point: CGPoint
        let startPoint: CGPoint
    }

    private(set) var activePhoto: PhotoDrag?
    private(set) var active: Sample?
    private(set) var released: Sample?
    @ObservationIgnored private var didAcceptRelease = false

    func begin(_ photo: PhotoDrag, at point: CGPoint, start: CGPoint? = nil) -> UUID {
        let id = UUID()
        released = nil
        didAcceptRelease = false
        activePhoto = photo
        active = Sample(id: id, photo: photo, point: point, startPoint: start ?? point)
        return id
    }

    func update(_ id: UUID, to point: CGPoint) {
        guard let active, active.id == id else { return }
        self.active = Sample(id: id, photo: active.photo, point: point, startPoint: active.startPoint)
    }

    func end(_ id: UUID, at point: CGPoint) {
        guard let active, active.id == id else { return }
        self.activePhoto = nil
        self.active = nil
        released = Sample(id: id, photo: active.photo, point: point, startPoint: active.startPoint)
    }

    func acceptRelease(_ id: UUID) -> Bool {
        guard released?.id == id, !didAcceptRelease else { return false }
        didAcceptRelease = true
        return true
    }

    func cancel(_ id: UUID) {
        if active?.id == id {
            activePhoto = nil
            active = nil
        }
    }

    func clear() {
        activePhoto = nil
        active = nil
        released = nil
    }
}
