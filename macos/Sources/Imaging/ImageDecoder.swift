import CoreGraphics
import Foundation
import ImageIO

enum ImageDecoder {
    struct Renditions {
        let sdr: CGImage
        let hdr: CGImage?
    }

    static func displaySize(at url: URL) -> PixelSize? {
        guard let source = source(at: url),
              let properties = CGImageSourceCopyPropertiesAtIndex(source, primaryIndex(source), nil) as? [CFString: Any],
              let width = properties[kCGImagePropertyPixelWidth] as? Int,
              let height = properties[kCGImagePropertyPixelHeight] as? Int,
              width > 0, height > 0 else { return nil }
        let orientation = properties[kCGImagePropertyOrientation] as? Int ?? 1
        return (5...8).contains(orientation)
            ? PixelSize(width: height, height: width)
            : PixelSize(width: width, height: height)
    }

    static func decode(_ asset: PhotoAsset, maxPixels: Int, preferEmbeddedThumbnail: Bool = false) -> CGImage? {
        asset.withReadAccess { url in
            guard let source = source(at: url) else { return nil }
            if preferEmbeddedThumbnail,
               let embedded = embeddedThumbnailIfUsable(source, assetSize: asset.size, maxPixels: maxPixels) {
                return embedded
            }
            return thumbnail(source, maxPixels: maxPixels, decodeRequest: kCGImageSourceDecodeToSDR)
        }
    }

    static func decodeForExport(_ asset: PhotoAsset, maxPixels: Int, preservesHDR: Bool) -> Renditions? {
        asset.withReadAccess { url in
            guard let source = source(at: url),
                  let base = thumbnail(source, maxPixels: maxPixels, decodeRequest: kCGImageSourceDecodeToSDR)
            else { return nil }
            guard preservesHDR else { return Renditions(sdr: base, hdr: nil) }
            guard let expanded = thumbnail(source, maxPixels: maxPixels, decodeRequest: kCGImageSourceDecodeToHDR)
            else {
                return hasGainMap(source) ? nil : Renditions(sdr: base, hdr: nil)
            }
            return Renditions(sdr: base, hdr: expanded.contentHeadroom > 1 ? expanded : nil)
        }
    }

    private static func embeddedThumbnailIfUsable(
        _ source: CGImageSource, assetSize: PixelSize, maxPixels: Int
    ) -> CGImage? {
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageIfAbsent: false,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: max(1, maxPixels),
            kCGImageSourceShouldCacheImmediately: true,
            kCGImageSourceDecodeRequest: kCGImageSourceDecodeToSDR,
        ]
        guard let thumb = CGImageSourceCreateThumbnailAtIndex(source, primaryIndex(source), options as CFDictionary),
              thumb.width > 0, thumb.height > 0, assetSize.width > 0, assetSize.height > 0 else {
            return nil
        }
        let targetLongest = min(maxPixels, max(assetSize.width, assetSize.height))
        let thumbLongest = max(thumb.width, thumb.height)
        guard Double(thumbLongest) >= Double(targetLongest) * 0.65 else { return nil }

        // Guard against camera EXIF thumbnails cropped to 4:3 when the primary photo is 3:2 or 16:9.
        let expectedAspect = Double(assetSize.width) / Double(assetSize.height)
        let actualAspect = Double(thumb.width) / Double(thumb.height)
        let aspectError = abs(actualAspect - expectedAspect) / max(expectedAspect, actualAspect)
        guard aspectError <= 0.04 else { return nil }
        return thumb
    }

    private static func thumbnail(_ source: CGImageSource, maxPixels: Int, decodeRequest: CFString) -> CGImage? {
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: max(1, maxPixels),
            kCGImageSourceShouldCacheImmediately: true,
            kCGImageSourceDecodeRequest: decodeRequest,
        ]
        return CGImageSourceCreateThumbnailAtIndex(source, primaryIndex(source), options as CFDictionary)
    }

    private static func hasGainMap(_ source: CGImageSource) -> Bool {
        let index = primaryIndex(source)
        return CGImageSourceCopyAuxiliaryDataInfoAtIndex(source, index, kCGImageAuxiliaryDataTypeISOGainMap) != nil
            || CGImageSourceCopyAuxiliaryDataInfoAtIndex(source, index, kCGImageAuxiliaryDataTypeHDRGainMap) != nil
    }

    private static func source(at url: URL) -> CGImageSource? {
        CGImageSourceCreateWithURL(url as CFURL, [kCGImageSourceShouldCache: false] as CFDictionary)
    }

    private static func primaryIndex(_ source: CGImageSource) -> Int {
        CGImageSourceGetPrimaryImageIndex(source)
    }
}
