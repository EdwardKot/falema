import Foundation

struct BackgroundColor: Codable, Equatable, Hashable, Sendable {
    var red: Double
    var green: Double
    var blue: Double

    static let paper = Self(red: 249.0 / 255, green: 249.0 / 255, blue: 249.0 / 255)
    static let charcoal = Self(red: 17.0 / 255, green: 17.0 / 255, blue: 17.0 / 255)

    var isValid: Bool {
        red.isFinite && green.isFinite && blue.isFinite
            && (0...1).contains(red) && (0...1).contains(green) && (0...1).contains(blue)
    }
}

struct PhotoSlot: Identifiable, Hashable, Codable, Sendable {
    let id: UUID
    var assetID: URL?
    var freeFrame: FreePhotoFrame?

    init(id: UUID = UUID(), assetID: URL? = nil, freeFrame: FreePhotoFrame? = nil) {
        self.id = id
        self.assetID = assetID
        self.freeFrame = freeFrame
    }
}

struct CollagePage: Identifiable, Hashable, Codable, Sendable {
    let id: UUID
    var slots: [PhotoSlot]
    var template: PageTemplate

    init(id: UUID = UUID(), slots: [PhotoSlot], template: PageTemplate = .stacked) {
        self.id = id
        self.slots = slots
        self.template = template
    }

    var isComplete: Bool { !slots.isEmpty && slots.allSatisfy { $0.assetID != nil } }

    static func empty(slotCount: Int, template: PageTemplate = .stacked) -> Self {
        Self(slots: (0..<slotCount).map { _ in PhotoSlot() }, template: template)
    }

    func placements(in state: CompositionSnapshot, assets: [URL: PhotoAsset]) -> [PageLayout.Placement] {
        PageLayout.placements(in: state.canvas, arrangement: state.arrangement, slots: slots.map {
            PageLayout.Slot(id: $0.id, imageSize: $0.assetID.flatMap { assets[$0]?.size }, freeFrame: $0.freeFrame)
        }, template: template)
    }
}

struct CompositionSnapshot: Equatable, Codable, Sendable {
    var stagedPages: [CollagePage] = []
    var draft: CollagePage
    var preset: PublicationPreset
    var canvas: PixelSize
    var arrangement: Arrangement
    var background: BackgroundColor
    var backdrop: CanvasBackdrop? = nil
    var preservesHDR = true
    var material: CanvasMaterial = .plain
    var paperStrength: Double?

    var textureStrength: Double { paperStrength ?? 1 }

    init(preset: PublicationPreset = .xiaohongshu) {
        self.preset = preset
        canvas = preset.canvas
        arrangement = preset.arrangement
        background = .paper
        draft = .empty(slotCount: preset.initialSlotCount)
    }

    var referencedAssets: Set<URL> {
        Set(([draft] + stagedPages).flatMap { $0.slots.compactMap(\.assetID) })
    }

    mutating func replaceAssetReferences(_ mapping: [URL: URL]) {
        func remap(_ page: inout CollagePage) {
            for index in page.slots.indices {
                if let old = page.slots[index].assetID, let replacement = mapping[old] {
                    page.slots[index].assetID = replacement
                }
            }
        }
        remap(&draft)
        for index in stagedPages.indices { remap(&stagedPages[index]) }
    }

    func page(_ id: UUID) -> CollagePage? {
        id == draft.id ? draft : stagedPages.first { $0.id == id }
    }

    mutating func updatePage(_ id: UUID, _ update: (inout CollagePage) -> Void) {
        if id == draft.id {
            update(&draft)
        } else if let index = stagedPages.firstIndex(where: { $0.id == id }) {
            update(&stagedPages[index])
        }
    }

    func asset(at address: SlotAddress) -> URL? {
        page(address.page)?.slots.first { $0.id == address.slot }?.assetID
    }

    mutating func setAsset(_ asset: URL?, at address: SlotAddress) {
        updatePage(address.page) { page in
            if let index = page.slots.firstIndex(where: { $0.id == address.slot }) {
                page.slots[index].assetID = asset
            }
        }
    }
}

struct SlotAddress: Equatable, Sendable {
    let page: UUID
    let slot: UUID
}
