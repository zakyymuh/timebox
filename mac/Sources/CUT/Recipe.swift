import AVFoundation
import CutCore

/// A loaded source video: what the recipe needs to cut from it.
struct Source {
    let asset: AVURLAsset
    let video: AVAssetTrack
    let audio: AVAssetTrack?
    /// The size the track's pixels are stored at, and how they're turned for display.
    let natural: CGSize
    let transform: CGAffineTransform
    let frameRate: Float

    /// The size it shows at, after its rotation metadata.
    var display: CGSize {
        let r = CGRect(origin: .zero, size: natural).applying(transform)
        return CGSize(width: abs(r.width), height: abs(r.height))
    }

    static func load(_ url: URL) async throws -> Source {
        let asset = AVURLAsset(url: url, options: [AVURLAssetPreferPreciseDurationAndTimingKey: true])
        guard let video = try await asset.loadTracks(withMediaType: .video).first else {
            throw CutError("\(url.lastPathComponent) has no video")
        }
        let (natural, transform, fps) = try await video.load(.naturalSize, .preferredTransform, .nominalFrameRate)
        let audio = try await asset.loadTracks(withMediaType: .audio).first
        return Source(asset: asset, video: video, audio: audio, natural: natural, transform: transform, frameRate: fps)
    }
}

struct CutError: LocalizedError {
    let message: String
    init(_ message: String) { self.message = message }
    var errorDescription: String? { message }
}

func ms(_ value: Int64) -> CMTime { CMTime(value: value, timescale: 1000) }

/// The clips as one video: every clip cut from its source and laid end to end, each scaled to
/// fill the 9:16 frame. The preview plays it and the export encodes it, so they always agree.
enum Recipe {
    static func make(_ clips: [Clip], sources: [URL: Source], size: CGSize, fps: Int)
        throws -> (AVMutableComposition, AVMutableVideoComposition)
    {
        let composition = AVMutableComposition()
        guard let videoTrack = composition.addMutableTrack(withMediaType: .video, preferredTrackID: kCMPersistentTrackID_Invalid),
              let audioTrack = composition.addMutableTrack(withMediaType: .audio, preferredTrackID: kCMPersistentTrackID_Invalid)
        else { throw CutError("Couldn't set up the video") }

        let layer = AVMutableVideoCompositionLayerInstruction(assetTrack: videoTrack)
        var at = CMTime.zero
        var hasAudio = false
        for clip in clips {
            guard let source = sources[clip.url] else { throw CutError("\(clip.url.lastPathComponent) isn't loaded") }
            let range = CMTimeRange(start: ms(clip.startMs), end: ms(clip.endMs))
            try videoTrack.insertTimeRange(range, of: source.video, at: at)
            if let audio = source.audio {
                try audioTrack.insertTimeRange(range, of: audio, at: at)
                hasAudio = true
            }
            layer.setTransform(fill(source, into: size), at: at)
            at = at + range.duration
        }
        if !hasAudio { composition.removeTrack(audioTrack) }

        let instruction = AVMutableVideoCompositionInstruction()
        instruction.timeRange = CMTimeRange(start: .zero, duration: at)
        instruction.layerInstructions = [layer]

        let video = AVMutableVideoComposition()
        video.instructions = [instruction]
        video.renderSize = size
        video.frameDuration = CMTime(value: 1, timescale: CMTimeScale(fps))
        // Phones film HDR; this tone-maps it to ordinary (SDR) colour, as Instagram wants.
        video.colorPrimaries = AVVideoColorPrimaries_ITU_R_709_2
        video.colorTransferFunction = AVVideoTransferFunction_ITU_R_709_2
        video.colorYCbCrMatrix = AVVideoYCbCrMatrix_ITU_R_709_2
        return (composition, video)
    }

    /// Turns the source upright, then scales it to cover `size` and centres it (the overflow is
    /// cut off, like "fill").
    static func fill(_ source: Source, into size: CGSize) -> CGAffineTransform {
        let upright = CGRect(origin: .zero, size: source.natural).applying(source.transform)
        let shown = source.display
        let scale = max(size.width / shown.width, size.height / shown.height)
        return source.transform
            .concatenating(CGAffineTransform(translationX: -upright.minX, y: -upright.minY))
            .concatenating(CGAffineTransform(scaleX: scale, y: scale))
            .concatenating(CGAffineTransform(
                translationX: (size.width - shown.width * scale) / 2,
                y: (size.height - shown.height * scale) / 2))
    }
}
