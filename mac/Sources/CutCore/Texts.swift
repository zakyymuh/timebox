import Foundation

/// A text box on the video. `x`/`y` are where its centre sits, as fractions of the 9:16 frame
/// (0...1, y down), and `size` is its font size as a fraction of the frame height, so the preview
/// and the 1080×1920 export agree whatever their pixel size. The same model as the phone app.
public struct TextBox: Equatable, Codable, Identifiable, Sendable {
    public var id: Int64
    public var text: String
    public var startMs: Int64
    public var endMs: Int64
    public var x: Double
    public var y: Double
    public var size: Double
    /// A `Fonts` number.
    public var font: Int
    /// A `Fonts.weights` index: 0 Regular, 1 Medium, 2 Bold.
    public var weight: Int
    /// 0xAARRGGBB.
    public var color: UInt32
    /// 0 none, 1 solid dark box, 2 highlight box in the text colour.
    public var background: Int

    public init(id: Int64, text: String = "", startMs: Int64 = 0, endMs: Int64 = Texts.defaultMs,
                x: Double = 0.5, y: Double = 0.4, size: Double = 0.045, font: Int = 0, weight: Int = 1,
                color: UInt32 = 0xFFFF_FFFF, background: Int = 0) {
        self.id = id
        self.text = text
        self.startMs = startMs
        self.endMs = endMs
        self.x = x
        self.y = y
        self.size = size
        self.font = font
        self.weight = weight
        self.color = color
        self.background = background
    }

    public var lengthMs: Int64 { endMs - startMs }
    public func shows(at ms: Int64) -> Bool { ms >= startMs && ms < endMs }
}

/// The bundled fonts, by number. The numbers are stored in drafts, so they never change; `order`
/// is how they're shown.
public enum Fonts {
    public static let inter = 0
    public static let bebas = 1
    public static let playfair = 2
    public static let caveat = 3
    public static let montserrat = 4
    public static let poppins = 5
    public static let oswald = 6
    public static let count = 7

    public static let order = [inter, montserrat, poppins, oswald, bebas, playfair, caveat]
    public static let names = ["Inter", "Bebas Neue", "Playfair", "Caveat", "Montserrat", "Poppins", "Oswald"]

    /// Regular, Medium, Bold.
    public static let weights = [400, 500, 700]
    public static let weightNames = ["Regular", "Medium", "Bold"]

    /// Bebas Neue comes in one weight only.
    public static func hasWeights(_ font: Int) -> Bool { font != bebas }
}

/// The rules for the text track. Every edit returns a new list; boxes stay inside the video.
public enum Texts {
    public static let defaultMs: Int64 = 3000
    public static let minMs: Int64 = 100
    public static let minSize = 0.015
    public static let maxSize = 0.25

    /// A new box at `atMs`, 3 s long (less near the end), in the middle of the frame.
    public static func add(_ texts: [TextBox], id: Int64, atMs: Int64, totalMs: Int64, text: String = "") -> [TextBox] {
        guard totalMs >= minMs else { return texts }
        let start = min(max(atMs, 0), totalMs - minMs)
        return texts + [TextBox(id: id, text: text, startMs: start, endMs: min(start + defaultMs, totalMs))]
    }

    public static func update(_ texts: [TextBox], id: Int64, _ change: (inout TextBox) -> Void) -> [TextBox] {
        texts.map { t in
            guard t.id == id else { return t }
            var next = t
            change(&next)
            return clamp(next)
        }
    }

    public static func remove(_ texts: [TextBox], id: Int64) -> [TextBox] { texts.filter { $0.id != id } }

    /// New start and end for box `id`, kept inside the video and at least `minMs` long.
    public static func trim(_ texts: [TextBox], id: Int64, startMs: Int64, endMs: Int64, totalMs: Int64,
                            right: Bool = false) -> [TextBox] {
        texts.map { t in
            guard t.id == id else { return t }
            // With its end handle dragged, the start stays put at the shortest.
            let floor = right ? max(startMs, 0) + minMs : minMs
            let end = min(max(endMs, min(floor, totalMs)), totalMs)
            let start = min(max(startMs, 0), max(0, end - minMs))
            var next = t
            next.startMs = start
            next.endMs = end
            return next
        }
    }

    /// Moves box `id` to start at `startMs`, keeping its length.
    public static func moveTo(_ texts: [TextBox], id: Int64, startMs: Int64, totalMs: Int64) -> [TextBox] {
        texts.map { t in
            guard t.id == id else { return t }
            let length = min(t.lengthMs, totalMs)
            let start = min(max(startMs, 0), max(0, totalMs - length))
            var next = t
            next.startMs = start
            next.endMs = start + length
            return next
        }
    }

    /// Splits box `id` at `atMs` into two; nothing when a half would be under `minMs`.
    public static func split(_ texts: [TextBox], id: Int64, atMs: Int64, newId: Int64) -> [TextBox] {
        guard let t = texts.first(where: { $0.id == id }),
              atMs - t.startMs >= minMs, t.endMs - atMs >= minMs else { return texts }
        return texts.flatMap { b -> [TextBox] in
            guard b.id == id else { return [b] }
            var first = b, second = b
            first.endMs = atMs
            second.id = newId
            second.startMs = atMs
            return [first, second]
        }
    }

    /// A copy of box `id` right after it (or at the same time when there's no room).
    public static func copy(_ texts: [TextBox], id: Int64, newId: Int64, totalMs: Int64) -> [TextBox] {
        guard let t = texts.first(where: { $0.id == id }) else { return texts }
        let start = t.endMs + t.lengthMs <= totalMs ? t.endMs : t.startMs
        var copy = t
        copy.id = newId
        copy.startMs = start
        copy.endMs = start + t.lengthMs
        return texts + [copy]
    }

    public static func visible(_ texts: [TextBox], atMs: Int64) -> [TextBox] { texts.filter { $0.shows(at: atMs) } }

    /// After the video got shorter: boxes past the end go, boxes over the end are cut.
    public static func fit(_ texts: [TextBox], totalMs: Int64) -> [TextBox] {
        texts.filter { $0.startMs <= totalMs - minMs }.map { t in
            var next = t
            next.endMs = min(t.endMs, totalMs)
            return next
        }
    }

    private static func clamp(_ t: TextBox) -> TextBox {
        var b = t
        b.x = min(max(b.x, 0), 1)
        b.y = min(max(b.y, 0), 1)
        b.size = min(max(b.size, minSize), maxSize)
        b.font = min(max(b.font, 0), Fonts.count - 1)
        b.weight = min(max(b.weight, 0), Fonts.weights.count - 1)
        b.background = min(max(b.background, 0), 2)
        return b
    }
}
