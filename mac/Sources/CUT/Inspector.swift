import AppKit
import SwiftUI
import CutCore

/// The panel beside the preview: what you can change about whatever is selected.
struct Inspector: View {
    static let width: CGFloat = 300
    @Bindable var editor: Editor

    var body: some View {
        ScrollView { InspectorContent(editor: editor) }
            .frame(width: Self.width)
            .background(Palette.surface)
    }
}

/// The inspector without its scroll view (also what `--snapshot` draws, which can't draw scroll views).
struct InspectorContent: View {
    @Bindable var editor: Editor

    var body: some View {
            VStack(alignment: .leading, spacing: 18) {
                if editor.captionsOpen {
                    CaptionsPanel(editor: editor)
                } else if let box = editor.selectedBox {
                    TextPanel(editor: editor, box: box)
                } else if let o = editor.selectedOverlayClip {
                    OverlayPanel(editor: editor, overlay: o)
                } else if let sound = editor.selectedSoundPiece {
                    SoundPanel(editor: editor, sound: sound)
                } else if let index = editor.selected, let clip = editor.selectedClip {
                    ClipPanel(editor: editor, index: index, clip: clip)
                } else {
                    hint
                }
            }
            .padding(16)
            .frame(maxWidth: .infinity, alignment: .leading)
    }

    private var hint: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Nothing selected").font(.headline)
            Text("Click a clip on the timeline to crop, rotate or change its volume.")
            Text("Add words with Text (T) or Captions.")
            Text("Drag a clip up above the others to show it as a picture-in-picture box. Add music with Add audio.")
            Text("Space plays · S splits · ⌫ deletes · ←/→ steps a frame · ⌘Z undoes")
                .foregroundStyle(Palette.muted)
        }
        .font(.system(size: 12))
        .foregroundStyle(Palette.ink)
    }
}

// MARK: - Clip

private struct ClipPanel: View {
    let editor: Editor
    let index: Int
    let clip: Clip

    var body: some View {
        PanelTitle("Clip \(index + 1)", subtitle: "\(clip.url.lastPathComponent) · \(clock(clip.lengthMs))")

        Group {
            Header("Frame")
            HStack {
                SmallButton("Rotate 90°", "rotate.right") { editor.rotate() }
                SmallButton("Reset", "arrow.counterclockwise") { editor.resetFraming() }
                    .disabled(clip.framing.isPlain)
            }
            LabeledSlider("Straighten", value: clip.framing.angle, range: -Frame.maxAngle...Frame.maxAngle,
                          text: String(format: "%.1f°", clip.framing.angle),
                          set: { var f = clip.framing; f.angle = Frame.angle($0); editor.setFraming(f, key: "angle") },
                          done: editor.endEditSession)
            LabeledSlider("Zoom", value: clip.framing.zoom, range: 1...Frame.maxZoom,
                          text: String(format: "%.1f×", clip.framing.zoom),
                          set: { var f = clip.framing; f.zoom = $0; editor.setFraming(f, key: "zoom") },
                          done: editor.endEditSession)
            Text("Drag the picture to move it.").font(.system(size: 11)).foregroundStyle(Palette.muted)
        }

        AdjustSliders(adjust: clip.adjust, done: editor.endEditSession) { key, a in editor.setAdjust(a, key: key) }

        Group {
            Header("Sound")
            if clip.isStill {
                Text("A freeze frame is silent. Drag its ends to make it longer or shorter.")
                    .font(.system(size: 11)).foregroundStyle(Palette.muted)
            } else if clip.soundDetached {
                DetachedNote(editor: editor, owner: clip.id)
            } else {
                if editor.mainMuted {
                    Text("The main video row is muted (speaker on the left of the timeline).")
                        .font(.system(size: 11)).foregroundStyle(Palette.muted)
                }
                HStack {
                    SmallButton(clip.muted ? "Unmute" : "Mute", clip.muted ? "speaker.slash.fill" : "speaker.wave.2.fill") {
                        editor.toggleMute()
                    }
                    SmallButton("100%", "dial.medium") { editor.setVolume(1); editor.endEditSession() }
                        .disabled(clip.volume == 1 && !clip.muted)
                }
                LabeledSlider("Volume", value: Double(clip.muted ? 0 : clip.volume), range: 0...2,
                              text: clip.muted ? "Muted" : "\(Int((clip.volume * 100).rounded()))%",
                              set: { editor.setVolume(Float($0)) }, done: editor.endEditSession)
                if editor.canDetach(url: clip.url) {
                    SmallButton("Detach audio", "waveform.badge.minus") { editor.detachSound() }
                    Text("Puts the sound on its own lane so you can move and trim it separately.")
                        .font(.system(size: 11)).foregroundStyle(Palette.muted)
                }
            }
        }

        Group {
            Header("Clip")
            HStack {
                SmallButton("Split", "scissors") { editor.split() }
                SmallButton("Delete", "trash") { editor.delete() }
            }
            if !clip.isStill { ReverseButton(editor: editor, id: clip.id, reversed: clip.reversed) }
        }
    }
}

// MARK: - Text

private struct TextPanel: View {
    let editor: Editor
    let box: TextBox
    @FocusState private var typing: Bool

    var body: some View {
        PanelTitle("Text", subtitle: "\(clock(box.startMs)) – \(clock(box.endMs))")

        TextEditor(text: Binding(get: { box.text }, set: { editor.typeText(box.id, $0) }))
            .font(.system(size: 14))
            .focused($typing)
            .scrollContentBackground(.hidden)
            .padding(6)
            .frame(height: 76)
            .background(Palette.background, in: RoundedRectangle(cornerRadius: 8))
            .onAppear { if box.text.isEmpty { typing = true } }
            .onChange(of: box.id) { if box.text.isEmpty { typing = true } }
            .onChange(of: typing) { if !typing { editor.endEditSession() } }

        Header("Font")
        FontGrid(font: box.font) { f in editor.updateText(box.id) { $0.font = f } }
        WeightPicker(font: box.font, weight: box.weight) { w in editor.updateText(box.id) { $0.weight = w } }

        LabeledSlider("Size", value: box.size, range: Texts.minSize...Texts.maxSize,
                      text: "\(Int((box.size * Double(ExportSpec.height)).rounded())) px",
                      set: { v in editor.updateText(box.id, key: "size") { $0.size = v } }, done: editor.endEditSession)

        Header("Colour")
        Swatches(color: box.color) { c in editor.updateText(box.id) { $0.color = c } }

        Header("Background")
        Picker("", selection: Binding(get: { box.background }, set: { b in editor.updateText(box.id) { $0.background = b } })) {
            Text("None").tag(0)
            Text("Box").tag(1)
            Text("Highlight").tag(2)
        }
        .pickerStyle(.segmented)
        .labelsHidden()

        Header("Position")
        HStack {
            SmallButton("Centre", "align.horizontal.center") { editor.updateText(box.id) { $0.x = 0.5 } }
            SmallButton("Middle", "align.vertical.center") { editor.updateText(box.id) { $0.y = 0.5 } }
        }

        Header("Text box")
        HStack {
            SmallButton("Duplicate", "plus.square.on.square") { editor.duplicateText(box.id) }
            SmallButton("Split", "scissors") { editor.splitText(box.id) }
            SmallButton("Delete", "trash") { editor.deleteText(box.id) }
        }
        Text("Drag its bar on the timeline to move it in time; drag the ends to change how long it shows.")
            .font(.system(size: 11)).foregroundStyle(Palette.muted)
    }
}

// MARK: - Overlay

private struct OverlayPanel: View {
    let editor: Editor
    let overlay: OverlayClip

    var body: some View {
        let o = overlay
        let look = o.look
        let set = { (key: String?, body: @escaping (inout OverlayClip) -> Void) in editor.updateOverlay(o.id, key: key, body) }
        PanelTitle("Overlay", subtitle: "\(o.url.lastPathComponent) · \(clock(o.atMs)) – \(clock(o.untilMs))")

        Group {
            Header("Box")
            LabeledSlider("Size", value: look.size, range: OverlayLook.minSize...OverlayLook.maxSize,
                          text: "\(Int((look.size * 100).rounded()))% wide",
                          set: { v in set("size") { $0.look.size = v } }, done: editor.endEditSession)
            LabeledSlider("Corners", value: look.corner, range: 0...OverlayLook.maxCorner,
                          text: look.corner == 0 ? "Square" : "\(Int((look.corner * 200).rounded()))%",
                          set: { v in set("corner") { $0.look.corner = v } }, done: editor.endEditSession)
            LabeledSlider("Border", value: look.border, range: 0...OverlayLook.maxBorder,
                          text: look.border == 0 ? "None" : "\(Int((look.border * Double(ExportSpec.width)).rounded())) px",
                          set: { v in set("border") { $0.look.border = v } }, done: editor.endEditSession)
            if look.border > 0 {
                Swatches(color: look.borderColor) { c in set(nil) { $0.look.borderColor = c } }
            }
            LabeledSlider("Shadow", value: look.shadow, range: 0...1,
                          text: look.shadow == 0 ? "None" : "\(Int((look.shadow * 100).rounded()))%",
                          set: { v in set("shadow") { $0.look.shadow = v } }, done: editor.endEditSession)
            HStack {
                SmallButton("Centre", "align.horizontal.center") { set(nil) { $0.look.x = 0.5 } }
                SmallButton("Middle", "align.vertical.center") { set(nil) { $0.look.y = 0.5 } }
            }
            Text("Drag the box on the preview to move it; pinch to resize.").font(.system(size: 11)).foregroundStyle(Palette.muted)
        }

        Group {
            Header("Fade")
            FadeSliders(fadeIn: look.fadeInMs, fadeOut: look.fadeOutMs, done: editor.endEditSession,
                        setIn: { v in set("fadein") { $0.look.fadeInMs = v } },
                        setOut: { v in set("fadeout") { $0.look.fadeOutMs = v } })
        }

        Group {
            Header("Frame")
            HStack {
                SmallButton("Rotate 90°", "rotate.right") {
                    set(nil) { $0.framing.quarterTurns = ($0.framing.quarterTurns + 1) % 4; $0.framing.panX = 0; $0.framing.panY = 0 }
                }
                SmallButton("Reset", "arrow.counterclockwise") { set(nil) { $0.framing = Framing() } }
                    .disabled(o.framing.isPlain)
            }
            LabeledSlider("Straighten", value: o.framing.angle, range: -Frame.maxAngle...Frame.maxAngle,
                          text: String(format: "%.1f°", o.framing.angle),
                          set: { v in set("angle") { $0.framing.angle = Frame.angle(v) } }, done: editor.endEditSession)
            LabeledSlider("Zoom", value: o.framing.zoom, range: 1...Frame.maxZoom,
                          text: String(format: "%.1f×", o.framing.zoom),
                          set: { v in set("zoom") { $0.framing.zoom = v } }, done: editor.endEditSession)
        }

        AdjustSliders(adjust: o.adjust, done: editor.endEditSession) { key, a in
            set(key.map { "adjust-\($0)" }) { $0.adjust = a.clamped() }
        }

        Group {
            Header("Sound")
            if o.freezeMs != nil {
                Text("A freeze frame is silent.").font(.system(size: 11)).foregroundStyle(Palette.muted)
            } else if o.soundDetached {
                DetachedNote(editor: editor, owner: o.id)
            } else if editor.canDetach(url: o.url) {
                if editor.mutedLines.contains(o.lane) {
                    Text("Its line is muted (speaker on the left of the timeline).")
                        .font(.system(size: 11)).foregroundStyle(Palette.muted)
                }
                HStack {
                    SmallButton(o.muted ? "Unmute" : "Mute", o.muted ? "speaker.slash.fill" : "speaker.wave.2.fill") {
                        editor.updateOverlaySound(o.id) { $0.muted.toggle() }
                    }
                    SmallButton("100%", "dial.medium") { editor.updateOverlaySound(o.id) { $0.volume = 1; $0.muted = false } }
                        .disabled(o.volume == 1 && !o.muted)
                }
                LabeledSlider("Volume", value: Double(o.muted ? 0 : o.volume), range: 0...2,
                              text: o.muted ? "Muted" : "\(Int((o.volume * 100).rounded()))%",
                              set: { v in editor.updateOverlaySound(o.id, key: "volume") { $0.volume = Float(v); $0.muted = false } },
                              done: editor.endEditSession)
                SmallButton("Detach audio", "waveform.badge.minus") { editor.detachSound() }
            } else {
                Text("This clip has no sound.").font(.system(size: 11)).foregroundStyle(Palette.muted)
            }
        }

        Group {
            Header("Overlay")
            HStack {
                SmallButton("Delete", "trash") { editor.deleteOverlay(o.id) }
                if o.freezeMs == nil { ReverseButton(editor: editor, id: o.id, reversed: o.reversed) }
            }
            Text("Drag its bar to move it in time or to another line, or down onto the clips to put it back in the video. It moves with the clip under its start.")
                .font(.system(size: 11)).foregroundStyle(Palette.muted)
        }
    }
}

// MARK: - Sound

private struct SoundPanel: View {
    let editor: Editor
    let sound: Sound

    var body: some View {
        let s = sound
        PanelTitle(s.isMusic ? "Audio" : "Detached sound",
                   subtitle: "\(s.url.lastPathComponent) · \(clock(s.atMs)) – \(clock(s.untilMs))")
        if !s.isMusic {
            Label(s.linked ? "Moves with its clip" : "Moves on its own", systemImage: s.linked ? "link" : "link.badge.plus")
                .font(.system(size: 11)).foregroundStyle(Palette.muted)
        }

        Header("Volume")
        HStack {
            SmallButton("100%", "dial.medium") { editor.updateSound(s.id) { $0.volume = 1 } }.disabled(s.volume == 1)
            SmallButton(s.muted ? "Unmute" : "Mute", s.muted ? "speaker.slash.fill" : "speaker.wave.2.fill") {
                editor.updateSound(s.id) { $0.muted.toggle() }
            }
        }
        if editor.mutedLanes.contains(s.lane) {
            Text("Its lane is muted (speaker on the left of the timeline).")
                .font(.system(size: 11)).foregroundStyle(Palette.muted)
        }
        LabeledSlider("Volume", value: Double(s.volume), range: 0...2, text: "\(Int((s.volume * 100).rounded()))%",
                      set: { v in editor.updateSound(s.id, key: "volume") { $0.volume = Float(v) } }, done: editor.endEditSession)

        Header("Fade")
        FadeSliders(fadeIn: s.fadeInMs, fadeOut: s.fadeOutMs, done: editor.endEditSession,
                    setIn: { v in editor.updateSound(s.id, key: "fadein") { $0.fadeInMs = v } },
                    setOut: { v in editor.updateSound(s.id, key: "fadeout") { $0.fadeOutMs = v } })

        Header(s.isMusic ? "Audio" : "Sound")
        HStack {
            if !s.isMusic {
                SmallButton("Restore to clip", "arrow.uturn.up") { editor.reattach(s.id) }.disabled(!editor.canReattach(s))
            }
            SmallButton("Delete", "trash") { editor.deleteSound(s.id) }
        }
        Text("Drag it to move it in time or to another lane; drag its ends to trim it.")
            .font(.system(size: 11)).foregroundStyle(Palette.muted)
    }
}

/// Plays the piece backwards (or forwards again); a spinner while its reversed copy is made.
private struct ReverseButton: View {
    let editor: Editor
    let id: Int64
    let reversed: Bool

    var body: some View {
        if editor.reversing.contains(id) {
            HStack(spacing: 6) {
                ProgressView().controlSize(.small)
                Text("Reversing…").font(.system(size: 11)).foregroundStyle(Palette.muted)
            }
        } else {
            SmallButton(reversed ? "Play forwards" : "Reverse", reversed ? "forward.fill" : "backward.fill") {
                editor.toggleReverse(id)
            }
        }
    }
}

/// Shown on a clip or overlay whose sound is on an audio lane.
private struct DetachedNote: View {
    let editor: Editor
    let owner: Int64

    var body: some View {
        let sound = editor.detachedSound(of: owner)
        Text(sound == nil ? "Its sound was detached and then deleted, so it plays silent." : "Its sound is on an audio lane.")
            .font(.system(size: 11)).foregroundStyle(Palette.muted)
        HStack {
            if let s = sound { SmallButton("Select sound", "waveform") { editor.selectSound(s.id) } }
            SmallButton("Restore audio", "arrow.uturn.up") { editor.restoreAudio(owner) }
        }
    }
}

/// Fade in and out, 0–5 s each.
private struct FadeSliders: View {
    let fadeIn: Int64
    let fadeOut: Int64
    let done: () -> Void
    let setIn: (Int64) -> Void
    let setOut: (Int64) -> Void

    var body: some View {
        let max = Double(OverlayLook.maxFadeMs) / 1000
        LabeledSlider("Fade in", value: Double(fadeIn) / 1000, range: 0...max,
                      text: fadeIn == 0 ? "None" : String(format: "%.1f s", Double(fadeIn) / 1000),
                      set: { setIn(Int64(($0 * 10).rounded() * 100)) }, done: done)
        LabeledSlider("Fade out", value: Double(fadeOut) / 1000, range: 0...max,
                      text: fadeOut == 0 ? "None" : String(format: "%.1f s", Double(fadeOut) / 1000),
                      set: { setOut(Int64(($0 * 10).rounded() * 100)) }, done: done)
    }
}

// MARK: - Captions

private struct CaptionsPanel: View {
    @Bindable var editor: Editor

    var body: some View {
        HStack {
            PanelTitle("Captions", subtitle: editor.captions.isEmpty ? "Words from what's said" : "\(editor.captions.count) lines")
            Spacer()
            Button("Done") { editor.captionsOpen = false }
        }

        switch editor.listening {
        case let .busy(message):
            HStack(spacing: 10) {
                ProgressView().controlSize(.small)
                Text(message).font(.system(size: 12))
                Spacer()
                Button("Cancel") { editor.cancelListening() }
            }
            .padding(10)
            .background(Palette.background, in: RoundedRectangle(cornerRadius: 8))
        case let .failed(message):
            VStack(alignment: .leading, spacing: 6) {
                Text(message).font(.system(size: 12))
                Button("OK") { editor.dismissListening() }
            }
            .padding(10)
            .background(Color.orange.opacity(0.15), in: RoundedRectangle(cornerRadius: 8))
        case .idle:
            EmptyView()
        }

        Header("Language")
        Picker("", selection: $editor.speechLocale) {
            ForEach(Speech.locales, id: \.identifier) { l in Text(Speech.name(l)).tag(l.identifier) }
        }
        .labelsHidden()
        Text(Speech.onDevice(editor.speechLocale) ? "Recognised on this Mac." : "This language is recognised by Apple's servers.")
            .font(.system(size: 11)).foregroundStyle(Palette.muted)
        SmallButton(editor.captions.isEmpty ? "Listen" : "Listen again", "waveform") { editor.listen() }
            .disabled(editor.listening != .idle)

        if !editor.captions.isEmpty {
            style
            Header("Lines")
            LinesList(editor: editor)
            SmallButton("Delete all captions", "trash") { editor.deleteCaptions() }
        }
    }

    @ViewBuilder private var style: some View {
        let shared = editor.captionStyle
        let line = editor.selectedCaption.flatMap { id in editor.captions.first { $0.id == id } }
        let s = line.map { shared.look(for: $0) } ?? shared
        let set = { (n: CaptionStyle) in editor.setCaptionLook(n) }
        HStack {
            Header(line == nil ? "Style · all lines" : "Style · this line")
            Spacer()
            if let line {
                Button("All lines") { editor.selectedCaption = nil }
                    .font(.system(size: 11)).buttonStyle(.link)
                    .help("Stop styling just this line")
                Button("Apply to all") { editor.applyCaptionLookToAll(line.id) }
                    .font(.system(size: 11)).buttonStyle(.link)
                    .help("Every line gets this line's style")
            }
        }
        FontGrid(font: s.font) { f in var n = s; n.font = f; set(n) }
        WeightPicker(font: s.font, weight: s.weight) { w in var n = s; n.weight = w; set(n) }
        Toggle("Dark box behind", isOn: Binding(get: { s.box }, set: { b in var n = s; n.box = b; set(n) }))
        Text("Text").font(.system(size: 11)).foregroundStyle(Palette.muted)
        Swatches(color: s.color) { c in var n = s; n.color = c; set(n) }
        Toggle("Highlight the spoken word", isOn: Binding(get: { s.highlightOn }, set: { b in var n = s; n.highlightOn = b; set(n) }))
        if s.highlightOn {
            Swatches(color: s.highlight) { c in var n = s; n.highlight = c; set(n) }
            Picker("", selection: Binding(get: { s.effect }, set: { v in var n = s; n.effect = v; set(n) })) {
                ForEach(SpokenEffect.names.indices, id: \.self) { i in Text(SpokenEffect.names[i]).tag(i) }
            }
            .pickerStyle(.segmented).labelsHidden()
        }
        Text("Position · drag a caption on the preview to move them all").font(.system(size: 11)).foregroundStyle(Palette.muted)
        Picker("", selection: Binding(get: { shared.position }, set: { p in editor.presetCaptions(p) })) {
            Text("Top").tag(0)
            Text("Middle").tag(1)
            Text("Bottom").tag(2)
        }
        .pickerStyle(.segmented).labelsHidden()
        Text("Words per line").font(.system(size: 11)).foregroundStyle(Palette.muted)
        Picker("", selection: Binding(get: { shared.perLine }, set: { p in var n = shared; n.perLine = p; editor.setCaptionStyle(n) })) {
            Text("2–3").tag(0)
            Text("3–5").tag(1)
            Text("6+").tag(2)
        }
        .pickerStyle(.segmented).labelsHidden()
    }
}

/// Every caption line; the one selected (or under the playhead) is open for editing.
private struct LinesList: View {
    let editor: Editor

    var body: some View {
        let open = editor.selectedCaption ?? Captions.at(editor.captions, editor.positionMs)?.id
        VStack(spacing: 4) {
            if let id = open {
                HStack {
                    SmallButton("Split here", "scissors") { editor.splitCaption(id) }
                    SmallButton("Merge ↑", "arrow.up.to.line") { editor.mergeCaptionUp(id) }
                        .disabled(editor.captions.first?.id == id)
                    SmallButton("", "trash") { editor.deleteCaption(id) }
                }
                .padding(.bottom, 4)
            }
            ForEach(editor.captions) { c in
                LineRow(editor: editor, caption: c, open: c.id == open)
            }
        }
    }
}

private struct LineRow: View {
    let editor: Editor
    let caption: Caption
    let open: Bool
    @State private var text = ""
    @FocusState private var focused: Bool

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 8) {
            Text(clock(caption.startMs)).font(.system(size: 10).monospacedDigit()).foregroundStyle(Palette.muted)
                .frame(width: 44, alignment: .leading)
                .overlay(alignment: .trailing) {
                    // This line has its own style.
                    if caption.style != nil {
                        Circle().fill(Palette.accent).frame(width: 6, height: 6).help("Has its own style")
                    }
                }
            TextField("", text: $text, axis: .vertical)
                .textFieldStyle(.plain)
                .font(.system(size: 12))
                .focused($focused)
                .onSubmit(commit)
                .onChange(of: focused) { if !focused { commit() } else { select() } }
        }
        .padding(.horizontal, 8).padding(.vertical, 6)
        .background(open ? Palette.accent.opacity(0.15) : Color.clear, in: RoundedRectangle(cornerRadius: 6))
        .contentShape(Rectangle())
        .onTapGesture(perform: select)
        .onAppear { text = caption.text }
        .onChange(of: caption.text) { if !focused { text = caption.text } }
    }

    private func select() {
        editor.selectedCaption = caption.id
        editor.scrub(to: caption.startMs)
    }

    private func commit() {
        if text != caption.text { editor.retypeCaption(caption.id, text) }
        editor.endEditSession()
    }
}

// MARK: - Pieces

private struct PanelTitle: View {
    let title: String
    let subtitle: String
    init(_ title: String, subtitle: String) {
        self.title = title
        self.subtitle = subtitle
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title).font(.system(size: 16, weight: .bold))
            Text(subtitle).font(.system(size: 11)).foregroundStyle(Palette.muted).lineLimit(1).truncationMode(.middle)
        }
    }
}

private struct Header: View {
    let title: String
    init(_ title: String) { self.title = title }
    var body: some View {
        Text(title.uppercased()).font(.system(size: 10, weight: .semibold)).foregroundStyle(Palette.muted).padding(.top, 4)
    }
}

struct SmallButton: View {
    let title: String
    let icon: String
    let action: () -> Void
    @Environment(\.isEnabled) private var enabled

    init(_ title: String, _ icon: String, action: @escaping () -> Void) {
        self.title = title
        self.icon = icon
        self.action = action
    }

    var body: some View {
        Button(action: action) {
            HStack(spacing: 5) {
                Image(systemName: icon)
                if !title.isEmpty { Text(title) }
            }
            .font(.system(size: 12, weight: .medium))
            .padding(.horizontal, 10).padding(.vertical, 6)
            .background(Palette.background, in: RoundedRectangle(cornerRadius: 7))
            .opacity(enabled ? 1 : 0.4)
        }
        .buttonStyle(.plain)
    }
}

/// Brightness, contrast and the other colour settings, each shown as -100…100 (or 0…100).
private struct AdjustSliders: View {
    let adjust: Adjust
    let done: () -> Void
    /// The slider's name (nil for Reset) and the new settings.
    let set: (String?, Adjust) -> Void

    private static let rows: [(String, WritableKeyPath<Adjust, Double>, Bool)] = [
        ("Brightness", \.brightness, true), ("Contrast", \.contrast, true), ("Saturation", \.saturation, true),
        ("Warmth", \.warmth, true), ("Highlights", \.highlights, true), ("Shadows", \.shadows, true),
        ("Sharpen", \.sharpen, false), ("Vignette", \.vignette, false),
    ]

    var body: some View {
        Group {
            HStack {
                Header("Adjust")
                Spacer()
                if !adjust.isPlain {
                    Button("Reset") { set(nil, Adjust()); done() }
                        .font(.system(size: 11))
                        .buttonStyle(.link)
                }
            }
            ForEach(Self.rows, id: \.0) { name, key, both in
                let value = adjust[keyPath: key]
                let shown = Int((value * 100).rounded())
                LabeledSlider(name, value: value, range: both ? -1...1 : 0...1,
                              text: shown == 0 ? "0" : (both && shown > 0 ? "+\(shown)" : "\(shown)"),
                              set: { v in
                                  var a = adjust
                                  // Sticks to 0 near the middle, so it's easy to go back to untouched.
                                  a[keyPath: key] = abs(v) < 0.03 ? 0 : v
                                  set(name, a)
                              }, done: done)
            }
        }
    }
}

private struct LabeledSlider: View {
    let title: String
    let value: Double
    let range: ClosedRange<Double>
    let text: String
    let set: (Double) -> Void
    let done: () -> Void

    init(_ title: String, value: Double, range: ClosedRange<Double>, text: String,
         set: @escaping (Double) -> Void, done: @escaping () -> Void) {
        self.title = title
        self.value = value
        self.range = range
        self.text = text
        self.set = set
        self.done = done
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            HStack {
                Text(title).font(.system(size: 12))
                Spacer()
                Text(text).font(.system(size: 11).monospacedDigit()).foregroundStyle(Palette.muted)
            }
            Slider(value: Binding(get: { value }, set: set), in: range) { editing in if !editing { done() } }
                .controlSize(.small)
        }
    }
}

/// The seven fonts, each written in itself.
struct FontGrid: View {
    let font: Int
    let pick: (Int) -> Void

    var body: some View {
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 82), spacing: 6)], spacing: 6) {
            ForEach(Fonts.order, id: \.self) { f in
                Button { pick(f) } label: {
                    Text(Fonts.names[f])
                        .font(Font(FontBook.font(f, weight: 1, size: f == Fonts.caveat ? 17 : 14)))
                        .lineLimit(1)
                        .minimumScaleFactor(0.7)
                        .frame(maxWidth: .infinity, minHeight: 30)
                        .background(f == font ? Palette.accent.opacity(0.18) : Palette.background,
                                    in: RoundedRectangle(cornerRadius: 7))
                        .overlay(RoundedRectangle(cornerRadius: 7).strokeBorder(f == font ? Palette.accent : .clear, lineWidth: 1.5))
                }
                .buttonStyle(.plain)
            }
        }
    }
}

struct WeightPicker: View {
    let font: Int
    let weight: Int
    let pick: (Int) -> Void

    var body: some View {
        Picker("", selection: Binding(get: { Fonts.hasWeights(font) ? weight : 0 }, set: pick)) {
            ForEach(Fonts.weightNames.indices, id: \.self) { i in Text(Fonts.weightNames[i]).tag(i) }
        }
        .pickerStyle(.segmented)
        .labelsHidden()
        .disabled(!Fonts.hasWeights(font))
    }
}

/// A few ready colours and the system colour picker for any other.
struct Swatches: View {
    let color: UInt32
    let pick: (UInt32) -> Void
    static let colors: [UInt32] = [0xFFFF_FFFF, 0xFF2A_2C31, 0xFFFD_E047, 0xFFF9_7316, 0xFFEF_4444, 0xFFEC_4899, 0xFF5B_8DEF, 0xFF22_C55E]

    var body: some View {
        HStack(spacing: 6) {
            ForEach(Self.colors, id: \.self) { c in
                Button { pick(c) } label: {
                    Circle().fill(Color(argb: c))
                        .frame(width: 22, height: 22)
                        .overlay(Circle().strokeBorder(Palette.muted.opacity(0.5), lineWidth: 1))
                        .overlay(Circle().strokeBorder(Palette.accent, lineWidth: c == color ? 2.5 : 0).padding(-3))
                }
                .buttonStyle(.plain)
            }
            ColorPicker("", selection: Binding(get: { Color(argb: color) }, set: { pick($0.argb) }), supportsOpacity: false)
                .labelsHidden()
        }
    }
}

extension Color {
    init(argb: UInt32) {
        self.init(.sRGB, red: Double((argb >> 16) & 0xFF) / 255, green: Double((argb >> 8) & 0xFF) / 255,
                  blue: Double(argb & 0xFF) / 255, opacity: Double((argb >> 24) & 0xFF) / 255)
    }

    var argb: UInt32 {
        let c = NSColor(self).usingColorSpace(.sRGB) ?? .white
        func byte(_ v: CGFloat) -> UInt32 { UInt32(min(max(v, 0), 1) * 255 + 0.5) }
        return 0xFF00_0000 | byte(c.redComponent) << 16 | byte(c.greenComponent) << 8 | byte(c.blueComponent)
    }
}
