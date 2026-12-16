import AVFoundation
import AppKit
import Observation
import CutCore

/// Everything the editor window shows, and every edit. The clip list is the truth; the player
/// plays a recipe rebuilt from it after each edit.
@MainActor @Observable
final class Editor {
    /// The preview renders smaller than the export; it's only looked at, never saved.
    static let previewSize = CGSize(width: 720, height: 1280)

    private(set) var clips: [Clip] = []
    var selected: Int?
    private(set) var positionMs: Int64 = 0
    private(set) var playing = false
    /// Timeline zoom.
    var pxPerSecond: CGFloat = 60
    private(set) var export: ExportState = .idle
    /// One thumbnail per second of each source, filled in as they're made.
    private(set) var frames: [URL: [CGImage?]] = [:]
    private(set) var loading = 0
    var problem: String?
    var importing = false
    var timelineHovered = false

    @ObservationIgnored let player = AVPlayer()
    @ObservationIgnored private var sources: [URL: Source] = [:]
    @ObservationIgnored private var nextId: Int64 = 1
    @ObservationIgnored private var timeObserver: Any?
    @ObservationIgnored private var statusObserver: NSKeyValueObservation?
    @ObservationIgnored private var endObserver: NSObjectProtocol?
    @ObservationIgnored private var exporter: Exporter?
    @ObservationIgnored private var seeking = false
    @ObservationIgnored private var pendingSeek: Int64?
    @ObservationIgnored private var trimFrom: (start: Int64, end: Int64)?

    var totalMs: Int64 { Timeline.totalMs(clips) }
    var frameMs: Int64 { Int64(1000 / ExportSpec.frameRate(clips)) }
    var canExport: Bool {
        if case .running = export { return false }
        return !clips.isEmpty
    }

    init() {
        player.actionAtItemEnd = .pause
        timeObserver = player.addPeriodicTimeObserver(
            forInterval: CMTime(value: 1, timescale: 60), queue: .main
        ) { [weak self] time in
            MainActor.assumeIsolated {
                guard let self, self.playing, !self.seeking, time.isNumeric else { return }
                self.positionMs = Int64(time.seconds * 1000)
            }
        }
        statusObserver = player.observe(\.timeControlStatus) { [weak self] p, _ in
            let on = p.timeControlStatus != .paused
            Task { @MainActor in self?.playing = on }
        }
        endObserver = NotificationCenter.default.addObserver(
            forName: AVPlayerItem.didPlayToEndTimeNotification, object: nil, queue: .main
        ) { [weak self] note in
            let item = note.object as? AVPlayerItem
            MainActor.assumeIsolated {
                guard let self, item != nil, item === self.player.currentItem else { return }
                self.seek(0)
            }
        }
    }

    // MARK: Clips

    func add(_ urls: [URL]) {
        guard !urls.isEmpty else { return }
        loading += urls.count
        Task {
            for url in urls {
                do {
                    let source: Source
                    if let known = sources[url] {
                        source = known
                    } else {
                        source = try await Source.load(url)
                        sources[url] = source
                    }
                    let duration = try await source.asset.load(.duration)
                    let lengthMs = Int64(duration.seconds * 1000)
                    guard lengthMs >= Timeline.minClipMs else {
                        throw CutError("\(url.lastPathComponent) is too short")
                    }
                    let shown = source.display
                    clips.append(Clip(id: nextId, url: url, sourceMs: lengthMs, frameRate: source.frameRate,
                                      width: Int(shown.width), height: Int(shown.height)))
                    nextId += 1
                    makeFrames(url, source, lengthMs: lengthMs)
                } catch {
                    problem = "Couldn't add \(url.lastPathComponent): \(error.localizedDescription)"
                }
                loading -= 1
            }
            rebuild(keepAt: positionMs)
        }
    }

    func select(_ index: Int?) {
        selected = index.flatMap { clips.indices.contains($0) ? $0 : nil }
    }

    /// The clip edits act on: the selected one, else the one under the playhead.
    private var target: Int? {
        if let selected, clips.indices.contains(selected) { return selected }
        return Timeline.locate(clips, positionMs)?.index
    }

    func split() {
        guard let spot = Timeline.locate(clips, positionMs) else { return }
        let next = Timeline.split(clips, atMs: positionMs, newId: nextId)
        guard next.count > clips.count else { return }
        pause()
        nextId += 1
        clips = next
        selected = spot.index + 1
        rebuild(keepAt: positionMs)
    }

    func delete() {
        guard let index = target else { return }
        pause()
        let at = Timeline.startOf(clips, index)
        clips = Timeline.remove(clips, index)
        selected = nil
        rebuild(keepAt: min(positionMs, at))
    }

    func move(from: Int, to: Int) {
        guard from != to else { return }
        clips = Timeline.move(clips, from: from, to: to)
        selected = to
        rebuild(keepAt: Timeline.startOf(clips, to))
    }

    /// While a trim handle is dragged: the clip list changes at once, but the player keeps the
    /// old recipe and just shows the frame at the handle, so dragging stays smooth.
    func beginTrim(_ index: Int) {
        guard clips.indices.contains(index) else { return }
        pause()
        trimFrom = (clips[index].startMs, clips[index].endMs)
    }

    func trim(_ index: Int, startMs: Int64, endMs: Int64, left: Bool) {
        guard let from = trimFrom, clips.indices.contains(index) else { return }
        clips = Timeline.trim(clips, index, startMs: startMs, endMs: endMs)
        let clip = clips[index]
        let edge = left ? clip.startMs : clip.endMs - frameMs
        seekPlayer(Timeline.startOf(clips, index) + edge - from.start)
    }

    func endTrim(_ index: Int, left: Bool) {
        trimFrom = nil
        guard clips.indices.contains(index) else { return }
        let start = Timeline.startOf(clips, index)
        rebuild(keepAt: left ? start : start + clips[index].lengthMs - frameMs)
    }

    // MARK: Playback

    func togglePlay() {
        guard player.currentItem != nil else { return }
        if playing {
            pause()
        } else {
            if positionMs >= totalMs - frameMs { seek(0) }
            player.play()
        }
    }

    func pause() {
        player.pause()
        playing = false
    }

    /// Moves the playhead as the timeline is dragged or scrolled.
    func scrub(to ms: Int64) {
        if playing { pause() }
        seek(ms)
    }

    func step(_ frames: Int) {
        pause()
        seek(positionMs + Int64(frames) * frameMs)
    }

    func seek(_ ms: Int64) {
        let target = min(max(ms, 0), max(totalMs - 1, 0))
        positionMs = target
        seekPlayer(target)
    }

    /// Exact seeks, one at a time: while one runs, only the newest target waits, so fast scrubbing
    /// never queues up a backlog.
    private func seekPlayer(_ ms: Int64) {
        if seeking {
            pendingSeek = ms
            return
        }
        seeking = true
        player.seek(to: CMTime(value: max(ms, 0), timescale: 1000), toleranceBefore: .zero, toleranceAfter: .zero) {
            [weak self] _ in
            Task { @MainActor in
                guard let self else { return }
                self.seeking = false
                if let next = self.pendingSeek {
                    self.pendingSeek = nil
                    self.seekPlayer(next)
                }
            }
        }
    }

    func scrollWheel(_ e: NSEvent) {
        if e.modifierFlags.contains(.command) {
            let delta = e.scrollingDeltaY * (e.hasPreciseScrollingDeltas ? 1 : 8)
            zoom(by: exp(delta * 0.01))
            return
        }
        var dx = abs(e.scrollingDeltaX) > abs(e.scrollingDeltaY) ? e.scrollingDeltaX : e.scrollingDeltaY
        if !e.hasPreciseScrollingDeltas { dx *= 8 }
        guard dx != 0 else { return }
        scrub(to: positionMs - Int64(dx / pxPerSecond * 1000))
    }

    func zoom(by factor: CGFloat) {
        pxPerSecond = min(max(pxPerSecond * factor, 6), 600)
    }

    private func rebuild(keepAt: Int64) {
        if let selected, !clips.indices.contains(selected) { self.selected = nil }
        guard !clips.isEmpty else {
            pause()
            player.replaceCurrentItem(with: nil)
            positionMs = 0
            return
        }
        do {
            let (composition, video) = try Recipe.make(
                clips, sources: sources, size: Self.previewSize, fps: ExportSpec.frameRate(clips))
            let item = AVPlayerItem(asset: composition)
            item.videoComposition = video
            player.replaceCurrentItem(with: item)
            seek(keepAt)
        } catch {
            problem = error.localizedDescription
        }
    }

    // MARK: Thumbnails

    private func makeFrames(_ url: URL, _ source: Source, lengthMs: Int64) {
        guard frames[url] == nil else { return }
        let count = max(1, Int((lengthMs + 999) / 1000))
        frames[url] = Array(repeating: nil, count: count)
        let generator = AVAssetImageGenerator(asset: source.asset)
        generator.appliesPreferredTrackTransform = true
        generator.maximumSize = CGSize(width: 140, height: 140)
        generator.requestedTimeToleranceBefore = CMTime(value: 1, timescale: 4)
        generator.requestedTimeToleranceAfter = CMTime(value: 1, timescale: 4)
        let times = (0..<count).map { CMTime(value: Int64($0) * 1000 + 100, timescale: 1000) }
        Task {
            var list = [CGImage?](repeating: nil, count: count)
            var shown = 0
            for await result in generator.images(for: times) {
                let i = Int(result.requestedTime.seconds)
                if list.indices.contains(i), let image = try? result.image { list[i] = image }
                shown += 1
                if shown % 6 == 0 || shown == count { frames[url] = list }
            }
            frames[url] = list
        }
    }

    // MARK: Export

    func startExport() {
        guard canExport else { return }
        pause()
        let exporter = Exporter()
        self.exporter = exporter
        export = .running(0)
        exporter.start(clips, sources: sources) { [weak self] state in
            MainActor.assumeIsolated { self?.export = state }
        }
    }

    func cancelExport() { exporter?.cancel() }

    func closeExport() {
        if case .running = export { return }
        export = .idle
        exporter = nil
    }
}
