import AVFoundation
import AppKit
import SwiftUI
import CutCore

/// Terminal modes for checking the app without clicking through it:
/// - `CUT --export a.mov b.mov …` joins the files and exports them, then quits.
/// - `CUT --snapshot out.png a.mov …` draws the editor with those clips into a PNG.
/// Either takes `--demo` to add a tilted, zoomed, louder first clip, a text box and captions.
enum Headless {
    @MainActor static func runIfAsked() -> Bool {
        let args = CommandLine.arguments
        let demo = args.contains("--demo")
        let files = { (from: Int) in args[from...].filter { !$0.hasPrefix("--") }.map { URL(fileURLWithPath: $0) } }
        if let flag = args.firstIndex(of: "--snapshot") {
            snapshot(to: URL(fileURLWithPath: args[flag + 1]), files: files(flag + 2), demo: demo)
            return true
        }
        if let flag = args.firstIndex(of: "--export") {
            export(files(flag + 1), demo: demo)
            return true
        }
        return false
    }

    static func demoEdit(_ edit: EditState) -> EditState {
        var e = edit
        if !e.clips.isEmpty {
            e.clips[0].framing = Framing(quarterTurns: 0, angle: 8, zoom: 1.4, panX: 0.5, panY: 0)
            e.clips[0].volume = 1.6
        }
        let total = Timeline.totalMs(e.clips)
        e.texts = [TextBox(id: 900, text: "Gymno season\nis here", startMs: 0, endMs: total, x: 0.5, y: 0.22,
                           size: 0.06, font: Fonts.bebas, weight: 0, color: 0xFFFF_FFFF, background: 0),
                   TextBox(id: 901, text: "new arrivals", startMs: 0, endMs: total, x: 0.5, y: 0.34,
                           size: 0.03, font: Fonts.poppins, weight: 2, color: 0xFF2A_2C31, background: 2)]
        let words = "This little cactus grew from seed in our greenhouse. Look at the stripes!".split(separator: " ")
            .enumerated().map { i, w in Word(String(w), Int64(i) * 350, Int64(i) * 350 + 300) }
        e.captions = Captions.chunk(words, perLine: 1, firstId: 1000)
        return e
    }

    @MainActor private static func export(_ urls: [URL], demo: Bool) {
        Task {
            do {
                var sources: [URL: Source] = [:]
                var edit = EditState()
                for (i, url) in urls.enumerated() {
                    let source = try await Source.load(url)
                    sources[url] = source
                    let lengthMs = Int64(try await source.asset.load(.duration).seconds * 1000)
                    edit.clips.append(Clip(id: Int64(i + 1), url: url, sourceMs: lengthMs, frameRate: source.frameRate,
                                           width: Int(source.display.width), height: Int(source.display.height)))
                }
                if demo { edit = demoEdit(edit) }
                let exporter = Exporter()
                kept = exporter
                exporter.start(edit, sources: sources) { state in
                    switch state {
                    case .done(let url):
                        print("done \(url.path)")
                        exit(0)
                    case .failed(let message):
                        print("failed \(message)")
                        exit(1)
                    default:
                        break
                    }
                }
            } catch {
                print("failed \(error.localizedDescription)")
                exit(1)
            }
        }
    }

    @MainActor private static func snapshot(to out: URL, files: [URL], demo: Bool) {
        let editor = Editor()
        editor.persist = false
        editor.add(files)
        Task {
            try? await Task.sleep(for: .seconds(4))
            if demo { editor.loadDemo() }
            editor.select(0)
            editor.seek(1200)
            try? await Task.sleep(for: .seconds(1))
            write(RootView(editor: editor).frame(width: 1320, height: 900), out)
            // The three inspector panels side by side.
            func panel() -> some View { InspectorContent(editor: editor).frame(width: 300, height: 1000, alignment: .top).background(Palette.surface) }
            let clipPanel = ImageRenderer(content: panel()).nsImage
            editor.selectText(900)
            let textPanel = ImageRenderer(content: panel()).nsImage
            editor.openCaptions()
            let captionPanel = ImageRenderer(content: panel()).nsImage
            write(HStack(alignment: .top, spacing: 8) {
                ForEach([clipPanel, textPanel, captionPanel].compactMap { $0 }, id: \.self) { Image(nsImage: $0) }
            }, out.deletingPathExtension().appendingPathExtension("panels.png"))
            exit(0)
        }
    }

    @MainActor private static var kept: Exporter?

    @MainActor private static func write(_ view: some View, _ out: URL) {
        let renderer = ImageRenderer(content: view)
        renderer.scale = 2
        if let image = renderer.cgImage,
           let data = NSBitmapImageRep(cgImage: image).representation(using: .png, properties: [:]) {
            try? data.write(to: out)
            print("wrote \(out.path)")
        }
    }
}

extension Editor {
    /// For `--demo` snapshots only.
    func loadDemo() {
        replaceForDemo(Headless.demoEdit(edit))
    }
}
