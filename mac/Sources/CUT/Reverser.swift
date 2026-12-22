import AVFoundation
import CryptoKit
import Foundation

/// Backwards copies of source videos, for reversed clips: the picture as a .mov and the sound as
/// an .m4a, kept in ~/Library/Caches/CUT/Reversed so flipping a clip back and forth is instant.
/// Time `t` in the source is `duration - t` in the copy.
enum Reverser {
    static var folder: URL {
        FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("CUT/Reversed", isDirectory: true)
    }

    /// One name per version of a file (path, size and date), so an edited file is reversed again.
    private static func key(_ url: URL) -> String {
        let a = try? FileManager.default.attributesOfItem(atPath: url.path)
        let size = (a?[.size] as? NSNumber)?.int64Value ?? 0
        let date = (a?[.modificationDate] as? Date)?.timeIntervalSince1970 ?? 0
        let digest = SHA256.hash(data: Data("\(url.path)|\(size)|\(date)".utf8))
        return digest.prefix(12).map { String(format: "%02x", $0) }.joined()
    }

    static func videoURL(for url: URL) -> URL { folder.appendingPathComponent(key(url) + ".mov") }
    static func audioURL(for url: URL) -> URL { folder.appendingPathComponent(key(url) + ".m4a") }

    /// The reversed copy of `url` as a source, made first if it isn't cached.
    static func load(_ url: URL) async throws -> Source {
        let video = videoURL(for: url), audio = audioURL(for: url)
        let original = try await Source.load(url)
        if !FileManager.default.fileExists(atPath: video.path) {
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            if let sound = original.audio, !FileManager.default.fileExists(atPath: audio.path) {
                try await reverseSound(original.asset, sound, to: audio)
            }
            try await reversePicture(original, to: video)
        }
        let asset = AVURLAsset(url: video, options: [AVURLAssetPreferPreciseDurationAndTimingKey: true])
        guard let track = try await asset.loadTracks(withMediaType: .video).first else { throw CutError("Couldn't reverse it") }
        var sound: AVAssetTrack?
        var soundAsset: AVURLAsset?
        if original.audio != nil, FileManager.default.fileExists(atPath: audio.path) {
            let a = AVURLAsset(url: audio, options: [AVURLAssetPreferPreciseDurationAndTimingKey: true])
            sound = try await a.loadTracks(withMediaType: .audio).first
            soundAsset = a
        }
        return Source(asset: asset, video: track, audio: sound, natural: original.natural, transform: original.transform,
                      frameRate: original.frameRate, soundAsset: soundAsset)
    }

    /// The picture backwards: read a second at a time from the end, each second's frames written
    /// in reverse order, keeping the size and turn of the original.
    private static func reversePicture(_ source: Source, to out: URL) async throws {
        let asset = source.asset, track = source.video
        let duration = try await asset.load(.duration)
        let partial = out.deletingPathExtension().appendingPathExtension("part.mov")
        try? FileManager.default.removeItem(at: partial)
        let writer = try AVAssetWriter(outputURL: partial, fileType: .mov)
        let w = Int(source.natural.width), h = Int(source.natural.height)
        let fps = Double(max(source.frameRate, 1))
        let input = AVAssetWriterInput(mediaType: .video, outputSettings: [
            AVVideoCodecKey: AVVideoCodecType.h264,
            AVVideoWidthKey: w,
            AVVideoHeightKey: h,
            AVVideoCompressionPropertiesKey: [
                // Generous: it's re-encoded on export, so it should lose as little as it can.
                AVVideoAverageBitRateKey: max(Int(Double(w * h) * fps * 0.3), 4_000_000),
                AVVideoMaxKeyFrameIntervalKey: Int(fps / 2),
            ],
        ])
        input.transform = source.transform
        input.expectsMediaDataInRealTime = false
        let adaptor = AVAssetWriterInputPixelBufferAdaptor(assetWriterInput: input, sourcePixelBufferAttributes: nil)
        writer.add(input)
        guard writer.startWriting() else { throw writer.error ?? CutError("Couldn't reverse it") }
        writer.startSession(atSourceTime: .zero)

        let step = CMTime(seconds: 1, preferredTimescale: 600)
        let nominal = CMTime(seconds: 1 / fps, preferredTimescale: 600)
        var end = duration
        var last = CMTime.negativeInfinity
        while end > .zero {
            try Task.checkCancellation()
            let start = max(end - step, .zero)
            let reader = try AVAssetReader(asset: asset)
            reader.timeRange = CMTimeRange(start: start, end: end)
            let output = AVAssetReaderTrackOutput(track: track, outputSettings: [
                kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange,
            ])
            reader.add(output)
            guard reader.startReading() else { throw reader.error ?? CutError("Couldn't read the video") }
            var frames: [(CVPixelBuffer, CMTime, CMTime)] = []
            while let sample = output.copyNextSampleBuffer() {
                let pts = CMSampleBufferGetPresentationTimeStamp(sample)
                guard pts >= start, pts < end, let pixels = CMSampleBufferGetImageBuffer(sample) else { continue }
                let d = CMSampleBufferGetDuration(sample)
                frames.append((pixels, pts, d.isValid && d > .zero ? d : nominal))
            }
            reader.cancelReading()
            for (pixels, pts, d) in frames.reversed() {
                // Where this frame's end was is where it now starts.
                var at = max(duration - pts - d, .zero)
                if at <= last { at = last + CMTime(value: 1, timescale: 600) }
                while !input.isReadyForMoreMediaData { try await Task.sleep(for: .milliseconds(5)) }
                guard adaptor.append(pixels, withPresentationTime: at) else { throw writer.error ?? CutError("Couldn't reverse it") }
                last = at
            }
            end = start
        }
        input.markAsFinished()
        await writer.finishWriting()
        guard writer.status == .completed else { throw writer.error ?? CutError("Couldn't reverse it") }
        try? FileManager.default.removeItem(at: out)
        try FileManager.default.moveItem(at: partial, to: out)
    }

    /// The sound backwards: all of it read as 32-bit float samples, written last frame first.
    private static func reverseSound(_ asset: AVURLAsset, _ track: AVAssetTrack, to out: URL) async throws {
        let reader = try AVAssetReader(asset: asset)
        let output = AVAssetReaderTrackOutput(track: track, outputSettings: [
            AVFormatIDKey: kAudioFormatLinearPCM,
            AVLinearPCMBitDepthKey: 32,
            AVLinearPCMIsFloatKey: true,
            AVLinearPCMIsNonInterleaved: false,
            AVLinearPCMIsBigEndianKey: false,
        ])
        reader.add(output)
        guard reader.startReading() else { throw reader.error ?? CutError("Couldn't read the sound") }
        var samples: [Float] = []
        var channels = 2
        var rate = 44_100.0
        while let sample = output.copyNextSampleBuffer() {
            if let format = CMSampleBufferGetFormatDescription(sample),
               let basic = CMAudioFormatDescriptionGetStreamBasicDescription(format)?.pointee {
                channels = max(Int(basic.mChannelsPerFrame), 1)
                rate = basic.mSampleRate
            }
            guard let block = CMSampleBufferGetDataBuffer(sample) else { continue }
            let length = CMBlockBufferGetDataLength(block)
            var chunk = [Float](repeating: 0, count: length / MemoryLayout<Float>.size)
            chunk.withUnsafeMutableBytes { raw in
                _ = CMBlockBufferCopyDataBytes(block, atOffset: 0, dataLength: length, destination: raw.baseAddress!)
            }
            samples += chunk
        }
        let frames = samples.count / channels
        guard frames > 0, let format = AVAudioFormat(standardFormatWithSampleRate: rate, channels: AVAudioChannelCount(channels)),
              let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: AVAudioFrameCount(frames)),
              let data = buffer.floatChannelData else { return }
        buffer.frameLength = AVAudioFrameCount(frames)
        for ch in 0..<channels {
            let dst = data[ch]
            for f in 0..<frames { dst[f] = samples[(frames - 1 - f) * channels + ch] }
        }
        let partial = out.deletingPathExtension().appendingPathExtension("part.m4a")
        try? FileManager.default.removeItem(at: partial)
        do {
            // AAC: a composition takes it like any video's sound (raw float .caf it won't).
            let settings: [String: Any] = [
                AVFormatIDKey: kAudioFormatMPEG4AAC,
                AVSampleRateKey: rate,
                AVNumberOfChannelsKey: channels,
                AVEncoderBitRateKey: 256_000,
            ]
            let file = try AVAudioFile(forWriting: partial, settings: settings, commonFormat: .pcmFormatFloat32, interleaved: false)
            try file.write(from: buffer)
        }
        try? FileManager.default.removeItem(at: out)
        try FileManager.default.moveItem(at: partial, to: out)
    }
}
