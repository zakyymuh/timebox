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
    /// The asset `audio` comes from when it isn't `asset` (a reversed copy's sound file): a
    /// track is only usable while its asset is alive.
    var soundAsset: AVAsset? = nil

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

/// Where a piece's source is kept in the sources: its file, or for a reversed piece the
/// reversed copy of it.
func sourceKey(_ url: URL, reversed: Bool) -> URL { reversed ? Reverser.videoURL(for: url) : url }

/// The whole edit as one video: the main clips cut from their sources and laid end to end, each
/// overlay line on a video track of its own, each audio lane on a pair of audio tracks (the second
/// plays whatever is over 100%), and the compositor that draws the boxes. The preview plays it and
/// the export encodes it, so they always agree.
struct Recipe {
    let composition: AVMutableComposition
    let video: AVMutableVideoComposition
    let audio: AVAudioMix?
    let tracks: Tracks

    struct Tracks {
        var main: CMPersistentTrackID = kCMPersistentTrackID_Invalid
        /// One per overlay line, lowest first.
        var lines: [CMPersistentTrackID] = []
        var mainSound: (AVCompositionTrack, AVCompositionTrack)?
        /// One pair per audio lane.
        var lanes: [(AVCompositionTrack, AVCompositionTrack)] = []
        /// One pair per overlay line (the overlays' own sound); nil for a line with no sound.
        var lineSounds: [(AVCompositionTrack, AVCompositionTrack)?] = []
    }

    /// Puts `startMs`…`endMs` of `source`'s picture at `at`; for a still, its one frame held
    /// that long. Returns how long it is.
    private static func insertPicture(_ t: AVMutableCompositionTrack, _ source: Source, startMs: Int64, endMs: Int64,
                                      freezeMs: Int64?, at: CMTime) throws -> CMTime {
        let length = ms(endMs - startMs)
        guard let freezeMs else {
            try t.insertTimeRange(CMTimeRange(start: ms(startMs), end: ms(endMs)), of: source.video, at: at)
            return length
        }
        let fps = Int32(max(source.frameRate.rounded(), 1))
        let frame = CMTime(value: 1, timescale: fps)
        let end = source.video.timeRange.end
        var from = ms(freezeMs)
        if from + frame > end { from = max(end - frame, .zero) }
        try t.insertTimeRange(CMTimeRange(start: from, duration: frame), of: source.video, at: at)
        t.scaleTimeRange(CMTimeRange(start: at, duration: frame), toDuration: length)
        return length
    }

    static func make(_ edit: EditState, sources: [URL: Source], sounds: [URL: AVAssetTrack], size: CGSize, fps: Int) throws -> Recipe {
        let composition = AVMutableComposition()
        func track(_ type: AVMediaType) throws -> AVMutableCompositionTrack {
            guard let t = composition.addMutableTrack(withMediaType: type, preferredTrackID: kCMPersistentTrackID_Invalid)
            else { throw CutError("Couldn't set up the video") }
            return t
        }
        var tracks = Tracks()
        let videoTrack = try track(.video)
        tracks.main = videoTrack.trackID
        let audioTrack = try track(.audio)
        let boostTrack = try track(.audio)

        var at = CMTime.zero
        var hasAudio = false
        for clip in edit.clips {
            guard let source = sources[sourceKey(clip.url, reversed: clip.reversed)] else {
                throw CutError("\(clip.url.lastPathComponent) isn't loaded")
            }
            let range = CMTimeRange(start: ms(clip.startMs), end: ms(clip.endMs))
            _ = try insertPicture(videoTrack, source, startMs: clip.startMs, endMs: clip.endMs, freezeMs: clip.freezeMs, at: at)
            if let audio = source.audio, !clip.soundDetached, !clip.isStill {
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
        if hasAudio {
            tracks.mainSound = (audioTrack, boostTrack)
        } else {
            composition.removeTrack(audioTrack)
            composition.removeTrack(boostTrack)
        }

        for line in 0..<Lanes.count(edit.overlays) {
            let t = try track(.video)
            let main = try track(.audio), boost = try track(.audio)
            var heard = false
            for o in edit.overlays.filter({ $0.lane == line }).sorted(by: { $0.atMs < $1.atMs }) {
                guard let source = sources[sourceKey(o.url, reversed: o.reversed)] else { continue }
                _ = try insertPicture(t, source, startMs: o.startMs, endMs: o.endMs, freezeMs: o.freezeMs, at: ms(o.atMs))
                if let audio = source.audio, !o.soundDetached, o.freezeMs == nil {
                    let range = CMTimeRange(start: ms(o.startMs), end: ms(o.endMs))
                    try main.insertTimeRange(range, of: audio, at: ms(o.atMs))
                    try boost.insertTimeRange(range, of: audio, at: ms(o.atMs))
                    heard = true
                }
            }
            tracks.lines.append(t.trackID)
            if heard {
                tracks.lineSounds.append((main, boost))
            } else {
                composition.removeTrack(main)
                composition.removeTrack(boost)
                tracks.lineSounds.append(nil)
            }
        }

        for lane in 0..<Lanes.count(edit.sounds) {
            let main = try track(.audio), boost = try track(.audio)
            for s in edit.sounds.filter({ $0.lane == lane }).sorted(by: { $0.atMs < $1.atMs }) {
                guard let audio = sources[sourceKey(s.url, reversed: s.reversed)]?.audio ?? sounds[s.url] else { continue }
                let range = CMTimeRange(start: ms(s.startMs), end: ms(s.endMs))
                try main.insertTimeRange(range, of: audio, at: ms(s.atMs))
                try boost.insertTimeRange(range, of: audio, at: ms(s.atMs))
            }
            tracks.lanes.append((main, boost))
        }

        let video = videoComposition(edit, sources: sources, tracks: tracks, duration: at, size: size, fps: fps)
        let audio = audioMix(edit, tracks: tracks)
        return Recipe(composition: composition, video: video, audio: audio, tracks: tracks)
    }

    /// Just the picture settings: cheap to remake while a crop or a box is dragged.
    static func videoComposition(_ edit: EditState, sources: [URL: Source], tracks: Tracks,
                                 duration: CMTime, size: CGSize, fps: Int) -> AVMutableVideoComposition {
        var mains: [PicturePlan.Main] = []
        var at: Int64 = 0
        for clip in edit.clips {
            if let source = sources[sourceKey(clip.url, reversed: clip.reversed)] {
                mains.append(PicturePlan.Main(startMs: at, endMs: at + clip.lengthMs, transform: place(source, clip.framing, into: size),
                                              adjust: clip.adjust))
            }
            at += clip.lengthMs
        }
        var boxes: [PicturePlan.Box] = []
        for o in edit.overlays.sorted(by: { ($0.lane, $0.atMs) < ($1.lane, $1.atMs) }) {
            guard let source = sources[sourceKey(o.url, reversed: o.reversed)], tracks.lines.indices.contains(o.lane) else { continue }
            let rect = o.box(in: size)
            let t = place(source, o.framing, into: rect.size)
                .concatenating(CGAffineTransform(translationX: rect.minX, y: rect.minY))
            boxes.append(PicturePlan.Box(track: tracks.lines[o.lane], overlay: o, transform: t, rect: rect))
        }
        let plan = PicturePlan(size: size, mainTrack: tracks.main, mains: mains, boxes: boxes)
        let instruction = PlanInstruction(plan, timeRange: CMTimeRange(start: .zero, duration: duration),
                                          tracks: [tracks.main] + tracks.lines)

        let video = AVMutableVideoComposition()
        video.customVideoCompositorClass = Compositor.self
        video.instructions = [instruction]
        video.renderSize = size
        video.frameDuration = CMTime(value: 1, timescale: CMTimeScale(fps))
        // Phones film HDR; this tone-maps it to ordinary (SDR) colour, as Instagram wants.
        video.colorPrimaries = AVVideoColorPrimaries_ITU_R_709_2
        video.colorTransferFunction = AVVideoTransferFunction_ITU_R_709_2
        video.colorYCbCrMatrix = AVVideoYCbCrMatrix_ITU_R_709_2
        return video
    }

    /// Each clip's volume from where it starts, and each sound's volume with its fades. Cheap to
    /// remake while a slider moves.
    static func audioMix(_ edit: EditState, tracks: Tracks) -> AVAudioMix? {
        var inputs: [AVAudioMixInputParameters] = []
        if let (main, boost) = tracks.mainSound {
            let mainParams = AVMutableAudioMixInputParameters(track: main)
            let boostParams = AVMutableAudioMixInputParameters(track: boost)
            var at = CMTime.zero
            for clip in edit.clips {
                let gain = edit.gain(clip)
                mainParams.setVolume(min(gain, 1), at: at)
                boostParams.setVolume(max(gain - 1, 0), at: at)
                at = at + ms(clip.lengthMs)
            }
            inputs += [mainParams, boostParams]
        }
        for (lane, (main, boost)) in tracks.lanes.enumerated() {
            let mainParams = AVMutableAudioMixInputParameters(track: main)
            let boostParams = AVMutableAudioMixInputParameters(track: boost)
            for s in edit.sounds.filter({ $0.lane == lane }) {
                let gain = edit.gain(s)
                ramp(mainParams, s, gain: min(gain, 1))
                ramp(boostParams, s, gain: max(gain - 1, 0))
            }
            inputs += [mainParams, boostParams]
        }
        for (line, pair) in tracks.lineSounds.enumerated() {
            guard let (main, boost) = pair else { continue }
            let mainParams = AVMutableAudioMixInputParameters(track: main)
            let boostParams = AVMutableAudioMixInputParameters(track: boost)
            for o in edit.overlays.filter({ $0.lane == line }) {
                let gain = edit.gain(o)
                mainParams.setVolume(min(gain, 1), at: ms(o.atMs))
                boostParams.setVolume(max(gain - 1, 0), at: ms(o.atMs))
            }
            inputs += [mainParams, boostParams]
        }
        guard !inputs.isEmpty else { return nil }
        let mix = AVMutableAudioMix()
        mix.inputParameters = inputs
        return mix
    }

    /// `gain` across the sound, rising from silence over its fade-in and back over its fade-out.
    private static func ramp(_ p: AVMutableAudioMixInputParameters, _ s: Sound, gain: Float) {
        let start = s.atMs, end = s.untilMs
        if s.fadeInMs > 0 {
            p.setVolumeRamp(fromStartVolume: 0, toEndVolume: gain, timeRange: CMTimeRange(start: ms(start), end: ms(start + s.fadeInMs)))
        } else {
            p.setVolume(gain, at: ms(start))
        }
        if s.fadeOutMs > 0 {
            p.setVolumeRamp(fromStartVolume: gain, toEndVolume: 0, timeRange: CMTimeRange(start: ms(end - s.fadeOutMs), end: ms(end)))
        }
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
