import Foundation

/// A piece on a lane of its own (an audio lane or an overlay line): it plays `startMs`..`endMs` of
/// its source from `atMs` on the timeline. Pieces on one lane never overlap.
public protocol Laned {
    var id: Int64 { get }
    var atMs: Int64 { get set }
    var startMs: Int64 { get set }
    var endMs: Int64 { get set }
    var sourceMs: Int64 { get }
    var lane: Int { get set }
}

extension Laned {
    public var lengthMs: Int64 { endMs - startMs }
    public var untilMs: Int64 { atMs + lengthMs }
    public func plays(at ms: Int64) -> Bool { ms >= atMs && ms < untilMs }
}

/// A sound on an audio lane: a clip's own sound detached from its picture, or an audio file
/// (music, a voice-over). Detached sound stays `linked` to its clip (or overlay), moving and
/// trimming with it, until it is dragged or trimmed itself.
public struct Sound: Laned, Equatable, Codable, Identifiable, Sendable {
    public var id: Int64
    public var url: URL
    public var sourceMs: Int64
    public var startMs: Int64
    public var endMs: Int64
    public var atMs: Int64
    public var lane: Int
    /// 0...2, 1 = as recorded.
    public var volume: Float
    public var fadeInMs: Int64
    public var fadeOutMs: Int64
    /// The clip or overlay this sound was detached from; nil for an added audio file.
    public var from: Int64?
    public var linked: Bool
    public var muted: Bool
    /// Comes from the reversed copy of its source (a reversed clip's detached sound).
    public var reversed: Bool

    public init(id: Int64, url: URL, sourceMs: Int64, startMs: Int64 = 0, endMs: Int64? = nil, atMs: Int64 = 0,
                lane: Int = 0, volume: Float = 1, fadeInMs: Int64 = 0, fadeOutMs: Int64 = 0,
                from: Int64? = nil, linked: Bool = false, muted: Bool = false, reversed: Bool = false) {
        self.id = id
        self.url = url
        self.sourceMs = sourceMs
        self.startMs = startMs
        self.endMs = endMs ?? sourceMs
        self.atMs = atMs
        self.lane = lane
        self.volume = volume
        self.fadeInMs = fadeInMs
        self.fadeOutMs = fadeOutMs
        self.from = from
        self.linked = linked
        self.muted = muted
        self.reversed = reversed
    }

    enum CodingKeys: String, CodingKey {
        case id, url, sourceMs, startMs, endMs, atMs, lane, volume, fadeInMs, fadeOutMs, from, linked, muted, reversed
    }

    /// Sounds saved before they could be muted have no `muted`.
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.init(id: try c.decode(Int64.self, forKey: .id), url: try c.decode(URL.self, forKey: .url),
                  sourceMs: try c.decode(Int64.self, forKey: .sourceMs), startMs: try c.decode(Int64.self, forKey: .startMs),
                  endMs: try c.decode(Int64.self, forKey: .endMs), atMs: try c.decode(Int64.self, forKey: .atMs),
                  lane: try c.decode(Int.self, forKey: .lane), volume: try c.decode(Float.self, forKey: .volume),
                  fadeInMs: try c.decode(Int64.self, forKey: .fadeInMs), fadeOutMs: try c.decode(Int64.self, forKey: .fadeOutMs),
                  from: try c.decodeIfPresent(Int64.self, forKey: .from), linked: try c.decode(Bool.self, forKey: .linked),
                  muted: try c.decodeIfPresent(Bool.self, forKey: .muted) ?? false,
                  reversed: try c.decodeIfPresent(Bool.self, forKey: .reversed) ?? false)
    }

    /// What it plays at: 0 when muted.
    public var gain: Float { muted ? 0 : min(max(volume, 0), 2) }
    public var isMusic: Bool { from == nil }
}

/// How an overlay box looks. `x`/`y` are its centre and `size` its width, as fractions of the
/// frame; `corner` is a fraction of the box's shorter side, `border` of the frame width.
public struct OverlayLook: Equatable, Codable, Sendable {
    public var x: Double
    public var y: Double
    public var size: Double
    public var corner: Double
    public var border: Double
    /// 0xAARRGGBB.
    public var borderColor: UInt32
    /// 0...1.
    public var shadow: Double
    public var fadeInMs: Int64
    public var fadeOutMs: Int64

    public init(x: Double = 0.74, y: Double = 0.16, size: Double = 0.4, corner: Double = 0.08, border: Double = 0,
                borderColor: UInt32 = 0xFFFF_FFFF, shadow: Double = 0.4, fadeInMs: Int64 = 0, fadeOutMs: Int64 = 0) {
        self.x = x
        self.y = y
        self.size = size
        self.corner = corner
        self.border = border
        self.borderColor = borderColor
        self.shadow = shadow
        self.fadeInMs = fadeInMs
        self.fadeOutMs = fadeOutMs
    }

    public static let minSize = 0.1
    public static let maxSize = 1.0
    public static let maxCorner = 0.5
    public static let maxBorder = 0.03
    public static let maxFadeMs: Int64 = 5000

    public func clamped() -> OverlayLook {
        var l = self
        l.x = min(max(l.x, 0), 1)
        l.y = min(max(l.y, 0), 1)
        l.size = min(max(l.size, Self.minSize), Self.maxSize)
        l.corner = min(max(l.corner, 0), Self.maxCorner)
        l.border = min(max(l.border, 0), Self.maxBorder)
        l.shadow = min(max(l.shadow, 0), 1)
        l.fadeInMs = min(max(l.fadeInMs, 0), Self.maxFadeMs)
        l.fadeOutMs = min(max(l.fadeOutMs, 0), Self.maxFadeMs)
        return l
    }
}

/// A clip on an overlay line, shown as a picture-in-picture box over the main video. Higher lines
/// draw on top. It's anchored to the main clip under its start (`anchorClip`, at `anchorMs` of
/// that clip's source), so it moves with that footage.
public struct OverlayClip: Laned, Equatable, Codable, Identifiable, Sendable {
    public var id: Int64
    public var url: URL
    public var sourceMs: Int64
    public var startMs: Int64
    public var endMs: Int64
    public var frameRate: Float
    public var width: Int
    public var height: Int
    public var atMs: Int64
    public var lane: Int
    /// Crop and rotate inside the box.
    public var framing: Framing
    public var look: OverlayLook
    /// Its sound sits on an audio lane; otherwise an overlay plays silent.
    public var soundDetached: Bool
    public var anchorClip: Int64?
    public var anchorMs: Int64
    public var adjust: Adjust
    /// 0...2, 1 = as filmed.
    public var volume: Float
    public var muted: Bool
    /// A still: the source frame it holds (see `Clip.freezeMs`).
    public var freezeMs: Int64?
    /// Plays backwards (see `Clip.reversed`).
    public var reversed: Bool

    public init(id: Int64, url: URL, sourceMs: Int64, startMs: Int64 = 0, endMs: Int64? = nil, frameRate: Float = 30,
                width: Int = 1080, height: Int = 1920, atMs: Int64 = 0, lane: Int = 0, framing: Framing = Framing(),
                look: OverlayLook = OverlayLook(), soundDetached: Bool = false, anchorClip: Int64? = nil, anchorMs: Int64 = 0,
                adjust: Adjust = Adjust(), volume: Float = 1, muted: Bool = false, freezeMs: Int64? = nil,
                reversed: Bool = false) {
        self.id = id
        self.url = url
        self.sourceMs = sourceMs
        self.startMs = startMs
        self.endMs = endMs ?? sourceMs
        self.frameRate = frameRate
        self.width = width
        self.height = height
        self.atMs = atMs
        self.lane = lane
        self.framing = framing
        self.look = look
        self.soundDetached = soundDetached
        self.anchorClip = anchorClip
        self.anchorMs = anchorMs
        self.adjust = adjust
        self.volume = volume
        self.muted = muted
        self.freezeMs = freezeMs
        self.reversed = reversed
    }

    enum CodingKeys: String, CodingKey {
        case id, url, sourceMs, startMs, endMs, frameRate, width, height, atMs, lane, framing, look, soundDetached
        case anchorClip, anchorMs, adjust, volume, muted, freezeMs, reversed
    }

    /// Overlays saved before colour settings have no `adjust`; before overlays had sound, no
    /// `volume`: those played silent, so they stay muted.
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(Int64.self, forKey: .id)
        url = try c.decode(URL.self, forKey: .url)
        sourceMs = try c.decode(Int64.self, forKey: .sourceMs)
        startMs = try c.decode(Int64.self, forKey: .startMs)
        endMs = try c.decode(Int64.self, forKey: .endMs)
        frameRate = try c.decode(Float.self, forKey: .frameRate)
        width = try c.decode(Int.self, forKey: .width)
        height = try c.decode(Int.self, forKey: .height)
        atMs = try c.decode(Int64.self, forKey: .atMs)
        lane = try c.decode(Int.self, forKey: .lane)
        framing = try c.decode(Framing.self, forKey: .framing)
        look = try c.decode(OverlayLook.self, forKey: .look)
        soundDetached = try c.decode(Bool.self, forKey: .soundDetached)
        anchorClip = try c.decodeIfPresent(Int64.self, forKey: .anchorClip)
        anchorMs = try c.decode(Int64.self, forKey: .anchorMs)
        adjust = try c.decodeIfPresent(Adjust.self, forKey: .adjust) ?? Adjust()
        let volume = try c.decodeIfPresent(Float.self, forKey: .volume)
        self.volume = volume ?? 1
        muted = try c.decodeIfPresent(Bool.self, forKey: .muted) ?? (volume == nil)
        freezeMs = try c.decodeIfPresent(Int64.self, forKey: .freezeMs)
        reversed = try c.decodeIfPresent(Bool.self, forKey: .reversed) ?? false
    }

    /// The same stretch played the other way (see `Clip.flipped`).
    public func flipped() -> OverlayClip {
        var o = self
        o.reversed.toggle()
        o.startMs = sourceMs - endMs
        o.endMs = sourceMs - startMs
        return o
    }

    /// What its own sound plays at: 0 when muted, detached or a still.
    public var gain: Float { muted || soundDetached || freezeMs != nil ? 0 : min(max(volume, 0), 2) }

    /// Width over height of the box: the source's shape after its quarter turns.
    public var aspect: Double {
        let turned = ((framing.quarterTurns % 4) + 4) % 2 == 1
        let w = Double(max(turned ? height : width, 1)), h = Double(max(turned ? width : height, 1))
        return w / h
    }

    /// The box in a `frame`-sized picture (y down), not counting the border.
    public func box(in frame: CGSize) -> CGRect {
        var w = look.size * frame.width
        var h = w / aspect
        if h > frame.height {
            h = frame.height
            w = h * aspect
        }
        return CGRect(x: look.x * frame.width - w / 2, y: look.y * frame.height - h / 2, width: w, height: h)
    }

    /// 0...1: how much of the box shows at `ms` (its fades).
    public func opacity(at ms: Int64) -> Double {
        guard plays(at: ms) else { return 0 }
        var o = 1.0
        if look.fadeInMs > 0 { o = min(o, Double(ms - atMs) / Double(look.fadeInMs)) }
        if look.fadeOutMs > 0 { o = min(o, Double(untilMs - ms) / Double(look.fadeOutMs)) }
        return min(max(o, 0), 1)
    }
}

/// The lane rules shared by audio lanes and overlay lines.
public enum Lanes {
    public static let minMs: Int64 = 100

    /// No two pieces on one lane overlap: a piece that would is bumped to the next lane up that
    /// is free (a new one if none is). `first` keeps its lane and others give way. Then empty
    /// lanes close up, so lanes appear and disappear as needed.
    public static func settle<T: Laned>(_ items: [T], first: Int64? = nil) -> [T] { settleMapping(items, first: first).items }

    /// `settle`, plus where each lane that still has something on it went (old lane → new lane),
    /// so a lane's settings (its mute) follow it when the ones below close up.
    public static func settleMapping<T: Laned>(_ items: [T], first: Int64? = nil) -> (items: [T], lanes: [Int: Int]) {
        var order = items.sorted { ($0.lane, $0.atMs, $0.id) < ($1.lane, $1.atMs, $1.id) }
        if let first, let i = order.firstIndex(where: { $0.id == first }) { order.insert(order.remove(at: i), at: 0) }
        var placed: [T] = []
        for var item in order {
            var lane = max(item.lane, 0)
            while placed.contains(where: { $0.lane == lane && $0.atMs < item.untilMs && item.atMs < $0.untilMs }) { lane += 1 }
            item.lane = lane
            placed.append(item)
        }
        let used = Array(Set(placed.map(\.lane))).sorted()
        let index = Dictionary(uniqueKeysWithValues: used.enumerated().map { ($1, $0) })
        let byId = Dictionary(uniqueKeysWithValues: placed.map { ($0.id, $0) })
        return (items.compactMap { byId[$0.id] }.map { var x = $0; x.lane = index[x.lane] ?? 0; return x }, index)
    }

    /// Lanes muted before a settle, as numbered after it (a lane that emptied is gone).
    public static func remap(_ muted: Set<Int>, _ lanes: [Int: Int]) -> Set<Int> { Set(muted.compactMap { lanes[$0] }) }

    /// The first lane where `atMs`..`untilMs` fits, or a new one.
    public static func free<T: Laned>(_ items: [T], atMs: Int64, untilMs: Int64, except: Int64? = nil) -> Int {
        var lane = 0
        while items.contains(where: { $0.id != except && $0.lane == lane && $0.atMs < untilMs && atMs < $0.untilMs }) { lane += 1 }
        return lane
    }

    /// The first lane from `lane` upwards where `atMs`..`untilMs` fits (where a copy goes).
    public static func freeFrom<T: Laned>(_ lane: Int, _ items: [T], atMs: Int64, untilMs: Int64) -> Int {
        var l = max(lane, 0)
        while items.contains(where: { $0.lane == l && $0.atMs < untilMs && atMs < $0.untilMs }) { l += 1 }
        return l
    }

    public static func count<T: Laned>(_ items: [T]) -> Int { (items.map(\.lane).max() ?? -1) + 1 }

    /// Puts piece `id` at `atMs`, keeping its length, inside 0...`totalMs`.
    public static func move<T: Laned>(_ items: [T], id: Int64, atMs: Int64, lane: Int, totalMs: Int64) -> [T] {
        items.map { x in
            guard x.id == id else { return x }
            var n = x
            n.atMs = min(max(atMs, 0), max(0, totalMs - x.lengthMs))
            n.lane = max(lane, 0)
            return n
        }
    }

    /// New timeline start and end for piece `id`, cutting its source to match: kept inside its
    /// source and the video, and at least `minMs` long.
    public static func trim<T: Laned>(_ items: [T], id: Int64, fromMs: Int64, untilMs: Int64, totalMs: Int64) -> [T] {
        items.map { x in
            guard x.id == id else { return x }
            var n = x
            let earliest = max(0, x.atMs - x.startMs)
            let latest = min(totalMs, x.atMs - x.startMs + x.sourceMs)
            let until = min(max(untilMs, min(fromMs, latest) + minMs), latest)
            let from = min(max(fromMs, earliest), until - minMs)
            n.startMs = x.startMs + (from - x.atMs)
            n.endMs = n.startMs + (until - from)
            n.atMs = from
            return n
        }
    }

    /// After the video got shorter: pieces past the end go, pieces over the end are cut.
    public static func fit<T: Laned>(_ items: [T], totalMs: Int64) -> [T] {
        items.filter { $0.atMs <= totalMs - minMs }.map { x in
            var n = x
            if n.untilMs > totalMs { n.endMs = n.startMs + (totalMs - n.atMs) }
            return n
        }
    }
}

/// The rules for sounds and overlays when the main clips change.
public enum Pieces {
    /// Which clip of `clips` has `sourceMs` of clip `clip` (from `url`): that clip if it still
    /// has that moment, else the piece of it a split made.
    static func holder(clip: Int64, url: URL, sourceMs: Int64, in clips: [Clip]) -> Int? {
        let reversed = clips.first { $0.id == clip }?.reversed
        let covers = { (c: Clip) in c.url == url && c.startMs <= sourceMs && sourceMs < c.endMs }
        return clips.firstIndex(where: { $0.id == clip && covers($0) })
            ?? clips.firstIndex(where: { covers($0) && (reversed == nil || $0.reversed == reversed) })
    }

    /// The main clip under `atMs`, and where in its source: what an overlay anchors to.
    public static func anchor(_ clips: [Clip], atMs: Int64) -> (clip: Int64, sourceMs: Int64)? {
        guard let spot = Timeline.locate(clips, atMs) else { return nil }
        return (clips[spot.index].id, spot.sourceMs)
    }

    /// Overlays after the main clips went from `old` to `new`: each keeps to the footage it's
    /// anchored to. If that moment was trimmed off it holds to the clip's nearest end; if the
    /// clip was deleted, the overlay goes too.
    public static func follow(_ overlays: [OverlayClip], from old: [Clip], to new: [Clip]) -> [OverlayClip] {
        guard old != new else { return overlays }
        return overlays.compactMap { o in
            guard let anchor = o.anchorClip, let was = old.first(where: { $0.id == anchor }) else { return o }
            var n = o
            if let j = holder(clip: anchor, url: was.url, sourceMs: o.anchorMs, in: new) {
                n.anchorClip = new[j].id
                n.atMs = Timeline.startOf(new, j) + o.anchorMs - new[j].startMs
            } else if let j = new.firstIndex(where: { $0.id == anchor }) {
                let c = new[j]
                let source = min(max(o.anchorMs, c.startMs), c.endMs - 1)
                n.atMs = Timeline.startOf(new, j) + source - c.startMs
                n.anchorMs = source
            } else {
                return nil
            }
            return n
        }
    }

    /// Sounds after the clips or overlays changed. Linked sound matches its owner (same moment of
    /// the same source, same place) and goes when the owner does. A main clip split while its
    /// sound was detached gets a linked sound for its new half.
    public static func follow(_ sounds: [Sound], clips: [Clip], overlays: [OverlayClip], oldClips: [Clip],
                              nextId: Int64) -> [Sound] {
        var list: [Sound] = sounds.compactMap { s in
            guard s.linked, let owner = s.from else { return s }
            var n = s
            if let i = clips.firstIndex(where: { $0.id == owner }) {
                let c = clips[i]
                guard c.soundDetached else { return nil }
                n.atMs = Timeline.startOf(clips, i)
                n.startMs = c.startMs
                n.endMs = c.endMs
                n.url = c.url
                n.sourceMs = c.sourceMs
                n.reversed = c.reversed
            } else if let o = overlays.first(where: { $0.id == owner }) {
                guard o.soundDetached else { return nil }
                n.atMs = o.atMs
                n.startMs = o.startMs
                n.endMs = o.endMs
                n.url = o.url
                n.sourceMs = o.sourceMs
                n.reversed = o.reversed
            } else {
                return nil
            }
            return n
        }
        var id = nextId
        let oldIds = Set(oldClips.map(\.id))
        for (i, c) in clips.enumerated() where c.soundDetached && !oldIds.contains(c.id) {
            // A new piece of a clip whose sound was detached and linked (what split makes).
            guard !list.contains(where: { $0.from == c.id }),
                  let parent = oldClips.first(where: { p in
                      p.url == c.url && p.reversed == c.reversed && p.soundDetached && p.startMs <= c.startMs && c.endMs <= p.endMs
                  }),
                  let twin = list.first(where: { $0.from == parent.id && $0.linked }) ?? sounds.first(where: { $0.from == parent.id && $0.linked })
            else { continue }
            list.append(Sound(id: id, url: c.url, sourceMs: c.sourceMs, startMs: c.startMs, endMs: c.endMs,
                              atMs: Timeline.startOf(clips, i), lane: twin.lane, volume: twin.volume,
                              from: c.id, linked: true, reversed: c.reversed))
            id += 1
        }
        return list
    }

    /// Fades never add up to more than the piece is long.
    public static func clampFades(_ s: Sound) -> Sound {
        var n = s
        n.fadeInMs = min(max(n.fadeInMs, 0), OverlayLook.maxFadeMs)
        n.fadeOutMs = min(max(n.fadeOutMs, 0), OverlayLook.maxFadeMs)
        let total = n.fadeInMs + n.fadeOutMs
        if total > n.lengthMs, total > 0 {
            n.fadeInMs = n.fadeInMs * n.lengthMs / total
            n.fadeOutMs = n.lengthMs - n.fadeInMs
        }
        return n
    }

    /// The default box for a clip lifted into an overlay: `look`'s size and style, placed in the
    /// top right unless `look` came from a template (then where the template put it).
    public static func liftedLook(_ look: OverlayLook?) -> OverlayLook { look ?? OverlayLook() }
}

/// Where Instagram Reels and TikTok leave the picture clear of their buttons and captions, as
/// fractions of the 9:16 frame: the stricter of the two on every side.
public enum SafeZone {
    public static let left = 60.0 / 1080
    public static let right = 1 - 140.0 / 1080
    public static let top = 250.0 / 1920
    public static let bottom = 1 - 480.0 / 1920

    /// Snaps a box centred at `x`,`y` (`w`×`h`, all fractions of the frame) onto a safe-zone line
    /// when an edge is within `reach` of it (`reachX`/`reachY` in frame fractions). Returns the new
    /// centre and which lines it snapped to.
    public static func magnet(x: Double, y: Double, w: Double, h: Double, reachX: Double, reachY: Double)
        -> (x: Double, y: Double, snapped: Set<Edge>)
    {
        var nx = x, ny = y
        var snapped: Set<Edge> = []
        if abs((x - w / 2) - left) < reachX { nx = left + w / 2; snapped.insert(.left) }
        else if abs((x + w / 2) - right) < reachX { nx = right - w / 2; snapped.insert(.right) }
        if abs((y - h / 2) - top) < reachY { ny = top + h / 2; snapped.insert(.top) }
        else if abs((y + h / 2) - bottom) < reachY { ny = bottom - h / 2; snapped.insert(.bottom) }
        return (nx, ny, snapped)
    }

    /// Which lines a box centred at `x`,`y` crosses (it pokes out of the safe zone there).
    public static func outside(x: Double, y: Double, w: Double, h: Double, slack: Double = 0.001) -> Set<Edge> {
        var out: Set<Edge> = []
        if x - w / 2 < left - slack { out.insert(.left) }
        if x + w / 2 > right + slack { out.insert(.right) }
        if y - h / 2 < top - slack { out.insert(.top) }
        if y + h / 2 > bottom + slack { out.insert(.bottom) }
        return out
    }

    public enum Edge: Hashable, Sendable { case left, right, top, bottom }
}
