/// A clip's colour and tone settings. Every value is 0 when untouched; the brightness, contrast,
/// saturation, warmth, highlights and shadows go -1...1, sharpen and vignette 0...1.
public struct Adjust: Equatable, Codable, Sendable {
    public var brightness: Double
    public var contrast: Double
    public var saturation: Double
    public var warmth: Double
    public var highlights: Double
    public var shadows: Double
    public var sharpen: Double
    public var vignette: Double

    public init(brightness: Double = 0, contrast: Double = 0, saturation: Double = 0, warmth: Double = 0,
                highlights: Double = 0, shadows: Double = 0, sharpen: Double = 0, vignette: Double = 0) {
        self.brightness = brightness
        self.contrast = contrast
        self.saturation = saturation
        self.warmth = warmth
        self.highlights = highlights
        self.shadows = shadows
        self.sharpen = sharpen
        self.vignette = vignette
    }

    enum CodingKeys: String, CodingKey {
        case brightness, contrast, saturation, warmth, highlights, shadows, sharpen, vignette
    }

    /// Any setting missing (from an older or newer draft) is left untouched.
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        func v(_ k: CodingKeys) throws -> Double { try c.decodeIfPresent(Double.self, forKey: k) ?? 0 }
        self.init(brightness: try v(.brightness), contrast: try v(.contrast), saturation: try v(.saturation),
                  warmth: try v(.warmth), highlights: try v(.highlights), shadows: try v(.shadows),
                  sharpen: try v(.sharpen), vignette: try v(.vignette))
    }

    public var isPlain: Bool { self == Adjust() }

    /// Each value kept in its range.
    public func clamped() -> Adjust {
        func two(_ x: Double) -> Double { min(max(x, -1), 1) }
        func one(_ x: Double) -> Double { min(max(x, 0), 1) }
        return Adjust(brightness: two(brightness), contrast: two(contrast), saturation: two(saturation),
                      warmth: two(warmth), highlights: two(highlights), shadows: two(shadows),
                      sharpen: one(sharpen), vignette: one(vignette))
    }
}
