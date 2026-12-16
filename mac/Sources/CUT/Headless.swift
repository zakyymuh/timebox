import AVFoundation
import AppKit
import CutCore

/// `CUT --export a.mov b.mov …` joins the files and exports them without opening a window, then
/// quits: a quick way to check the recipe and the encoder from Terminal.
enum Headless {
    @MainActor static func runIfAsked() -> Bool {
        let args = CommandLine.arguments
        if let flag = args.firstIndex(of: "--snapshot") {
            snapshot(to: URL(fileURLWithPath: args[flag + 1]),
                     files: args[(flag + 2)...].map { URL(fileURLWithPath: $0) })
            return true
        }
        guard let flag = args.firstIndex(of: "--export") else { return false }
        let urls = args[(flag + 1)...].map { URL(fileURLWithPath: $0) }
        Task {
            do {
                var sources: [URL: Source] = [:]
                var clips: [Clip] = []
                for (i, url) in urls.enumerated() {
                    let source = try await Source.load(url)
                    sources[url] = source
                    let lengthMs = Int64(try await source.asset.load(.duration).seconds * 1000)
                    clips.append(Clip(id: Int64(i + 1), url: url, sourceMs: lengthMs, frameRate: source.frameRate,
                                      width: Int(source.display.width), height: Int(source.display.height)))
                }
                let exporter = Exporter()
                exporter.start(clips, sources: sources) { state in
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
                withExtendedLifetime(exporter) {}
                headlessExporter = exporter
            } catch {
                print("failed \(error.localizedDescription)")
                exit(1)
            }
        }
        return true
    }
}

@MainActor private var headlessExporter: Exporter?

import SwiftUI

extension Headless {
    /// `CUT --snapshot out.png a.mov …` draws the editor with those clips into a PNG (the video
    /// picture itself stays blank: it's drawn by AVFoundation, not SwiftUI).
    @MainActor static func snapshot(to out: URL, files: [URL]) {
        let editor = Editor()
        editor.add(files)
        Task {
            try? await Task.sleep(for: .seconds(4))
            editor.select(1)
            editor.seek(4000)
            try? await Task.sleep(for: .seconds(1))
            let renderer = ImageRenderer(content: EditorView(editor: editor).frame(width: 1120, height: 840))
            renderer.scale = 2
            if let image = renderer.cgImage,
               let data = NSBitmapImageRep(cgImage: image).representation(using: .png, properties: [:]) {
                try? data.write(to: out)
                print("wrote \(out.path)")
            }
            exit(0)
        }
    }
}
