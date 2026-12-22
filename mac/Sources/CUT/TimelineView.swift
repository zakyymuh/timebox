import AppKit
import SwiftUI
import CutCore

/// The clips laid end to end, 0:00 pinned near the left. Overlay lines sit above them (the top
/// one is always empty: drag a clip or drop videos there for a new line), and text rows, the
/// caption lane and the audio lanes below; a column on the left names each row and mutes the
/// ones with sound. Dragging decides by where it starts: a trim handle of the selected item
/// trims, a clip reorders (or lifts into an overlay when dragged up), an overlay or sound moves in
/// time and between lanes (an overlay dropped on the clips joins them), a text bar moves,
/// anything else scrubs. A click jumps there; a double-click copies a piece; right-click opens
/// its menu. Pinch or ⌘-scroll zooms; two-finger scroll pans.
struct TimelineView: View {
    @Bindable var editor: Editor

    @State private var drag: Drag?
    /// Moves the drawing without moving the playhead (left trims keep the right edge still).
    @State private var shiftMs: Int64 = 0
    @State private var zoomFrom: CGFloat?
    /// The last click on a piece, for double-clicks.
    @State private var lastClick: (piece: Piece, at: Date)?
    /// What the pointer is over (the right-click menu's subject) and exactly where.
    @State private var hovered: Piece?
    @State private var pointer = Pointer()

    /// Where the pointer is, read when a menu item is picked (no redraw on every move).
    private final class Pointer { var x: CGFloat = 0 }

    enum Piece: Equatable {
        case clip(Int), overlay(Int64), sound(Int64), text(Int64)
    }

    /// Room around the tracks: left and right of the timeline, and above it.
    static let pad: CGFloat = 16
    static let topPad: CGFloat = 8
    /// The row names and mute toggles.
    static let columnWidth: CGFloat = 56
    /// Edge auto-scroll: while a piece is dragged near either end of the timeline, it scrolls that
    /// way. `scrolledMs` is how far it went during this drag, so the piece stays under the finger.
    @State private var scrolledMs: Int64 = 0
    @State private var edgeSpeed: CGFloat = 0
    @State private var lastDrag: DragGesture.Value?
    @State private var scroller: Task<Void, Never>?
    /// How near an end (in points) the finger has to be, and the fastest scroll (points per tick).
    private let edgeZone: CGFloat = 56
    private let edgeFastest: CGFloat = 18

    private enum Drag {
        case scrub(fromMs: Int64, ruler: Bool)
        case press(index: Int, grab: CGFloat)
        case reorder(from: Int, to: Int, x: CGFloat, y: CGFloat, grab: CGFloat)
        case trim(index: Int, left: Bool, start: Int64, end: Int64)
        case text(id: Int64, startMs: Int64, moved: Bool)
        case textTrim(id: Int64, left: Bool, start: Int64, end: Int64)
        case caption(id: Int64)
        case captionTrim(id: Int64, left: Bool, start: Int64, end: Int64)
        case overlay(id: Int64, atMs: Int64, moved: Bool, x: CGFloat, y: CGFloat)
        case overlayTrim(id: Int64, left: Bool, from: Int64, until: Int64)
        case sound(id: Int64, atMs: Int64, moved: Bool)
        case soundTrim(id: Int64, left: Bool, from: Int64, until: Int64)
    }

    static let rulerHeight: CGFloat = 22
    static let stripHeight: CGFloat = 58
    static let laneHeight: CGFloat = 22
    static let lineHeight: CGFloat = 30
    static let soundHeight: CGFloat = 26
    private let handle: CGFloat = 10
    /// How near (in points) a dragged piece's ends snap to the playhead and the clip cuts.
    private let snap: CGFloat = 8

    static let textColor = Color(hex: 0xF59E0B)
    static let captionColor = Color(hex: 0x22C55E)
    static let overlayColor = Color(hex: 0x8B5CF6)
    static let musicColor = Color(hex: 0x0EA5A4)
    static let detachedColor = Color(hex: 0x0284C7)

    /// Where every row sits, top to bottom.
    struct Layout {
        let lines: Int
        let textRows: Int
        let captions: Bool
        let soundLanes: Int

        @MainActor init(_ editor: Editor) {
            lines = Lanes.count(editor.overlays)
            textRows = TimelineView.rows(editor.texts).count
            captions = !editor.captions.isEmpty
            soundLanes = Lanes.count(editor.sounds)
        }

        static let overlayTop = rulerHeight + 10
        static let gap: CGFloat = 6
        /// Overlay lines plus the empty one on top.
        var lineRows: Int { lines + 1 }
        func lineY(_ line: Int) -> CGFloat { Self.overlayTop + CGFloat(lineRows - 1 - line) * (lineHeight + Self.gap) }
        /// The line a y falls on (`lines` is the new one on top); nil below the overlay rows.
        func line(atY y: CGFloat) -> Int? {
            guard y < stripTop - 2 else { return nil }
            let row = Int(((y - Self.overlayTop) / (lineHeight + Self.gap)).rounded(.down))
            return min(max(lineRows - 1 - row, 0), lines)
        }
        var stripTop: CGFloat { Self.overlayTop + CGFloat(lineRows) * (lineHeight + Self.gap) + 6 }
        var textTop: CGFloat { stripTop + stripHeight + 12 }
        var captionY: CGFloat? { captions ? textTop + CGFloat(textRows) * (laneHeight + Self.gap) : nil }
        var soundTop: CGFloat { textTop + CGFloat(textRows) * (laneHeight + Self.gap) + (captions ? laneHeight + Self.gap + 4 : 0) + 6 }
        /// Audio lanes plus an empty one under them (a new lane) once there are any.
        var soundRows: Int { soundLanes == 0 ? 0 : soundLanes + 1 }
        func soundY(_ lane: Int) -> CGFloat { soundTop + CGFloat(lane) * (soundHeight + Self.gap) }
        func soundLane(atY y: CGFloat) -> Int {
            min(max(Int(((y - soundTop) / (soundHeight + Self.gap)).rounded(.down)), 0), soundLanes)
        }
        var height: CGFloat { soundTop + CGFloat(soundRows) * (soundHeight + Self.gap) + 16 }
    }

    @MainActor static func height(_ editor: Editor) -> CGFloat { Layout(editor).height }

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

    var body: some View {
        HStack(spacing: 0) {
            RowColumn(editor: editor, layout: layout)
                .frame(width: Self.columnWidth)
            Divider()
            tracks
        }
        .padding(.top, Self.topPad)
        .background(Palette.surface)
    }

    private var tracks: some View {
        GeometryReader { geo in
            Canvas { ctx, size in draw(ctx, size) }
                .contentShape(Rectangle())
                .onAppear { editor.timelineWidth = geo.size.width - 2 * Self.pad }
                .onChange(of: geo.size.width) { editor.timelineWidth = geo.size.width - 2 * Self.pad }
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
                .onContinuousHover { phase in
                    if case let .active(p) = phase {
                        pointer.x = p.x
                        let piece = pieceAt(p, width: geo.size.width)
                        if piece != hovered { hovered = piece }
                    }
                }
                .contextMenu { menu(width: geo.size.width) }
                .dropDestination(for: URL.self) { urls, p in
                    let videos = urls.filter(isVideo)
                    // Onto the overlay rows: videos go in as overlays there.
                    if let line = layout.line(atY: p.y), !videos.isEmpty, !editor.clips.isEmpty {
                        editor.addOverlays(videos, line: line)
                        let audio = urls.filter(isAudio)
                        editor.addAudio(audio)
                        return true
                    }
                    let audio = urls.filter(isAudio)
                    editor.add(videos)
                    editor.addAudio(audio)
                    return !videos.isEmpty || !audio.isEmpty
                }
        }
    }

    // MARK: Layout

    private var layout: Layout { Layout(editor) }
    private var k: CGFloat { editor.pxPerSecond / 1000 }

    private var viewMs: Double { editor.viewStartMs + Double(shiftMs) }

    private func x(_ ms: Int64, width: CGFloat) -> CGFloat {
        Self.pad + CGFloat(Double(ms) - viewMs) * k
    }

    private func ms(atX px: CGFloat, width: CGFloat) -> Int64 {
        Int64((viewMs + Double((px - Self.pad) / k)).rounded())
    }

    private func rect(_ index: Int, width: CGFloat) -> CGRect {
        let clips = editor.clips
        let start = x(Timeline.startOf(clips, index), width: width)
        return CGRect(x: start, y: layout.stripTop, width: CGFloat(clips[index].lengthMs) * k, height: Self.stripHeight)
    }

    private func textY(_ id: Int64, _ rows: [Int64: Int]) -> CGFloat {
        layout.textTop + CGFloat(rows[id] ?? 0) * (Self.laneHeight + Layout.gap)
    }

    private func bar(_ startMs: Int64, _ endMs: Int64, laneY: CGFloat, width: CGFloat, height: CGFloat = laneHeight) -> CGRect {
        let a = x(startMs, width: width)
        return CGRect(x: a, y: laneY, width: max(CGFloat(endMs - startMs) * k, 4), height: height)
    }

    private func overlayRect(_ o: OverlayClip, width: CGFloat) -> CGRect {
        bar(o.atMs, o.untilMs, laneY: layout.lineY(o.lane), width: width, height: Self.lineHeight)
    }

    private func soundRect(_ s: Sound, width: CGFloat) -> CGRect {
        bar(s.atMs, s.untilMs, laneY: layout.soundY(s.lane), width: width, height: Self.soundHeight)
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

    /// The gap between main clips nearest `px`: where a lowered overlay goes in.
    private func insertIndex(atX px: CGFloat, width: CGFloat) -> Int {
        var left = x(0, width: width)
        for (i, clip) in editor.clips.enumerated() {
            let w = CGFloat(clip.lengthMs) * k
            if px < left + w / 2 { return i }
            left += w
        }
        return editor.clips.count
    }

    /// A piece starting at `atMs` and `length` long, nudged so its start or end lands on the
    /// playhead or a cut between clips when it's within a few points of one.
    private func snapped(_ atMs: Int64, length: Int64) -> Int64 {
        var marks: [Int64] = [0, editor.positionMs, editor.totalMs]
        var t: Int64 = 0
        for c in editor.clips {
            t += c.lengthMs
            marks.append(t)
        }
        let reach = Int64(snap / k)
        var best: (Int64, Int64)?
        for m in marks {
            for candidate in [m, m - length] {
                let d = abs(candidate - atMs)
                if d <= reach, d < (best?.1 ?? .max) { best = (candidate, d) }
            }
        }
        return best?.0 ?? atMs
    }

    // MARK: Drawing

    private func draw(_ ctx: GraphicsContext, _ size: CGSize) {
        drawRuler(ctx, size)
        drawLines(ctx, size)
        let clips = editor.clips
        if case let .reorder(from, to, fx, fy, grab) = drag {
            let lifting = layout.line(atY: fy) != nil
            var order = Array(clips.indices)
            if !lifting { order.insert(order.remove(at: from), at: to) }
            var left = x(0, width: size.width)
            for i in order {
                if lifting && i == from { continue }
                let w = CGFloat(clips[i].lengthMs) * k
                if i != from {
                    drawClip(ctx, clips[i], CGRect(x: left, y: layout.stripTop, width: w, height: Self.stripHeight), size: size,
                             rowMuted: editor.mainMuted)
                }
                left += w
            }
            let lifted: CGRect
            if let line = layout.line(atY: fy) {
                lifted = CGRect(x: fx - grab, y: layout.lineY(line), width: CGFloat(clips[from].lengthMs) * k, height: Self.lineHeight)
            } else {
                lifted = CGRect(x: fx - grab, y: layout.stripTop - 4, width: CGFloat(clips[from].lengthMs) * k, height: Self.stripHeight)
            }
            var shadow = ctx
            shadow.addFilter(.shadow(color: .black.opacity(0.3), radius: 6, y: 3))
            drawClip(shadow, clips[from], lifted, size: size, selected: true, tint: lifting ? Self.overlayColor : nil)
        } else {
            for i in clips.indices {
                drawClip(ctx, clips[i], rect(i, width: size.width), size: size, selected: i == editor.selected,
                         rowMuted: editor.mainMuted)
            }
        }
        if case let .overlay(_, _, true, fx, fy) = drag, lowering(fy) {
            // Where a lowered overlay will go in.
            let i = insertIndex(atX: fx, width: size.width)
            let px = x(Timeline.startOf(clips, i), width: size.width)
            ctx.fill(Path(roundedRect: CGRect(x: px - 2, y: layout.stripTop - 3, width: 4, height: Self.stripHeight + 6), cornerRadius: 2),
                     with: .color(Self.overlayColor))
        }
        let rows = Self.rows(editor.texts).row
        for t in editor.texts {
            let label = t.text.isEmpty ? "Text" : t.text.replacingOccurrences(of: "\n", with: " ")
            drawBar(ctx, bar(t.startMs, t.endMs, laneY: textY(t.id, rows), width: size.width), label: label,
                    color: Self.textColor, selected: editor.selectedText == t.id, size: size)
        }
        if let y = layout.captionY {
            for c in editor.captions {
                drawBar(ctx, bar(c.startMs, c.endMs, laneY: y, width: size.width), label: c.text,
                        color: Self.captionColor, selected: editor.captionsOpen && editor.selectedCaption == c.id, size: size)
            }
        }
        drawSounds(ctx, size)
        // The playhead, at its time.
        let mid = x(editor.positionMs, width: size.width).rounded()
        ctx.fill(Path(CGRect(x: mid - 1, y: 4, width: 2, height: size.height - 8)), with: .color(Palette.ink))
        ctx.fill(Path(roundedRect: CGRect(x: mid - 5, y: 2, width: 10, height: 8), cornerRadius: 2), with: .color(Palette.ink))
    }

    /// An overlay dragged this low is over the main clips: dropping it there puts it back in.
    private func lowering(_ y: CGFloat) -> Bool {
        layout.line(atY: y) == nil && y <= layout.stripTop + Self.stripHeight + 4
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

    private func drawLines(_ ctx: GraphicsContext, _ size: CGSize) {
        let l = layout
        // The empty line on top: where a dragged-up clip starts a new line.
        let top = CGRect(x: x(0, width: size.width), y: l.lineY(l.lines), width: CGFloat(editor.totalMs) * k, height: Self.lineHeight)
        let targeted = editor.overlayTarget == l.lines
        ctx.fill(Path(roundedRect: top, cornerRadius: 6), with: .color(targeted ? Palette.accent.opacity(0.15) : Palette.muted.opacity(0.08)))
        if targeted {
            ctx.stroke(Path(roundedRect: top, cornerRadius: 6), with: .color(Palette.accent), style: StrokeStyle(lineWidth: 1.5, dash: [5, 4]))
            ctx.draw(Text("Add clips puts videos here as picture-in-picture")
                        .font(.system(size: 11, weight: .medium)).foregroundColor(Palette.accent),
                     at: CGPoint(x: max(top.minX, 0) + 12, y: top.midY), anchor: .leading)
        } else if editor.overlays.isEmpty {
            ctx.draw(Text("Drag a clip or drop videos here for picture-in-picture")
                        .font(.system(size: 11)).foregroundColor(Palette.muted),
                     at: CGPoint(x: max(top.minX, 0) + 12, y: top.midY), anchor: .leading)
        }
        for o in editor.overlays {
            var r = overlayRect(o, width: size.width)
            var selected = editor.selectedOverlay == o.id
            if case let .overlay(id, _, true, _, fy) = drag, id == o.id {
                selected = true
                // Over the clips it follows the finger down.
                if lowering(fy) { r.origin.y = fy - Self.lineHeight / 2 }
            }
            let asClip = Clip(id: o.id, url: o.url, sourceMs: o.sourceMs, startMs: o.startMs, endMs: o.endMs,
                              width: o.width, height: o.height, framing: o.framing, volume: o.volume, muted: o.muted,
                              soundDetached: o.soundDetached, freezeMs: o.freezeMs, reversed: o.reversed)
            drawClip(ctx, asClip, r, size: size, selected: selected, tint: Self.overlayColor,
                     rowMuted: editor.mutedLines.contains(o.lane))
        }
    }

    private func drawSounds(_ ctx: GraphicsContext, _ size: CGSize) {
        let l = layout
        guard l.soundLanes > 0 else { return }
        for lane in 0...l.soundLanes {
            let r = CGRect(x: x(0, width: size.width), y: l.soundY(lane), width: CGFloat(editor.totalMs) * k, height: Self.soundHeight)
            ctx.fill(Path(roundedRect: r, cornerRadius: 5), with: .color(Palette.muted.opacity(lane == l.soundLanes ? 0.05 : 0.1)))
        }
        for s in editor.sounds {
            let r = soundRect(s, width: size.width)
            guard r.maxX >= -handle, r.minX <= size.width + handle else { continue }
            let box = r.insetBy(dx: 1, dy: 0)
            let shape = Path(roundedRect: box, cornerRadius: 5)
            let color = s.isMusic ? Self.musicColor : Self.detachedColor
            let selected = editor.selectedSound == s.id
            // Muted (itself or its lane): faded.
            let silent = s.muted || editor.mutedLanes.contains(s.lane)
            ctx.fill(shape, with: .color(color.opacity(silent ? 0.35 : selected ? 1 : 0.85)))
            var c = ctx
            c.clip(to: shape)
            // The fades, as slopes darkening the corners.
            for (fade, left) in [(s.fadeInMs, true), (s.fadeOutMs, false)] where fade > 0 {
                let w = CGFloat(fade) * k
                var p = Path()
                if left {
                    p.move(to: CGPoint(x: box.minX, y: box.minY))
                    p.addLine(to: CGPoint(x: box.minX + w, y: box.minY))
                    p.addLine(to: CGPoint(x: box.minX, y: box.maxY))
                } else {
                    p.move(to: CGPoint(x: box.maxX, y: box.minY))
                    p.addLine(to: CGPoint(x: box.maxX - w, y: box.minY))
                    p.addLine(to: CGPoint(x: box.maxX, y: box.maxY))
                }
                p.closeSubpath()
                c.fill(p, with: .color(.black.opacity(0.28)))
            }
            let file = s.url.deletingPathExtension().lastPathComponent
            let name = s.isMusic ? file : "Sound · \(file)"
            let icon = silent ? "speaker.slash.fill" : s.isMusic ? "music.note" : (s.linked ? "link" : "waveform")
            let volume = s.volume == 1 ? "" : "  \(Int((s.volume * 100).rounded()))%"
            c.draw(Text("\(Image(systemName: icon)) \(name)\(volume)").font(.system(size: 11, weight: .medium)).foregroundColor(.white),
                   at: CGPoint(x: max(box.minX, 0) + (selected ? handle + 4 : 6), y: box.midY), anchor: .leading)
            if selected { drawSelection(ctx, shape, box) }
        }
    }

    private func drawClip(_ ctx: GraphicsContext, _ clip: Clip, _ r: CGRect, size: CGSize, selected: Bool = false,
                          tint: Color? = nil, marks showMarks: Bool = true, rowMuted: Bool = false) {
        guard r.maxX >= -handle, r.minX <= size.width + handle else { return }
        let box = r.insetBy(dx: 1, dy: 0)
        let shape = Path(roundedRect: box, cornerRadius: 6)
        var c = ctx
        c.clip(to: shape)
        c.fill(shape, with: .color((tint ?? Palette.muted).opacity(0.35)))

        // Filmstrip: tiles the shape of the clip, each showing the second it starts at, turned
        // the way the clip is turned (quarter turns are counterclockwise).
        let turns = ((clip.framing.quarterTurns % 4) + 4) % 4
        let turned = turns % 2 == 1
        let shownW = turned ? clip.height : clip.width, shownH = turned ? clip.width : clip.height
        let aspect = min(max(CGFloat(shownW) / CGFloat(max(shownH, 1)), 0.5), 1.8)
        let tile = box.height * aspect
        let images = editor.frames[clip.url] ?? []
        var tx = box.minX
        if tx < -tile { tx += ((-tile - tx) / tile).rounded(.down) * tile }
        while tx < min(box.maxX, size.width) {
            // A still shows its one frame all along.
            var sourceMs = clip.freezeMs ?? (clip.startMs + Int64((tx - box.minX) / k))
            // A reversed clip's times are in its backwards copy; the filmstrip is the original's.
            if clip.reversed { sourceMs = max(clip.sourceMs - sourceMs, 0) }
            let second = Int(sourceMs / 1000)
            if images.indices.contains(second), let image = images[second] {
                let cell = CGRect(x: tx, y: box.minY, width: tile, height: box.height)
                if turns == 0 {
                    c.draw(Image(decorative: image, scale: 1), in: cell)
                } else {
                    var t = c
                    t.translateBy(x: cell.midX, y: cell.midY)
                    t.rotate(by: .degrees(-90 * Double(turns)))
                    let w = turned ? cell.height : cell.width, h = turned ? cell.width : cell.height
                    t.draw(Image(decorative: image, scale: 1), in: CGRect(x: -w / 2, y: -h / 2, width: w, height: h))
                }
            }
            tx += tile
        }
        if let tint { c.stroke(shape, with: .color(tint), lineWidth: 3) }
        // Little marks for what was changed on this clip.
        var marks: [String] = []
        if showMarks {
            if clip.isStill { marks.append("snowflake") }
            if editor.reversing.contains(clip.id) { marks.append("hourglass") }
            if clip.reversed { marks.append("backward.fill") }
            if !clip.framing.isPlain { marks.append("crop") }
            if !clip.adjust.isPlain { marks.append("slider.horizontal.3") }
            if clip.soundDetached { marks.append("waveform.badge.minus") }
            else if clip.isStill { }
            else if clip.muted || rowMuted { marks.append("speaker.slash.fill") }
            else if clip.volume != 1 { marks.append("speaker.wave.2.fill") }
        }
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

    // MARK: Right-click

    /// What's under `p`, without selecting anything.
    private func pieceAt(_ p: CGPoint, width: CGFloat) -> Piece? {
        if let o = editor.overlays.first(where: { overlayRect($0, width: width).contains(p) }) { return .overlay(o.id) }
        if let s = editor.sounds.first(where: { soundRect($0, width: width).contains(p) }) { return .sound(s.id) }
        let rows = Self.rows(editor.texts).row
        if let t = editor.texts.last(where: { bar($0.startMs, $0.endMs, laneY: textY($0.id, rows), width: width).contains(p) }) {
            return .text(t.id)
        }
        if let i = editor.clips.indices.first(where: { rect($0, width: width).contains(p) }) { return .clip(i) }
        return nil
    }

    @ViewBuilder
    private func menu(width: CGFloat) -> some View {
        switch hovered {
        case let .clip(i)? where editor.clips.indices.contains(i):
            let c = editor.clips[i]
            Button("Make Overlay") { editor.makeOverlay(i) }.disabled(editor.clips.count < 2)
            Button("Freeze Frame") { editor.freeze(i, fallbackMs: ms(atX: pointer.x, width: width)) }.disabled(c.isStill)
            Button("Duplicate") { editor.duplicateClip(i) }
            Button("Split at Playhead") { editor.select(i); editor.split() }
            if !c.isStill { Button(c.reversed ? "Play Forwards" : "Reverse") { editor.toggleReverse(c.id) } }
            Divider()
            Button("Cut") { editor.select(i); editor.cutSelection() }
            Button("Copy") { editor.select(i); editor.copySelection() }
            Button("Paste") { editor.paste() }.disabled(editor.clipboard == nil)
            if !c.isStill, !c.soundDetached {
                if editor.canDetach(url: c.url) { Button("Detach Audio") { editor.select(i); editor.detachSound() } }
                Button(c.muted ? "Unmute" : "Mute") { editor.toggleMute(clip: i) }
            }
            if c.soundDetached { Button("Restore Audio") { editor.restoreAudio(c.id) } }
            Divider()
            Button("Delete", role: .destructive) { editor.select(i); editor.delete() }
        case let .overlay(id)?:
            if let o = editor.overlays.first(where: { $0.id == id }) {
                Button("Move to Main Line") { editor.moveToMain(id) }
                Button("Duplicate") { editor.duplicateOverlay(id) }
                if o.freezeMs == nil { Button(o.reversed ? "Play Forwards" : "Reverse") { editor.toggleReverse(id) } }
                Button("Copy") { editor.selectOverlay(id); editor.copySelection() }
                if o.soundDetached { Button("Restore Audio") { editor.restoreAudio(id) } }
                if o.freezeMs == nil, !o.soundDetached {
                    if editor.canDetach(url: o.url) { Button("Detach Audio") { editor.selectOverlay(id); editor.detachSound() } }
                    Button(o.muted ? "Unmute" : "Mute") { editor.updateOverlaySound(id) { $0.muted.toggle() } }
                }
                Divider()
                Button("Delete", role: .destructive) { editor.deleteOverlay(id) }
            }
        case let .sound(id)?:
            if let s = editor.sounds.first(where: { $0.id == id }) {
                Button("Duplicate") { editor.duplicateSound(id) }
                Button("Copy") { editor.selectSound(id); editor.copySelection() }
                if editor.canReattach(s) { Button("Restore to Clip") { editor.reattach(id) } }
                Button(s.muted ? "Unmute" : "Mute") { editor.updateSound(id) { $0.muted.toggle() } }
                Divider()
                Button("Delete", role: .destructive) { editor.deleteSound(id) }
            }
        case let .text(id)?:
            Button("Duplicate") { editor.duplicateText(id) }
            Button("Copy") { editor.selectText(id); editor.copySelection() }
            Divider()
            Button("Delete", role: .destructive) { editor.deleteText(id) }
        default:
            Button("Paste") { editor.paste() }.disabled(editor.clipboard == nil)
        }
    }

    // MARK: Dragging

    /// Drags that move or trim something along the timeline (everything but scrubbing) scroll it
    /// when the finger nears an end, so a handle can be dragged past what's on screen.
    private var scrollsAtEdges: Bool {
        switch drag {
        case .scrub: (lastDrag.map { abs($0.translation.width) > 2 } ?? false)
        case .reorder, .trim, .textTrim, .captionTrim, .overlayTrim, .soundTrim: true
        // Not until it has actually moved: a click near an end shouldn't scroll.
        case let .text(_, _, moved), let .overlay(_, _, moved, _, _), let .sound(_, _, moved): moved
        default: false
        }
    }

    private func updateEdge(_ v: DragGesture.Value, width: CGFloat) {
        let px = v.location.x
        if !scrollsAtEdges || width < edgeZone * 3 {
            edgeSpeed = 0
        } else if px < edgeZone {
            edgeSpeed = -edgeFastest * min((edgeZone - px) / edgeZone, 1)
        } else if px > width - edgeZone {
            edgeSpeed = edgeFastest * min((px - (width - edgeZone)) / edgeZone, 1)
        } else {
            edgeSpeed = 0
        }
        guard edgeSpeed != 0, scroller == nil else { return }
        scroller = Task { @MainActor in
            while !Task.isCancelled, edgeSpeed != 0, let v = lastDrag {
                let before = editor.edit
                let step = editor.panView(byMs: Double(edgeSpeed / k))
                if Int64(step.rounded()) == 0 { break }
                scrolledMs += Int64(step.rounded())
                changed(v, width: width)
                // A trim that has hit its limit (shortest, or the end of its source) stops the
                // scrolling too, so the timeline doesn't slide on under a handle that can't move.
                if isTrim, editor.edit == before {
                    editor.panView(byMs: -step)
                    scrolledMs -= Int64(step.rounded())
                    changed(v, width: width)
                    break
                }
                try? await Task.sleep(for: .milliseconds(16))
            }
            scroller = nil
        }
    }

    private var isTrim: Bool {
        switch drag {
        case .trim, .textTrim, .captionTrim, .overlayTrim, .soundTrim: true
        default: false
        }
    }

    private func stopScrolling() {
        scroller?.cancel()
        scroller = nil
        edgeSpeed = 0
        scrolledMs = 0
        lastDrag = nil
    }

    private func changed(_ v: DragGesture.Value, width: CGFloat) {
        let dx = v.translation.width
        if drag == nil { drag = begin(v.startLocation, width: width) }
        lastDrag = v
        updateEdge(v, width: width)
        let delta = Int64(dx / k) + scrolledMs
        switch drag {
        case let .scrub(_, ruler):
            // The playhead follows the pointer.
            if ruler || abs(dx) > 2 { editor.scrub(to: ms(atX: v.location.x, width: width)) }
        case let .press(index, grab):
            if abs(dx) > 4 || abs(v.translation.height) > 8 {
                editor.pause()
                editor.select(index)
                drag = .reorder(from: index, to: index, x: v.location.x, y: v.location.y, grab: grab)
            }
        case let .reorder(from, _, _, _, grab):
            let to = reorderTarget(from: from, fingerX: v.location.x, grab: grab, width: width)
            drag = .reorder(from: from, to: to, x: v.location.x, y: v.location.y, grab: grab)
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
            editor.trimText(id, startMs: left ? start + delta : start, endMs: left ? end : end + delta, right: !left)
        case let .captionTrim(id, left, start, end):
            editor.trimCaption(id, startMs: left ? start + delta : start, endMs: left ? end : end + delta, right: !left)
        case let .overlay(id, atMs, moved, _, _):
            guard moved || abs(dx) > 4 || abs(v.translation.height) > 6,
                  let o = editor.overlays.first(where: { $0.id == id }) else { return }
            drag = .overlay(id: id, atMs: atMs, moved: true, x: v.location.x, y: v.location.y)
            if let line = layout.line(atY: v.location.y) {
                editor.moveOverlay(id, atMs: snapped(atMs + delta, length: o.lengthMs), line: line)
            }
        case let .overlayTrim(id, left, from, until):
            editor.trimOverlay(id, fromMs: left ? snapped(from + delta, length: 0) : from,
                               untilMs: left ? until : snapped(until + delta, length: 0))
        case let .sound(id, atMs, moved):
            guard moved || abs(dx) > 4 || abs(v.translation.height) > 6,
                  let s = editor.sounds.first(where: { $0.id == id }) else { return }
            drag = .sound(id: id, atMs: atMs, moved: true)
            editor.moveSound(id, atMs: snapped(atMs + delta, length: s.lengthMs), lane: layout.soundLane(atY: v.location.y))
        case let .soundTrim(id, left, from, until):
            editor.trimSound(id, fromMs: left ? snapped(from + delta, length: 0) : from,
                             untilMs: left ? until : snapped(until + delta, length: 0))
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
        // Overlays.
        if let o = editor.selectedOverlayClip, let left = nearEdge(at, overlayRect(o, width: width)) {
            editor.pause()
            return .overlayTrim(id: o.id, left: left, from: o.atMs, until: o.untilMs)
        }
        if let o = editor.overlays.first(where: { overlayRect($0, width: width).contains(at) }) {
            editor.pause()
            editor.selectOverlay(o.id)
            return .overlay(id: o.id, atMs: o.atMs, moved: false, x: at.x, y: at.y)
        }
        // Sounds.
        if let s = editor.selectedSoundPiece, let left = nearEdge(at, soundRect(s, width: width)) {
            editor.pause()
            return .soundTrim(id: s.id, left: left, from: s.atMs, until: s.untilMs)
        }
        if let s = editor.sounds.first(where: { soundRect($0, width: width).contains(at) }) {
            editor.pause()
            editor.selectSound(s.id)
            return .sound(id: s.id, atMs: s.atMs, moved: false)
        }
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
        if let y = layout.captionY, y...(y + Self.laneHeight) ~= at.y {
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

    /// The piece a plain click (no drag) landed on.
    private var clickedPiece: Piece? {
        switch drag {
        case let .press(index, _): .clip(index)
        case let .overlay(id, _, false, _, _): .overlay(id)
        case let .sound(id, _, false): .sound(id)
        case let .text(id, _, false): .text(id)
        default: nil
        }
    }

    private func duplicate(_ piece: Piece) {
        switch piece {
        case let .clip(i): editor.duplicateClip(i)
        case let .overlay(id): editor.duplicateOverlay(id)
        case let .sound(id): editor.duplicateSound(id)
        case let .text(id): editor.duplicateText(id)
        }
    }

    private func ended(_ v: DragGesture.Value, width: CGFloat) {
        stopScrolling()
        let moved = abs(v.translation.width) > 2
        // A click anywhere on the timeline puts the playhead where it landed.
        let clicked = ms(atX: v.location.x, width: width)
        if case .scrub = drag {} else { editor.overlayTarget = nil }
        // A second click on the same piece, quickly: a copy of it.
        if let piece = clickedPiece {
            if let last = lastClick, last.piece == piece, Date().timeIntervalSince(last.at) < NSEvent.doubleClickInterval {
                lastClick = nil
                drag = nil
                duplicate(piece)
                return
            }
            lastClick = (piece, Date())
        } else {
            lastClick = nil
        }
        switch drag {
        case let .scrub(_, ruler):
            if !moved {
                if !ruler {
                    editor.select(nil)
                    editor.selectText(nil)
                    editor.selectOverlay(nil)
                    editor.selectSound(nil)
                    // The empty row on top: Add clips (or a drop) puts videos there.
                    let line = layout.line(atY: v.location.y)
                    editor.overlayTarget = line == layout.lines ? line : nil
                } else {
                    editor.overlayTarget = nil
                }
                editor.scrub(to: clicked)
            } else {
                editor.overlayTarget = nil
            }
        case let .press(index, _):
            editor.select(editor.selected == index ? nil : index)
            editor.scrub(to: clicked)
        case let .reorder(from, to, fx, fy, grab):
            if let line = layout.line(atY: fy), editor.clips.indices.contains(from) {
                let at = ms(atX: fx - grab, width: width)
                editor.liftClip(from, atMs: snapped(at, length: editor.clips[from].lengthMs), line: line)
            } else {
                editor.move(from: from, to: to)
            }
        case let .trim(index, left, _, _):
            shiftMs = 0
            editor.endTrim(index, left: left)
        case let .caption(id):
            editor.openCaptions()
            editor.selectedCaption = id
            editor.scrub(to: clicked)
        case let .overlay(id, _, true, fx, fy):
            if lowering(fy) {
                editor.lowerOverlay(id, toIndex: insertIndex(atX: fx, width: width))
            } else {
                editor.endPieceDrag()
            }
        case .overlayTrim, .sound(_, _, true), .soundTrim:
            editor.endPieceDrag()
        case .overlay, .sound:
            editor.scrub(to: clicked)
        case let .text(_, _, movedText):
            editor.endEditSession()
            if !movedText { editor.scrub(to: clicked) }
        case .textTrim, .captionTrim:
            editor.endEditSession()
        case nil:
            break
        }
        drag = nil
    }
}

/// The column left of the tracks: what each row is, and a speaker toggle on the rows with sound
/// (overlay lines, the main clips, audio lanes). A muted row is silent in the preview and export.
private struct RowColumn: View {
    let editor: Editor
    let layout: TimelineView.Layout

    var body: some View {
        ZStack(alignment: .topLeading) {
            Color.clear
            ForEach(0..<layout.lineRows, id: \.self) { line in
                let empty = line == layout.lines
                row(y: layout.lineY(line), height: TimelineView.lineHeight,
                    icon: empty ? "plus.square.on.square" : "square.on.square", faint: empty,
                    help: empty ? "Picture-in-picture: drag a clip or drop videos here" : "Picture-in-picture line \(line + 1)",
                    muted: empty ? nil : editor.mutedLines.contains(line)) { editor.toggleLineMute(line) }
            }
            row(y: layout.stripTop, height: TimelineView.stripHeight, icon: "film", help: "Main video",
                muted: editor.mainMuted) { editor.toggleMainMute() }
            if layout.textRows > 0 {
                row(y: layout.textTop, height: TimelineView.laneHeight, icon: "textformat", help: "Text")
            }
            if let y = layout.captionY {
                row(y: y, height: TimelineView.laneHeight, icon: "captions.bubble", help: "Captions")
            }
            ForEach(0..<layout.soundRows, id: \.self) { lane in
                let empty = lane == layout.soundLanes
                row(y: layout.soundY(lane), height: TimelineView.soundHeight, icon: "waveform", faint: empty,
                    help: empty ? "Drag a sound here for a new lane" : "Audio lane \(lane + 1)",
                    muted: empty ? nil : editor.mutedLanes.contains(lane)) { editor.toggleLaneMute(lane) }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }

    private func row(y: CGFloat, height: CGFloat, icon: String, faint: Bool = false, help: String,
                     muted: Bool? = nil, toggle: @escaping () -> Void = {}) -> some View {
        HStack(spacing: 6) {
            Image(systemName: icon)
                .font(.system(size: 11))
                .foregroundStyle(Palette.muted.opacity(faint ? 0.5 : 1))
                .help(help)
            if let muted {
                Button(action: toggle) {
                    Image(systemName: muted ? "speaker.slash.fill" : "speaker.wave.2.fill")
                        .font(.system(size: 11))
                        .foregroundStyle(muted ? Color(hex: 0xDC2626) : Palette.ink)
                        .frame(width: 18, height: 18)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .help(muted ? "Unmute this row" : "Mute this row")
            }
        }
        .frame(width: TimelineView.columnWidth, height: height)
        .offset(y: y)
    }
}
