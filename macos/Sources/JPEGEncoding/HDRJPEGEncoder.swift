import CoreImage
import Foundation
import ImageIO

/// Thread-safe ISO Gain Map HDR JPEG encoder backed by a single immutable CIContext.
final class HDRJPEGEncoder: @unchecked Sendable {
    struct EncodingError: LocalizedError {
        var errorDescription: String? { "无法保留 HDR 增益图。可关闭“保留 HDR”后重新渲染。" }
    }

    private let context = CIContext(options: [
        .workingColorSpace: CGColorSpace(name: CGColorSpace.extendedLinearSRGB) as Any,
        .workingFormat: CIFormat.RGBAh,
        .cacheIntermediates: false,
    ])

    func write(sdr: CGImage, hdr: CIImage, to url: URL) throws {
        guard let sRGB = CGColorSpace(name: CGColorSpace.sRGB) else { throw EncodingError() }
        let base = CIImage(cgImage: sdr)
        let options: [CIImageRepresentationOption: Any] = [
            .hdrImage: hdr,
            .hdrGainMapAsRGB: true,
            CIImageRepresentationOption(rawValue: kCGImageDestinationLossyCompressionQuality as String): 1.0,
        ]
        guard let data = context.jpegRepresentation(of: base, colorSpace: sRGB, options: options),
              let image = CGImageSourceCreateWithData(data as CFData, nil),
              CGImageSourceCopyAuxiliaryDataInfoAtIndex(image, 0, kCGImageAuxiliaryDataTypeISOGainMap) != nil
        else { throw EncodingError() }
        try data.write(to: url)
    }
}
