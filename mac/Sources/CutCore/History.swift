import Foundation

/// Undo steps for an edit: each step is the whole edit as it was before one change. A run of
/// changes with the same non-nil key (typing in one text, one drag) is a single step until
/// `endSession`. Steps past `limit` fall off the old end.
public struct History<T: Equatable> {
    private var steps: [T] = []
    private var openKey: String?
    public let limit: Int

    public init(limit: Int = 50) { self.limit = limit }

    public var canUndo: Bool { !steps.isEmpty }
    public var count: Int { steps.count }

    /// The edit went from `before` to `after`. Nothing is recorded when nothing changed.
    public mutating func changed(_ before: T, _ after: T, key: String? = nil) {
        guard before != after else { return }
        if let key, key == openKey { return }
        steps.append(before)
        if steps.count > limit { steps.removeFirst() }
        openKey = key
    }

    /// The current run of changes is over (mouse up, field left).
    public mutating func endSession() { openKey = nil }

    /// The edit as it was before the last step, or nil when there is nothing to undo.
    public mutating func undo() -> T? {
        openKey = nil
        return steps.popLast()
    }

    /// The last step's change was taken back some other way (an empty text box dropped): forget it.
    public mutating func forgetIfBack(to current: T) {
        if steps.last == current { steps.removeLast() }
        openKey = nil
    }

    public mutating func clear() {
        steps.removeAll()
        openKey = nil
    }
}

/// Everything one undo step brings back.
public struct EditState: Equatable, Codable, Sendable {
    public var clips: [Clip]
    public var texts: [TextBox]
    public var captions: [Caption]
    public var captionStyle: CaptionStyle
    public var overlays: [OverlayClip]
    public var sounds: [Sound]
    /// How new overlays look (set by a template); nil for the plain default.
    public var look: OverlayLook?
    /// Rows muted from the timeline's left column: the main clips, overlay lines and audio lanes
    /// (by number; they follow their row when lanes close up).
    public var mainMuted: Bool
    public var mutedLines: Set<Int>
    public var mutedLanes: Set<Int>

    public init(clips: [Clip] = [], texts: [TextBox] = [], captions: [Caption] = [], captionStyle: CaptionStyle = CaptionStyle(),
                overlays: [OverlayClip] = [], sounds: [Sound] = [], look: OverlayLook? = nil,
                mainMuted: Bool = false, mutedLines: Set<Int> = [], mutedLanes: Set<Int> = []) {
        self.clips = clips
        self.texts = texts
        self.captions = captions
        self.captionStyle = captionStyle
        self.overlays = overlays
        self.sounds = sounds
        self.look = look
        self.mainMuted = mainMuted
        self.mutedLines = mutedLines
        self.mutedLanes = mutedLanes
    }

    enum CodingKeys: String, CodingKey {
        case clips, texts, captions, captionStyle, overlays, sounds, look, mainMuted, mutedLines, mutedLanes
    }

    /// Drafts from before overlays and audio lanes have neither.
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        clips = try c.decode([Clip].self, forKey: .clips)
        texts = try c.decode([TextBox].self, forKey: .texts)
        captions = try c.decode([Caption].self, forKey: .captions)
        captionStyle = try c.decode(CaptionStyle.self, forKey: .captionStyle)
        overlays = try c.decodeIfPresent([OverlayClip].self, forKey: .overlays) ?? []
        sounds = try c.decodeIfPresent([Sound].self, forKey: .sounds) ?? []
        look = try c.decodeIfPresent(OverlayLook.self, forKey: .look)
        mainMuted = try c.decodeIfPresent(Bool.self, forKey: .mainMuted) ?? false
        mutedLines = try c.decodeIfPresent(Set<Int>.self, forKey: .mutedLines) ?? []
        mutedLanes = try c.decodeIfPresent(Set<Int>.self, forKey: .mutedLanes) ?? []
    }

    /// What overlay `o`'s own sound plays at, counting its line's mute.
    public func gain(_ o: OverlayClip) -> Float { mutedLines.contains(o.lane) ? 0 : o.gain }
    /// What sound `s` plays at, counting its lane's mute.
    public func gain(_ s: Sound) -> Float { mutedLanes.contains(s.lane) ? 0 : s.gain }
    /// What main clip `c` plays at, counting the main row's mute.
    public func gain(_ c: Clip) -> Float { mainMuted ? 0 : c.gain }

    /// The next free id across everything with one.
    public var nextId: Int64 {
        var ids: [Int64] = clips.map(\.id)
        ids += texts.map(\.id)
        ids += captions.map(\.id)
        ids += overlays.map(\.id)
        ids += sounds.map(\.id)
        return (ids.max() ?? 0) + 1
    }

    public var totalMs: Int64 { Timeline.totalMs(clips) }

    /// The same edit with new main clips (from `base`'s): captions, overlays and linked sounds move
    /// with their footage; texts stay where they are, cut at the new end.
    /// `adding` overlays join (a clip lifted off the main line) and `removing` ones leave (one
    /// moved down into it); either way their linked sound stays with them, as they keep their id.
    public func reclipped(_ new: [Clip], base: EditState, adding: [OverlayClip] = [], removing: Set<Int64> = []) -> EditState {
        var e = self
        e.clips = new
        e.captions = Captions.follow(base.captions, from: base.clips, to: new)
        e.texts = Texts.fit(e.texts, totalMs: Timeline.totalMs(new))
        e.overlays = Pieces.follow(base.overlays.filter { !removing.contains($0.id) }, from: base.clips, to: new) + adding
        e.sounds = Pieces.follow(e.sounds, clips: new, overlays: e.overlays, oldClips: base.clips, nextId: e.nextId)
        return e.settled(first: adding.first?.id)
    }

    /// Clip `id` played the other way. It keeps its place and length; overlays anchored to it stay
    /// where they are, and its linked sound flips with it.
    public func flippingClip(_ id: Int64) -> EditState {
        guard let i = clips.firstIndex(where: { $0.id == id }), !clips[i].isStill else { return self }
        var e = self
        let old = clips[i], new = old.flipped()
        e.clips[i] = new
        e.overlays = e.overlays.map { o in
            guard o.anchorClip == id else { return o }
            var n = o
            n.anchorMs = new.startMs + (o.anchorMs - old.startMs)
            return n
        }
        return e.settled()
    }

    /// Overlay `id` played the other way (its linked sound flips with it).
    public func flippingOverlay(_ id: Int64) -> EditState {
        guard let i = overlays.firstIndex(where: { $0.id == id }), overlays[i].freezeMs == nil else { return self }
        var e = self
        e.overlays[i] = e.overlays[i].flipped()
        return e.settled()
    }

    /// Linked sounds match their owners, nothing runs past the end, fades fit, lanes don't
    /// overlap and empty lanes close up. `first` keeps its lane when two pieces collide.
    public func settled(first: Int64? = nil) -> EditState {
        var e = self
        let total = totalMs
        let lines = Lanes.settleMapping(Lanes.fit(e.overlays, totalMs: total), first: first)
        e.overlays = lines.items
        e.mutedLines = Lanes.remap(mutedLines, lines.lanes)
        e.sounds = Pieces.follow(e.sounds, clips: e.clips, overlays: e.overlays, oldClips: e.clips, nextId: e.nextId)
        let lanes = Lanes.settleMapping(Lanes.fit(e.sounds, totalMs: total).map(Pieces.clampFades), first: first)
        e.sounds = lanes.items
        e.mutedLanes = Lanes.remap(mutedLanes, lanes.lanes)
        return e
    }
}
