import SwiftUI
import CutCore

/// The clips laid end to end under a playhead fixed in the middle, with a text lane and a caption
/// lane under them when there are any. Dragging decides by where it starts: a trim handle of the
/// selected item trims, a clip reorders, a text bar moves (a click selects), anything else scrubs.
/// A click on the ruler jumps there. Pinch or ⌘-scroll zooms; two-finger scroll scrubs.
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
        case text(id: Int64, startMs: Int64, moved: Bool)
        case textTrim(id: Int64, left: Bool, start: Int64, end: Int64)
        case caption(id: Int64)
        case captionTrim(id: Int64, left: Bool, start: Int64, end: Int64)
    }

    static let rulerHeight: CGFloat = 22
    static let stripTop: CGFloat = 30
    static let stripHeight: CGFloat = 58
    static let laneHeight: CGFloat = 22
    private let handle: CGFloat = 10

    static func height(_ editor: Editor) -> CGFloat {
        stripTop + stripHeight + 12 + CGFloat(rows(editor.texts).count) * (laneHeight + 4)
            + (editor.captions.isEmpty ? 0 : laneHeight + 6)
    }

    /// Text boxes that overlap in time go on separate rows.
    static func rows(_ texts: [TextBox]) -> (row: [Int64: Int], count: Int) {
        var ends: [Int64] = []
        var row: [Int64: Int] = [:]
        for t in texts.sorted(by: { ($0.startMs, $0.id) < ($1.startMs, $1.id) }) {
            if let free = ends.firstIndex(where: { $0 <= t.startMs }) {
                row[t.id] = free
                ends[free] = t.endMs
            } else {
                row[t.id] = ends.count
                ends.append(t.endMs)
            }
        }
        return (row, ends.count)
    }

    static let textColor = Color(hex: 0xF59E0B)
    static let captionColor = Color(hex: 0x22C55E)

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
        return CGRect(x: start, y: Self.stripTop, width: CGFloat(clips[index].lengthMs) * k, height: Self.stripHeight)
    }

    private func textY(_ id: Int64, _ rows: [Int64: Int]) -> CGFloat {
        Self.stripTop + Self.stripHeight + 8 + CGFloat(rows[id] ?? 0) * (Self.laneHeight + 4)
    }

    private var captionLaneY: CGFloat? {
        guard !editor.captions.isEmpty else { return nil }
        return Self.stripTop + Self.stripHeight + 8 + CGFloat(Self.rows(editor.texts).count) * (Self.laneHeight + 4)
    }

    private func bar(_ startMs: Int64, _ endMs: Int64, laneY: CGFloat, width: CGFloat) -> CGRect {
        let a = x(startMs, width: width)
        return CGRect(x: a, y: laneY, width: max(CGFloat(endMs - startMs) * k, 4), height: Self.laneHeight)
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
            var order = Array(clips.indices)
            order.insert(order.remove(at: from), at: to)
            var left = x(0, width: size.width)
            for i in order {
                let w = CGFloat(clips[i].lengthMs) * k
                if i != from {
                    drawClip(ctx, clips[i], CGRect(x: left, y: Self.stripTop, width: w, height: Self.stripHeight), size: size)
                }
                left += w
            }
            let lifted = CGRect(x: fx - grab, y: Self.stripTop - 4, width: CGFloat(clips[from].lengthMs) * k, height: Self.stripHeight)
            var shadow = ctx
            shadow.addFilter(.shadow(color: .black.opacity(0.3), radius: 6, y: 3))
            drawClip(shadow, clips[from], lifted, size: size, selected: true)
        } else {
            for i in clips.indices {
                drawClip(ctx, clips[i], rect(i, width: size.width), size: size, selected: i == editor.selected)
            }
        }
        let rows = Self.rows(editor.texts).row
        for t in editor.texts {
            let label = t.text.isEmpty ? "Text" : t.text.replacingOccurrences(of: "\n", with: " ")
            drawBar(ctx, bar(t.startMs, t.endMs, laneY: textY(t.id, rows), width: size.width), label: label,
                    color: Self.textColor, selected: editor.selectedText == t.id, size: size)
        }
        if let y = captionLaneY {
            for c in editor.captions {
                drawBar(ctx, bar(c.startMs, c.endMs, laneY: y, width: size.width), label: c.text,
                        color: Self.captionColor, selected: editor.captionsOpen && editor.selectedCaption == c.id, size: size)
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
            ctx.fill(Path(CGRect(x: px, y: Self.rulerHeight - 6, width: 1, height: 6)), with: .color(Palette.muted))
            ctx.draw(Text(clock(t).replacingOccurrences(of: ".0", with: ""))
                        .font(.system(size: 10).monospacedDigit()).foregroundColor(Palette.muted),
                     at: CGPoint(x: px + 3, y: 8), anchor: .leading)
            let half = x(t + step / 2, width: size.width)
            ctx.fill(Path(CGRect(x: half, y: Self.rulerHeight - 3, width: 1, height: 3)), with: .color(Palette.muted.opacity(0.6)))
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
        let tile = Self.stripHeight * aspect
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
        // Little marks for what was changed on this clip.
        var marks: [String] = []
        if !clip.framing.isPlain { marks.append("crop") }
        if clip.muted { marks.append("speaker.slash.fill") } else if clip.volume != 1 { marks.append("speaker.wave.2.fill") }
        for (n, mark) in marks.enumerated() {
            let p = CGPoint(x: box.minX + 14 + CGFloat(n) * 18, y: box.maxY - 11)
            c.fill(Path(ellipseIn: CGRect(x: p.x - 8, y: p.y - 8, width: 16, height: 16)), with: .color(.black.opacity(0.55)))
            var icon = c.resolve(Image(systemName: mark))
            icon.shading = .color(.white)
            c.draw(icon, in: CGRect(x: p.x - 5, y: p.y - 5, width: 10, height: 10))
        }

        if selected { drawSelection(ctx, shape, box) }
    }

    private func drawSelection(_ ctx: GraphicsContext, _ shape: Path, _ box: CGRect) {
        ctx.stroke(shape, with: .color(Palette.accent), lineWidth: 3)
        for left in [true, false] {
            let h = CGRect(x: left ? box.minX : box.maxX - handle, y: box.minY, width: handle, height: box.height)
            ctx.fill(Path(roundedRect: h, cornerRadius: 3), with: .color(Palette.accent))
            ctx.fill(Path(roundedRect: CGRect(x: h.midX - 1, y: h.midY - min(8, box.height / 3), width: 2,
                                              height: min(16, box.height * 2 / 3)), cornerRadius: 1),
                     with: .color(.white))
        }
    }

    private func drawBar(_ ctx: GraphicsContext, _ r: CGRect, label: String, color: Color, selected: Bool, size: CGSize) {
        guard r.maxX >= -handle, r.minX <= size.width + handle else { return }
        let box = r.insetBy(dx: 1, dy: 0)
        let shape = Path(roundedRect: box, cornerRadius: 5)
        ctx.fill(shape, with: .color(color.opacity(selected ? 1 : 0.8)))
        var c = ctx
        c.clip(to: shape)
        c.draw(Text(label).font(.system(size: 11, weight: .medium)).foregroundColor(.white),
               at: CGPoint(x: max(box.minX, 0) + (selected ? handle + 4 : 6), y: box.midY), anchor: .leading)
        if selected { drawSelection(ctx, shape, box) }
    }

    // MARK: Dragging

    private func changed(_ v: DragGesture.Value, width: CGFloat) {
        let dx = v.translation.width
        if drag == nil { drag = begin(v.startLocation, width: width) }
        let delta = Int64(dx / k)
        switch drag {
        case let .scrub(fromMs, _):
            if abs(dx) > 2 { editor.scrub(to: fromMs - delta) }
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
            if left {
                editor.trim(index, startMs: start + delta, endMs: end, left: true)
                shiftMs = -(editor.clips[index].startMs - start)
            } else {
                editor.trim(index, startMs: start, endMs: end + delta, left: false)
            }
        case let .text(id, startMs, moved):
            if moved || abs(dx) > 4 {
                editor.moveTextOnTimeline(id, startMs: startMs + delta)
                drag = .text(id: id, startMs: startMs, moved: true)
            }
        case let .textTrim(id, left, start, end):
            editor.trimText(id, startMs: left ? start + delta : start, endMs: left ? end : end + delta)
        case let .captionTrim(id, left, start, end):
            editor.trimCaption(id, startMs: left ? start + delta : start, endMs: left ? end : end + delta)
        case .caption, nil:
            break
        }
    }

    private func nearEdge(_ at: CGPoint, _ r: CGRect) -> Bool? {
        guard r.minY...r.maxY ~= at.y else { return nil }
        let left = abs(at.x - (r.minX + handle / 2)) <= handle
        let right = abs(at.x - (r.maxX - handle / 2)) <= handle
        if left && right { return at.x < r.midX }
        return left ? true : right ? false : nil
    }

    private func begin(_ at: CGPoint, width: CGFloat) -> Drag {
        if at.y < Self.rulerHeight { return .scrub(fromMs: editor.positionMs, ruler: true) }
        let rows = Self.rows(editor.texts).row
        if let box = editor.selectedBox,
           let left = nearEdge(at, bar(box.startMs, box.endMs, laneY: textY(box.id, rows), width: width)) {
            return .textTrim(id: box.id, left: left, start: box.startMs, end: box.endMs)
        }
        if let t = editor.texts.last(where: { bar($0.startMs, $0.endMs, laneY: textY($0.id, rows), width: width).contains(at) }) {
            editor.pause()
            editor.selectText(t.id)
            return .text(id: t.id, startMs: t.startMs, moved: false)
        }
        if let y = captionLaneY, y...(y + Self.laneHeight) ~= at.y {
            if editor.captionsOpen, let id = editor.selectedCaption, let c = editor.captions.first(where: { $0.id == id }),
               let left = nearEdge(at, bar(c.startMs, c.endMs, laneY: y, width: width)) {
                editor.pause()
                return .captionTrim(id: id, left: left, start: c.startMs, end: c.endMs)
            }
            if let c = editor.captions.first(where: { bar($0.startMs, $0.endMs, laneY: y, width: width).contains(at) }) {
                return .caption(id: c.id)
            }
        }
        if let s = editor.selected, editor.clips.indices.contains(s), let left = nearEdge(at, rect(s, width: width)) {
            editor.beginTrim(s)
            let clip = editor.clips[s]
            return .trim(index: s, left: left, start: clip.startMs, end: clip.endMs)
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
                if ruler {
                    editor.scrub(to: ms(atX: v.location.x, width: width))
                } else {
                    editor.select(nil)
                    editor.selectText(nil)
                }
            }
        case let .press(index, _):
            editor.select(editor.selected == index ? nil : index)
        case let .reorder(from, to, _, _):
            editor.move(from: from, to: to)
        case let .trim(index, left, _, _):
            shiftMs = 0
            editor.endTrim(index, left: left)
        case let .caption(id):
            editor.openCaptions()
            editor.selectedCaption = id
            if let c = editor.captions.first(where: { $0.id == id }) { editor.scrub(to: c.startMs) }
        case .text, .textTrim, .captionTrim:
            editor.endEditSession()
        case nil:
            break
        }
        drag = nil
    }
}
