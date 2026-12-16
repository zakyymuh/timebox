import AppKit
import SwiftUI
import CutCore

/// The 9:16 preview with the text and captions drawn on top, exactly as they export.
/// Drag a text to move it (it snaps to the centre lines); with a clip selected, drag the picture
/// to reposition it and pinch to zoom. A click plays or pauses.
struct StageView: View {
    @Bindable var editor: Editor

    private enum Grab {
        case text(id: Int64, x: Double, y: Double)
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

    private func textAt(_ p: CGPoint, _ size: CGSize) -> TextBox? {
        let s = size.width / Overlay.frame.width
        let items = Overlay.items(at: editor.positionMs, texts: editor.texts, captions: [], style: editor.captionStyle)
        for item in items.reversed() {
            let r = CGRect(x: item.rect.minX * s, y: item.rect.minY * s, width: item.rect.width * s, height: item.rect.height * s)
            if r.insetBy(dx: -6, dy: -6).contains(p), let id = item.textId {
                return editor.texts.first { $0.id == id }
            }
        }
        return nil
    }

    private func changed(_ v: DragGesture.Value, _ size: CGSize) {
        if grab == nil {
            if let box = textAt(v.startLocation, size) {
                editor.pause()
                if editor.selectedText != box.id { editor.selectText(box.id) }
                grab = .text(id: box.id, x: box.x, y: box.y)
            } else if editor.selectedClip != nil {
                grab = .pan(last: .zero)
            } else {
                grab = Grab.none
            }
        }
        let t = v.translation
        switch grab {
        case let .text(id, x0, y0):
            guard abs(t.width) + abs(t.height) > 2 else { return }
            var x = x0 + t.width / size.width
            var y = y0 + t.height / size.height
            let vertical = abs((x - 0.5) * size.width) < snap
            let horizontal = abs((y - 0.5) * size.height) < snap
            if vertical { x = 0.5 }
            if horizontal { y = 0.5 }
            if (vertical && !editor.guides.vertical) || (horizontal && !editor.guides.horizontal) {
                NSHapticFeedbackManager.defaultPerformer.perform(.alignment, performanceTime: .now)
            }
            editor.guides = (vertical, horizontal)
            editor.updateText(id, key: "drag") { $0.x = x; $0.y = y }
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
            case .text:
                break
            default:
                if editor.selectedText != nil {
                    editor.selectText(nil)
                } else {
                    editor.togglePlay()
                }
            }
        }
        editor.guides = (false, false)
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
                if item.textId != nil, item.textId == editor.selectedText {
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
            let guide = Color(hex: 0xFDE047)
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
