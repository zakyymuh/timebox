import AppKit
import SwiftUI
import UniformTypeIdentifiers
import CutCore

/// The window: Home when no draft is open, else the editor.
struct RootView: View {
    @Bindable var editor: Editor
    @State private var dropping = false
    @State private var monitors: [Any] = []

    var body: some View {
        Group {
            if editor.draftId == nil {
                HomeView(editor: editor)
            } else {
                EditorView(editor: editor)
            }
        }
        .background(Palette.background)
        .foregroundStyle(Palette.ink)
        .overlay { if dropping { dropHint } }
        .dropDestination(for: URL.self) { urls, _ in
            let videos = urls.filter(isVideo)
            let audio = urls.filter(isAudio)
            editor.add(videos)
            if !editor.clips.isEmpty || !videos.isEmpty { editor.addAudio(audio) }
            return !videos.isEmpty || !audio.isEmpty
        } isTargeted: { dropping = $0 }
        // One picker for both (two pickers in one window fight): audio when Add audio opened it.
        .fileImporter(isPresented: Binding(get: { editor.importing || editor.importingAudio },
                                           set: { if !$0 { editor.importing = false; editor.importingAudio = false } }),
                      allowedContentTypes: editor.pickingAudio ? [.audio] : [.movie], allowsMultipleSelection: true) { result in
            guard case let .success(urls) = result else { return }
            if editor.pickingAudio { editor.addAudio(urls) } else { editor.add(urls) }
        }
        .alert("Something went wrong", isPresented: Binding(
            get: { editor.problem != nil }, set: { if !$0 { editor.problem = nil } }
        )) {
            Button("OK") { editor.problem = nil }
        } message: {
            Text(editor.problem ?? "")
        }
        .onAppear(perform: watchInput)
        .onDisappear { monitors.forEach(NSEvent.removeMonitor) }
    }

    private var dropHint: some View {
        RoundedRectangle(cornerRadius: 14)
            .strokeBorder(Palette.accent, style: StrokeStyle(lineWidth: 3, dash: [8, 6]))
            .background(Palette.accent.opacity(0.08), in: RoundedRectangle(cornerRadius: 14))
            .padding(10)
            .allowsHitTesting(false)
    }

    /// Plain keys (no ⌘) and two-finger scrolling over the timeline. Not menu shortcuts, so they
    /// never steal typing from a text field.
    private func watchInput() {
        let editor = editor
        monitors.append(NSEvent.addLocalMonitorForEvents(matching: .scrollWheel) { e in
            MainActor.assumeIsolated {
                guard editor.timelineHovered, !editor.clips.isEmpty else { return e }
                editor.scrollWheel(e)
                return nil
            }
        } as Any)
        monitors.append(NSEvent.addLocalMonitorForEvents(matching: .keyDown) { e in
            MainActor.assumeIsolated {
                if NSApp.keyWindow?.firstResponder is NSText { return e }
                guard editor.draftId != nil, NSApp.keyWindow?.attachedSheet == nil,
                      e.modifierFlags.intersection([.command, .control, .option]).isEmpty else { return e }
                let shift = e.modifierFlags.contains(.shift)
                let second = Int(1000 / max(editor.frameMs, 1))
                switch e.keyCode {
                case 49: editor.togglePlay()
                case 1: editor.split()
                case 17: editor.addText()
                case 51, 117: editor.delete()
                case 123: editor.step(shift ? -second : -1)
                case 124: editor.step(shift ? second : 1)
                case 53:
                    editor.select(nil)
                    editor.selectText(nil)
                    editor.selectOverlay(nil)
                    editor.captionsOpen = false
                default: return e
                }
                return nil
            }
        } as Any)
    }
}

struct EditorView: View {
    @Bindable var editor: Editor

    var body: some View {
        VStack(spacing: 0) {
            toolbar
            if editor.clips.isEmpty {
                empty
            } else {
                // Two columns: the 9:16 preview, and the timeline beside it; settings on the right.
                GeometryReader { geo in
                    HStack(spacing: 0) {
                        VStack(spacing: 0) {
                            StageView(editor: editor)
                                .shadow(color: .black.opacity(0.12), radius: 8, y: 2)
                                .padding(14)
                                .frame(maxWidth: .infinity, maxHeight: .infinity)
                            Transport(editor: editor)
                        }
                        .frame(width: Self.stageWidth(geo.size))
                        Divider()
                        VStack(spacing: 0) {
                            TimelineBar(editor: editor)
                            Divider()
                            TimelineView(editor: editor)
                                .frame(maxWidth: .infinity, maxHeight: .infinity)
                        }
                        .background(Palette.surface)
                        Divider()
                        Inspector(editor: editor)
                    }
                }
            }
        }
        .overlay { ExportCard(editor: editor) }
    }

    /// As wide as a 9:16 picture filling the height, leaving the timeline at least 360 points.
    static func stageWidth(_ size: CGSize) -> CGFloat {
        let picture = max(size.height - 28 - 40, 200) * 9 / 16 + 28
        return max(min(picture, size.width - Inspector.width - 360), 220)
    }

    private var toolbar: some View {
        HStack(spacing: 6) {
            Button { editor.close() } label: {
                Image(systemName: "chevron.left").font(.system(size: 13, weight: .semibold)).frame(width: 26, height: 26)
            }
            .buttonStyle(.plain)
            .help("Back to drafts")
            TextField("Name", text: $editor.draftName)
                .textFieldStyle(.plain)
                .font(.system(size: 14, weight: .bold))
                .frame(width: 170)
            ToolButton("Undo", "arrow.uturn.backward") { editor.undo() }.disabled(!editor.canUndo)
            Divider().frame(height: 20).padding(.horizontal, 4)
            ToolButton("Add clips", "plus") { editor.importing = true }
            ToolButton("Split", "scissors") { editor.split() }.disabled(editor.clips.isEmpty)
            ToolButton("Delete", "trash") { editor.delete() }.disabled(editor.clips.isEmpty)
            ToolButton("Text", "textformat") { editor.addText() }.disabled(editor.clips.isEmpty)
            ToolButton("Captions", "captions.bubble") { editor.openCaptions() }.disabled(editor.clips.isEmpty)
            ToolButton("Add audio", "music.note") { editor.importingAudio = true }.disabled(editor.clips.isEmpty)
            if editor.loading > 0 {
                ProgressView().controlSize(.small).padding(.leading, 8)
            }
            Spacer()
            Button { editor.startExport() } label: {
                Label("Export", systemImage: "square.and.arrow.up")
                    .font(.system(size: 13, weight: .semibold))
                    .padding(.horizontal, 14).padding(.vertical, 7)
                    .background(Palette.accent, in: Capsule())
                    .foregroundStyle(.white)
            }
            .buttonStyle(.plain)
            .disabled(!editor.canExport)
            .opacity(editor.canExport ? 1 : 0.4)
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
        .background(Palette.surface)
    }

    private var empty: some View {
        VStack(spacing: 12) {
            Image(systemName: "film.stack").font(.system(size: 42, weight: .light)).foregroundStyle(Palette.muted)
            Text("Drop videos here").font(.system(size: 17, weight: .semibold))
            Text("or").foregroundStyle(Palette.muted)
            Button("Choose videos…") { editor.importing = true }
                .controlSize(.large)
            if editor.loading > 0 { ProgressView().controlSize(.small) }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}

/// Play/pause, the time, and the timeline zoom.
private struct Transport: View {
    @Bindable var editor: Editor

    var body: some View {
        HStack(spacing: 14) {
            Text(clock(editor.positionMs)).monospacedDigit()
            Button { editor.togglePlay() } label: {
                Image(systemName: editor.playing ? "pause.fill" : "play.fill")
                    .font(.system(size: 18))
                    .frame(width: 36, height: 30)
            }
            .buttonStyle(.plain)
            Text(clock(editor.totalMs)).monospacedDigit().foregroundStyle(Palette.muted)
        }
        .font(.system(size: 12))
        .padding(.bottom, 10)
        .frame(maxWidth: .infinity)
    }
}

/// Above the timeline: what it shows, and its zoom.
private struct TimelineBar: View {
    @Bindable var editor: Editor

    var body: some View {
        HStack(spacing: 6) {
            Text("Timeline").font(.system(size: 12, weight: .semibold))
            Spacer()
            Button { editor.zoom(by: 1 / 1.4) } label: { Image(systemName: "minus.magnifyingglass") }
                .buttonStyle(.plain)
                .help("Zoom out (⌘−)")
            Slider(value: Binding(get: { log(editor.pxPerSecond) }, set: { editor.pxPerSecond = exp($0) }),
                   in: log(6)...log(600))
                .frame(width: 130)
                .controlSize(.mini)
            Button { editor.zoom(by: 1.4) } label: { Image(systemName: "plus.magnifyingglass") }
                .buttonStyle(.plain)
                .help("Zoom in (⌘=)")
        }
        .foregroundStyle(Palette.ink)
        .padding(.horizontal, 12)
        .frame(height: 34)
    }
}

private struct ExportCard: View {
    let editor: Editor

    var body: some View {
        if editor.export != .idle {
            ZStack {
                Color.black.opacity(0.25).ignoresSafeArea()
                VStack(spacing: 14) {
                    switch editor.export {
                    case let .running(progress):
                        Text("Exporting…").font(.headline)
                        ProgressView(value: progress).frame(width: 240)
                        Text("\(Int(progress * 100))%").monospacedDigit().foregroundStyle(Palette.muted)
                        CardButton("Cancel") { editor.cancelExport() }.keyboardShortcut(.cancelAction)
                    case let .done(url):
                        Image(systemName: "checkmark.circle.fill").font(.system(size: 34)).foregroundStyle(Palette.accent)
                        Text("Saved to \(url.deletingLastPathComponent().lastPathComponent)").font(.headline)
                        Text(url.lastPathComponent).foregroundStyle(Palette.muted)
                        HStack {
                            CardButton("Show in Finder") {
                                NSWorkspace.shared.activateFileViewerSelecting([url])
                                editor.closeExport()
                            }
                            CardButton("Done", main: true) { editor.closeExport() }.keyboardShortcut(.defaultAction)
                        }
                    case let .failed(message):
                        Image(systemName: "exclamationmark.triangle.fill").font(.system(size: 30)).foregroundStyle(.orange)
                        Text("Export failed").font(.headline)
                        Text(message).foregroundStyle(Palette.muted).multilineTextAlignment(.center).frame(maxWidth: 300)
                        CardButton("OK", main: true) { editor.closeExport() }.keyboardShortcut(.defaultAction)
                    case .idle:
                        EmptyView()
                    }
                }
                .padding(26)
                .frame(minWidth: 300)
                .background(Palette.surface, in: RoundedRectangle(cornerRadius: 14))
                .shadow(radius: 20)
            }
        }
    }
}

/// A plainly readable button for cards and sheets: dark text on grey, or white on the accent.
struct CardButton: View {
    let title: String
    let main: Bool
    let action: () -> Void

    init(_ title: String, main: Bool = false, action: @escaping () -> Void) {
        self.title = title
        self.main = main
        self.action = action
    }

    var body: some View {
        Button(action: action) {
            Text(title)
                .font(.system(size: 13, weight: .semibold))
                .padding(.horizontal, 16).padding(.vertical, 7)
                .background(main ? Palette.accent : Palette.background, in: RoundedRectangle(cornerRadius: 8))
                .foregroundStyle(main ? Color.white : Palette.ink)
                .contentShape(RoundedRectangle(cornerRadius: 8))
        }
        .buttonStyle(.plain)
    }
}

private struct ToolButton: View {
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
            Label(title, systemImage: icon)
                .font(.system(size: 12, weight: .medium))
                .padding(.horizontal, 9).padding(.vertical, 6)
                .background(Palette.background, in: RoundedRectangle(cornerRadius: 7))
                .opacity(enabled ? 1 : 0.4)
        }
        .buttonStyle(.plain)
    }
}

func isAudio(_ url: URL) -> Bool {
    !isVideo(url) && ((try? url.resourceValues(forKeys: [.contentTypeKey]).contentType?.conforms(to: .audio)) == true
        || UTType(filenameExtension: url.pathExtension)?.conforms(to: .audio) == true)
}

func isVideo(_ url: URL) -> Bool {
    (try? url.resourceValues(forKeys: [.contentTypeKey]).contentType?.conforms(to: .movie)) == true
        || UTType(filenameExtension: url.pathExtension)?.conforms(to: .movie) == true
}
