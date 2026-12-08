import CoreGraphics

enum PageTemplate: String, Codable, Hashable, CaseIterable {
    case stacked = "上下排列"
    case single = "单张满宽"
    case staggered = "双图错落"
    case grid = "网格"
    case free = "自由编排"

    var initialCount: Int { self == .single || self == .free ? 1 : 2 }
    var slotLimit: Int { self == .single ? 1 : self == .staggered ? 2 : 12 }
}

struct FreePhotoFrame: Codable, Hashable {
    let x: Double
    let y: Double
    let width: Double
    let height: Double

    init(x: Double, y: Double, width: Double, height: Double) {
        self.x = x
        self.y = y
        self.width = width
        self.height = height
    }

    init(rect: CGRect, canvas: PixelSize) {
        x = rect.minX / Double(canvas.width)
        y = rect.minY / Double(canvas.height)
        width = rect.width / Double(canvas.width)
        height = rect.height / Double(canvas.height)
    }

    var isValid: Bool {
        [x, y, width, height].allSatisfy(\.isFinite)
            && x >= 0 && y >= 0 && width > 0 && height > 0
            && x + width <= 1.000001 && y + height <= 1.000001
    }

    func rect(in canvas: PixelSize) -> CGRect {
        CGRect(x: x * Double(canvas.width), y: y * Double(canvas.height),
               width: width * Double(canvas.width), height: height * Double(canvas.height))
    }
}

struct PageTemplateDefinition: Codable {
    let layout: PageTemplate
    let frames: [FreePhotoFrame?]

    var isValid: Bool {
        (layout.initialCount...layout.slotLimit).contains(frames.count)
            && frames.allSatisfy { $0?.isValid != false }
    }
}
