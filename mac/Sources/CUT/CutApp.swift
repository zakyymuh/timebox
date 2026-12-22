import AppKit
import SwiftUI

@main
struct CutApp: App {
    @NSApplicationDelegateAdaptor(AppDelegate.self) private var delegate
    private var editor: Editor { delegate.editor }

    var body: some Scene {
        Window("CUT", id: "editor") {
            RootView(editor: editor)
                .frame(minWidth: 1040, minHeight: 680)
                .preferredColorScheme(.light)
        }
        .defaultSize(width: 1320, height: 900)
        .commands {
            CommandGroup(replacing: .newItem) {
                Button("New Video…") {
                    if editor.draftId != nil { editor.close() }
                    editor.importing = true
                }
                .keyboardShortcut("n")
                Button("Add Clips…") { editor.importing = true }
                    .keyboardShortcut("o")
                Button("Add Audio…") { editor.importingAudio = true }
                    .keyboardShortcut("o", modifiers: [.command, .shift])
                    .disabled(editor.clips.isEmpty)
                Divider()
                Button("Back to Drafts") { editor.close() }
                    .keyboardShortcut("w", modifiers: [.command, .shift])
                    .disabled(editor.draftId == nil)
                Button("Export") { editor.startExport() }
                    .keyboardShortcut("e")
                    .disabled(!editor.canExport)
            }
            // In a text field these act on the text; otherwise on the selected timeline piece.
            CommandGroup(replacing: .pasteboard) {
                Button("Cut") {
                    if let field = NSApp.keyWindow?.firstResponder as? NSText { field.cut(nil) } else { editor.cutSelection() }
                }
                .keyboardShortcut("x")
                Button("Copy") {
                    if let field = NSApp.keyWindow?.firstResponder as? NSText { field.copy(nil) } else { editor.copySelection() }
                }
                .keyboardShortcut("c")
                Button("Paste") {
                    if let field = NSApp.keyWindow?.firstResponder as? NSText { field.paste(nil) } else { editor.paste() }
                }
                .keyboardShortcut("v")
                Button("Select All") { (NSApp.keyWindow?.firstResponder as? NSText)?.selectAll(nil) }
                    .keyboardShortcut("a")
            }
            CommandGroup(replacing: .undoRedo) {
                Button("Undo") {
                    // A focused text field undoes its own typing.
                    if let field = NSApp.keyWindow?.firstResponder as? NSTextView, field.undoManager?.canUndo == true {
                        field.undoManager?.undo()
                    } else {
                        editor.undo()
                    }
                }
                .keyboardShortcut("z")
            }
            // Plain keys are handled in RootView so they never steal typing; listed here to be found.
            CommandMenu("Video") {
                Button("Play / Pause   (Space)") { editor.togglePlay() }
                Button("Split at Playhead   (S)") { editor.split() }
                Button("Add Text   (T)") { editor.addText() }
                Button("Captions…") { editor.openCaptions() }
                Button("Detach Audio") { editor.detachSound() }
                    .disabled(editor.selectedClip == nil && editor.selectedOverlayClip == nil)
                Button("Reverse") { editor.toggleReverseSelected() }
                    .disabled(editor.selectedClip == nil && editor.selectedOverlayClip == nil)
                Button("Restore Audio") { editor.restoreSelectedAudio() }
                    .disabled(!(editor.selectedClip?.soundDetached ?? editor.selectedOverlayClip?.soundDetached ?? false))
                Button("Delete   (⌫)") { editor.delete() }
                Divider()
                Button("Previous Frame   (←)") { editor.step(-1) }
                Button("Next Frame   (→)") { editor.step(1) }
                Divider()
                Button("Zoom In") { editor.zoom(by: 1.4) }
                    .keyboardShortcut("=")
                Button("Zoom Out") { editor.zoom(by: 1 / 1.4) }
                    .keyboardShortcut("-")
            }
        }
    }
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
        // CUT is drawn in light colours; in dark mode the system buttons, menus and sheets turned
        // dark-on-grey and hard to read, so the whole app stays light.
        NSApp.appearance = NSAppearance(named: .aqua)
        NSApp.setActivationPolicy(.regular)
        NSApp.activate(ignoringOtherApps: true)
    }

    func applicationWillTerminate(_ notification: Notification) {
        editor.save()
    }

    func applicationShouldTerminateAfterLastWindowClosed(_ sender: NSApplication) -> Bool {
        !CommandLine.arguments.contains { $0 == "--export" || $0 == "--snapshot" }
    }
}
