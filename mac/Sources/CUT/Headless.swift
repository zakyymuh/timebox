import AVFoundation
import AppKit
import SwiftUI
import CutCore

/// Terminal modes for checking the app without clicking through it:
/// - `CUT --export a.mov b.mov …` joins the files and exports them, then quits.
/// - `CUT --snapshot out.png a.mov …` draws the editor with those clips into a PNG.
/// `--export --reversed` plays every clip backwards (checks the reversed copies).
/// Either takes `--demo` to add a tilted, zoomed, louder, warmer first clip with a freeze frame,
/// a text box, captions, a detached sound and an overlay that plays its own sound.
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
            e.clips[0].adjust = Adjust(contrast: 0.4, saturation: 0.3, warmth: 0.7, vignette: 0.8)
        }
        let total = Timeline.totalMs(e.clips)
        e.texts = [TextBox(id: 900, text: "Gymno season\nis here", startMs: 0, endMs: total, x: 0.5, y: 0.22,
                           size: 0.06, font: Fonts.bebas, weight: 0, color: 0xFFFF_FFFF, background: 0),
                   TextBox(id: 901, text: "new arrivals", startMs: 0, endMs: total, x: 0.5, y: 0.34,
                           size: 0.03, font: Fonts.poppins, weight: 2, color: 0xFF2A_2C31, background: 2)]
        let words = "This little cactus grew from seed in our greenhouse. Look at the stripes!".split(separator: " ")
            .enumerated().map { i, w in Word(String(w), Int64(i) * 350, Int64(i) * 350 + 300) }
        e.captions = Captions.chunk(words, perLine: 1, firstId: 1000)
        // Captions moved up a little with a pill on the spoken word; the second line has its own
        // red look that pops.
        e.captionStyle.effect = SpokenEffect.pill
        e.captionStyle.y = 0.62
        e.captionStyle.position = -1
        if e.captions.count > 1 {
            var own = e.captionStyle
            own.color = 0xFFEF_4444
            own.highlight = 0xFFFF_FFFF
            own.effect = SpokenEffect.pop
            e.captions[1].style = own
        }
        // The first clip's sound on its own lane, fading in; the second clip as a boxed overlay.
        if let first = e.clips.first {
            e.clips[0].soundDetached = true
            e.sounds = [Sound(id: 1100, url: first.url, sourceMs: first.sourceMs, startMs: first.startMs, endMs: first.endMs,
                              atMs: 0, volume: 1.2, fadeInMs: 1000, from: first.id, linked: true)]
        }
        if e.clips.count > 2 {
            let c = e.clips[1]
            let rest = Timeline.remove(e.clips, 1)
            var o = OverlayClip(id: c.id, url: c.url, sourceMs: c.sourceMs, startMs: c.startMs,
                                endMs: c.startMs + min(c.lengthMs, Timeline.totalMs(rest) - 500),
                                frameRate: c.frameRate, width: c.width, height: c.height, atMs: 500)
            o.look = OverlayLook(x: 0.62, y: 0.3, size: 0.5, corner: 0.15, border: 0.008, borderColor: 0xFFFF_FFFF,
                                 shadow: 0.8, fadeInMs: 600, fadeOutMs: 600)
            o.anchorClip = rest[0].id
            o.adjust = Adjust(saturation: -1)
            e = e.reclipped(rest, base: e, adding: [o])
        }
        // A freeze frame at 1 s: a 3 s still between the halves of the first clip.
        if let (frozen, _) = Timeline.freeze(e.clips, atMs: 1000, stillId: 800, splitId: 801) { e = e.reclipped(frozen, base: e) }
        return e.settled()
    }

    @MainActor private static func export(_ urls: [URL], demo: Bool) {
        Task {
            do {
                var sources: [URL: Source] = [:]
                var sounds: [URL: AVAssetTrack] = [:]
                var edit = EditState()
                let audioOnly = { (u: URL) in ["m4a", "mp3", "wav", "aac", "aiff"].contains(u.pathExtension.lowercased()) }
                for url in urls where audioOnly(url) {
                    let asset = AVURLAsset(url: url)
                    keptAssets.append(asset)
                    guard let track = try await asset.loadTracks(withMediaType: .audio).first else { continue }
                    sounds[url] = track
                }
                for (i, url) in urls.filter({ !audioOnly($0) }).enumerated() {
                    let source = try await Source.load(url)
                    sources[url] = source
                    let lengthMs = Int64(try await source.asset.load(.duration).seconds * 1000)
                    edit.clips.append(Clip(id: Int64(i + 1), url: url, sourceMs: lengthMs, frameRate: source.frameRate,
                                           width: Int(source.display.width), height: Int(source.display.height)))
                }
                if demo { edit = demoEdit(edit) }
                if CommandLine.arguments.contains("--reversed") {
                    for c in edit.clips where !c.isStill {
                        if sources[Reverser.videoURL(for: c.url)] == nil {
                            sources[Reverser.videoURL(for: c.url)] = try await Reverser.load(c.url)
                        }
                        edit = edit.flippingClip(c.id)
                    }
                }
                // Audio files go on their own lane from the start, fading out at the end.
                for (n, (url, track)) in sounds.enumerated() {
                    let lengthMs = Int64(try await track.load(.timeRange).duration.seconds * 1000)
                    edit.sounds.append(Sound(id: 2000 + Int64(n), url: url, sourceMs: lengthMs, endMs: lengthMs, atMs: 0,
                                             lane: 9, volume: 0.5, fadeOutMs: 2000))
                }
                edit = edit.settled()
                let exporter = Exporter()
                kept = exporter
                exporter.start(edit, sources: sources, sounds: sounds) { state in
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
            if demo, let o = editor.overlays.first {
                editor.selectOverlay(o.id)
                editor.safeZone = (true, [.right], [.top])
            }
            try? await Task.sleep(for: .seconds(1))
            write(RootView(editor: editor).frame(width: 1320, height: 900), out)
            editor.safeZone = (false, [], [])
            editor.select(0)
            // The three inspector panels side by side.
            func panel() -> some View { InspectorContent(editor: editor).frame(width: 300, height: 1000, alignment: .top).background(Palette.surface) }
            let clipPanel = ImageRenderer(content: panel()).nsImage
            editor.selectText(900)
            let textPanel = ImageRenderer(content: panel()).nsImage
            editor.openCaptions()
            let captionPanel = ImageRenderer(content: panel()).nsImage
            var more: [NSImage?] = []
            if let o = editor.overlays.first {
                editor.selectOverlay(o.id)
                more.append(ImageRenderer(content: panel()).nsImage)
            }
            if let s = editor.sounds.first {
                editor.selectSound(s.id)
                more.append(ImageRenderer(content: panel()).nsImage)
            }
            write(HStack(alignment: .top, spacing: 8) {
                ForEach(([clipPanel, textPanel, captionPanel] + more).compactMap { $0 }, id: \.self) { Image(nsImage: $0) }
            }, out.deletingPathExtension().appendingPathExtension("panels.png"))
            exit(0)
        }
    }

    @MainActor private static var kept: Exporter?
    @MainActor private static var keptAssets: [AVURLAsset] = []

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
