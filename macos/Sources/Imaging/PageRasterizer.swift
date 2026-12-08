import CoreGraphics
import CoreImage
import Foundation

enum RasterizationError: LocalizedError {
    case canvas
    case missingSource
    case unreadable(String)

    var errorDescription: String? {
        switch self {
        case .canvas: "无法生成拼图像素。"
        case .missingSource: "有照片已无法定位，请检查素材文件夹。"
        case .unreadable(let file): "无法读取 \(file)。"
        }
    }
}

enum PageRasterizer {
    struct Renditions {
        let sdr: CGImage
        let hdr: CIImage?
    }

    private struct Layer {
        let images: ImageDecoder.Renditions
        let rect: CGRect
    }

    static func render(
        _ page: CollagePage, state: CompositionSnapshot, assets: [URL: PhotoAsset]
    ) throws -> Renditions {
        var safeState = state
        safeState.canvas = state.canvas.clamped
        let canvas = safeState.canvas
        guard let colorSpace = CGColorSpace(name: CGColorSpace.sRGB),
              let context = CGContext(
                data: nil, width: canvas.width, height: canvas.height, bitsPerComponent: 8,
                bytesPerRow: 0, space: colorSpace,
                bitmapInfo: CGBitmapInfo.byteOrder32Big.rawValue | CGImageAlphaInfo.noneSkipLast.rawValue
              ) else { throw RasterizationError.canvas }
        let bounds = CGRect(x: 0, y: 0, width: canvas.width, height: canvas.height)
        let background = safeState.background(for: page)
        let placements = page.placements(in: safeState, assets: assets)
        let backdropImage = safeState.backdrop(for: page).flatMap {
            BackdropRenderer.image(
                for: $0, canvasSize: canvas, maxPixels: BackdropRenderer.exportMaxPixels,
                lightFrames: $0.lightFrames(page: page, placements: placements)
            )
        }
        context.interpolationQuality = .high
        if let backdropImage {
            context.draw(backdropImage, in: bounds)
        } else {
            context.setFillColor(red: background.red, green: background.green, blue: background.blue, alpha: 1)
            context.fill(bounds)
        }
        if safeState.textureStrength > 0, let grain = CanvasPaper.texture(for: safeState.material) {
            context.saveGState()
            context.setAlpha(safeState.textureStrength)
            let tile = CGRect(x: 0, y: 0, width: CanvasPaper.tileSize, height: CanvasPaper.tileSize)
            context.draw(grain, in: tile, byTiling: true)
            context.restoreGState()
        }

        guard page.slots.compactMap(\.assetID).allSatisfy({ assets[$0] != nil }) else {
            throw RasterizationError.missingSource
        }
        var layers: [Layer] = []
        for (slot, placement) in zip(page.slots, placements) {
            try Task.checkCancellation()
            guard let id = slot.assetID, let asset = assets[id], let rect = placement.image else { continue }
            let pixels = Int(max(rect.width, rect.height).rounded(.up))
            guard let images = ImageDecoder.decodeForExport(asset, maxPixels: pixels, preservesHDR: safeState.preservesHDR) else {
                throw RasterizationError.unreadable(asset.name)
            }
            let destination = CGRect(
                x: rect.minX, y: Double(canvas.height) - rect.maxY, width: rect.width, height: rect.height
            )
            context.draw(images.sdr, in: destination)
            if safeState.preservesHDR { layers.append(Layer(images: images, rect: destination)) }
        }

        guard let sdr = context.makeImage() else { throw RasterizationError.canvas }
        let hdr = hdrCanvas(state: safeState, background: background, backdropImage: backdropImage, layers: layers)
        layers.removeAll(keepingCapacity: false)
        return Renditions(sdr: sdr, hdr: hdr)
    }

    private static func hdrCanvas(
        state: CompositionSnapshot, background: BackgroundColor, backdropImage: CGImage?, layers: [Layer]
    ) -> CIImage? {
        guard let headroom = layers.compactMap({ $0.images.hdr?.contentHeadroom }).max() else { return nil }
        let bounds = CGRect(x: 0, y: 0, width: state.canvas.width, height: state.canvas.height)
        var composite: CIImage
        if let backdropImage {
            composite = fit(CIImage(cgImage: backdropImage), into: bounds)
        } else {
            let color = CIColor(cgColor: CGColor(srgbRed: background.red, green: background.green, blue: background.blue, alpha: 1))
            composite = CIImage(color: color).cropped(to: bounds)
        }
        if state.textureStrength > 0, let grain = CanvasPaper.texture(for: state.material) {
            let tiled = CIImage(cgImage: grain)
                .applyingFilter("CIAffineTile", parameters: ["inputTransform": CGAffineTransform.identity])
                .cropped(to: bounds)
            let paper = tiled.applyingFilter("CIColorMatrix", parameters: [
                "inputAVector": CIVector(x: 0, y: 0, z: 0, w: state.textureStrength)
            ])
            composite = paper.composited(over: composite)
        }
        // Paint every layer in the same order as the SDR canvas, including SDR photos above HDR photos.
        for layer in layers {
            let image = CIImage(cgImage: layer.images.hdr ?? layer.images.sdr)
            composite = fit(image, into: layer.rect).composited(over: composite)
        }
        return composite.cropped(to: bounds).settingContentHeadroom(headroom)
    }

    private static func fit(_ image: CIImage, into rect: CGRect) -> CIImage {
        let sx = rect.width / image.extent.width
        let sy = rect.height / image.extent.height
        let transform = CGAffineTransform(a: sx, b: 0, c: 0, d: sy,
                                          tx: rect.minX - image.extent.minX * sx, ty: rect.minY - image.extent.minY * sy)
        return image.transformed(by: transform).cropped(to: rect)
    }
}
