import AVFoundation
import AppKit
import CutCore

enum ExportState: Equatable {
    case idle
    case running(Double)
    case done(URL)
    case failed(String)
}

/// Encodes the recipe to a 1080×1920 H.264 file at 15 Mbps in ~/Movies/CUT. Reader to writer by
/// hand, because the ready-made export presets can't set the bitrate.
final class Exporter: @unchecked Sendable {
    private let queue = DispatchQueue(label: "cut.export")
    private var reader: AVAssetReader?
    private var writer: AVAssetWriter?
    private var cancelled = false

    /// Starts on a background queue; `onState` is called on the main queue.
    func start(_ edit: EditState, sources: [URL: Source], sounds: [URL: AVAssetTrack] = [:], to target: URL? = nil, onState: @escaping (ExportState) -> Void) {
        let clips = edit.clips
        let fps = ExportSpec.frameRate(clips)
        let size = CGSize(width: ExportSpec.width, height: ExportSpec.height)
        let main: (ExportState) -> Void = { s in DispatchQueue.main.async { onState(s) } }
        queue.async {
            do {
                let recipe = try Recipe.make(edit, sources: sources, sounds: sounds, size: size, fps: fps)
                let out = try target ?? Exporter.outputURL()
                try self.run(recipe, edit, fps: fps, to: out, onState: main)
            } catch {
                main(.failed(error.localizedDescription))
            }
        }
    }

    func cancel() {
        queue.async {
            self.cancelled = true
            self.reader?.cancelReading()
            self.writer?.cancelWriting()
        }
    }

    private func run(_ recipe: Recipe, _ edit: EditState, fps: Int, to out: URL,
                     onState: @escaping (ExportState) -> Void) throws {
        let composition = recipe.composition
        let video = recipe.video
        let reader = try AVAssetReader(asset: composition)
        // Saving over a file was confirmed in the save panel; the writer won't overwrite by itself.
        try? FileManager.default.removeItem(at: out)
        let writer = try AVAssetWriter(outputURL: out, fileType: .mp4)
        self.reader = reader
        self.writer = writer
        cancelled = false

        let videoOut = AVAssetReaderVideoCompositionOutput(
            videoTracks: composition.tracks(withMediaType: .video),
            // BGRA so text and captions can be drawn straight onto each frame.
            videoSettings: [kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA])
        videoOut.videoComposition = video
        reader.add(videoOut)

        let videoIn = AVAssetWriterInput(mediaType: .video, outputSettings: [
            AVVideoCodecKey: AVVideoCodecType.h264,
            AVVideoWidthKey: ExportSpec.width,
            AVVideoHeightKey: ExportSpec.height,
            AVVideoColorPropertiesKey: [
                AVVideoColorPrimariesKey: AVVideoColorPrimaries_ITU_R_709_2,
                AVVideoTransferFunctionKey: AVVideoTransferFunction_ITU_R_709_2,
                AVVideoYCbCrMatrixKey: AVVideoYCbCrMatrix_ITU_R_709_2,
            ],
            AVVideoCompressionPropertiesKey: [
                AVVideoAverageBitRateKey: ExportSpec.videoBitrate,
                AVVideoProfileLevelKey: AVVideoProfileLevelH264HighAutoLevel,
                AVVideoExpectedSourceFrameRateKey: fps,
                AVVideoMaxKeyFrameIntervalKey: fps * 2,
            ],
        ])
        videoIn.expectsMediaDataInRealTime = false
        writer.add(videoIn)

        let audioTracks = composition.tracks(withMediaType: .audio)
        var audioOut: AVAssetReaderAudioMixOutput?
        var audioIn: AVAssetWriterInput?
        if !audioTracks.isEmpty {
            let o = AVAssetReaderAudioMixOutput(audioTracks: audioTracks, audioSettings: [
                AVFormatIDKey: kAudioFormatLinearPCM,
                AVSampleRateKey: 48_000,
                AVNumberOfChannelsKey: 2,
                AVLinearPCMBitDepthKey: 32,
                AVLinearPCMIsFloatKey: true,
                AVLinearPCMIsBigEndianKey: false,
                AVLinearPCMIsNonInterleaved: false,
            ])
            o.audioMix = recipe.audio
            reader.add(o)
            let i = AVAssetWriterInput(mediaType: .audio, outputSettings: [
                AVFormatIDKey: kAudioFormatMPEG4AAC,
                AVSampleRateKey: 48_000,
                AVNumberOfChannelsKey: 2,
                AVEncoderBitRateKey: 192_000,
            ])
            i.expectsMediaDataInRealTime = false
            writer.add(i)
            audioOut = o
            audioIn = i
        }

        guard reader.startReading() else { throw reader.error ?? CutError("Couldn't read the clips") }
        guard writer.startWriting() else { throw writer.error ?? CutError("Couldn't write the video") }
        writer.startSession(atSourceTime: .zero)

        let total = composition.duration.seconds
        let group = DispatchGroup()
        onState(.running(0))

        group.enter()
        videoIn.requestMediaDataWhenReady(on: queue) {
            while videoIn.isReadyForMoreMediaData {
                guard !self.cancelled, let sample = videoOut.copyNextSampleBuffer() else {
                    videoIn.markAsFinished()
                    group.leave()
                    return
                }
                let t = CMSampleBufferGetPresentationTimeStamp(sample).seconds
                if total > 0 { onState(.running(min(max(t / total, 0), 1))) }
                Exporter.drawOverlay(on: sample, atMs: Int64((t * 1000).rounded()), edit)
                videoIn.append(sample)
            }
        }
        if let audioIn, let audioOut {
            group.enter()
            audioIn.requestMediaDataWhenReady(on: queue) {
                while audioIn.isReadyForMoreMediaData {
                    guard !self.cancelled, let sample = audioOut.copyNextSampleBuffer() else {
                        audioIn.markAsFinished()
                        group.leave()
                        return
                    }
                    audioIn.append(sample)
                }
            }
        }

        group.notify(queue: queue) {
            if self.cancelled {
                writer.cancelWriting()
                try? FileManager.default.removeItem(at: out)
                onState(.idle)
                return
            }
            if reader.status == .failed {
                writer.cancelWriting()
                onState(.failed(reader.error?.localizedDescription ?? "Reading the clips failed"))
                return
            }
            writer.finishWriting {
                if writer.status == .completed {
                    onState(.done(out))
                } else {
                    onState(.failed(writer.error?.localizedDescription ?? "Writing the video failed"))
                }
            }
        }
    }

    /// Text boxes and the caption line showing at `atMs`, drawn into the frame itself.
    private static func drawOverlay(on sample: CMSampleBuffer, atMs: Int64, _ edit: EditState) {
        let items = Overlay.items(at: atMs, texts: edit.texts, captions: edit.captions, style: edit.captionStyle)
        guard !items.isEmpty, let buffer = CMSampleBufferGetImageBuffer(sample) else { return }
        CVPixelBufferLockBaseAddress(buffer, [])
        defer { CVPixelBufferUnlockBaseAddress(buffer, []) }
        let width = CVPixelBufferGetWidth(buffer), height = CVPixelBufferGetHeight(buffer)
        guard let ctx = CGContext(data: CVPixelBufferGetBaseAddress(buffer), width: width, height: height,
                                  bitsPerComponent: 8, bytesPerRow: CVPixelBufferGetBytesPerRow(buffer),
                                  space: CGColorSpace(name: CGColorSpace.itur_709) ?? CGColorSpaceCreateDeviceRGB(),
                                  bitmapInfo: CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue)
        else { return }
        Overlay.draw(items, into: ctx, size: CGSize(width: width, height: height))
    }

    /// ~/Movies/CUT/CUT_yyyyMMdd_HHmmss.mp4
    static func outputURL() throws -> URL {
        try defaultFolder().appendingPathComponent(defaultName())
    }

    /// ~/Movies/CUT, made if it isn't there.
    static func defaultFolder() throws -> URL {
        let movies = try FileManager.default.url(for: .moviesDirectory, in: .userDomainMask, appropriateFor: nil, create: true)
        let dir = movies.appendingPathComponent("CUT", isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    /// CUT_yyyyMMdd_HHmmss.mp4
    static func defaultName() -> String {
        let f = DateFormatter()
        f.dateFormat = "yyyyMMdd_HHmmss"
        f.locale = Locale(identifier: "en_US_POSIX")
        return "CUT_\(f.string(from: Date())).mp4"
    }
}
