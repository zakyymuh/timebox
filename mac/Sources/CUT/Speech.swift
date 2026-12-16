import AVFoundation
import Speech
import CutCore

/// Words from a video's sound, with Apple's speech recogniser, on the Mac when the language
/// allows it (no upload).
enum Speech {
    static var locales: [Locale] {
        SFSpeechRecognizer.supportedLocales().sorted {
            name($0).localizedCaseInsensitiveCompare(name($1)) == .orderedAscending
        }
    }

    static func name(_ locale: Locale) -> String {
        Locale.current.localizedString(forIdentifier: locale.identifier) ?? locale.identifier
    }

    static func onDevice(_ identifier: String) -> Bool {
        SFSpeechRecognizer(locale: Locale(identifier: identifier))?.supportsOnDeviceRecognition ?? false
    }

    static func authorize() async -> Bool {
        if SFSpeechRecognizer.authorizationStatus() == .authorized { return true }
        return await withCheckedContinuation { done in
            SFSpeechRecognizer.requestAuthorization { done.resume(returning: $0 == .authorized) }
        }
    }

    /// Every word in `url`'s sound, in seconds from the start of the file.
    static func words(_ url: URL, locale identifier: String, job: Job) async throws -> [RawWord] {
        guard let recognizer = SFSpeechRecognizer(locale: Locale(identifier: identifier)), recognizer.isAvailable else {
            throw CutError("Speech recognition for \(identifier) isn't available")
        }
        let audio = try await soundOnly(url)
        defer { try? FileManager.default.removeItem(at: audio) }
        let request = SFSpeechURLRecognitionRequest(url: audio)
        request.shouldReportPartialResults = false
        request.addsPunctuation = true
        if recognizer.supportsOnDeviceRecognition { request.requiresOnDeviceRecognition = true }
        return try await withCheckedThrowingContinuation { done in
            let listener = Listener(done)
            job.task = recognizer.recognitionTask(with: request, delegate: listener)
            job.listener = listener
        }
    }

    /// The recogniser reads audio files: copy out the sound first.
    private static func soundOnly(_ url: URL) async throws -> URL {
        let asset = AVURLAsset(url: url)
        guard let export = AVAssetExportSession(asset: asset, presetName: AVAssetExportPresetAppleM4A) else {
            throw CutError("Couldn't read the sound of \(url.lastPathComponent)")
        }
        let out = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + ".m4a")
        export.outputURL = out
        export.outputFileType = .m4a
        await export.export()
        guard export.status == .completed else {
            throw export.error ?? CutError("Couldn't read the sound of \(url.lastPathComponent)")
        }
        return out
    }

    /// One recognition run, so it can be cancelled.
    final class Job: @unchecked Sendable {
        var task: SFSpeechRecognitionTask?
        var listener: Listener?
        func cancel() { task?.cancel() }
    }

    /// Long files come back as several final results; collect them all until the task ends.
    final class Listener: NSObject, SFSpeechRecognitionTaskDelegate, @unchecked Sendable {
        private var done: CheckedContinuation<[RawWord], Error>?
        private var words: [RawWord] = []

        init(_ done: CheckedContinuation<[RawWord], Error>) { self.done = done }

        func speechRecognitionTask(_ task: SFSpeechRecognitionTask, didFinishRecognition result: SFSpeechRecognitionResult) {
            for s in result.bestTranscription.segments {
                words.append(RawWord(s.substring, s.timestamp, s.timestamp + s.duration))
            }
        }

        func speechRecognitionTask(_ task: SFSpeechRecognitionTask, didFinishSuccessfully successfully: Bool) {
            guard let done else { return }
            self.done = nil
            if successfully || !words.isEmpty {
                done.resume(returning: words.sorted { $0.start < $1.start })
            } else if let error = task.error as NSError?, error.code == 1110 || error.code == 301 {
                // 1110: no speech found. 301: cancelled.
                error.code == 301 ? done.resume(throwing: CancellationError()) : done.resume(returning: [])
            } else {
                done.resume(throwing: task.error ?? CutError("Listening failed"))
            }
        }
    }
}
