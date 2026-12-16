import AppKit
import SwiftUI

@main
struct CutApp: App {
    @NSApplicationDelegateAdaptor(AppDelegate.self) private var delegate
    private var editor: Editor { delegate.editor }

    var body: some Scene {
        Window("CUT", id: "editor") {
            EditorView(editor: editor)
                .frame(minWidth: 720, minHeight: 620)
        }
        .defaultSize(width: 1120, height: 840)
        .commands {
            CommandGroup(replacing: .newItem) {
                Button("Add Clips…") { editor.importing = true }
                    .keyboardShortcut("o")
                Divider()
                Button("Export") { editor.startExport() }
                    .keyboardShortcut("e")
                    .disabled(!editor.canExport)
            }
            CommandMenu("Clip") {
                Button(editor.playing ? "Pause" : "Play") { editor.togglePlay() }
                    .keyboardShortcut(.space, modifiers: [])
                Button("Split at Playhead") { editor.split() }
                    .keyboardShortcut("s", modifiers: [])
                Button("Delete Clip") { editor.delete() }
                    .keyboardShortcut(.delete, modifiers: [])
                Divider()
                Button("Previous Frame") { editor.step(-1) }
                    .keyboardShortcut(.leftArrow, modifiers: [])
                Button("Next Frame") { editor.step(1) }
                    .keyboardShortcut(.rightArrow, modifiers: [])
                Button("Back 1 Second") { editor.step(-ExportSpecFrames.perSecond(editor)) }
                    .keyboardShortcut(.leftArrow, modifiers: [.shift])
                Button("Forward 1 Second") { editor.step(ExportSpecFrames.perSecond(editor)) }
                    .keyboardShortcut(.rightArrow, modifiers: [.shift])
                Divider()
                Button("Zoom In") { editor.zoom(by: 1.4) }
                    .keyboardShortcut("=")
                Button("Zoom Out") { editor.zoom(by: 1 / 1.4) }
                    .keyboardShortcut("-")
            }
        }
    }
}

private enum ExportSpecFrames {
    @MainActor static func perSecond(_ editor: Editor) -> Int { Int(1000 / max(editor.frameMs, 1)) }
}

@MainActor
final class AppDelegate: NSObject, NSApplicationDelegate {
    let editor = Editor()

    /// Videos dropped on the Dock icon or opened with CUT from Finder.
    func application(_ application: NSApplication, open urls: [URL]) {
        editor.add(urls.filter(isVideo))
    }

    func applicationDidFinishLaunching(_ notification: Notification) {
        if Headless.runIfAsked() {
            NSApp.windows.forEach { $0.close() }
            return
        }
        NSApp.setActivationPolicy(.regular)
        NSApp.activate(ignoringOtherApps: true)
    }

    func applicationShouldTerminateAfterLastWindowClosed(_ sender: NSApplication) -> Bool {
        !CommandLine.arguments.contains { $0 == "--export" || $0 == "--snapshot" }
    }
}
