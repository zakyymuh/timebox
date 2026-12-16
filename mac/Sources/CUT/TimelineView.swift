import SwiftUI
import CutCore

/// The clips laid end to end under a playhead fixed in the middle. Dragging decides by where it
/// starts: a trim handle of the selected clip trims, a clip reorders (a click selects), anything
/// else scrubs. A click on the ruler jumps there. Pinch or ⌘-scroll zooms; two-finger scroll scrubs.
struct TimelineView: View {
    @Bindable var editor: Editor

    @State private var drag: Drag?
    /// Moves the drawing without moving the playhead (left trims keep the right edge still).
    @State private var shiftMs: Int64 = 0
    @State private var zoomFrom: CGFloat?

    private enum Drag {
        case scrub(fromMs: Int64, ruler: Bool)
        case press(index: Int, grab: CGFloat)
        case reorder(from: Int, to: Int, x: CGFloat, grab: CGFloat)
        case trim(index: Int, left: Bool, start: Int64, end: Int64)
    }

    private let rulerHeight: CGFloat = 22
    private let stripTop: CGFloat = 30
    private let stripHeight: CGFloat = 58
    private let handle: CGFloat = 10

    var body: some View {
        GeometryReader { geo in
            Canvas { ctx, size in draw(ctx, size) }
                .contentShape(Rectangle())
                .gesture(
                    DragGesture(minimumDistance: 0)
                        .onChanged { changed($0, width: geo.size.width) }
                        .onEnded { ended($0, width: geo.size.width) }
                )
                .simultaneousGesture(
                    MagnifyGesture()
                        .onChanged { v in
                            if zoomFrom == nil { zoomFrom = editor.pxPerSecond }
                            editor.pxPerSecond = min(max((zoomFrom ?? 60) * v.magnification, 6), 600)
                        }
                        .onEnded { _ in zoomFrom = nil }
                )
                .onHover { editor.timelineHovered = $0 }
        }
        .background(Palette.surface)
    }

    // MARK: Layout

    private var k: CGFloat { editor.pxPerSecond / 1000 }

    private func x(_ ms: Int64, width: CGFloat) -> CGFloat {
        width / 2 + CGFloat(ms - (editor.positionMs + shiftMs)) * k
    }

    private func ms(atX px: CGFloat, width: CGFloat) -> Int64 {
        editor.positionMs + shiftMs + Int64((px - width / 2) / k)
    }

    private func rect(_ index: Int, width: CGFloat) -> CGRect {
        let clips = editor.clips
        let start = x(Timeline.startOf(clips, index), width: width)
        return CGRect(x: start, y: stripTop, width: CGFloat(clips[index].lengthMs) * k, height: stripHeight)
    }

    /// Where the clips sit while one is dragged: the others close up, in their new order.
    private func reorderTarget(from: Int, fingerX: CGFloat, grab: CGFloat, width: CGFloat) -> Int {
        let clips = editor.clips
        let center = fingerX - grab + CGFloat(clips[from].lengthMs) * k / 2
        var left = x(0, width: width)
        var to = 0
        for (i, clip) in clips.enumerated() where i != from {
            let w = CGFloat(clip.lengthMs) * k
            if left + w / 2 < center { to += 1 }
            left += w
        }
        return to
    }

    // MARK: Drawing

    private func draw(_ ctx: GraphicsContext, _ size: CGSize) {
        drawRuler(ctx, size)
        let clips = editor.clips
        if case let .reorder(from, to, fx, grab) = drag {
            let order = Timeline.move(Array(clips.indices), from: from, to: to)
            var left = x(0, width: size.width)
            for i in order {
                let w = CGFloat(clips[i].lengthMs) * k
                if i != from {
                    drawClip(ctx, clips[i], CGRect(x: left, y: stripTop, width: w, height: stripHeight), size: size)
                }
                left += w
            }
            let lifted = CGRect(x: fx - grab, y: stripTop - 4, width: CGFloat(clips[from].lengthMs) * k, height: stripHeight)
            var shadow = ctx
            shadow.addFilter(.shadow(color: .black.opacity(0.3), radius: 6, y: 3))
            drawClip(shadow, clips[from], lifted, size: size, selected: true)
        } else {
            for i in clips.indices {
                drawClip(ctx, clips[i], rect(i, width: size.width), size: size, selected: i == editor.selected)
            }
        }
        // The playhead.
        let mid = (size.width / 2).rounded()
        ctx.fill(Path(CGRect(x: mid - 1, y: 4, width: 2, height: size.height - 8)), with: .color(Palette.ink))
        ctx.fill(Path(roundedRect: CGRect(x: mid - 5, y: 2, width: 10, height: 8), cornerRadius: 2), with: .color(Palette.ink))
    }

    private func drawRuler(_ ctx: GraphicsContext, _ size: CGSize) {
        let steps: [Int64] = [500, 1000, 2000, 5000, 10_000, 15_000, 30_000, 60_000, 120_000, 300_000]
        let step = steps.first { CGFloat($0) * k >= 70 } ?? 600_000
        let first = max(0, ms(atX: 0, width: size.width) / step * step)
        let last = min(editor.totalMs, ms(atX: size.width, width: size.width))
        var t = first
        while t <= last {
            let px = x(t, width: size.width)
            ctx.fill(Path(CGRect(x: px, y: rulerHeight - 6, width: 1, height: 6)), with: .color(Palette.muted))
            ctx.draw(Text(clock(t).replacingOccurrences(of: ".0", with: ""))
                        .font(.system(size: 10).monospacedDigit()).foregroundColor(Palette.muted),
                     at: CGPoint(x: px + 3, y: 8), anchor: .leading)
            // Half-way ticks.
            let half = x(t + step / 2, width: size.width)
            ctx.fill(Path(CGRect(x: half, y: rulerHeight - 3, width: 1, height: 3)), with: .color(Palette.muted.opacity(0.6)))
            t += step
        }
    }

    private func drawClip(_ ctx: GraphicsContext, _ clip: Clip, _ r: CGRect, size: CGSize, selected: Bool = false) {
        guard r.maxX >= -handle, r.minX <= size.width + handle else { return }
        let box = r.insetBy(dx: 1, dy: 0)
        let shape = Path(roundedRect: box, cornerRadius: 6)
        var c = ctx
        c.clip(to: shape)
        c.fill(shape, with: .color(Palette.muted.opacity(0.35)))

        // Filmstrip: tiles the shape of the clip, each showing the second it starts at.
        let aspect = min(max(CGFloat(clip.width) / CGFloat(max(clip.height, 1)), 0.5), 1.8)
        let tile = stripHeight * aspect
        let images = editor.frames[clip.url] ?? []
        var tx = box.minX
        if tx < -tile { tx += ((-tile - tx) / tile).rounded(.down) * tile }
        while tx < min(box.maxX, size.width) {
            let sourceMs = clip.startMs + Int64((tx - box.minX) / k)
            let second = Int(sourceMs / 1000)
            if images.indices.contains(second), let image = images[second] {
                c.draw(Image(decorative: image, scale: 1), in: CGRect(x: tx, y: box.minY, width: tile, height: box.height))
            }
            tx += tile
        }

        if selected {
            ctx.stroke(shape, with: .color(Palette.accent), lineWidth: 3)
            for left in [true, false] {
                let h = CGRect(x: left ? box.minX : box.maxX - handle, y: box.minY, width: handle, height: box.height)
                ctx.fill(Path(roundedRect: h, cornerRadius: 3), with: .color(Palette.accent))
                ctx.fill(Path(roundedRect: CGRect(x: h.midX - 1, y: h.midY - 8, width: 2, height: 16), cornerRadius: 1),
                         with: .color(.white))
            }
        }
    }

    // MARK: Dragging

    private func changed(_ v: DragGesture.Value, width: CGFloat) {
        let dx = v.translation.width
        if drag == nil { drag = begin(v.startLocation, width: width) }
        switch drag {
        case let .scrub(fromMs, _):
            if abs(dx) > 2 { editor.scrub(to: fromMs - Int64(dx / k)) }
        case let .press(index, grab):
            if abs(dx) > 4 {
                editor.pause()
                editor.select(index)
                drag = .reorder(from: index, to: index, x: v.location.x, grab: grab)
            }
        case let .reorder(from, _, _, grab):
            let to = reorderTarget(from: from, fingerX: v.location.x, grab: grab, width: width)
            drag = .reorder(from: from, to: to, x: v.location.x, grab: grab)
        case let .trim(index, left, start, end):
            let delta = Int64(dx / k)
            if left {
                editor.trim(index, startMs: start + delta, endMs: end, left: true)
                shiftMs = -(editor.clips[index].startMs - start)
            } else {
                editor.trim(index, startMs: start, endMs: end + delta, left: false)
            }
        case nil:
            break
        }
    }

    private func begin(_ at: CGPoint, width: CGFloat) -> Drag {
        if at.y < rulerHeight { return .scrub(fromMs: editor.positionMs, ruler: true) }
        if let s = editor.selected, editor.clips.indices.contains(s) {
            let r = rect(s, width: width)
            if r.minY...r.maxY ~= at.y {
                let left = abs(at.x - (r.minX + handle / 2)) <= handle
                let right = abs(at.x - (r.maxX - handle / 2)) <= handle
                if left || right {
                    editor.beginTrim(s)
                    let clip = editor.clips[s]
                    return .trim(index: s, left: left && !(right && at.x > r.midX), start: clip.startMs, end: clip.endMs)
                }
            }
        }
        for i in editor.clips.indices {
            let r = rect(i, width: width)
            if r.contains(at) { return .press(index: i, grab: at.x - r.minX) }
        }
        return .scrub(fromMs: editor.positionMs, ruler: false)
    }

    private func ended(_ v: DragGesture.Value, width: CGFloat) {
        let moved = abs(v.translation.width) > 2
        switch drag {
        case let .scrub(_, ruler):
            if !moved {
                if ruler { editor.scrub(to: ms(atX: v.location.x, width: width)) } else { editor.select(nil) }
            }
        case let .press(index, _):
            editor.select(editor.selected == index ? nil : index)
        case let .reorder(from, to, _, _):
            editor.move(from: from, to: to)
        case let .trim(index, left, _, _):
            shiftMs = 0
            editor.endTrim(index, left: left)
        case nil:
            break
        }
        drag = nil
    }
}

private extension Timeline {
    static func move(_ items: [Int], from: Int, to: Int) -> [Int] {
        guard items.indices.contains(from), items.indices.contains(to), from != to else { return items }
        var list = items
        list.insert(list.remove(at: from), at: to)
        return list
    }
}
