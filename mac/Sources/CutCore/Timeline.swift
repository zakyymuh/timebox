import Foundation

/// One clip on the timeline: a piece of a source video, from `startMs` to `endMs` of it.
/// Several clips can come from the same source (that's what split makes).
public struct Clip: Equatable, Identifiable, Codable, Sendable {
    public var id: Int64
    /// The source file.
    public var url: URL
    public var sourceMs: Int64
    public var startMs: Int64
    public var endMs: Int64
    public var frameRate: Float
    /// Display size of the source, after its rotation metadata.
    public var width: Int
    public var height: Int
    public var framing: Framing
    /// 0...2, 1 = as filmed.
    public var volume: Float
    public var muted: Bool
    /// Its sound was detached onto an audio lane, so the clip itself plays silent.
    public var soundDetached: Bool
    /// Brightness, contrast and the other colour settings.
    public var adjust: Adjust

    public init(id: Int64, url: URL, sourceMs: Int64, startMs: Int64 = 0, endMs: Int64? = nil,
                frameRate: Float = 30, width: Int = 1080, height: Int = 1920,
                framing: Framing = Framing(), volume: Float = 1, muted: Bool = false, soundDetached: Bool = false,
                adjust: Adjust = Adjust()) {
        self.id = id
        self.url = url
        self.sourceMs = sourceMs
        self.startMs = startMs
        self.endMs = endMs ?? sourceMs
        self.frameRate = frameRate
        self.width = width
        self.height = height
        self.framing = framing
        self.volume = volume
        self.muted = muted
        self.soundDetached = soundDetached
        self.adjust = adjust
    }

    enum CodingKeys: String, CodingKey {
        case id, url, sourceMs, startMs, endMs, frameRate, width, height, framing, volume, muted, soundDetached, adjust
    }

    /// Older drafts have no `soundDetached` or `adjust`.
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
        framing = try c.decode(Framing.self, forKey: .framing)
        volume = try c.decode(Float.self, forKey: .volume)
        muted = try c.decode(Bool.self, forKey: .muted)
        soundDetached = try c.decodeIfPresent(Bool.self, forKey: .soundDetached) ?? false
        adjust = try c.decodeIfPresent(Adjust.self, forKey: .adjust) ?? Adjust()
    }

    /// What the sound is played at: 0 when muted or detached.
    public var gain: Float { muted || soundDetached ? 0 : min(max(volume, 0), 2) }

    public var lengthMs: Int64 { endMs - startMs }
}

/// Where a timeline time falls: which clip, and how far into its source.
public struct Spot: Equatable, Sendable {
    public let index: Int
    public let sourceMs: Int64
    public init(_ index: Int, _ sourceMs: Int64) {
        self.index = index
        self.sourceMs = sourceMs
    }
}

/// The rules for the clip list. Every edit returns a new list and never breaks these: each clip
/// is at least `minClipMs` long and stays inside its source. The same rules as the phone app.
public enum Timeline {
    /// Shorter than this and a clip can't be seen or grabbed on the timeline.
    public static let minClipMs: Int64 = 300

    public static func totalMs(_ clips: [Clip]) -> Int64 { clips.reduce(0) { $0 + $1.lengthMs } }

    /// Where clip `index` begins on the joined video.
    public static func startOf(_ clips: [Clip], _ index: Int) -> Int64 {
        clips.prefix(max(0, index)).reduce(0) { $0 + $1.lengthMs }
    }

    /// Moves clip `from` to position `to`. Out-of-range positions change nothing.
    public static func move(_ clips: [Clip], from: Int, to: Int) -> [Clip] {
        guard clips.indices.contains(from), clips.indices.contains(to), from != to else { return clips }
        var list = clips
        list.insert(list.remove(at: from), at: to)
        return list
    }

    public static func remove(_ clips: [Clip], _ index: Int) -> [Clip] {
        guard clips.indices.contains(index) else { return clips }
        var list = clips
        list.remove(at: index)
        return list
    }

    /// Sets clip `index` to play `startMs`..`endMs` of its source, clamped to the source and kept
    /// at least `minClipMs` long. When the two would cross, the start gives way.
    public static func trim(_ clips: [Clip], _ index: Int, startMs: Int64, endMs: Int64) -> [Clip] {
        guard clips.indices.contains(index) else { return clips }
        var list = clips
        let clip = list[index]
        let minimum = min(minClipMs, clip.sourceMs)
        let end = min(max(endMs, minimum), clip.sourceMs)
        let start = min(max(startMs, 0), end - minimum)
        list[index].startMs = start
        list[index].endMs = end
        return list
    }

    /// Splits the clip under `atMs` into two, the second getting `newId`. Nothing happens when
    /// either half would be shorter than `minClipMs`.
    public static func split(_ clips: [Clip], atMs: Int64, newId: Int64) -> [Clip] {
        guard let spot = locate(clips, atMs) else { return clips }
        let clip = clips[spot.index]
        let cut = spot.sourceMs
        guard cut - clip.startMs >= minClipMs, clip.endMs - cut >= minClipMs else { return clips }
        var list = clips
        list[spot.index].endMs = cut
        var second = clip
        second.id = newId
        second.startMs = cut
        list.insert(second, at: spot.index + 1)
        return list
    }

    /// Which clip plays at `atMs`, and where in its source. A time exactly on a cut belongs to
    /// the clip that starts there; times past the end land on the last frame.
    public static func locate(_ clips: [Clip], _ atMs: Int64) -> Spot? {
        guard let last = clips.last else { return nil }
        var left = max(atMs, 0)
        for (i, c) in clips.enumerated() {
            if left < c.lengthMs { return Spot(i, c.startMs + left) }
            left -= c.lengthMs
        }
        return Spot(clips.count - 1, last.endMs)
    }
}

/// What every export is: one fixed, Instagram-ready shape, so there's no settings screen.
public enum ExportSpec {
    public static let width = 1080
    public static let height = 1920
    public static let videoBitrate = 15_000_000

    /// 60 only when every clip was filmed at 60 (they report 50 to 60); else 30.
    public static func frameRate(_ clips: [Clip]) -> Int {
        !clips.isEmpty && clips.allSatisfy { $0.frameRate >= 50 } ? 60 : 30
    }
}
