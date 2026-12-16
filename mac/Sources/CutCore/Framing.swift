import CoreGraphics
import Foundation

/// How one clip sits in the 9:16 frame: quarter turns plus a free angle, a zoom on top of "fill",
/// and where the 9:16 window sits inside the video (`panX`, `panY` in -1...1 of the room there is
/// to move). The same model as the phone app.
public struct Framing: Equatable, Codable, Sendable {
    public var quarterTurns: Int
    public var angle: Double
    public var zoom: Double
    public var panX: Double
    public var panY: Double

    public init(quarterTurns: Int = 0, angle: Double = 0, zoom: Double = 1, panX: Double = 0, panY: Double = 0) {
        self.quarterTurns = quarterTurns
        self.angle = angle
        self.zoom = zoom
        self.panX = panX
        self.panY = panY
    }

    /// Counterclockwise.
    public var totalDegrees: Double { Double(((quarterTurns % 4) + 4) % 4) * 90 + angle }
    public var isPlain: Bool { self == Framing() }
}

/// The 9:16 window on a rotated source, in source pixels with y up. `centerX`/`centerY` are
/// measured from the middle of the video.
public struct Window: Equatable, Sendable {
    public let degrees: Double
    public let boxW: Double
    public let boxH: Double
    public let centerX: Double
    public let centerY: Double
}

/// The crop/rotate rules. The window always lies fully inside the video: no empty corners.
public enum Frame {
    public static let aspect = 9.0 / 16.0
    public static let maxZoom = 5.0
    public static let maxAngle = 45.0

    /// `aspect` is the output's width over height: 9:16 for the main video, the box's for an overlay.
    public static func window(_ w: Int, _ h: Int, _ f: Framing, aspect: Double = Frame.aspect) -> Window {
        let r = f.totalDegrees * .pi / 180
        let c = abs(cos(r)), s = abs(sin(r))
        let W = Double(w), H = Double(h)
        // The biggest 9:16 box that fits inside the rotated w×h, then zoomed in.
        let fitH = min(W / (aspect * c + s), H / (aspect * s + c))
        let boxH = fitH / min(max(f.zoom, 1), maxZoom)
        let boxW = boxH * aspect
        let (dx, dy) = offset(W, H, boxW, boxH, c, s, f.panX, f.panY)
        let cr = cos(r), sr = sin(r)
        return Window(degrees: f.totalDegrees, boxW: boxW, boxH: boxH,
                      centerX: dx * cr - dy * sr, centerY: dx * sr + dy * cr)
    }

    /// Moves the window by (`outX`, `outY`) source pixels along the output's axes (y up), clamped
    /// so it stays inside the video.
    public static func panBy(_ w: Int, _ h: Int, _ f: Framing, outX: Double, outY: Double,
                             aspect: Double = Frame.aspect) -> Framing {
        let r = f.totalDegrees * .pi / 180
        let cr = cos(r), sr = sin(r)
        let mx = outX * cr + outY * sr
        let my = -outX * sr + outY * cr
        let win = window(w, h, f, aspect: aspect)
        let c = abs(cr), s = abs(sr)
        let W = Double(w), H = Double(h)
        let (roomX, roomY) = room(W, H, win.boxW, win.boxH, c, s)
        let (dx, dy) = offset(W, H, win.boxW, win.boxH, c, s, f.panX, f.panY)
        var next = f
        next.panX = roomX > 0 ? min(max((dx + mx) / roomX, -1), 1) : 0
        next.panY = roomY > 0 ? min(max((dy + my) / roomY, -1), 1) : 0
        return next
    }

    /// The free angle after a drag, in 0.5° steps, snapping to 0 near the middle.
    public static func angle(_ raw: Double) -> Double {
        let a = min(max(raw, -maxAngle), maxAngle)
        return abs(a) < 1 ? 0 : (a * 2).rounded() / 2
    }

    /// Takes an upright `display`-sized picture (y down, origin top-left) to the `out` frame:
    /// turned, cropped to the window and scaled to fill `out`.
    public static func transform(display: CGSize, _ f: Framing, out: CGSize) -> CGAffineTransform {
        let win = window(Int(display.width.rounded()), Int(display.height.rounded()), f,
                         aspect: out.height > 0 ? Double(out.width / out.height) : aspect)
        let scale = out.height / win.boxH
        return CGAffineTransform(translationX: -display.width / 2, y: -display.height / 2)
            // Counterclockwise on screen is a negative angle when y points down.
            .concatenating(CGAffineTransform(rotationAngle: -win.degrees * .pi / 180))
            .concatenating(CGAffineTransform(translationX: -win.centerX, y: win.centerY))
            .concatenating(CGAffineTransform(scaleX: scale, y: scale))
            .concatenating(CGAffineTransform(translationX: out.width / 2, y: out.height / 2))
    }

    private static func room(_ w: Double, _ h: Double, _ boxW: Double, _ boxH: Double, _ c: Double, _ s: Double)
        -> (Double, Double)
    {
        (max(0, w / 2 - (boxW * c + boxH * s) / 2), max(0, h / 2 - (boxW * s + boxH * c) / 2))
    }

    private static func offset(_ w: Double, _ h: Double, _ boxW: Double, _ boxH: Double, _ c: Double, _ s: Double,
                               _ panX: Double, _ panY: Double) -> (Double, Double)
    {
        let (roomX, roomY) = room(w, h, boxW, boxH, c, s)
        return (min(max(panX, -1), 1) * roomX, min(max(panY, -1), 1) * roomY)
    }
}
