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

/// The clips as one video: every clip cut from its source and laid end to end, each turned and
/// cropped by its framing into the 9:16 frame, with its volume. The preview plays it and the
/// export encodes it, so they always agree.
struct Recipe {
    let composition: AVMutableComposition
    let video: AVMutableVideoComposition
    let audio: AVAudioMix?

    static func make(_ clips: [Clip], sources: [URL: Source], size: CGSize, fps: Int) throws -> Recipe {
        let composition = AVMutableComposition()
        guard let videoTrack = composition.addMutableTrack(withMediaType: .video, preferredTrackID: kCMPersistentTrackID_Invalid),
              let audioTrack = composition.addMutableTrack(withMediaType: .audio, preferredTrackID: kCMPersistentTrackID_Invalid),
              let boostTrack = composition.addMutableTrack(withMediaType: .audio, preferredTrackID: kCMPersistentTrackID_Invalid)
        else { throw CutError("Couldn't set up the video") }

        var at = CMTime.zero
        var hasAudio = false
        for clip in clips {
            guard let source = sources[clip.url] else { throw CutError("\(clip.url.lastPathComponent) isn't loaded") }
            let range = CMTimeRange(start: ms(clip.startMs), end: ms(clip.endMs))
            try videoTrack.insertTimeRange(range, of: source.video, at: at)
            if let audio = source.audio {
                try audioTrack.insertTimeRange(range, of: audio, at: at)
                // The same sound again, played at whatever is over 100%: two copies add up, so
                // a clip can be made louder than it was filmed.
                try boostTrack.insertTimeRange(range, of: audio, at: at)
                hasAudio = true
            } else {
                audioTrack.insertEmptyTimeRange(CMTimeRange(start: at, duration: range.duration))
                boostTrack.insertEmptyTimeRange(CMTimeRange(start: at, duration: range.duration))
            }
            at = at + range.duration
        }
        if !hasAudio {
            composition.removeTrack(audioTrack)
            composition.removeTrack(boostTrack)
        }
        let video = videoComposition(clips, sources: sources, track: videoTrack.trackID, duration: at, size: size, fps: fps)
        let audio = hasAudio ? audioMix(clips, main: audioTrack, boost: boostTrack) : nil
        return Recipe(composition: composition, video: video, audio: audio)
    }

    /// Just the picture settings: cheap to remake while a crop is dragged.
    static func videoComposition(_ clips: [Clip], sources: [URL: Source], track: CMPersistentTrackID,
                                 duration: CMTime, size: CGSize, fps: Int) -> AVMutableVideoComposition {
        let layer = AVMutableVideoCompositionLayerInstruction()
        layer.trackID = track
        var at = CMTime.zero
        for clip in clips {
            if let source = sources[clip.url] { layer.setTransform(place(source, clip.framing, into: size), at: at) }
            at = at + ms(clip.lengthMs)
        }
        let instruction = AVMutableVideoCompositionInstruction()
        instruction.timeRange = CMTimeRange(start: .zero, duration: duration)
        instruction.layerInstructions = [layer]
        instruction.backgroundColor = CGColor(gray: 0, alpha: 1)

        let video = AVMutableVideoComposition()
        video.instructions = [instruction]
        video.renderSize = size
        video.frameDuration = CMTime(value: 1, timescale: CMTimeScale(fps))
        // Phones film HDR; this tone-maps it to ordinary (SDR) colour, as Instagram wants.
        video.colorPrimaries = AVVideoColorPrimaries_ITU_R_709_2
        video.colorTransferFunction = AVVideoTransferFunction_ITU_R_709_2
        video.colorYCbCrMatrix = AVVideoYCbCrMatrix_ITU_R_709_2
        return video
    }

    /// Each clip's volume from where it starts. Cheap to remake while a slider moves.
    static func audioMix(_ clips: [Clip], main: AVCompositionTrack, boost: AVCompositionTrack) -> AVAudioMix {
        let mainParams = AVMutableAudioMixInputParameters(track: main)
        let boostParams = AVMutableAudioMixInputParameters(track: boost)
        var at = CMTime.zero
        for clip in clips {
            mainParams.setVolume(min(clip.gain, 1), at: at)
            boostParams.setVolume(max(clip.gain - 1, 0), at: at)
            at = at + ms(clip.lengthMs)
        }
        let mix = AVMutableAudioMix()
        mix.inputParameters = [mainParams, boostParams]
        return mix
    }

    /// Turns the source upright, then applies its framing: rotated, cropped to the 9:16 window
    /// and scaled to fill `size`.
    static func place(_ source: Source, _ framing: Framing, into size: CGSize) -> CGAffineTransform {
        let upright = CGRect(origin: .zero, size: source.natural).applying(source.transform)
        return source.transform
            .concatenating(CGAffineTransform(translationX: -upright.minX, y: -upright.minY))
            .concatenating(Frame.transform(display: source.display, framing, out: size))
    }
}
