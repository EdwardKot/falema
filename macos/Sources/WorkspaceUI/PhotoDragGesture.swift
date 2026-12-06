import SwiftUI

extension View {
    func photoDrag(_ photo: PhotoDrag, session: PhotoDragSession) -> some View {
        modifier(PhotoDragGesture(photo: photo, session: session))
    }
}

private struct PhotoDragGesture: ViewModifier {
    let photo: PhotoDrag
    let session: PhotoDragSession
    @GestureState private var dragging = false
    @State private var id: UUID?

    func body(content: Content) -> some View {
        content
            .simultaneousGesture(
                DragGesture(minimumDistance: 6, coordinateSpace: .global)
                    .updating($dragging) { _, dragging, _ in dragging = true }
                    .onChanged { value in
                        if let id {
                            session.update(id, to: value.location)
                        } else {
                            id = session.begin(photo, at: value.location, start: value.startLocation)
                        }
                    }
                    .onEnded { value in
                        if let id { session.end(id, at: value.location) }
                        id = nil
                    }
            )
            .onChange(of: dragging) {
                guard !dragging, let cancelled = id else { return }
                session.cancel(cancelled)
                id = nil
            }
            .onDisappear {
                if let id { session.cancel(id) }
            }
    }
}
