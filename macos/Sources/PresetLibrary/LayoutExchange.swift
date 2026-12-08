import Foundation

/// Canvas proportion of a shared layout; pixel size is chosen by the app when applying it.
struct CanvasAspect: Codable, Hashable, Sendable {
    var width: Double
    var height: Double

    var ratio: Double { width / height }
    var isValid: Bool { width.isFinite && height.isFinite && width > 0 && height > 0 && (0.25...4).contains(ratio) }
}

/// The canvas look an imported layout carries besides its photo frames.
struct TemplateCanvas: Codable, Hashable, Sendable {
    var aspect: CanvasAspect
    var background: BackgroundColor?
    var material: CanvasMaterial?
    var paperStrength: Double?

    var isValid: Bool {
        aspect.isValid && background?.isValid != false && (paperStrength.map { (0...1).contains($0) } ?? true)
    }
}

/// Reads and writes the shared layout format (`LAYOUT_FORMAT.md`, version 1),
/// the interface through which users and external AI tools hand layouts to the app.
enum LayoutExchange {
    /// The copy / import menu entries stay hidden until real-world examples have been tested
    /// (phase 2 in the local LAYOUT_FORMAT.md). The format, storage and apply path are live.
    static let menuEnabled = false

    static let formatID = "flm-layout"
    static let version = 1
    static let defaultName = "导入的版式"
    static let maxNameLength = 40
    private static let overshoot = 0.02
    private static let minimumSide = 0.01

    struct Document: Equatable {
        var name: String
        var canvas: TemplateCanvas
        var frames: [FreePhotoFrame]
    }

    struct Imported: Equatable {
        var document: Document
        /// Human-readable notes about values that were adjusted, reserved or ignored.
        var notices: [String]
    }

    struct ImportError: LocalizedError, Equatable {
        let message: String
        var errorDescription: String? { message }
    }

    // MARK: Import

    static func decode(_ text: String) throws -> Imported {
        guard let start = text.firstIndex(of: "{"), let end = text.lastIndex(of: "}"), start < end else {
            throw ImportError(message: "没有找到版式内容。请粘贴以 { 开头、以 } 结尾的版式文字。")
        }
        let body = Data(text[start...end].utf8)
        guard let object = try? JSONSerialization.jsonObject(with: body),
              let root = object as? [String: Any] else {
            throw ImportError(message: "版式文字不是有效的 JSON，请检查括号、引号和逗号。")
        }

        var ignored: [String] = []
        var notices: [String] = []
        ignored += unknownKeys(in: root, known: ["format", "version", "name", "canvas", "photos", "background"], prefix: "")

        if let format = root["format"] {
            guard (format as? String) == Self.formatID else {
                throw ImportError(message: "这不是「发了吗」的版式（format 应为 \(Self.formatID)）。")
            }
        }
        if let rawVersion = root["version"] {
            guard let version = integer(rawVersion), version >= 1 else {
                throw ImportError(message: "version 无效，第 1 版请写 1。")
            }
            guard version <= Self.version else {
                throw ImportError(message: "这是第 \(version) 版的版式格式，请先更新 App。")
            }
        }

        var name = Self.defaultName
        if let raw = root["name"] {
            let trimmed = (raw as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            if trimmed.isEmpty {
                ignored.append("name")
            } else {
                name = String(trimmed.prefix(Self.maxNameLength))
            }
        }

        guard let canvas = root["canvas"] as? [String: Any] else {
            throw ImportError(message: "缺少 canvas.aspectRatio（画布宽高比，如 [3, 4]）。")
        }
        ignored += unknownKeys(in: canvas, known: ["aspectRatio"], prefix: "canvas.")
        guard let pair = canvas["aspectRatio"] as? [Any], pair.count == 2,
              let width = number(pair[0]), let height = number(pair[1]), width > 0, height > 0 else {
            throw ImportError(message: "canvas.aspectRatio 应为两个正数，如 [3, 4]。")
        }
        let aspect = CanvasAspect(width: width, height: height)
        guard aspect.isValid else {
            throw ImportError(message: "画布比例 \(decimal(width)):\(decimal(height)) 超出支持范围（1:4 到 4:1）。")
        }

        guard let photos = root["photos"] as? [Any] else {
            throw ImportError(message: "缺少 photos（照片框列表）。")
        }
        guard (1...PageTemplate.free.slotLimit).contains(photos.count) else {
            throw ImportError(message: "photos 需要 1 到 \(PageTemplate.free.slotLimit) 个照片框，当前是 \(photos.count) 个。")
        }
        var frames: [FreePhotoFrame] = []
        var clamped: [Int] = []
        var rotated: [Int] = []
        var covered: [Int] = []
        for (offset, raw) in photos.enumerated() {
            let index = offset + 1
            guard let photo = raw as? [String: Any] else {
                throw ImportError(message: "第 \(index) 个照片框格式不对，应为包含 x、y、width、height 的对象。")
            }
            ignored += unknownKeys(in: photo, known: ["x", "y", "width", "height", "rotation", "fit"], prefix: "photos[].")
            var values: [Double] = []
            for key in ["x", "y", "width", "height"] {
                guard let value = photo[key].flatMap(number) else {
                    throw ImportError(message: "第 \(index) 个照片框缺少有效的 \(key)。")
                }
                values.append(value)
            }
            let (x, y, w, h) = (values[0], values[1], values[2], values[3])
            guard w >= minimumSide, h >= minimumSide else {
                throw ImportError(message: "第 \(index) 个照片框太小（宽、高至少 0.01）。")
            }
            guard x >= -overshoot, y >= -overshoot, x + w <= 1 + overshoot, y + h <= 1 + overshoot else {
                throw ImportError(message: "第 \(index) 个照片框超出画布，坐标应在 0 到 1 之间。")
            }
            if x < 0 || y < 0 || x + w > 1 || y + h > 1 {
                // Recompute only when clamping, so exact values keep their exact decimals.
                let minX = max(0, x), minY = max(0, y)
                let maxX = min(1, x + w), maxY = min(1, y + h)
                guard maxX - minX >= minimumSide, maxY - minY >= minimumSide else {
                    throw ImportError(message: "第 \(index) 个照片框几乎都在画布外。")
                }
                clamped.append(index)
                frames.append(FreePhotoFrame(x: minX, y: minY, width: maxX - minX, height: maxY - minY))
            } else {
                frames.append(FreePhotoFrame(x: x, y: y, width: w, height: h))
            }

            if let rawRotation = photo["rotation"] {
                if let rotation = number(rawRotation) {
                    if abs(rotation.truncatingRemainder(dividingBy: 360)) > 0.01 { rotated.append(index) }
                } else {
                    ignored.append("photos[].rotation")
                }
            }
            if let rawFit = photo["fit"] {
                switch rawFit as? String {
                case "contain": break
                case "cover": covered.append(index)
                default: ignored.append("photos[].fit")
                }
            }
        }
        if !clamped.isEmpty { notices.append("\(ordinal(clamped))照片框略超出画布，已收回画布内。") }
        if !rotated.isEmpty { notices.append("\(ordinal(rotated))照片框带旋转，暂不支持，已按 0° 导入。") }
        if !covered.isEmpty { notices.append("\(ordinal(covered))照片框要求裁切填满，暂按完整显示。") }

        var look = TemplateCanvas(aspect: aspect)
        if let rawBackground = root["background"] {
            if let background = rawBackground as? [String: Any] {
                ignored += unknownKeys(in: background, known: ["color", "paper", "paperStrength"], prefix: "background.")
                if let raw = background["color"] {
                    if let color = (raw as? String).flatMap(color(hex:)) { look.background = color } else { ignored.append("background.color") }
                }
                if let raw = background["paper"] {
                    if let material = (raw as? String).flatMap(material(id:)) { look.material = material } else { ignored.append("background.paper") }
                }
                if let raw = background["paperStrength"] {
                    if let strength = number(raw) { look.paperStrength = min(1, max(0, strength)) } else { ignored.append("background.paperStrength") }
                }
            } else {
                ignored.append("background")
            }
        }
        if look.material == nil, look.paperStrength != nil { look.material = .paper }

        let unique = ignored.reduce(into: [String]()) { if !$0.contains($1) { $0.append($1) } }
        if !unique.isEmpty { notices.append("以下内容暂不支持或无法识别，已忽略：\(unique.joined(separator: "、"))。") }
        return Imported(document: Document(name: name, canvas: look, frames: frames), notices: notices)
    }

    // MARK: Export

    /// The current page as the layout it actually renders: free-layout boxes, or the area each photo
    /// occupies in the fixed layouts.
    static func document(
        for page: CollagePage, in snapshot: CompositionSnapshot, assets: [URL: PhotoAsset], name: String
    ) -> Document {
        let canvas = snapshot.canvas
        let divisor = max(1, gcd(canvas.width, canvas.height))
        let frames = page.placements(in: snapshot, assets: assets).map { placement in
            let rect = page.template == .free ? placement.slot : (placement.image ?? placement.slot)
            let frame = FreePhotoFrame(rect: rect, canvas: canvas)
            let x = min(1, max(0, frame.x)), y = min(1, max(0, frame.y))
            return FreePhotoFrame(x: x, y: y, width: min(1 - x, frame.width), height: min(1 - y, frame.height))
        }
        return Document(
            name: name,
            canvas: TemplateCanvas(
                aspect: CanvasAspect(width: Double(canvas.width / divisor), height: Double(canvas.height / divisor)),
                background: snapshot.background(for: page),
                material: snapshot.material,
                paperStrength: snapshot.textureStrength
            ),
            frames: frames
        )
    }

    static func encode(_ document: Document) -> String {
        var lines = ["{"]
        lines.append("  \"format\": \"\(formatID)\",")
        lines.append("  \"version\": \(version),")
        lines.append("  \"name\": \(quoted(document.name)),")
        lines.append("  \"canvas\": { \"aspectRatio\": [\(decimal(document.canvas.aspect.width)), \(decimal(document.canvas.aspect.height))] },")
        lines.append("  \"photos\": [")
        for (index, frame) in document.frames.enumerated() {
            let comma = index == document.frames.count - 1 ? "" : ","
            lines.append("    { \"x\": \(decimal(frame.x)), \"y\": \(decimal(frame.y)), \"width\": \(decimal(frame.width)), \"height\": \(decimal(frame.height)) }\(comma)")
        }
        var background: [String] = []
        if let color = document.canvas.background { background.append("\"color\": \"\(hex(color))\"") }
        if let material = document.canvas.material { background.append("\"paper\": \"\(id(material))\"") }
        if let strength = document.canvas.paperStrength { background.append("\"paperStrength\": \(decimal(strength))") }
        if background.isEmpty {
            lines.append("  ]")
        } else {
            lines.append("  ],")
            lines.append("  \"background\": { \(background.joined(separator: ", ")) }")
        }
        lines.append("}")
        return lines.joined(separator: "\n")
    }

    // MARK: Helpers

    static func color(hex text: String) -> BackgroundColor? {
        var digits = text.trimmingCharacters(in: .whitespaces)
        if digits.hasPrefix("#") { digits.removeFirst() }
        guard digits.count == 6, let value = UInt32(digits, radix: 16) else { return nil }
        return BackgroundColor(
            red: Double((value >> 16) & 0xFF) / 255,
            green: Double((value >> 8) & 0xFF) / 255,
            blue: Double(value & 0xFF) / 255
        )
    }

    static func hex(_ color: BackgroundColor) -> String {
        func channel(_ value: Double) -> Int { Int((min(1, max(0, value)) * 255).rounded()) }
        return String(format: "#%02X%02X%02X", channel(color.red), channel(color.green), channel(color.blue))
    }

    private static func material(id: String) -> CanvasMaterial? {
        switch id {
        case "plain": .plain
        case "paper": .paper
        case "cotton": .cotton
        case "laid": .laid
        default: nil
        }
    }

    private static func id(_ material: CanvasMaterial) -> String {
        switch material {
        case .plain: "plain"
        case .paper: "paper"
        case .cotton: "cotton"
        case .laid: "laid"
        }
    }

    private static func number(_ value: Any) -> Double? {
        guard let number = value as? NSNumber, CFGetTypeID(number) != CFBooleanGetTypeID() else { return nil }
        let double = number.doubleValue
        return double.isFinite ? double : nil
    }

    private static func integer(_ value: Any) -> Int? {
        guard let double = number(value), double == double.rounded(), abs(double) < 1_000_000 else { return nil }
        return Int(double)
    }

    private static func unknownKeys(in object: [String: Any], known: Set<String>, prefix: String) -> [String] {
        object.keys.filter { !known.contains($0) }.sorted().map { prefix + $0 }
    }

    private static func ordinal(_ indices: [Int]) -> String {
        "第 " + indices.map(String.init).joined(separator: "、") + " 个"
    }

    /// Up to four decimals, without trailing zeros, so the text stays short and readable.
    private static func decimal(_ value: Double) -> String {
        let rounded = (value * 10_000).rounded() / 10_000
        if rounded == rounded.rounded() { return String(Int(rounded)) }
        var text = String(format: "%.4f", rounded)
        while text.hasSuffix("0") { text.removeLast() }
        return text
    }

    private static func quoted(_ text: String) -> String {
        guard let data = try? JSONEncoder().encode(text), let encoded = String(data: data, encoding: .utf8) else {
            return "\"\(defaultName)\""
        }
        return encoded
    }

    private static func gcd(_ a: Int, _ b: Int) -> Int {
        var (a, b) = (abs(a), abs(b))
        while b != 0 { (a, b) = (b, a % b) }
        return a
    }
}
