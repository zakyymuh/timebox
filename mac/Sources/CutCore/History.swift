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

    public init(clips: [Clip] = [], texts: [TextBox] = [], captions: [Caption] = [], captionStyle: CaptionStyle = CaptionStyle(),
                overlays: [OverlayClip] = [], sounds: [Sound] = [], look: OverlayLook? = nil) {
        self.clips = clips
        self.texts = texts
        self.captions = captions
        self.captionStyle = captionStyle
        self.overlays = overlays
        self.sounds = sounds
        self.look = look
    }

    enum CodingKeys: String, CodingKey { case clips, texts, captions, captionStyle, overlays, sounds, look }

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
    }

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

    /// Linked sounds match their owners, nothing runs past the end, fades fit, lanes don't
    /// overlap and empty lanes close up. `first` keeps its lane when two pieces collide.
    public func settled(first: Int64? = nil) -> EditState {
        var e = self
        let total = totalMs
        e.overlays = Lanes.settle(Lanes.fit(e.overlays, totalMs: total), first: first)
        e.sounds = Pieces.follow(e.sounds, clips: e.clips, overlays: e.overlays, oldClips: e.clips, nextId: e.nextId)
        e.sounds = Lanes.settle(Lanes.fit(e.sounds, totalMs: total).map(Pieces.clampFades), first: first)
        return e
    }
}
