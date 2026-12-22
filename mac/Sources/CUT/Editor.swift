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
    private(set) var selectedOverlay: Int64?
    private(set) var selectedSound: Int64?
    /// The empty overlay row was clicked: Add clips puts videos there (on this line) as overlays.
    var overlayTarget: Int?
    /// Clips and overlays whose reversed copy is being made.
    var reversing: Set<Int64> = []
    /// What ⌘C or ⌘X took (it stays across drafts while the app is open).
    var clipboard: Clipboard?

    enum Clipboard {
        /// A clip, and its detached sound if it has one.
        case clip(Clip, Sound?)
        case overlay(OverlayClip, Sound?)
        case sound(Sound)
        case text(TextBox)
    }
    /// Snap guides while a text is dragged on the preview.
    var guides: (vertical: Bool, horizontal: Bool) = (false, false)
    /// While a text or box is dragged: the Reels/TikTok safe zone shows, with the lines it's
    /// stuck to (magnet) and the lines it pokes out past.
    var safeZone: (shown: Bool, stuck: Set<SafeZone.Edge>, outside: Set<SafeZone.Edge>) = (false, [], [])
    var importingAudio = false {
        didSet { if importingAudio { pickingAudio = true } }
    }
    /// What the open file picker is for (it outlives `importing`/`importingAudio` being reset).
    private(set) var pickingAudio = false

    private(set) var positionMs: Int64 = 0
    private(set) var playing = false
    /// Timeline zoom. Zooming keeps the playhead where it is on screen (or the middle when the
    /// playhead is out of view).
    var pxPerSecond: CGFloat = 60 {
        didSet {
            guard pxPerSecond != oldValue, oldValue > 0 else { return }
            let old = oldValue / 1000
            var anchorX = CGFloat(Double(positionMs) - viewStartMs) * old
            if anchorX < 0 || anchorX > timelineWidth { anchorX = timelineWidth / 2 }
            let anchorMs = viewStartMs + Double(anchorX / old)
            viewStartMs = clampView(anchorMs - Double(anchorX / (pxPerSecond / 1000)))
        }
    }
    /// The time at the timeline's left edge: the view scrolls on its own, and the playhead sits
    /// wherever its time falls in it.
    var viewStartMs: Double = 0
    /// How wide the timeline is drawn (set by the view).
    var timelineWidth: CGFloat = 800
    private(set) var export: ExportState = .idle
    /// One thumbnail per second of each source, filled in as they're made.
    private(set) var frames: [URL: [CGImage?]] = [:]
    private(set) var loading = 0
    private(set) var listening: Listening = .idle
    var problem: String?
    var importing = false {
        didSet { if importing { pickingAudio = false } }
    }
    var timelineHovered = false
    var speechLocale: String = UserDefaults.standard.string(forKey: "speechLocale") ?? "en-US" {
        didSet { UserDefaults.standard.set(speechLocale, forKey: "speechLocale") }
    }

    private var history = History<EditState>()
    var canUndo: Bool { history.canUndo }

    @ObservationIgnored let player = AVPlayer()
    @ObservationIgnored private var sources: [URL: Source] = [:]
    /// Audio files on the audio lanes (a clip's own sound comes from its `Source`).
    @ObservationIgnored private var soundFiles: [URL: (asset: AVURLAsset, track: AVAssetTrack)] = [:]
    private var soundTracks: [URL: AVAssetTrack] { soundFiles.mapValues(\.track) }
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
                self.followPlayback()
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
        next = next.settled(first: settleFirst)
        guard next != before else { return }
        history.changed(before, next, key: key)
        edit = next
        apply(refresh)
        scheduleSave()
    }

    /// The piece being dragged keeps its lane when it lands on another.
    @ObservationIgnored private var settleFirst: Int64?

    /// A drag ended, a field was left: the next change is a new undo step.
    func endEditSession() { history.endSession() }

    func undo() {
        guard let previous = history.undo() else { return }
        let picture = previous.clips != edit.clips || previous.overlays != edit.overlays || previous.sounds != edit.sounds
        edit = previous
        if let s = selectedText, !edit.texts.contains(where: { $0.id == s }) { selectedText = nil }
        if let c = selectedCaption, !edit.captions.contains(where: { $0.id == c }) { selectedCaption = nil }
        if let o = selectedOverlay, !edit.overlays.contains(where: { $0.id == o }) { selectedOverlay = nil }
        if let o = selectedSound, !edit.sounds.contains(where: { $0.id == o }) { selectedSound = nil }
        if picture {
            rebuild(keepAt: positionMs)
        } else if (previous.mainMuted, previous.mutedLines, previous.mutedLanes) != (edit.mainMuted, edit.mutedLines, edit.mutedLanes) {
            restyleSound()
        }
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
        // The empty row above the main clips was picked: they go in as overlays there.
        if let line = overlayTarget, !clips.isEmpty {
            addOverlays(urls, line: line)
            return
        }
        if draftId == nil { startDraft() }
        loading += urls.count
        Task {
            var added: [Clip] = []
            var id = edit.nextId
            for url in urls {
                do {
                    added.append(try await loadClip(url, id: id))
                    id += 1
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
                    // The template's texts and music are cut to the new video's length.
                    edit.texts = Texts.fit(edit.texts, totalMs: totalMs)
                    edit = edit.settled()
                    fitTemplate = false
                }
                scheduleSave()
            } else {
                change { $0.clips += added }
            }
            rebuild(keepAt: first ? 0 : positionMs)
        }
    }

    /// A whole video file as a clip (loading it and its filmstrip once).
    fileprivate func loadClip(_ url: URL, id: Int64) async throws -> Clip {
        let source = try await source(url)
        let duration = try await source.asset.load(.duration)
        let lengthMs = Int64(duration.seconds * 1000)
        guard lengthMs >= Timeline.minClipMs else { throw CutError("it's too short") }
        let shown = source.display
        makeFrames(url, source, lengthMs: lengthMs)
        return Clip(id: id, url: url, sourceMs: lengthMs, frameRate: source.frameRate,
                    width: Int(shown.width), height: Int(shown.height))
    }

    /// The reversed copy of `url`, made (in the background, once) if it isn't cached yet.
    fileprivate func loadReversed(_ url: URL) async throws {
        let key = sourceKey(url, reversed: true)
        if sources[key] != nil { return }
        sources[key] = try await Task.detached(priority: .userInitiated) { try await Reverser.load(url) }.value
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
            clearPieces()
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
        e = e.reclipped(clips, base: base)
    }

    /// Clip edits can make the video shorter: texts, captions, overlays and sounds past the end go.
    private static func fitted(_ e: inout EditState) {
        let total = Timeline.totalMs(e.clips)
        e.texts = Texts.fit(e.texts, totalMs: total)
        e.captions = Captions.fit(e.captions, totalMs: total)
        e = e.settled()
    }

    func split() {
        if let id = selectedText {
            splitText(id)
            return
        }
        if selectedOverlay != nil || selectedSound != nil { return }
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
        if let id = selectedOverlay {
            deleteOverlay(id)
            return
        }
        if let id = selectedSound {
            deleteSound(id)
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
            let trimmed = Timeline.trim(e.clips, index, startMs: startMs, endMs: endMs, right: !left)
            let texts = e.texts
            e = base.reclipped(trimmed, base: base)
            // Texts stay put while dragging; they're cut to the new end when the drag ends.
            e.texts = texts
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
        edit = edit.settled()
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

    /// Brightness, contrast and the rest for the selected clip; only the picture is redrawn.
    func setAdjust(_ adjust: Adjust, key: String? = nil) {
        guard let i = selected else { return }
        showSelectedClip()
        change(key.map { "adjust-\($0)-\(clips[i].id)" }, refresh: .picture) { $0.clips[i].adjust = adjust.clamped() }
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
        clearPieces()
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
            clearPieces()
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

    func trimText(_ id: Int64, startMs: Int64, endMs: Int64, right: Bool = false) {
        change("ttrim-\(id)") { $0.texts = Texts.trim($0.texts, id: id, startMs: startMs, endMs: endMs, totalMs: totalMs, right: right) }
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
        clearPieces()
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

    func trimCaption(_ id: Int64, startMs: Int64, endMs: Int64, right: Bool = false) {
        change("ctrim-\(id)") {
            $0.captions = Captions.trim($0.captions, id: id, startMs: startMs, endMs: endMs, totalMs: totalMs, right: right)
        }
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

    /// The style controls: the selected caption line's own look, or (none selected) every line's.
    /// Lines that look like all the others keep no look of their own.
    func setCaptionLook(_ look: CaptionStyle) {
        if let id = selectedCaption, edit.captions.contains(where: { $0.id == id }) {
            change { e in
                guard let i = e.captions.firstIndex(where: { $0.id == id }) else { return }
                e.captions[i].style = look.sameLook(e.captionStyle) ? nil : look
            }
        } else {
            change { e in
                let old = e.captionStyle
                var shared = old
                shared = shared.carrying(from: old, to: look)
                e.captionStyle = shared
                for i in e.captions.indices {
                    guard let own = e.captions[i].style else { continue }
                    let n = own.carrying(from: old, to: shared)
                    e.captions[i].style = n.sameLook(shared) ? nil : n
                }
            }
        }
    }

    /// Every line gets line `id`'s look.
    func applyCaptionLookToAll(_ id: Int64) {
        guard let c = edit.captions.first(where: { $0.id == id }) else { return }
        change { e in
            e.captionStyle = e.captionStyle.carrying(from: e.captionStyle, to: e.captionStyle.look(for: c))
            for i in e.captions.indices { e.captions[i].style = nil }
        }
    }

    /// All captions to (`x`, `y`), fractions of the frame (a drag on the preview).
    func moveCaptions(x: Double, y: Double) {
        change("cspot") { e in
            e.captionStyle.x = min(max(x, 0), 1)
            e.captionStyle.y = min(max(y, 0), 1)
            e.captionStyle.position = -1
        }
    }

    func presetCaptions(_ position: Int) { change { $0.captionStyle.preset(position) } }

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
        revealPlayhead()
        seekPlayer(target)
    }

    // MARK: Timeline view

    private var msPerPx: Double { 1000 / Double(pxPerSecond) }

    /// The view can scroll from the start (0:00 pinned at the left, never further right) to
    /// where the end sits mid-view.
    private func clampView(_ start: Double) -> Double {
        let half = Double(timelineWidth) / 2 * msPerPx
        return min(max(start, 0), max(Double(totalMs) - half, 0))
    }

    /// Scrolls the timeline by `ms` (positive shows later times); returns how far it went.
    @discardableResult
    func panView(byMs ms: Double) -> Double {
        let before = viewStartMs
        viewStartMs = clampView(viewStartMs + ms)
        return viewStartMs - before
    }

    /// The playhead landed out of view (a jump, an undo, the arrow keys): bring it in.
    private func revealPlayhead() {
        let x = (Double(positionMs) - viewStartMs) / msPerPx
        guard timelineWidth > 0, x < 0 || x > Double(timelineWidth) else { return }
        viewStartMs = clampView(Double(positionMs) - Double(timelineWidth) * 0.3 * msPerPx)
    }

    /// While playing, the view turns the page when the playhead reaches the right edge.
    private func followPlayback() {
        let x = (Double(positionMs) - viewStartMs) / msPerPx
        guard timelineWidth > 0, x > Double(timelineWidth) - 24 || x < 0 else { return }
        viewStartMs = clampView(Double(positionMs) - Double(timelineWidth) * 0.1 * msPerPx)
    }

    /// The start of a fresh view: time 0 at the left.
    private func homeView() { viewStartMs = 0 }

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
        // Pans the view; the playhead stays on its time.
        panView(byMs: -Double(dx) * msPerPx)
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
            let r = try Recipe.make(edit, sources: sources, sounds: soundTracks, size: Self.previewSize, fps: ExportSpec.frameRate(clips))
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
        guard let r = recipe, let item = player.currentItem else { return }
        // A box moved to a line the recipe doesn't have yet needs the whole thing remade.
        guard Lanes.count(edit.overlays) <= r.tracks.lines.count else { return rebuild(keepAt: positionMs) }
        item.videoComposition = Recipe.videoComposition(
            edit, sources: sources, tracks: r.tracks, duration: r.composition.duration,
            size: Self.previewSize, fps: ExportSpec.frameRate(clips))
        if !playing { seekPlayer(positionMs) }
    }

    private func restyleSound() {
        guard let r = recipe, let item = player.currentItem else { return }
        item.audioMix = Recipe.audioMix(edit, tracks: r.tracks)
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
        let turns = ((clip.framing.quarterTurns % 4) + 4) % 4
        let at = clip.freezeMs ?? (clip.startMs + 100)
        let key = "\(draft.id)|\(clip.url.path)|\(at)|\(turns)"
        if let hit = thumbs[key] { return hit }
        guard FileManager.default.fileExists(atPath: clip.url.path) else { return nil }
        let generator = AVAssetImageGenerator(asset: AVURLAsset(url: clip.url))
        generator.appliesPreferredTrackTransform = true
        generator.maximumSize = CGSize(width: 360, height: 360)
        guard let frame = try? await generator.image(at: CMTime(value: at, timescale: 1000)).image else { return nil }
        let image = Self.turned(frame, quarterTurns: turns) ?? frame
        thumbs[key] = image
        return image
    }

    /// `image` turned `quarterTurns` × 90° counterclockwise, as a clip's Rotate turns it.
    static func turned(_ image: CGImage, quarterTurns turns: Int) -> CGImage? {
        guard turns % 4 != 0 else { return image }
        let sideways = turns % 2 == 1
        let w = sideways ? image.height : image.width, h = sideways ? image.width : image.height
        guard let ctx = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: 0,
                                  space: CGColorSpaceCreateDeviceRGB(),
                                  bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return nil }
        // CG is y-up, so a positive angle is counterclockwise on screen too.
        ctx.translateBy(x: CGFloat(w) / 2, y: CGFloat(h) / 2)
        ctx.rotate(by: CGFloat(turns) * .pi / 2)
        ctx.draw(image, in: CGRect(x: -CGFloat(image.width) / 2, y: -CGFloat(image.height) / 2,
                                   width: CGFloat(image.width), height: CGFloat(image.height)))
        return ctx.makeImage()
    }

    // MARK: Export

    /// Asks where to save (starting in the last folder used, Movies › CUT at first), then exports.
    func startExport() {
        guard canExport else { return }
        pause()
        selectText(nil)
        let panel = NSSavePanel()
        panel.title = "Export video"
        panel.prompt = "Export"
        panel.allowedContentTypes = [.mpeg4Movie]
        panel.canCreateDirectories = true
        panel.nameFieldStringValue = Exporter.defaultName()
        if let last = UserDefaults.standard.url(forKey: "exportFolder"),
           FileManager.default.fileExists(atPath: last.path) {
            panel.directoryURL = last
        } else {
            panel.directoryURL = try? Exporter.defaultFolder()
        }
        let done = { [weak self] (response: NSApplication.ModalResponse) in
            guard response == .OK, let url = panel.url else { return }
            UserDefaults.standard.set(url.deletingLastPathComponent(), forKey: "exportFolder")
            self?.export(to: url)
        }
        if let window = NSApp.keyWindow {
            panel.beginSheetModal(for: window, completionHandler: done)
        } else {
            done(panel.runModal())
        }
    }

    private func export(to url: URL) {
        let exporter = Exporter()
        self.exporter = exporter
        export = .running(0)
        exporter.start(edit, sources: sources, sounds: soundTracks, to: url) { [weak self] state in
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
        clearPieces()
        captionsOpen = false
        positionMs = 0
        homeView()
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
        edit.look = t.look
        edit.sounds = t.music ?? []
        fitTemplate = true
        importing = true
        let music = Set(edit.sounds.map(\.url))
        Task {
            var missing: [String] = []
            for url in music {
                do { try await loadSound(url) } catch { missing.append(url.lastPathComponent) }
            }
            if !missing.isEmpty {
                edit.sounds.removeAll { soundFiles[$0.url] == nil }
                problem = "The template's music was moved or deleted, so it was left out: \(missing.joined(separator: ", "))"
            }
            if !clips.isEmpty { rebuild(keepAt: positionMs) }
        }
    }

    func open(_ draft: Draft) {
        reset()
        draftId = draft.id
        draftName = draft.name
        draftCreated = draft.createdAt
        draftExported = draft.exported
        edit = draft.edit
        let urls = Array(Set(draft.edit.clips.map(\.url) + draft.edit.overlays.map(\.url)))
        let music = Array(Set(draft.edit.sounds.filter(\.isMusic).map(\.url)))
        loading += 1
        Task {
            var missing: [String] = []
            for url in urls {
                do {
                    let s = try await source(url)
                    let length = draft.edit.clips.first { $0.url == url }?.sourceMs ?? draft.edit.overlays.first { $0.url == url }?.sourceMs
                    makeFrames(url, s, lengthMs: length ?? 0)
                } catch {
                    missing.append(url.lastPathComponent)
                }
            }
            for url in music {
                do { try await loadSound(url) } catch { missing.append(url.lastPathComponent) }
            }
            // Reversed pieces need their reversed copy (made again if the cache was cleared).
            let backwards = Set(draft.edit.clips.filter(\.reversed).map(\.url) + draft.edit.overlays.filter(\.reversed).map(\.url)
                + draft.edit.sounds.filter(\.reversed).map(\.url))
            for url in backwards where sources[url] != nil {
                do { try await loadReversed(url) } catch { missing.append(url.lastPathComponent + " (reversed)") }
            }
            loading -= 1
            if !missing.isEmpty {
                edit.clips.removeAll { sources[sourceKey($0.url, reversed: $0.reversed)] == nil }
                edit.overlays.removeAll { sources[sourceKey($0.url, reversed: $0.reversed)] == nil }
                edit.sounds.removeAll { sources[sourceKey($0.url, reversed: $0.reversed)] == nil && soundFiles[$0.url] == nil }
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
        // The first overlay's look becomes the template's box; added audio files come along.
        let look = draft.edit.overlays.min { $0.atMs < $1.atMs }?.look ?? draft.edit.look
        let music = draft.edit.sounds.filter(\.isMusic)
        Store.save(Template(id: UUID().uuidString, name: name.isEmpty ? draft.name : name, createdAt: Date(),
                            texts: draft.edit.texts, captionStyle: draft.edit.captionStyle,
                            look: look, music: music.isEmpty ? nil : music))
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

// MARK: - Audio lanes and overlays

extension Editor {
    var overlays: [OverlayClip] { edit.overlays }
    var sounds: [Sound] { edit.sounds }
    var selectedOverlayClip: OverlayClip? { selectedOverlay.flatMap { id in edit.overlays.first { $0.id == id } } }
    var selectedSoundPiece: Sound? { selectedSound.flatMap { id in edit.sounds.first { $0.id == id } } }

    fileprivate func clearPieces() {
        selectedOverlay = nil
        selectedSound = nil
    }

    func selectOverlay(_ id: Int64?) {
        if id != nil {
            selectText(nil)
            selected = nil
            captionsOpen = false
        }
        selectedSound = nil
        selectedOverlay = id
        endEditSession()
    }

    func selectSound(_ id: Int64?) {
        if id != nil {
            selectText(nil)
            selected = nil
            captionsOpen = false
        }
        selectedOverlay = nil
        selectedSound = id
        endEditSession()
    }

    /// The sound detached from clip or overlay `owner`, if it's still around.
    func detachedSound(of owner: Int64) -> Sound? { edit.sounds.first { $0.from == owner } }

    // MARK: Sound

    /// Moves the selected clip's (or overlay's) sound onto an audio lane, linked to it; the
    /// picture plays silent.
    func detachSound() {
        if let i = selected, clips.indices.contains(i) {
            let c = clips[i]
            guard !c.soundDetached, !c.isStill, sources[c.url]?.audio != nil else { return }
            pause()
            change(refresh: .all) { e in
                let at = Timeline.startOf(e.clips, i)
                e.clips[i].soundDetached = true
                e.sounds.append(Sound(id: e.nextId, url: c.url, sourceMs: c.sourceMs, startMs: c.startMs, endMs: c.endMs,
                                      atMs: at, lane: Lanes.free(e.sounds, atMs: at, untilMs: at + c.lengthMs),
                                      volume: c.muted ? 0 : c.volume, from: c.id, linked: true, reversed: c.reversed))
            }
        } else if let o = selectedOverlayClip {
            guard !o.soundDetached, o.freezeMs == nil, sources[o.url]?.audio != nil else { return }
            pause()
            change(refresh: .all) { e in
                guard let i = e.overlays.firstIndex(where: { $0.id == o.id }) else { return }
                e.overlays[i].soundDetached = true
                e.sounds.append(Sound(id: e.nextId, url: o.url, sourceMs: o.sourceMs, startMs: o.startMs, endMs: o.endMs,
                                      atMs: o.atMs, lane: Lanes.free(e.sounds, atMs: o.atMs, untilMs: o.untilMs),
                                      volume: o.muted ? 0 : o.volume, from: o.id, linked: true, reversed: o.reversed))
            }
        }
    }

    func canDetach(url: URL) -> Bool { sources[url]?.audio != nil }

    /// Whether sound `s` can go back into the clip or overlay it came from.
    func canReattach(_ s: Sound) -> Bool {
        guard let from = s.from else { return false }
        return clips.contains { $0.id == from } || overlays.contains { $0.id == from }
    }

    /// Puts a detached sound back into its clip (or overlay), which plays with sound again.
    func reattach(_ id: Int64) {
        guard let s = edit.sounds.first(where: { $0.id == id }), canReattach(s), let from = s.from else { return }
        restoreAudio(from, taking: s)
    }

    /// Whether clip or overlay `owner` has its sound detached (so Restore Audio applies).
    func isDetached(_ owner: Int64) -> Bool {
        clips.contains { $0.id == owner && $0.soundDetached } || overlays.contains { $0.id == owner && $0.soundDetached }
    }

    /// Clip or overlay `owner` plays its own sound again, even if the detached sound was deleted.
    /// Its sound on the audio lane (if still there) goes, its volume and mute coming back with it;
    /// copies made of that sound stay.
    func restoreAudio(_ owner: Int64, taking piece: Sound? = nil) {
        guard isDetached(owner) else { return }
        let s = piece ?? edit.sounds.first { $0.from == owner && $0.linked } ?? edit.sounds.first { $0.from == owner }
        pause()
        change(refresh: .all) { e in
            if let s { e.sounds.removeAll { $0.id == s.id } }
            if let i = e.clips.firstIndex(where: { $0.id == owner }) {
                e.clips[i].soundDetached = false
                if let s {
                    e.clips[i].volume = s.volume
                    e.clips[i].muted = s.muted
                }
            }
            if let i = e.overlays.firstIndex(where: { $0.id == owner }) {
                e.overlays[i].soundDetached = false
                if let s {
                    e.overlays[i].volume = s.volume
                    e.overlays[i].muted = s.muted
                }
            }
        }
        if let s, selectedSound == s.id { selectedSound = nil }
    }

    /// Restore Audio for the selected clip or overlay.
    func restoreSelectedAudio() {
        if let c = selectedClip { restoreAudio(c.id) } else if let o = selectedOverlayClip { restoreAudio(o.id) }
    }

    func deleteSound(_ id: Int64) {
        pause()
        change(refresh: .all) { e in e.sounds.removeAll { $0.id == id } }
        if selectedSound == id { selectedSound = nil }
    }

    /// Volume and fades: no rebuild needed, just a new mix.
    func updateSound(_ id: Int64, key: String? = nil, _ body: (inout Sound) -> Void) {
        change(key.map { "\($0)-\(id)" }, refresh: .sound) { e in
            guard let i = e.sounds.firstIndex(where: { $0.id == id }) else { return }
            body(&e.sounds[i])
            e.sounds[i].volume = min(max(e.sounds[i].volume, 0), 2)
        }
    }

    /// Music, voice-overs, sound effects: onto a free audio lane at the playhead (from the start
    /// when there's too little video left), cut at the end of the video.
    func addAudio(_ urls: [URL]) {
        guard !urls.isEmpty, !clips.isEmpty else { return }
        loading += urls.count
        Task {
            for url in urls {
                do {
                    let lengthMs = try await loadSound(url)
                    guard lengthMs >= Lanes.minMs else { throw CutError("it's too short") }
                    pause()
                    let total = totalMs
                    let at = positionMs <= total - Lanes.minMs ? positionMs : 0
                    let id = edit.nextId
                    change(refresh: .all) { e in
                        let length = min(lengthMs, total - at)
                        e.sounds.append(Sound(id: id, url: url, sourceMs: lengthMs, startMs: 0, endMs: length, atMs: at,
                                              lane: Lanes.free(e.sounds, atMs: at, untilMs: at + length)))
                    }
                    selectSound(id)
                } catch {
                    problem = "Couldn't add \(url.lastPathComponent): \(error.localizedDescription)"
                }
                loading -= 1
            }
        }
    }

    /// Loads an audio file's sound once; returns how long it is.
    @discardableResult
    fileprivate func loadSound(_ url: URL) async throws -> Int64 {
        let asset = soundFiles[url]?.asset ?? AVURLAsset(url: url, options: [AVURLAssetPreferPreciseDurationAndTimingKey: true])
        guard let track = try await asset.loadTracks(withMediaType: .audio).first else { throw CutError("it has no sound") }
        let duration = try await asset.load(.duration)
        soundFiles[url] = (asset, track)
        return Int64(duration.seconds * 1000)
    }

    /// Dragging a sound moves it in time and between lanes; it isn't linked to its clip any more.
    func moveSound(_ id: Int64, atMs: Int64, lane: Int) {
        settleFirst = id
        defer { settleFirst = nil }
        change("smove-\(id)") { e in
            e.sounds = Lanes.move(e.sounds, id: id, atMs: atMs, lane: lane, totalMs: e.totalMs)
                .map { $0.id == id ? { var s = $0; s.linked = false; return s }($0) : $0 }
        }
    }

    func trimSound(_ id: Int64, fromMs: Int64, untilMs: Int64) {
        settleFirst = id
        defer { settleFirst = nil }
        change("strim-\(id)") { e in
            e.sounds = Lanes.trim(e.sounds, id: id, fromMs: fromMs, untilMs: untilMs, totalMs: e.totalMs)
                .map { $0.id == id ? { var s = $0; s.linked = false; return s }($0) : $0 }
        }
    }

    /// A sound or overlay drag ended: the video is remade with the pieces where they now are.
    func endPieceDrag() {
        endEditSession()
        rebuild(keepAt: positionMs)
    }

    // MARK: Overlays

    /// Clip `index` leaves the main line (which closes up) and becomes an overlay starting at
    /// `atMs` on overlay line `line`, keeping its sound setting.
    func liftClip(_ index: Int, atMs: Int64, line: Int) {
        guard clips.indices.contains(index), clips.count > 1 else {
            problem = "The video needs at least one clip on the main line."
            return
        }
        pause()
        settleFirst = clips[index].id
        defer { settleFirst = nil }
        let id = clips[index].id
        change(refresh: .all) { e in
            let c = e.clips[index]
            let rest = Timeline.remove(e.clips, index)
            let total = Timeline.totalMs(rest)
            let length = min(c.lengthMs, total)
            let at = min(max(atMs, 0), total - length)
            var o = OverlayClip(id: c.id, url: c.url, sourceMs: c.sourceMs, startMs: c.startMs, endMs: c.startMs + length,
                                frameRate: c.frameRate, width: c.width, height: c.height, atMs: at, lane: line,
                                soundDetached: c.soundDetached, adjust: c.adjust, volume: c.volume, muted: c.muted,
                                freezeMs: c.freezeMs)
            o.look = Self.newLook(e.look, aspect: o.aspect)
            if let anchor = Pieces.anchor(rest, atMs: at) {
                o.anchorClip = anchor.clip
                o.anchorMs = anchor.sourceMs
            }
            e = e.reclipped(rest, base: e, adding: [o])
        }
        selected = nil
        selectOverlay(id)
    }

    /// The template's look if there is one; else a box in the top right of the safe zone.
    static func newLook(_ template: OverlayLook?, aspect: Double) -> OverlayLook {
        if let template { return template }
        var look = OverlayLook()
        let frame = CGSize(width: ExportSpec.width, height: ExportSpec.height)
        let h = look.size * frame.width / max(aspect, 0.1) / frame.height
        look.x = SafeZone.right - look.size / 2
        look.y = min(SafeZone.top + h / 2, 0.5)
        return look
    }

    /// Overlay `id` goes back into the main line before clip `index` (later clips move right).
    func lowerOverlay(_ id: Int64, toIndex index: Int) {
        guard let o = overlays.first(where: { $0.id == id }) else { return }
        pause()
        let c = Clip(id: o.id, url: o.url, sourceMs: o.sourceMs, startMs: o.startMs, endMs: o.endMs, frameRate: o.frameRate,
                     width: o.width, height: o.height, volume: o.volume, muted: o.muted, soundDetached: o.soundDetached,
                     adjust: o.adjust, freezeMs: o.freezeMs)
        let at = min(max(index, 0), clips.count)
        change(refresh: .all) { e in
            var list = e.clips
            list.insert(c, at: at)
            e = e.reclipped(list, base: e, removing: [id])
        }
        selectedOverlay = nil
        select(at)
    }

    /// Dragging an overlay's bar: a new time and line; it re-anchors to the clip under its start.
    func moveOverlay(_ id: Int64, atMs: Int64, line: Int) {
        settleFirst = id
        defer { settleFirst = nil }
        change("omove-\(id)") { e in
            e.overlays = Self.anchored(Lanes.move(e.overlays, id: id, atMs: atMs, lane: line, totalMs: e.totalMs), id, e.clips)
        }
    }

    func trimOverlay(_ id: Int64, fromMs: Int64, untilMs: Int64) {
        settleFirst = id
        defer { settleFirst = nil }
        change("otrim-\(id)") { e in
            e.overlays = Self.anchored(Lanes.trim(e.overlays, id: id, fromMs: fromMs, untilMs: untilMs, totalMs: e.totalMs), id, e.clips)
        }
    }

    private static func anchored(_ overlays: [OverlayClip], _ id: Int64, _ clips: [Clip]) -> [OverlayClip] {
        overlays.map { o in
            guard o.id == id, let a = Pieces.anchor(clips, atMs: o.atMs) else { return o }
            var n = o
            n.anchorClip = a.clip
            n.anchorMs = a.sourceMs
            return n
        }
    }

    /// The box's look or framing: only the picture settings change.
    func updateOverlay(_ id: Int64, key: String? = nil, _ body: (inout OverlayClip) -> Void) {
        change(key.map { "\($0)-\(id)" }, refresh: .picture) { e in
            guard let i = e.overlays.firstIndex(where: { $0.id == id }) else { return }
            body(&e.overlays[i])
            e.overlays[i].look = e.overlays[i].look.clamped()
            e.overlays[i].framing.zoom = min(max(e.overlays[i].framing.zoom, 1), Frame.maxZoom)
        }
        // Crop changes are made on the frame you're looking at.
        if let o = overlays.first(where: { $0.id == id }), !o.plays(at: positionMs), !playing { seek(o.atMs) }
    }

    func deleteOverlay(_ id: Int64) {
        pause()
        change(refresh: .all) { e in e.overlays.removeAll { $0.id == id } }
        if selectedOverlay == id { selectedOverlay = nil }
    }

    /// The overlay box on top at the playhead under `point` (a fraction of the frame), if any.
    func overlayAt(_ point: CGPoint) -> OverlayClip? {
        let frame = CGSize(width: 1, height: 1)
        return overlays.filter { $0.plays(at: positionMs) }
            .sorted { $0.lane > $1.lane }
            .first { $0.box(in: frame).insetBy(dx: -0.01, dy: -0.01).contains(point) }
    }
}

// MARK: - Duplicate, freeze, row mutes, overlays added straight in

extension Editor {
    /// A copy of clip `index` right after it (later clips move right); a detached sound gets a
    /// linked copy under it.
    func duplicateClip(_ index: Int) {
        guard clips.indices.contains(index) else { return }
        pause()
        let newId = edit.nextId
        change(refresh: .all) { e in e = e.reclipped(Timeline.duplicate(e.clips, index, newId: newId), base: e) }
        select(index + 1)
    }

    /// A copy of overlay `id` starting where it ends, on its line (or the next one up if that's
    /// taken); its detached sound is copied with it.
    func duplicateOverlay(_ id: Int64) {
        guard let o = overlays.first(where: { $0.id == id }) else { return }
        pause()
        let newId = edit.nextId
        change(refresh: .all) { e in
            var copy = o
            copy.id = newId
            copy.atMs = min(o.untilMs, max(e.totalMs - o.lengthMs, 0))
            if let a = Pieces.anchor(e.clips, atMs: copy.atMs) {
                copy.anchorClip = a.clip
                copy.anchorMs = a.sourceMs
            }
            copy.lane = Lanes.freeFrom(o.lane, e.overlays, atMs: copy.atMs, untilMs: copy.untilMs)
            e.overlays.append(copy)
            if o.soundDetached, let s = e.sounds.first(where: { $0.from == o.id && $0.linked }) {
                var sound = s
                sound.id = newId + 1
                sound.from = newId
                sound.atMs = copy.atMs
                e.sounds.append(sound)
            }
        }
        selectOverlay(newId)
    }

    /// A free copy of sound `id` starting where it ends, on its lane (or one up if that's taken).
    func duplicateSound(_ id: Int64) {
        guard let s = sounds.first(where: { $0.id == id }) else { return }
        pause()
        let newId = edit.nextId
        change(refresh: .all) { e in
            var copy = s
            copy.id = newId
            copy.linked = false
            copy.atMs = min(s.untilMs, max(e.totalMs - s.lengthMs, 0))
            copy.lane = Lanes.freeFrom(s.lane, e.sounds, atMs: copy.atMs, untilMs: copy.untilMs)
            e.sounds.append(copy)
        }
        selectSound(newId)
    }

    /// Clip `index` held as a 3 s still: of the frame at the playhead if it's on that clip, else
    /// at `fallbackMs` (where it was right-clicked).
    func freeze(_ index: Int, fallbackMs: Int64) {
        guard clips.indices.contains(index) else { return }
        let start = Timeline.startOf(clips, index)
        let inside = (start..<(start + clips[index].lengthMs)).contains(positionMs)
        let at = inside ? positionMs : min(max(fallbackMs, start), start + clips[index].lengthMs - 1)
        let stillId = edit.nextId
        guard let (next, still) = Timeline.freeze(clips, atMs: at, stillId: stillId, splitId: stillId + 1) else { return }
        pause()
        change(refresh: .all) { e in e = e.reclipped(next, base: e) }
        select(still)
        seek(Timeline.startOf(clips, still))
    }

    /// Clip `index` up onto a new overlay line, where it was (Make overlay).
    func makeOverlay(_ index: Int) {
        guard clips.indices.contains(index) else { return }
        liftClip(index, atMs: Timeline.startOf(clips, index), line: Lanes.count(overlays))
    }

    /// Overlay `id` back into the main line, at the cut nearest the playhead.
    func moveToMain(_ id: Int64) {
        var best = 0
        var bestDistance = Int64.max
        for i in 0...clips.count {
            let d = abs(Timeline.startOf(clips, i) - positionMs)
            if d < bestDistance { (best, bestDistance) = (i, d) }
        }
        lowerOverlay(id, toIndex: best)
    }

    func toggleMute(clip index: Int) {
        guard clips.indices.contains(index) else { return }
        change(refresh: .sound) { $0.clips[index].muted.toggle() }
    }

    /// The overlay's own sound: volume and mute only change the mix.
    func updateOverlaySound(_ id: Int64, key: String? = nil, _ body: (inout OverlayClip) -> Void) {
        change(key.map { "\($0)-\(id)" }, refresh: .sound) { e in
            guard let i = e.overlays.firstIndex(where: { $0.id == id }) else { return }
            body(&e.overlays[i])
            e.overlays[i].volume = min(max(e.overlays[i].volume, 0), 2)
        }
    }

    // MARK: Row mutes

    var mainMuted: Bool { edit.mainMuted }
    var mutedLines: Set<Int> { edit.mutedLines }
    var mutedLanes: Set<Int> { edit.mutedLanes }

    func toggleMainMute() { change(refresh: .sound) { $0.mainMuted.toggle() } }

    func toggleLineMute(_ line: Int) {
        change(refresh: .sound) { e in
            if e.mutedLines.remove(line) == nil { e.mutedLines.insert(line) }
        }
    }

    func toggleLaneMute(_ lane: Int) {
        change(refresh: .sound) { e in
            if e.mutedLanes.remove(lane) == nil { e.mutedLanes.insert(lane) }
        }
    }

    // MARK: Overlays added straight in

    /// Videos onto overlay line `line` (a new one if it's the empty row) at the playhead, one
    /// after another.
    func addOverlays(_ urls: [URL], line: Int) {
        guard !urls.isEmpty, !clips.isEmpty else { return }
        overlayTarget = nil
        loading += urls.count
        Task {
            var lastId: Int64?
            var at = positionMs < totalMs - Lanes.minMs ? positionMs : 0
            for url in urls {
                do {
                    let id = edit.nextId
                    let c = try await loadClip(url, id: id)
                    pause()
                    settleFirst = id
                    let total = totalMs
                    change(refresh: .all) { e in
                        let length = min(c.lengthMs, total - at)
                        guard length >= Lanes.minMs else { return }
                        var o = OverlayClip(id: id, url: c.url, sourceMs: c.sourceMs, startMs: 0, endMs: length,
                                            frameRate: c.frameRate, width: c.width, height: c.height, atMs: at, lane: line)
                        o.look = Self.newLook(e.look, aspect: o.aspect)
                        if let a = Pieces.anchor(e.clips, atMs: at) {
                            o.anchorClip = a.clip
                            o.anchorMs = a.sourceMs
                        }
                        e.overlays.append(o)
                    }
                    settleFirst = nil
                    if let o = overlays.first(where: { $0.id == id }) {
                        lastId = id
                        at = o.untilMs < totalMs - Lanes.minMs ? o.untilMs : at
                    }
                } catch {
                    problem = "Couldn't add \(url.lastPathComponent): \(error.localizedDescription)"
                }
                loading -= 1
            }
            if let lastId { selectOverlay(lastId) }
        }
    }
}

// MARK: - Reverse, cut, copy and paste

extension Editor {
    func isReversed(_ id: Int64) -> Bool {
        clips.first { $0.id == id }?.reversed ?? overlays.first { $0.id == id }?.reversed ?? false
    }

    /// Clip or overlay `id` plays the other way. The first time a file is reversed its backwards
    /// copy is made in the background (the piece shows a spinner); after that it's instant.
    func toggleReverse(_ id: Int64) {
        guard !reversing.contains(id) else { return }
        let clip = clips.first { $0.id == id }
        let overlay = overlays.first { $0.id == id }
        guard let url = clip?.url ?? overlay?.url, clip?.isStill != true, overlay?.freezeMs == nil else { return }
        let apply = { [weak self] in
            guard let self else { return }
            self.pause()
            self.change(refresh: .all) { e in e = clip != nil ? e.flippingClip(id) : e.flippingOverlay(id) }
        }
        if isReversed(id) || sources[sourceKey(url, reversed: true)] != nil {
            apply()
            return
        }
        reversing.insert(id)
        Task {
            do {
                try await loadReversed(url)
                reversing.remove(id)
                apply()
            } catch {
                reversing.remove(id)
                problem = "Couldn't reverse \(url.lastPathComponent): \(error.localizedDescription)"
            }
        }
    }

    /// Reverse for the selected clip or overlay.
    func toggleReverseSelected() {
        if let c = selectedClip { toggleReverse(c.id) } else if let o = selectedOverlayClip { toggleReverse(o.id) }
    }

    // MARK: Clipboard

    /// Whether something is selected that ⌘C can take.
    var canCopy: Bool { selectedBox != nil || selectedOverlay != nil || selectedSound != nil || selectedClip != nil }

    /// ⌘C: the selected text, overlay, sound or clip (with its detached sound).
    func copySelection() {
        if let t = selectedBox {
            clipboard = .text(t)
        } else if let o = selectedOverlayClip {
            clipboard = .overlay(o, o.soundDetached ? edit.sounds.first { $0.from == o.id && $0.linked } : nil)
        } else if let s = selectedSoundPiece {
            clipboard = .sound(s)
        } else if let c = selectedClip {
            clipboard = .clip(c, c.soundDetached ? edit.sounds.first { $0.from == c.id && $0.linked } : nil)
        }
    }

    /// ⌘X: copy, then delete.
    func cutSelection() {
        guard canCopy else { return }
        if selectedClip != nil, selectedBox == nil, selectedOverlay == nil, selectedSound == nil, clips.count < 2 {
            problem = "The video needs at least one clip."
            return
        }
        copySelection()
        delete()
    }

    /// ⌘V: what was copied, at the playhead. A clip goes in at the cut nearest the playhead; the
    /// others start at the playhead on their lane (or the next free one up).
    func paste() {
        guard let board = clipboard, !clips.isEmpty else { return }
        pause()
        Task {
            do {
                switch board {
                case let .clip(c, sound):
                    try await ready(c.url, reversed: c.reversed)
                    pasteClip(c, sound)
                case let .overlay(o, sound):
                    try await ready(o.url, reversed: o.reversed)
                    pasteOverlay(o, sound)
                case let .sound(s):
                    if s.isMusic { try await loadSound(s.url) } else { try await ready(s.url, reversed: s.reversed) }
                    pasteSound(s)
                case let .text(t):
                    pasteText(t)
                }
            } catch {
                problem = "Couldn't paste: \(error.localizedDescription)"
            }
        }
    }

    /// A source (and its filmstrip, and its reversed copy) loaded for pasting into this draft.
    private func ready(_ url: URL, reversed: Bool) async throws {
        _ = try await loadClip(url, id: 0)
        if reversed { try await loadReversed(url) }
    }

    /// The cut between main clips nearest the playhead.
    private var nearestCut: Int {
        var best = 0
        var distance = Int64.max
        for i in 0...clips.count {
            let d = abs(Timeline.startOf(clips, i) - positionMs)
            if d < distance { (best, distance) = (i, d) }
        }
        return best
    }

    private func pasteClip(_ clip: Clip, _ sound: Sound?) {
        let at = nearestCut
        let id = edit.nextId
        change(refresh: .all) { e in
            var c = clip
            c.id = id
            var list = e.clips
            list.insert(c, at: at)
            e = e.reclipped(list, base: e)
            // Its detached sound comes along, linked to the copy.
            if c.soundDetached, !e.sounds.contains(where: { $0.from == id }), var s = sound {
                s.id = e.nextId
                s.from = id
                s.linked = true
                s.atMs = Timeline.startOf(e.clips, at)
                s.lane = Lanes.free(e.sounds, atMs: s.atMs, untilMs: s.atMs + c.lengthMs)
                e.sounds.append(s)
                e = e.settled()
            }
        }
        select(at)
    }

    private func pasteOverlay(_ overlay: OverlayClip, _ sound: Sound?) {
        let id = edit.nextId
        change(refresh: .all) { e in
            var o = overlay
            o.id = id
            o.atMs = min(positionMs, max(e.totalMs - o.lengthMs, 0))
            o.lane = Lanes.freeFrom(overlay.lane, e.overlays, atMs: o.atMs, untilMs: o.untilMs)
            o.anchorClip = nil
            if let a = Pieces.anchor(e.clips, atMs: o.atMs) {
                o.anchorClip = a.clip
                o.anchorMs = a.sourceMs
            }
            e.overlays.append(o)
            if o.soundDetached, var s = sound {
                s.id = id + 1
                s.from = id
                s.linked = true
                s.atMs = o.atMs
                s.lane = Lanes.free(e.sounds, atMs: o.atMs, untilMs: o.untilMs)
                e.sounds.append(s)
            }
        }
        selectOverlay(id)
    }

    private func pasteSound(_ sound: Sound) {
        let id = edit.nextId
        change(refresh: .all) { e in
            var s = sound
            s.id = id
            s.linked = false
            s.atMs = min(positionMs, max(e.totalMs - s.lengthMs, 0))
            s.lane = Lanes.freeFrom(sound.lane, e.sounds, atMs: s.atMs, untilMs: s.untilMs)
            e.sounds.append(s)
        }
        selectSound(id)
    }

    private func pasteText(_ text: TextBox) {
        let id = edit.nextId
        let length = text.endMs - text.startMs
        change { e in
            var t = text
            t.id = id
            t.startMs = max(min(positionMs, e.totalMs - length), 0)
            t.endMs = min(t.startMs + length, e.totalMs)
            e.texts.append(t)
        }
        selectText(id)
    }
}
