import AVFoundation
import CoreImage
import CoreImage.CIFilterBuiltins
import CutCore

/// What one frame is made of: the main clip's picture, then each overlay box on top (lower lines
/// first). Transforms take a source's stored pixels (y down) to the render frame (y down).
struct PicturePlan: @unchecked Sendable {
    struct Main {
        let startMs: Int64
        let endMs: Int64
        let transform: CGAffineTransform
    }

    struct Box {
        let track: CMPersistentTrackID
        let overlay: OverlayClip
        let transform: CGAffineTransform
        /// The box in the render frame, y down, without its border.
        let rect: CGRect
    }

    let size: CGSize
    let mainTrack: CMPersistentTrackID
    let mains: [Main]
    let boxes: [Box]
}

/// Carries the plan for the whole video (one instruction covers it all).
final class PlanInstruction: NSObject, AVVideoCompositionInstructionProtocol, @unchecked Sendable {
    let plan: PicturePlan
    let timeRange: CMTimeRange
    let enablePostProcessing = false
    let containsTweening = true
    let requiredSourceTrackIDs: [NSValue]?
    let passthroughTrackID = kCMPersistentTrackID_Invalid

    init(_ plan: PicturePlan, timeRange: CMTimeRange, tracks: [CMPersistentTrackID]) {
        self.plan = plan
        self.timeRange = timeRange
        requiredSourceTrackIDs = tracks.map { NSNumber(value: $0) }
    }
}

/// Draws each frame from its plan with Core Image: the main picture turned and cropped into the
/// frame, then the overlay boxes with their rounded corners, border, shadow and fades. The
/// preview player and the export both use it, so they match.
final class Compositor: NSObject, AVVideoCompositing, @unchecked Sendable {
    private static let bgra: [String: any Sendable] = [
        kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA,
        kCVPixelBufferMetalCompatibilityKey as String: true,
    ]
    var sourcePixelBufferAttributes: [String: any Sendable]? { Self.bgra }
    var requiredPixelBufferAttributesForRenderContext: [String: any Sendable] { Self.bgra }

    private let queue = DispatchQueue(label: "cut.compose", qos: .userInitiated)
    /// No colour management: pixels pass through as the composition delivers them (already
    /// BT.709 SDR), so the picture looks exactly as it did without overlays.
    private static let context = CIContext(options: [.workingColorSpace: NSNull(), .outputColorSpace: NSNull(),
                                                     .cacheIntermediates: false])

    func renderContextChanged(_ newRenderContext: AVVideoCompositionRenderContext) {}

    func startRequest(_ request: AVAsynchronousVideoCompositionRequest) {
        queue.async {
            autoreleasepool {
                guard let instruction = request.videoCompositionInstruction as? PlanInstruction,
                      let out = request.renderContext.newPixelBuffer() else {
                    request.finish(with: CutError("Couldn't draw a frame"))
                    return
                }
                let ms = Int64((request.compositionTime.seconds * 1000).rounded())
                let image = Self.frame(instruction.plan, at: ms) { request.sourceFrame(byTrackID: $0) }
                Self.context.render(image, to: out, bounds: CGRect(origin: .zero, size: instruction.plan.size), colorSpace: nil)
                request.finish(withComposedVideoFrame: out)
            }
        }
    }

    static func frame(_ plan: PicturePlan, at ms: Int64, source: (CMPersistentTrackID) -> CVPixelBuffer?) -> CIImage {
        let size = plan.size
        let bounds = CGRect(origin: .zero, size: size)
        var image = CIImage(color: .black).cropped(to: bounds)
        if let main = plan.mains.first(where: { ms >= $0.startMs && ms < $0.endMs }) ?? plan.mains.last,
           let buffer = source(plan.mainTrack) {
            image = placed(buffer, main.transform, height: size.height).cropped(to: bounds).composited(over: image)
        }
        for box in plan.boxes {
            let opacity = box.overlay.opacity(at: ms)
            guard opacity > 0, let buffer = source(box.track) else { continue }
            image = decorated(box, picture: placed(buffer, box.transform, height: size.height), size: size, opacity: opacity)
                .composited(over: image)
        }
        return image.cropped(to: bounds)
    }

    /// A y-down transform done in Core Image's y-up space.
    private static func placed(_ buffer: CVPixelBuffer, _ t: CGAffineTransform, height: CGFloat) -> CIImage {
        let h = CGFloat(CVPixelBufferGetHeight(buffer))
        let flipIn = CGAffineTransform(a: 1, b: 0, c: 0, d: -1, tx: 0, ty: h)
        let flipOut = CGAffineTransform(a: 1, b: 0, c: 0, d: -1, tx: 0, ty: height)
        return CIImage(cvPixelBuffer: buffer).transformed(by: flipIn.concatenating(t).concatenating(flipOut))
    }

    private static func decorated(_ box: PicturePlan.Box, picture: CIImage, size: CGSize, opacity: Double) -> CIImage {
        let look = box.overlay.look
        // y up from here on.
        let r = CGRect(x: box.rect.minX, y: size.height - box.rect.maxY, width: box.rect.width, height: box.rect.height)
        let radius = min(r.width, r.height) * look.corner
        let border = look.border * size.width
        let outer = r.insetBy(dx: -border, dy: -border)

        let mask = rounded(r, radius: radius, color: .white)
        var group = picture.cropped(to: r)
            .applyingFilter("CIBlendWithAlphaMask", parameters: ["inputBackgroundImage": CIImage.empty(), "inputMaskImage": mask])
        if border > 0.5 {
            group = group.composited(over: rounded(outer, radius: radius + border, color: color(look.borderColor)))
        }
        if look.shadow > 0.01 {
            let blur = size.width * 0.03 * look.shadow
            let shadow = rounded(outer, radius: radius + border, color: CIColor(red: 0, green: 0, blue: 0, alpha: 0.6 * look.shadow))
                .transformed(by: CGAffineTransform(translationX: 0, y: -size.width * 0.012 * look.shadow))
                .applyingGaussianBlur(sigma: blur)
            group = group.composited(over: shadow)
        }
        if opacity < 1 {
            let clear = CIImage(color: .clear).cropped(to: group.extent.isInfinite ? CGRect(origin: .zero, size: size) : group.extent)
            let fade = CIFilter.dissolveTransition()
            fade.inputImage = clear
            fade.targetImage = group
            fade.time = Float(opacity)
            group = fade.outputImage ?? group
        }
        return group
    }

    private static func rounded(_ r: CGRect, radius: CGFloat, color: CIColor) -> CIImage {
        let f = CIFilter.roundedRectangleGenerator()
        f.extent = r
        f.radius = Float(max(radius, 0))
        f.color = color
        return f.outputImage?.cropped(to: r) ?? CIImage.empty()
    }

    private static func color(_ argb: UInt32) -> CIColor {
        CIColor(red: CGFloat((argb >> 16) & 0xFF) / 255, green: CGFloat((argb >> 8) & 0xFF) / 255,
                blue: CGFloat(argb & 0xFF) / 255, alpha: CGFloat((argb >> 24) & 0xFF) / 255)
    }
}
