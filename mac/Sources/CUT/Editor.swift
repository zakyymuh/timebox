import AVFoundation
import AppKit
import Observation
import CutCore

enum Listening: Equatable {
    case idle
    case busy(String)
    case failed(String)
}

/// Everything the window shows, and every edit. `edit` is the truth; the player plays a recipe
/// rebuilt from it when the clips change (or just restyled when only framing or volume did).
@MainActor @Observable
final class Editor {
    /// The preview renders smaller than the export; it's only looked at, never saved.
    static let previewSize = CGSize(width: 720, height: 1280)

    // MARK: State

    private(set) var edit = EditState()
    var clips: [Clip] { edit.clips }

    /// The open draft; nil shows Home.
    private(set) var draftId: String?
    var draftName = "" {
        didSet { if draftName != oldValue { scheduleSave() } }
    }
    private(set) var drafts: [Draft] = []
    private(set) var templates: [Template] = []

    var selected: Int?
    private(set) var selectedText: Int64?
    var captionsOpen = false
    var selectedCaption: Int64?
    /// Snap guides while a text is dragged on the preview.
    var guides: (vertical: Bool, horizontal: Bool) = (false, false)

    private(set) var positionMs: Int64 = 0
    private(set) var playing = false
    var pxPerSecond: CGFloat = 60
    private(set) var export: ExportState = .idle
    /// One thumbnail per second of each source, filled in as they're made.
    private(set) var frames: [URL: [CGImage?]] = [:]
    private(set) var loading = 0
    private(set) var listening: Listening = .idle
    var problem: String?
    var importing = false
    var timelineHovered = false
    var speechLocale: String = UserDefaults.standard.string(forKey: "speechLocale") ?? "en-US" {
        didSet { UserDefaults.standard.set(speechLocale, forKey: "speechLocale") }
    }

    private var history = History<EditState>()
    var canUndo: Bool { history.canUndo }

    @ObservationIgnored let player = AVPlayer()
    @ObservationIgnored private var sources: [URL: Source] = [:]
    @ObservationIgnored private var recipe: Recipe?
    @ObservationIgnored private var timeObserver: Any?
    @ObservationIgnored private var statusObserver: NSKeyValueObservation?
    @ObservationIgnored private var endObserver: NSObjectProtocol?
    @ObservationIgnored private var exporter: Exporter?
    @ObservationIgnored private var seeking = false
    @ObservationIgnored private var pendingSeek: Int64?
    @ObservationIgnored private var trimFrom: Int64?
    /// The edit as a trim drag began: captions are re-placed from it, so dragging a handle back
    /// brings back the words it passed over.
    @ObservationIgnored private var trimBase: EditState?
    @ObservationIgnored private var saveTask: Task<Void, Never>?
    @ObservationIgnored private var draftCreated = Date()
    @ObservationIgnored private var draftExported = false
    /// Opened from a template: fit its texts once the first clips are in.
    @ObservationIgnored private var fitTemplate = false
    @ObservationIgnored private var heard: [String: [RawWord]] = [:]
    @ObservationIgnored private var listenJob: Speech.Job?
    @ObservationIgnored private var listenTask: Task<Void, Never>?
    @ObservationIgnored var thumbs: [String: CGImage] = [:]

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
        refreshLists()
    }

    // MARK: Changing the edit

    private enum Refresh { case none, picture, sound, all }

    /// Every edit goes through here: one undo step per change, or per run of changes with the
    /// same `key` until `endEditSession`.
    private func change(_ key: String? = nil, refresh: Refresh = .none, _ body: (inout EditState) -> Void) {
        let before = edit
        var next = edit
        body(&next)
        guard next != before else { return }
        history.changed(before, next, key: key)
        edit = next
        apply(refresh)
        scheduleSave()
    }

    /// A drag ended, a field was left: the next change is a new undo step.
    func endEditSession() { history.endSession() }

    func undo() {
        guard let previous = history.undo() else { return }
        let clipsChanged = previous.clips != edit.clips
        edit = previous
        if let s = selectedText, !edit.texts.contains(where: { $0.id == s }) { selectedText = nil }
        if let c = selectedCaption, !edit.captions.contains(where: { $0.id == c }) { selectedCaption = nil }
        if clipsChanged { rebuild(keepAt: positionMs) }
        scheduleSave()
    }

    private func apply(_ refresh: Refresh) {
        switch refresh {
        case .none: break
        case .picture: restylePicture()
        case .sound: restyleSound()
        case .all: rebuild(keepAt: positionMs)
        }
    }

    // MARK: Clips

    func add(_ urls: [URL]) {
        guard !urls.isEmpty else { return }
        if draftId == nil { startDraft() }
        loading += urls.count
        Task {
            var added: [Clip] = []
            var id = edit.nextId
            for url in urls {
                do {
                    let source = try await source(url)
                    let duration = try await source.asset.load(.duration)
                    let lengthMs = Int64(duration.seconds * 1000)
                    guard lengthMs >= Timeline.minClipMs else { throw CutError("it's too short") }
                    let shown = source.display
                    added.append(Clip(id: id, url: url, sourceMs: lengthMs, frameRate: source.frameRate,
                                      width: Int(shown.width), height: Int(shown.height)))
                    id += 1
                    makeFrames(url, source, lengthMs: lengthMs)
                } catch {
                    problem = "Couldn't add \(url.lastPathComponent): \(error.localizedDescription)"
                }
                loading -= 1
            }
            guard !added.isEmpty else { return }
            let first = clips.isEmpty
            if first {
                // The first clips of a draft aren't an undo step.
                edit.clips = added
                if fitTemplate {
                    edit.texts = Texts.fit(edit.texts, totalMs: totalMs)
                    fitTemplate = false
                }
                scheduleSave()
            } else {
                change { $0.clips += added }
            }
            rebuild(keepAt: first ? 0 : positionMs)
        }
    }

    private func source(_ url: URL) async throws -> Source {
        if let known = sources[url] { return known }
        let s = try await Source.load(url)
        sources[url] = s
        return s
    }

    func select(_ index: Int?) {
        selected = index.flatMap { clips.indices.contains($0) ? $0 : nil }
        if selected != nil {
            selectText(nil)
            captionsOpen = false
        }
        endEditSession()
    }

    /// The clip edits act on: the selected one, else the one under the playhead.
    private var target: Int? {
        if let selected, clips.indices.contains(selected) { return selected }
        return Timeline.locate(clips, positionMs)?.index
    }

    /// New clips for `e`: captions move with the footage they belong to (from `base`'s clips);
    /// texts stay where they are on the timeline, cut at the new end.
    private static func reclip(_ e: inout EditState, _ clips: [Clip], base: EditState) {
        e.clips = clips
        e.captions = Captions.follow(base.captions, from: base.clips, to: clips)
        e.texts = Texts.fit(e.texts, totalMs: Timeline.totalMs(clips))
    }

    /// Clip edits can make the video shorter: texts and captions past the end go.
    private static func fitted(_ e: inout EditState) {
        let total = Timeline.totalMs(e.clips)
        e.texts = Texts.fit(e.texts, totalMs: total)
        e.captions = Captions.fit(e.captions, totalMs: total)
    }

    func split() {
        if let id = selectedText {
            splitText(id)
            return
        }
        guard let spot = Timeline.locate(clips, positionMs) else { return }
        let next = Timeline.split(clips, atMs: positionMs, newId: edit.nextId)
        guard next.count > clips.count else { return }
        pause()
        change(refresh: .all) { e in Self.reclip(&e, next, base: e) }
        selected = spot.index + 1
    }

    func delete() {
        if let id = selectedText {
            deleteText(id)
            return
        }
        guard let index = target else { return }
        pause()
        let at = Timeline.startOf(clips, index)
        selected = nil
        change { e in Self.reclip(&e, Timeline.remove(e.clips, index), base: e) }
        rebuild(keepAt: min(positionMs, at))
    }

    func move(from: Int, to: Int) {
        guard from != to else { return }
        change { e in Self.reclip(&e, Timeline.move(e.clips, from: from, to: to), base: e) }
        selected = to
        rebuild(keepAt: Timeline.startOf(clips, to))
    }

    /// While a trim handle is dragged: the clip list changes at once, but the player keeps the
    /// old recipe and just shows the frame at the handle, so dragging stays smooth.
    func beginTrim(_ index: Int) {
        guard clips.indices.contains(index) else { return }
        pause()
        trimFrom = clips[index].startMs
        trimBase = edit
    }

    func trim(_ index: Int, startMs: Int64, endMs: Int64, left: Bool) {
        guard let from = trimFrom, let base = trimBase, clips.indices.contains(index) else { return }
        change("trim-\(clips[index].id)") { e in
            e.clips = Timeline.trim(e.clips, index, startMs: startMs, endMs: endMs)
            e.captions = Captions.follow(base.captions, from: base.clips, to: e.clips)
        }
        let clip = clips[index]
        let edge = left ? clip.startMs : clip.endMs - frameMs
        seekPlayer(Timeline.startOf(clips, index) + edge - from)
    }

    func endTrim(_ index: Int, left: Bool) {
        trimFrom = nil
        trimBase = nil
        endEditSession()
        guard clips.indices.contains(index) else { return }
        edit.texts = Texts.fit(edit.texts, totalMs: totalMs)
        let start = Timeline.startOf(clips, index)
        rebuild(keepAt: left ? start : start + clips[index].lengthMs - frameMs)
    }

    // MARK: Framing and sound

    var selectedClip: Clip? { selected.flatMap { clips.indices.contains($0) ? clips[$0] : nil } }

    func setFraming(_ framing: Framing, key: String? = nil) {
        guard let i = selected else { return }
        showSelectedClip()
        change(key.map { "\($0)-\(clips[i].id)" }, refresh: .picture) { $0.clips[i].framing = framing }
    }

    func rotate() {
        guard let clip = selectedClip else { return }
        var f = clip.framing
        f.quarterTurns = (f.quarterTurns + 1) % 4
        f.panX = 0
        f.panY = 0
        setFraming(f)
    }

    func resetFraming() { setFraming(Framing()) }

    /// Moves the picture by a drag of (`dx`, `dy`) points on a preview `stage` points wide.
    func pan(dx: CGFloat, dy: CGFloat, stage: CGSize) {
        guard let clip = selectedClip, stage.width > 0 else { return }
        let win = Frame.window(clip.width, clip.height, clip.framing)
        // Dragging the picture right moves the window left; y flips to the window's y-up.
        let f = Frame.panBy(clip.width, clip.height, clip.framing,
                            outX: -dx * win.boxW / stage.width, outY: dy * win.boxH / stage.height)
        setFraming(f, key: "pan")
    }

    func zoomPicture(by factor: CGFloat) {
        guard let clip = selectedClip else { return }
        var f = clip.framing
        f.zoom = min(max(f.zoom * factor, 1), Frame.maxZoom)
        setFraming(f, key: "zoom")
    }

    func setVolume(_ volume: Float) {
        guard let i = selected else { return }
        change("volume-\(clips[i].id)", refresh: .sound) {
            $0.clips[i].volume = min(max(volume, 0), 2)
            $0.clips[i].muted = false
        }
    }

    func toggleMute() {
        guard let i = selected else { return }
        change(refresh: .sound) { $0.clips[i].muted.toggle() }
    }

    /// Crop changes are made on the frame you're looking at.
    private func showSelectedClip() {
        guard let i = selected, Timeline.locate(clips, positionMs)?.index != i else { return }
        pause()
        seek(Timeline.startOf(clips, i))
    }

    // MARK: Text

    var texts: [TextBox] { edit.texts }
    var selectedBox: TextBox? { selectedText.flatMap { id in edit.texts.first { $0.id == id } } }

    func addText() {
        guard !clips.isEmpty else { return }
        pause()
        let id = edit.nextId
        change("text-\(id)") { $0.texts = Texts.add($0.texts, id: id, atMs: positionMs, totalMs: totalMs) }
        guard edit.texts.contains(where: { $0.id == id }) else { return }
        selected = nil
        captionsOpen = false
        selectedText = id
    }

    /// Selects a text box (nil: none). A box left empty is dropped, along with its undo step.
    func selectText(_ id: Int64?) {
        if let old = selectedText, old != id, let box = edit.texts.first(where: { $0.id == old }),
           box.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            edit.texts = Texts.remove(edit.texts, id: old)
            history.forgetIfBack(to: edit)
            scheduleSave()
        }
        selectedText = id
        if id != nil {
            selected = nil
            captionsOpen = false
        }
        endEditSession()
    }

    func updateText(_ id: Int64, key: String? = nil, _ body: (inout TextBox) -> Void) {
        change(key.map { "\($0)-\(id)" }) { $0.texts = Texts.update($0.texts, id: id, body) }
    }

    func typeText(_ id: Int64, _ text: String) {
        change("text-\(id)") { $0.texts = Texts.update($0.texts, id: id) { $0.text = text } }
    }

    func moveTextOnTimeline(_ id: Int64, startMs: Int64) {
        change("tmove-\(id)") { $0.texts = Texts.moveTo($0.texts, id: id, startMs: startMs, totalMs: totalMs) }
    }

    func trimText(_ id: Int64, startMs: Int64, endMs: Int64) {
        change("ttrim-\(id)") { $0.texts = Texts.trim($0.texts, id: id, startMs: startMs, endMs: endMs, totalMs: totalMs) }
    }

    func duplicateText(_ id: Int64) {
        let newId = edit.nextId
        change { $0.texts = Texts.copy($0.texts, id: id, newId: newId, totalMs: totalMs) }
        selectedText = newId
    }

    func splitText(_ id: Int64) {
        let newId = edit.nextId
        change { $0.texts = Texts.split($0.texts, id: id, atMs: positionMs, newId: newId) }
    }

    func deleteText(_ id: Int64) {
        change { $0.texts = Texts.remove($0.texts, id: id) }
        if selectedText == id { selectedText = nil }
    }

    // MARK: Captions

    var captions: [Caption] { edit.captions }
    var captionStyle: CaptionStyle { edit.captionStyle }

    func openCaptions() {
        guard !clips.isEmpty else { return }
        selectText(nil)
        selected = nil
        captionsOpen = true
    }

    /// Listens to every clip and writes the caption lines (replacing any there were).
    func listen() {
        guard !clips.isEmpty, listenTask == nil else { return }
        pause()
        openCaptions()
        listening = .busy("Getting ready…")
        let locale = speechLocale
        listenTask = Task {
            defer { listenTask = nil }
            guard await Speech.authorize() else {
                listening = .failed("CUT isn't allowed to use speech recognition. Turn it on in System Settings › Privacy & Security › Speech Recognition.")
                return
            }
            do {
                var words: [Word] = []
                let urls = Array(Set(clips.map(\.url)))
                for (n, url) in urls.enumerated() where heard["\(locale)|\(url.path)"] == nil {
                    listening = .busy(urls.count > 1 ? "Listening to clip \(n + 1) of \(urls.count)…" : "Listening…")
                    let job = Speech.Job()
                    listenJob = job
                    heard["\(locale)|\(url.path)"] = try await Speech.words(url, locale: locale, job: job)
                }
                for (i, clip) in clips.enumerated() {
                    let raw = (heard["\(locale)|\(clip.url.path)"] ?? []).compactMap { r -> RawWord? in
                        let start = Double(clip.startMs) / 1000
                        guard r.start >= start, r.start < Double(clip.endMs) / 1000 else { return nil }
                        return RawWord(r.text, r.start - start, r.end - start)
                    }
                    words += Captions.place(raw, offsetMs: Timeline.startOf(clips, i), lengthMs: clip.lengthMs)
                }
                let lines = Captions.chunk(words, perLine: captionStyle.perLine, firstId: edit.nextId)
                change { $0.captions = lines }
                listening = lines.isEmpty ? .failed("No speech was heard in these clips.") : .idle
            } catch is CancellationError {
                listening = .idle
            } catch {
                listening = .failed(error.localizedDescription)
            }
            listenJob = nil
        }
    }

    func cancelListening() {
        listenJob?.cancel()
        listenTask?.cancel()
        listenTask = nil
        listening = .idle
    }

    func dismissListening() { listening = .idle }

    func retypeCaption(_ id: Int64, _ text: String) {
        change("retype-\(id)") { $0.captions = Captions.retype($0.captions, id: id, text: text) }
    }

    /// Splits line `id` at the word being said at the playhead (or in the middle).
    func splitCaption(_ id: Int64) {
        guard let c = captions.first(where: { $0.id == id }), c.words.count > 1 else { return }
        let spoken = c.spoken(at: positionMs)
        let at = spoken > 0 ? spoken : c.words.count / 2
        let newId = edit.nextId
        change { $0.captions = Captions.split($0.captions, id: id, at: at, newId: newId) }
    }

    func mergeCaptionUp(_ id: Int64) {
        change { $0.captions = Captions.mergeUp($0.captions, id: id) }
    }

    func trimCaption(_ id: Int64, startMs: Int64, endMs: Int64) {
        change("ctrim-\(id)") { $0.captions = Captions.trim($0.captions, id: id, startMs: startMs, endMs: endMs, totalMs: totalMs) }
    }

    func deleteCaption(_ id: Int64) {
        change { $0.captions = Captions.remove($0.captions, id: id) }
        if selectedCaption == id { selectedCaption = nil }
    }

    func deleteCaptions() {
        change { $0.captions = [] }
        selectedCaption = nil
    }

    func setCaptionStyle(_ style: CaptionStyle, key: String? = nil) {
        let firstId = edit.nextId
        change(key) { e in
            if style.perLine != e.captionStyle.perLine {
                e.captions = Captions.rechunk(e.captions, perLine: style.perLine, firstId: firstId)
            }
            e.captionStyle = style
        }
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
            recipe = nil
            player.replaceCurrentItem(with: nil)
            positionMs = 0
            return
        }
        do {
            let r = try Recipe.make(clips, sources: sources, size: Self.previewSize, fps: ExportSpec.frameRate(clips))
            recipe = r
            let item = AVPlayerItem(asset: r.composition)
            item.videoComposition = r.video
            item.audioMix = r.audio
            player.replaceCurrentItem(with: item)
            seek(keepAt)
        } catch {
            problem = error.localizedDescription
        }
    }

    /// Only the framing changed: new transforms on the same item, then show the frame again.
    private func restylePicture() {
        guard let r = recipe, let item = player.currentItem,
              let track = r.composition.tracks(withMediaType: .video).first else { return }
        item.videoComposition = Recipe.videoComposition(
            clips, sources: sources, track: track.trackID, duration: r.composition.duration,
            size: Self.previewSize, fps: ExportSpec.frameRate(clips))
        if !playing { seekPlayer(positionMs) }
    }

    private func restyleSound() {
        guard let r = recipe, let item = player.currentItem else { return }
        let tracks = r.composition.tracks(withMediaType: .audio)
        guard tracks.count == 2 else { return }
        item.audioMix = Recipe.audioMix(clips, main: tracks[0], boost: tracks[1])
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

    /// A small picture of a draft's first clip, for Home.
    func thumbnail(_ draft: Draft) async -> CGImage? {
        guard let clip = draft.edit.clips.first else { return nil }
        let key = "\(draft.id)|\(clip.url.path)|\(clip.startMs)"
        if let hit = thumbs[key] { return hit }
        guard FileManager.default.fileExists(atPath: clip.url.path) else { return nil }
        let generator = AVAssetImageGenerator(asset: AVURLAsset(url: clip.url))
        generator.appliesPreferredTrackTransform = true
        generator.maximumSize = CGSize(width: 360, height: 360)
        let image = try? await generator.image(at: CMTime(value: clip.startMs + 100, timescale: 1000)).image
        if let image { thumbs[key] = image }
        return image
    }

    // MARK: Export

    func startExport() {
        guard canExport else { return }
        pause()
        selectText(nil)
        let exporter = Exporter()
        self.exporter = exporter
        export = .running(0)
        exporter.start(edit, sources: sources) { [weak self] state in
            MainActor.assumeIsolated {
                guard let self else { return }
                self.export = state
                if case .done = state {
                    self.draftExported = true
                    self.save()
                }
            }
        }
    }

    func cancelExport() { exporter?.cancel() }

    /// Headless demo snapshots: swap in a whole edit.
    func replaceForDemo(_ e: EditState) {
        edit = e
        rebuild(keepAt: positionMs)
    }

    func closeExport() {
        if case .running = export { return }
        export = .idle
        exporter = nil
    }

    // MARK: Drafts and templates

    private func refreshLists() {
        drafts = Store.drafts()
        templates = Store.templates()
    }

    private func reset() {
        cancelListening()
        pause()
        saveTask?.cancel()
        edit = EditState()
        history.clear()
        selected = nil
        selectedText = nil
        selectedCaption = nil
        captionsOpen = false
        positionMs = 0
        recipe = nil
        player.replaceCurrentItem(with: nil)
        fitTemplate = false
        draftExported = false
    }

    /// A fresh draft named after now; saved once it has clips.
    private func startDraft() {
        reset()
        draftId = UUID().uuidString
        draftCreated = Date()
        draftName = Self.stamp("d MMM, HH:mm")
    }

    func newDraft(with urls: [URL]) {
        startDraft()
        add(urls)
    }

    func newFromTemplate(_ t: Template) {
        startDraft()
        draftName = t.name + " · " + Self.stamp("d MMM")
        edit.texts = t.texts
        edit.captionStyle = t.captionStyle
        fitTemplate = true
        importing = true
    }

    func open(_ draft: Draft) {
        reset()
        draftId = draft.id
        draftName = draft.name
        draftCreated = draft.createdAt
        draftExported = draft.exported
        edit = draft.edit
        let urls = Array(Set(draft.edit.clips.map(\.url)))
        loading += 1
        Task {
            var missing: [String] = []
            for url in urls {
                do {
                    let s = try await source(url)
                    let clip = draft.edit.clips.first { $0.url == url }
                    makeFrames(url, s, lengthMs: clip?.sourceMs ?? 0)
                } catch {
                    missing.append(url.lastPathComponent)
                }
            }
            loading -= 1
            if !missing.isEmpty {
                edit.clips.removeAll { sources[$0.url] == nil }
                Self.fitted(&edit)
                problem = "These files were moved or deleted, so their clips were left out: \(missing.joined(separator: ", "))"
            }
            rebuild(keepAt: 0)
        }
    }

    /// Back to Home (the draft is already saved).
    func close() {
        selectText(nil)
        save()
        reset()
        draftId = nil
        refreshLists()
    }

    func rename(_ draft: Draft, _ name: String) {
        var d = draft
        d.name = name.trimmingCharacters(in: .whitespaces).isEmpty ? draft.name : name
        Store.save(d)
        refreshLists()
    }

    func delete(_ draft: Draft) {
        Store.delete(draft)
        refreshLists()
    }

    func saveTemplate(from draft: Draft, name: String) {
        Store.save(Template(id: UUID().uuidString, name: name.isEmpty ? draft.name : name, createdAt: Date(),
                            texts: draft.edit.texts, captionStyle: draft.edit.captionStyle))
        refreshLists()
    }

    func rename(_ template: Template, _ name: String) {
        var t = template
        t.name = name.trimmingCharacters(in: .whitespaces).isEmpty ? template.name : name
        Store.save(t)
        refreshLists()
    }

    func delete(_ template: Template) {
        Store.delete(template)
        refreshLists()
    }

    private func scheduleSave() {
        saveTask?.cancel()
        saveTask = Task {
            try? await Task.sleep(for: .milliseconds(400))
            guard !Task.isCancelled else { return }
            save()
        }
    }

    /// Off for `--snapshot` runs, so checks never leave drafts behind.
    @ObservationIgnored var persist = true

    func save() {
        guard persist, let draftId, !clips.isEmpty else { return }
        Store.save(Draft(id: draftId, name: draftName, createdAt: draftCreated, updatedAt: Date(),
                         exported: draftExported, edit: edit))
    }

    private static func stamp(_ format: String) -> String {
        let f = DateFormatter()
        f.dateFormat = format
        return f.string(from: Date())
    }
}
