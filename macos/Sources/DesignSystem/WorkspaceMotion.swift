import SwiftUI

enum WorkspaceMotion {
    static func snappy(reduceMotion: Bool) -> Animation {
        reduceMotion
            ? .easeOut(duration: 0.12)
            : .spring(duration: 0.22, bounce: 0)
    }

    static func interactive(reduceMotion: Bool) -> Animation {
        reduceMotion
            ? .easeOut(duration: 0.14)
            : .spring(duration: 0.28, bounce: 0.08)
    }

    static func gentle(reduceMotion: Bool) -> Animation {
        .easeOut(duration: reduceMotion ? 0.10 : 0.14)
    }

    /// Suppresses implicit animations during continuous 120Hz drags and slider scrubs.
    @MainActor
    static func withoutAnimation(_ updates: () -> Void) {
        var transaction = Transaction(animation: nil)
        transaction.disablesAnimations = true
        withTransaction(transaction, updates)
    }
}
