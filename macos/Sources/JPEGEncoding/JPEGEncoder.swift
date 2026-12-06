import CoreGraphics
import Foundation

enum JPEGEncoder {
    struct EncodingError: LocalizedError {
        var errorDescription: String? { "无法生成高保真 JPEG。" }
    }

    /// The SDR encoder consumes the rasterizer's sRGB RGBX8 output.
    static func write(_ image: CGImage, to url: URL) throws {
        guard image.bitsPerComponent == 8,
              image.bitsPerPixel == 32,
              image.alphaInfo == .noneSkipLast,
              image.bitmapInfo.intersection(.byteOrderMask) == .byteOrder32Big,
              let colorSpace = image.colorSpace,
              colorSpace.name == CGColorSpace.sRGB,
              let profile = colorSpace.copyICCData(),
              let profileLength = UInt32(exactly: CFDataGetLength(profile)),
              let pixels = image.dataProvider?.data,
              CFDataGetLength(pixels) >= image.bytesPerRow * image.height
        else { throw EncodingError() }

        let written = try url.withUnsafeFileSystemRepresentation { path in
            guard let path else { throw EncodingError() }
            return CollageEncodeSDRJPEG(
                CFDataGetBytePtr(pixels), image.width, image.height, image.bytesPerRow,
                CFDataGetBytePtr(profile), profileLength, path
            )
        }
        guard written else { throw EncodingError() }
    }
}
