import Foundation

/// A word as the speech recogniser gives it: seconds from the start of the clip.
public struct RawWord: Equatable, Sendable {
    public let text: String
    public let start: Double
    public let end: Double
    public init(_ text: String, _ start: Double, _ end: Double) {
        self.text = text
        self.start = start
        self.end = end
    }
}

/// One spoken word, in ms on the whole timeline.
public struct Word: Equatable, Codable, Sendable {
    public var text: String
    public var startMs: Int64
    public var endMs: Int64
    public init(_ text: String, _ startMs: Int64, _ endMs: Int64) {
        self.text = text
        self.startMs = startMs
        self.endMs = endMs
    }
}

/// One caption line: a few words shown together from `startMs` to `endMs`.
public struct Caption: Equatable, Codable, Identifiable, Sendable {
    public var id: Int64
    public var words: [Word]
    public var startMs: Int64
    public var endMs: Int64
    /// This line's own look (font, weight, colours, box, spoken-word effect), else the shared one.
    public var style: CaptionStyle?
    public init(id: Int64, words: [Word], startMs: Int64, endMs: Int64, style: CaptionStyle? = nil) {
        self.id = id
        self.words = words
        self.startMs = startMs
        self.endMs = endMs
        self.style = style
    }

    public var text: String { words.map(\.text).joined(separator: " ") }
    public func shows(at ms: Int64) -> Bool { ms >= startMs && ms < endMs }

    /// Which word is being said at `ms`: the last one that has started, or -1 before the line.
    public func spoken(at ms: Int64) -> Int {
        guard ms >= startMs else { return -1 }
        return words.lastIndex { $0.startMs <= ms } ?? -1
    }
}

/// How the spoken word stands out, besides its colour.
public enum SpokenEffect {
    public static let none = 0
    /// A rounded box behind it in the highlight colour.
    public static let pill = 1
    /// It grows a little while it's said.
    public static let pop = 2
    public static let names = ["None", "Pill", "Pop"]
}

/// How every caption looks (and, as a line's own `style`, how one line looks).
public struct CaptionStyle: Equatable, Codable, Sendable {
    /// A `Fonts` number, the same fonts as text boxes.
    public var font: Int
    /// A `Fonts.weights` index.
    public var weight: Int
    /// A dark box behind the words instead of a shadow.
    public var box: Bool
    public var color: UInt32
    public var highlight: UInt32
    public var highlightOn: Bool
    /// The last preset picked: 0 top, 1 middle, 2 bottom (the lower third); -1 once dragged.
    public var position: Int
    /// Words per line: 0 is 2–3, 1 is 3–5, 2 is 6+.
    public var perLine: Int
    /// Where the middle of every caption sits, as fractions of the frame.
    public var x: Double
    public var y: Double
    /// A `SpokenEffect`.
    public var effect: Int

    public init(font: Int = 0, weight: Int = 2, box: Bool = false, color: UInt32 = 0xFFFF_FFFF,
                highlight: UInt32 = 0xFFFD_E047, highlightOn: Bool = true, position: Int = 2, perLine: Int = 1,
                x: Double = 0.5, y: Double? = nil, effect: Int = SpokenEffect.none) {
        self.font = font
        self.weight = weight
        self.box = box
        self.color = color
        self.highlight = highlight
        self.highlightOn = highlightOn
        self.position = position
        self.perLine = perLine
        self.x = x
        self.y = y ?? Self.presetY(position)
        self.effect = effect
    }

    enum CodingKeys: String, CodingKey {
        case font, weight, box, color, highlight, highlightOn, position, perLine, x, y, effect
    }

    /// Older drafts and templates have only the preset `position`.
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.init(font: try c.decode(Int.self, forKey: .font), weight: try c.decode(Int.self, forKey: .weight),
                  box: try c.decode(Bool.self, forKey: .box), color: try c.decode(UInt32.self, forKey: .color),
                  highlight: try c.decode(UInt32.self, forKey: .highlight), highlightOn: try c.decode(Bool.self, forKey: .highlightOn),
                  position: try c.decode(Int.self, forKey: .position), perLine: try c.decode(Int.self, forKey: .perLine),
                  x: try c.decodeIfPresent(Double.self, forKey: .x) ?? 0.5, y: try c.decodeIfPresent(Double.self, forKey: .y),
                  effect: try c.decodeIfPresent(Int.self, forKey: .effect) ?? SpokenEffect.none)
    }

    public static func presetY(_ position: Int) -> Double { position == 0 ? 0.2 : position == 1 ? 0.5 : 0.74 }

    /// Top, middle or bottom, centred.
    public mutating func preset(_ position: Int) {
        self.position = position
        x = 0.5
        y = Self.presetY(position)
    }

    /// The look of `caption`: its own line style (if any) on this shared one. Where it sits and
    /// how many words go on a line always come from here.
    public func look(for caption: Caption) -> CaptionStyle {
        guard let own = caption.style else { return self }
        var s = self
        s.font = own.font
        s.weight = own.weight
        s.box = own.box
        s.color = own.color
        s.highlight = own.highlight
        s.highlightOn = own.highlightOn
        s.effect = own.effect
        return s
    }

    /// This (a line's own look) with whatever changed from `old` to `new` in the shared look
    /// changed the same way: a change made to all lines reaches lines with their own look too.
    public func carrying(from old: CaptionStyle, to new: CaptionStyle) -> CaptionStyle {
        var s = self
        if old.font != new.font { s.font = new.font }
        if old.weight != new.weight { s.weight = new.weight }
        if old.box != new.box { s.box = new.box }
        if old.color != new.color { s.color = new.color }
        if old.highlight != new.highlight { s.highlight = new.highlight }
        if old.highlightOn != new.highlightOn { s.highlightOn = new.highlightOn }
        if old.effect != new.effect { s.effect = new.effect }
        return s
    }

    /// Whether `other` looks the same (ignoring where it sits and words per line).
    public func sameLook(_ other: CaptionStyle) -> Bool {
        font == other.font && weight == other.weight && box == other.box && color == other.color
            && highlight == other.highlight && highlightOn == other.highlightOn && effect == other.effect
    }

    /// Font size as a fraction of the frame height.
    public var size: Double { font == Fonts.bebas || font == Fonts.oswald ? 0.05 : 0.04 }
}

/// The rules for auto captions. Lines are kept in time order and never overlap; every edit returns
/// a new list. The same rules as the phone app.
public enum Captions {
    public static let minMs: Int64 = 100
    /// A silence this long always starts a new line.
    public static let pauseMs: Int64 = 700
    /// A line stays up this long after its last word (unless the next line starts first).
    public static let holdMs: Int64 = 300

    static let ranges: [ClosedRange<Int>] = [2...3, 3...5, 6...8]

    /// The recogniser's words for one clip, moved to where that clip sits on the timeline.
    public static func place(_ raw: [RawWord], offsetMs: Int64, lengthMs: Int64) -> [Word] {
        raw.compactMap { r in
            let text = r.text.trimmingCharacters(in: .whitespacesAndNewlines)
            let start = min(max(Int64(r.start * 1000), 0), lengthMs)
            let end = min(max(Int64(r.end * 1000), start), lengthMs)
            if text.isEmpty || start >= lengthMs { return nil }
            return Word(text, offsetMs + start, offsetMs + end)
        }
    }

    /// Groups `words` into lines of `perLine`'s size, breaking at pauses and sentence ends.
    public static func chunk(_ words: [Word], perLine: Int, firstId: Int64) -> [Caption] {
        let range = ranges[min(max(perLine, 0), ranges.count - 1)]
        var groups: [[Word]] = []
        var line: [Word] = []
        for word in words {
            if let prev = line.last {
                let last = prev.text.last.map(String.init) ?? ""
                let breakHere = line.count >= range.upperBound
                    || word.startMs - prev.endMs >= pauseMs
                    || (".?!".contains(last) && !last.isEmpty && line.count >= 2)
                    || (",;:".contains(last) && !last.isEmpty && line.count >= range.lowerBound)
                if breakHere {
                    groups.append(line)
                    line = []
                }
            }
            line.append(word)
        }
        if !line.isEmpty { groups.append(line) }
        return groups.enumerated().map { i, g in
            let next = i + 1 < groups.count ? groups[i + 1][0].startMs : Int64.max
            return Caption(id: firstId + Int64(i), words: g, startMs: g[0].startMs, endMs: min(g[g.count - 1].endMs + holdMs, next))
        }
    }

    /// The same words in lines of a new size; edits to the words are kept, line trims aren't.
    public static func rechunk(_ captions: [Caption], perLine: Int, firstId: Int64) -> [Caption] {
        chunk(captions.flatMap(\.words), perLine: perLine, firstId: firstId)
    }

    /// Line `id` now says `text`; its time is shared evenly between the new words.
    public static func retype(_ captions: [Caption], id: Int64, text: String) -> [Caption] {
        captions.map { c in
            guard c.id == id else { return c }
            let parts = text.split(whereSeparator: \.isWhitespace).map(String.init)
            let each = parts.isEmpty ? 0 : (c.endMs - c.startMs) / Int64(parts.count)
            var next = c
            next.words = parts.enumerated().map { i, p in
                Word(p, c.startMs + Int64(i) * each, i == parts.count - 1 ? c.endMs : c.startMs + Int64(i + 1) * each)
            }
            return next
        }
    }

    /// Line `id` becomes two, the second starting at word `at`.
    public static func split(_ captions: [Caption], id: Int64, at: Int, newId: Int64) -> [Caption] {
        guard let c = captions.first(where: { $0.id == id }), at > 0, at < c.words.count else { return captions }
        let cut = min(max(c.words[at].startMs, c.startMs), c.endMs)
        return captions.flatMap { x -> [Caption] in
            guard x.id == id else { return [x] }
            var first = c
            first.words = Array(c.words.prefix(at))
            first.endMs = cut
            return [first, Caption(id: newId, words: Array(c.words.dropFirst(at)), startMs: cut, endMs: c.endMs, style: c.style)]
        }
    }

    /// Line `id` joins the line before it.
    public static func mergeUp(_ captions: [Caption], id: Int64) -> [Caption] {
        guard let i = captions.firstIndex(where: { $0.id == id }), i > 0 else { return captions }
        var merged = captions[i - 1]
        merged.words += captions[i].words
        merged.endMs = captions[i].endMs
        var list = captions
        list.replaceSubrange((i - 1)...i, with: [merged])
        return list
    }

    /// New start and end for line `id`, kept between its neighbours and at least `minMs` long.
    /// With `right` (its end handle dragged) the start stays put at the shortest.
    public static func trim(_ captions: [Caption], id: Int64, startMs: Int64, endMs: Int64, totalMs: Int64,
                            right: Bool = false) -> [Caption] {
        guard let i = captions.firstIndex(where: { $0.id == id }) else { return captions }
        let lo = i > 0 ? captions[i - 1].endMs : 0
        let hi = i + 1 < captions.count ? captions[i + 1].startMs : totalMs
        let floor = right ? min(max(startMs, lo) + minMs, hi) : min(lo + minMs, hi)
        let end = min(max(endMs, floor), hi)
        let start = min(max(startMs, lo), max(lo, end - minMs))
        var list = captions
        list[i].startMs = start
        list[i].endMs = end
        return list
    }

    public static func remove(_ captions: [Caption], id: Int64) -> [Caption] { captions.filter { $0.id != id } }

    /// The line showing at `ms`, if any.
    public static func at(_ captions: [Caption], _ ms: Int64) -> Caption? { captions.first { $0.shows(at: ms) } }

    /// After the video got shorter: lines past the end go, a line over the end is cut.
    public static func fit(_ captions: [Caption], totalMs: Int64) -> [Caption] {
        captions.filter { $0.startMs <= totalMs - minMs }.map { c in
            var next = c
            next.endMs = min(c.endMs, totalMs)
            return next
        }
    }
}

extension Captions {
    /// After the clips were reordered, trimmed, split or deleted: every word moves to where its
    /// footage now plays. Words whose footage was cut out go, and so do lines left empty. A line
    /// keeps its own length (so manual retimes survive) but never runs into the next one.
    public static func follow(_ captions: [Caption], from old: [Clip], to new: [Clip]) -> [Caption] {
        guard !captions.isEmpty, old != new else { return captions }
        func place(_ ms: Int64) -> Int64? {
            guard ms >= 0, ms < Timeline.totalMs(old), let spot = Timeline.locate(old, ms) else { return nil }
            let was = old[spot.index]
            let covers = { (c: Clip) in
                c.url == was.url && c.reversed == was.reversed && c.startMs <= spot.sourceMs && spot.sourceMs < c.endMs
            }
            // The same clip if it's still there; else the piece of it a split made.
            guard let j = new.firstIndex(where: { $0.id == was.id && covers($0) }) ?? new.firstIndex(where: covers)
            else { return nil }
            return Timeline.startOf(new, j) + spot.sourceMs - new[j].startMs
        }
        var lines: [Caption] = captions.compactMap { c in
            let words = c.words.compactMap { w -> Word? in
                guard let start = place(w.startMs) else { return nil }
                return Word(w.text, start, start + max(0, w.endMs - w.startMs))
            }
            guard let first = words.first else { return nil }
            let start = min(place(c.startMs) ?? first.startMs, first.startMs)
            return Caption(id: c.id, words: words, startMs: start, endMs: start + max(minMs, c.endMs - c.startMs), style: c.style)
        }
        lines.sort { $0.startMs < $1.startMs }
        for i in lines.indices.dropLast() where lines[i].endMs > lines[i + 1].startMs {
            lines[i].endMs = lines[i + 1].startMs
        }
        return fit(lines.filter { $0.endMs > $0.startMs }, totalMs: Timeline.totalMs(new))
    }
}
