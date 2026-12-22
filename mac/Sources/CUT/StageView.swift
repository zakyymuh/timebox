import AppKit
import SwiftUI
import CutCore

/// The 9:16 preview with the text and captions drawn on top, exactly as they export.
/// Drag a text or an overlay box to move it: it snaps to the centre lines, and to the edges of the
/// Reels/TikTok safe zone, which shows while dragging. Pinch a selected box to resize it. With a
/// clip selected, drag the picture to reposition it and pinch to zoom. A click plays or pauses.
struct StageView: View {
    @Bindable var editor: Editor

    private enum Grab {
        case text(id: Int64, x: Double, y: Double, w: Double, h: Double)
        case box(id: Int64, x: Double, y: Double)
        /// The caption line on show: dragging it moves every caption.
        case caption(id: Int64, x: Double, y: Double, w: Double, h: Double)
        case pan(last: CGSize)
        case none
    }

    @State private var grab: Grab?
    @State private var pinch: CGFloat = 1
    /// How near the centre lines (in points) a text snaps to them.
    private let snap: CGFloat = 8

    var body: some View {
        GeometryReader { geo in
            let size = geo.size
            ZStack {
                PreviewView(player: editor.player)
                OverlayCanvas(editor: editor)
                if editor.selectedClip != nil, !editor.playing, grab == nil {
                    Text("Drag to reposition · pinch to zoom")
                        .font(.system(size: 11, weight: .medium))
                        .padding(.horizontal, 10).padding(.vertical, 5)
                        .background(.black.opacity(0.5), in: Capsule())
                        .foregroundStyle(.white)
                        .frame(maxHeight: .infinity, alignment: .bottom)
                        .padding(.bottom, 12)
                        .allowsHitTesting(false)
                }
            }
            .contentShape(Rectangle())
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { changed($0, size) }
                    .onEnded { ended($0, size) }
            )
            .simultaneousGesture(
                MagnifyGesture()
                    .onChanged { v in
                        let factor = v.magnification / pinch
                        pinch = v.magnification
                        if let id = editor.selectedText {
                            editor.updateText(id, key: "resize") { $0.size *= factor }
                        } else if let id = editor.selectedOverlay {
                            editor.updateOverlay(id, key: "resize") { $0.look.size *= factor }
                        } else if editor.selectedClip != nil {
                            editor.zoomPicture(by: factor)
                        }
                    }
                    .onEnded { _ in
                        pinch = 1
                        editor.endEditSession()
                    }
            )
        }
        .aspectRatio(9 / 16, contentMode: .fit)
        .clipShape(RoundedRectangle(cornerRadius: 10))
        .overlay {
            RoundedRectangle(cornerRadius: 10)
                .strokeBorder(Palette.accent, lineWidth: editor.selectedClip != nil ? 2 : 0)
                .allowsHitTesting(false)
        }
    }

    /// The text under `p`, and its size as fractions of the frame.
    private func textAt(_ p: CGPoint, _ size: CGSize) -> (box: TextBox, w: Double, h: Double)? {
        let s = size.width / Overlay.frame.width
        let items = Overlay.items(at: editor.positionMs, texts: editor.texts, captions: [], style: editor.captionStyle)
        for item in items.reversed() {
            let r = CGRect(x: item.rect.minX * s, y: item.rect.minY * s, width: item.rect.width * s, height: item.rect.height * s)
            if r.insetBy(dx: -6, dy: -6).contains(p), let id = item.textId, let box = editor.texts.first(where: { $0.id == id }) {
                return (box, item.rect.width / Overlay.frame.width, item.rect.height / Overlay.frame.height)
            }
        }
        return nil
    }

    /// The caption line under `p`, and its size as fractions of the frame.
    private func captionAt(_ p: CGPoint, _ size: CGSize) -> (id: Int64, w: Double, h: Double)? {
        let s = size.width / Overlay.frame.width
        let items = Overlay.items(at: editor.positionMs, texts: [], captions: editor.captions, style: editor.captionStyle)
        for item in items {
            let r = CGRect(x: item.rect.minX * s, y: item.rect.minY * s, width: item.rect.width * s, height: item.rect.height * s)
            if r.insetBy(dx: -6, dy: -6).contains(p), let id = item.captionId {
                return (id, item.rect.width / Overlay.frame.width, item.rect.height / Overlay.frame.height)
            }
        }
        return nil
    }

    /// Snaps a dragged item (centre `x`,`y`, `w`×`h`, fractions of the frame) to the centre lines and
    /// the safe zone, and shows the guides. A tick on the trackpad whenever it catches a line.
    private func magnet(x: Double, y: Double, w: Double, h: Double, _ size: CGSize) -> (Double, Double) {
        var x = x, y = y
        let reachX = snap / size.width, reachY = snap / size.height
        let vertical = abs(x - 0.5) < reachX
        let horizontal = abs(y - 0.5) < reachY
        if vertical { x = 0.5 }
        if horizontal { y = 0.5 }
        let safe = SafeZone.magnet(x: x, y: y, w: w, h: h, reachX: reachX, reachY: reachY)
        if !vertical { x = safe.x }
        if !horizontal { y = safe.y }
        let stuck = safe.snapped.filter { e in (e == .left || e == .right) ? !vertical : !horizontal }
        let caught = (vertical && !editor.guides.vertical) || (horizontal && !editor.guides.horizontal)
            || !stuck.subtracting(editor.safeZone.stuck).isEmpty
        if caught { NSHapticFeedbackManager.defaultPerformer.perform(.alignment, performanceTime: .now) }
        editor.guides = (vertical, horizontal)
        editor.safeZone = (true, stuck, SafeZone.outside(x: x, y: y, w: w, h: h))
        return (x, y)
    }

    private func changed(_ v: DragGesture.Value, _ size: CGSize) {
        if grab == nil {
            let p = CGPoint(x: v.startLocation.x / size.width, y: v.startLocation.y / size.height)
            if let hit = textAt(v.startLocation, size) {
                editor.pause()
                if editor.selectedText != hit.box.id { editor.selectText(hit.box.id) }
                grab = .text(id: hit.box.id, x: hit.box.x, y: hit.box.y, w: hit.w, h: hit.h)
            } else if let c = captionAt(v.startLocation, size) {
                editor.pause()
                grab = .caption(id: c.id, x: editor.captionStyle.x, y: editor.captionStyle.y, w: c.w, h: c.h)
            } else if let o = editor.overlayAt(p) {
                editor.pause()
                if editor.selectedOverlay != o.id { editor.selectOverlay(o.id) }
                grab = .box(id: o.id, x: o.look.x, y: o.look.y)
            } else if editor.selectedClip != nil {
                grab = .pan(last: .zero)
            } else {
                grab = Grab.none
            }
        }
        let t = v.translation
        switch grab {
        case let .text(id, x0, y0, w, h):
            guard abs(t.width) + abs(t.height) > 2 else { return }
            let (x, y) = magnet(x: x0 + t.width / size.width, y: y0 + t.height / size.height, w: w, h: h, size)
            editor.updateText(id, key: "drag") { $0.x = x; $0.y = y }
        case let .box(id, x0, y0):
            guard abs(t.width) + abs(t.height) > 2, let o = editor.overlays.first(where: { $0.id == id }) else { return }
            let r = o.box(in: CGSize(width: 1, height: 1))
            let (x, y) = magnet(x: x0 + t.width / size.width, y: y0 + t.height / size.height, w: r.width, h: r.height, size)
            editor.updateOverlay(id, key: "drag") { $0.look.x = x; $0.look.y = y }
        case let .caption(_, x0, y0, w, h):
            guard abs(t.width) + abs(t.height) > 2 else { return }
            let (x, y) = magnet(x: x0 + t.width / size.width, y: y0 + t.height / size.height, w: w, h: h, size)
            editor.moveCaptions(x: x, y: y)
        case let .pan(last):
            guard abs(t.width) + abs(t.height) > 2 else { return }
            editor.pan(dx: t.width - last.width, dy: t.height - last.height, stage: size)
            grab = .pan(last: t)
        default:
            break
        }
    }

    private func ended(_ v: DragGesture.Value, _ size: CGSize) {
        let moved = abs(v.translation.width) + abs(v.translation.height) > 2
        if !moved {
            switch grab {
            case .text, .box:
                break
            case let .caption(id, _, _, _, _):
                // A click on a caption opens it in the captions panel.
                editor.openCaptions()
                editor.selectedCaption = id
            default:
                if editor.selectedText != nil {
                    editor.selectText(nil)
                } else if editor.selectedOverlay != nil {
                    editor.selectOverlay(nil)
                } else {
                    editor.togglePlay()
                }
            }
        }
        editor.guides = (false, false)
        editor.safeZone = (false, [], [])
        editor.endEditSession()
        grab = nil
    }
}

/// Text boxes and the caption line at the playhead, the selected box outlined, and the snap guides.
private struct OverlayCanvas: View {
    let editor: Editor

    var body: some View {
        Canvas { ctx, size in
            let s = size.width / Overlay.frame.width
            let items = Overlay.items(at: editor.positionMs, texts: editor.texts, captions: editor.captions,
                                      style: editor.captionStyle)
            for item in items {
                let r = CGRect(x: item.rect.minX * s, y: item.rect.minY * s, width: item.rect.width * s, height: item.rect.height * s)
                ctx.draw(Image(decorative: item.image, scale: 1), in: r)
                if (item.textId != nil && item.textId == editor.selectedText)
                    || (editor.captionsOpen && item.captionId != nil && item.captionId == editor.selectedCaption) {
                    ctx.stroke(Path(roundedRect: r.insetBy(dx: -4, dy: -4), cornerRadius: 4), with: .color(.white),
                               style: StrokeStyle(lineWidth: 1.5, dash: [5, 4]))
                }
            }
            // An empty selected box has no picture yet: show where it is.
            if let box = editor.selectedBox, box.shows(at: editor.positionMs),
               box.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                let h = box.size * size.height * 1.4
                let r = CGRect(x: box.x * size.width - h * 2, y: box.y * size.height - h / 2, width: h * 4, height: h)
                ctx.stroke(Path(roundedRect: r, cornerRadius: 4), with: .color(.white), style: StrokeStyle(lineWidth: 1.5, dash: [5, 4]))
                ctx.draw(Text("Type in the panel →").font(.system(size: 11)).foregroundColor(.white), at: CGPoint(x: r.midX, y: r.midY))
            }
            // The selected overlay box, outlined.
            if let o = editor.selectedOverlayClip, o.plays(at: editor.positionMs) {
                let r = o.box(in: size).insetBy(dx: -o.look.border * size.width - 3, dy: -o.look.border * size.width - 3)
                ctx.stroke(Path(roundedRect: r, cornerRadius: min(r.width, r.height) * o.look.corner),
                           with: .color(.white), style: StrokeStyle(lineWidth: 1.5, dash: [5, 4]))
            }
            let guide = Color(hex: 0xFDE047)
            if editor.safeZone.shown {
                let zone = CGRect(x: SafeZone.left * size.width, y: SafeZone.top * size.height,
                                  width: (SafeZone.right - SafeZone.left) * size.width,
                                  height: (SafeZone.bottom - SafeZone.top) * size.height)
                ctx.stroke(Path(zone), with: .color(.white.opacity(0.55)), style: StrokeStyle(lineWidth: 1, dash: [6, 5]))
                let lines: [(SafeZone.Edge, CGPoint, CGPoint)] = [
                    (.left, CGPoint(x: zone.minX, y: zone.minY), CGPoint(x: zone.minX, y: zone.maxY)),
                    (.right, CGPoint(x: zone.maxX, y: zone.minY), CGPoint(x: zone.maxX, y: zone.maxY)),
                    (.top, CGPoint(x: zone.minX, y: zone.minY), CGPoint(x: zone.maxX, y: zone.minY)),
                    (.bottom, CGPoint(x: zone.minX, y: zone.maxY), CGPoint(x: zone.maxX, y: zone.maxY)),
                ]
                for (edge, a, b) in lines {
                    // Red where it pokes out (the app's buttons would cover it), yellow where it's stuck.
                    let color: Color? = editor.safeZone.outside.contains(edge) ? Color(hex: 0xEF4444)
                        : editor.safeZone.stuck.contains(edge) ? guide : nil
                    guard let color else { continue }
                    var p = Path()
                    p.move(to: a)
                    p.addLine(to: b)
                    ctx.stroke(p, with: .color(color), lineWidth: 2)
                }
                ctx.draw(Text("Reels · TikTok safe zone").font(.system(size: 9, weight: .medium)).foregroundColor(.white.opacity(0.8)),
                         at: CGPoint(x: zone.minX + 4, y: zone.minY + 8), anchor: .leading)
            }
            if editor.guides.vertical {
                ctx.fill(Path(CGRect(x: size.width / 2 - 0.5, y: 0, width: 1, height: size.height)), with: .color(guide))
            }
            if editor.guides.horizontal {
                ctx.fill(Path(CGRect(x: 0, y: size.height / 2 - 0.5, width: size.width, height: 1)), with: .color(guide))
            }
        }
        .allowsHitTesting(false)
    }
}
