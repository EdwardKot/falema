import CoreGraphics
import Foundation

enum CanvasMaterial: String, Codable, Hashable, CaseIterable {
    case plain = "纯色"
    case paper = "细纸纹"
    case cotton = "棉纸"
    case laid = "帘纹纸"
}

/// Seamless, aspect-preserving tileable procedural paper textures shared across
/// live preview, thumbnails, SDR export, and HDR export.
enum CanvasPaper {
    /// Physical pixel size of one seamless tile in output canvas coordinates.
    static let tileSize: Int = 512

    static func texture(for material: CanvasMaterial) -> CGImage? {
        switch material {
        case .plain: nil
        case .paper: fine
        case .cotton: cotton
        case .laid: laid
        }
    }

    // Fine cotton-rag tooth: crisp micro-grain + subtle organic sheet undulation.
    private static let fine = makePeriodicTile(side: tileSize) { u, v in
        let fineTooth = periodicNoise(u: u, v: v, periodX: 256, periodY: 256, seed: 0xfe1284)
        let mediumTooth = periodicNoise(u: u, v: v, periodX: 128, periodY: 128, seed: 0x73a1b9)
        let undulation = periodicNoise(u: u, v: v, periodX: 16, periodY: 16, seed: 0x19d042)
        return fineTooth * 12.0 + mediumTooth * 7.0 + undulation * 4.0
    }

    // Heavy cotton paper: layered soft paper pulp clouding + fine tooth + gentle horizontal wisps.
    private static let cotton = makePeriodicTile(side: tileSize) { u, v in
        let cloudLow = periodicNoise(u: u, v: v, periodX: 8, periodY: 8, seed: 0xb01d01)
        let cloudMid = periodicNoise(u: u, v: v, periodX: 24, periodY: 24, seed: 0xb01d02)
        let fibers = periodicNoise(u: u, v: v, periodX: 16, periodY: 96, seed: 0xb01d03)
        let crossFibers = periodicNoise(u: u, v: v, periodX: 64, periodY: 16, seed: 0xb01d04)
        let tooth = periodicNoise(u: u, v: v, periodX: 192, periodY: 192, seed: 0xb01d05)
        return cloudLow * 10.0 + cloudMid * 9.0 + fibers * 7.0 + crossFibers * 4.5 + tooth * 9.0
    }

    // Archival laid paper: periodic horizontal wire ribs + subtle vertical chain lines + fine tooth.
    private static let laid = makePeriodicTile(side: tileSize) { u, v in
        let wobble = periodicNoise(u: u, v: v, periodX: 8, periodY: 8, seed: 0xca7101) * 0.0025
        let ribs = sin((v + wobble) * 2.0 * .pi * 128.0)
        let chainWave = pow(max(0.0, cos(u * 2.0 * .pi * 8.0)), 14.0)
        let pulp = periodicNoise(u: u, v: v, periodX: 32, periodY: 32, seed: 0xca7102)
        let tooth = periodicNoise(u: u, v: v, periodX: 256, periodY: 256, seed: 0xca7103)
        return ribs * 14.0 - chainWave * 11.0 + pulp * 5.0 + tooth * 7.0
    }

    private static func makePeriodicTile(side: Int, sample: (Double, Double) -> Double) -> CGImage? {
        var pixels = [UInt8](repeating: 0, count: side * side * 4)
        let invSide = 1.0 / Double(side)
        var offset = 0
        for y in 0..<side {
            let v = Double(y) * invSide
            for x in 0..<side {
                let u = Double(x) * invSide
                let signed = Int(sample(u, v).rounded())
                let opacity = UInt8(clamping: abs(signed))
                let light: UInt8 = signed >= 0 ? opacity : 0
                pixels[offset] = light
                pixels[offset + 1] = light
                pixels[offset + 2] = light
                pixels[offset + 3] = opacity
                offset += 4
            }
        }
        guard let provider = CGDataProvider(data: Data(pixels) as CFData),
              let space = CGColorSpace(name: CGColorSpace.sRGB) else { return nil }
        return CGImage(
            width: side, height: side, bitsPerComponent: 8, bitsPerPixel: 32, bytesPerRow: side * 4,
            space: space, bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.premultipliedLast.rawValue),
            provider: provider, decode: nil, shouldInterpolate: true, intent: .defaultIntent
        )
    }

    /// Periodic smooth value noise in [-1, 1] wrapping seamlessly at u = 1 and v = 1.
    private static func periodicNoise(u: Double, v: Double, periodX: Int, periodY: Int, seed: UInt32) -> Double {
        let fx = u * Double(periodX)
        let fy = v * Double(periodY)
        let ix = Int(floor(fx))
        let iy = Int(floor(fy))
        let tx = fx - Double(ix)
        let ty = fy - Double(iy)
        let sx = tx * tx * (3.0 - 2.0 * tx)
        let sy = ty * ty * (3.0 - 2.0 * ty)

        let x0 = ((ix % periodX) + periodX) % periodX
        let x1 = (x0 + 1) % periodX
        let y0 = ((iy % periodY) + periodY) % periodY
        let y1 = (y0 + 1) % periodY

        let n00 = latticeHash(x: x0, y: y0, seed: seed)
        let n10 = latticeHash(x: x1, y: y0, seed: seed)
        let n01 = latticeHash(x: x0, y: y1, seed: seed)
        let n11 = latticeHash(x: x1, y: y1, seed: seed)

        let nx0 = n00 + (n10 - n00) * sx
        let nx1 = n01 + (n11 - n01) * sx
        return nx0 + (nx1 - nx0) * sy
    }

    private static func latticeHash(x: Int, y: Int, seed: UInt32) -> Double {
        var h = seed
            ^ (UInt32(truncatingIfNeeded: x) &* 0x9e3779b1)
            ^ (UInt32(truncatingIfNeeded: y) &* 0x85ebca77)
        h ^= h >> 15
        h &*= 0x2c1b3c6d
        h ^= h >> 12
        h &*= 0x297a2d39
        h ^= h >> 15
        return (Double(h & 0x00ff_ffff) / Double(0x00ff_ffff)) * 2.0 - 1.0
    }
}
