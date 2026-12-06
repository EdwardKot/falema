import Foundation

enum PhotoTone: String, CaseIterable {
    case warm = "暖色"
    case green = "绿色"
    case cool = "冷色"
    case pink = "粉紫"
    case neutral = "中性"

    init(color: BackgroundColor) {
        let r = color.red, g = color.green, b = color.blue
        let peak = max(r, g, b)
        let spread = peak - min(r, g, b)
        if spread < 0.065 || peak < 0.13 {
            self = .neutral
        } else if peak == g && g - r > spread * 0.22 {
            self = .green
        } else if peak == b && r - g > spread * 0.35 || peak == r && b > g + spread * 0.25 {
            self = .pink
        } else {
            self = peak == b ? .cool : .warm
        }
    }
}
