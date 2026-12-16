# CUT for Mac

A native macOS version of CUT, for editing videos that live on the Mac. It is separate from the
phone app: nothing syncs. Code in `mac/` (SwiftPM, SwiftUI + AVFoundation), built with the Swift
command line tools only — no Xcode needed.

## Build and install

```sh
mac/scripts/build-app.sh      # release build → ~/Applications/CUT.app (ad-hoc signed)
cd mac && swift test          # CutCore rules
```

Hidden dev modes, handy from Terminal:

- `CUT --export a.mov b.mov` joins and exports without a window, prints the output path.
- `CUT --snapshot out.png a.mov …` renders the editor off-screen to a PNG (the video picture
  stays blank).

## Batch 1 (done)

- Add clips: ⌘O, the Add clips button, drop onto the window or the Dock icon, or Open With.
- Timeline with the playhead fixed in the middle; filmstrip thumbnails (one per second).
  - Drag empty space or two-finger scroll to scrub; click the ruler to jump.
  - Click a clip to select; drag it to reorder.
  - Drag the selected clip's blue handles to trim (the preview shows the frame at the handle).
  - Pinch, ⌘-scroll, ⌘= / ⌘- or the slider to zoom.
- Keys: Space play/pause, S split at playhead, ⌫ delete clip, ←/→ one frame, ⇧←/⇧→ one second,
  ⌘E export.
- Preview: 9:16, each clip scaled to fill (same recipe as the export, rendered at 720×1280).
- Export: 1080×1920 H.264 High 15 Mbps, AAC 48 kHz, BT.709 (HDR tone-mapped), 60 fps only if
  every clip is ~60, else 30. Saved to `~/Movies/CUT/CUT_yyyyMMdd_HHmmss.mp4`.

## Batches 2–4 (done)

- **Home**: Drafts and Templates rows of small tiles that scroll sideways. Drafts autosave to
  `~/Library/Application Support/CUT/Drafts` (paths to the source files, not copies). Right-click
  a draft: Rename, Save as Template, Delete. A template starts a new video with its texts (fitted
  to the new length) and caption style. ⌘N new video, ⇧⌘W back to drafts.
- **Inspector** beside the preview shows what's selected.
  - Clip: Rotate 90°, Straighten (±45°, 0.5° steps), Zoom (1–5×), Reset; drag the picture to
    move it, pinch to zoom. Volume 0–200% and Mute (over 100% plays a second copy of the sound).
  - Text (T or the Text button): the phone's seven fonts and three weights, size, colours plus
    the system colour picker, background None/Box/Highlight, centre/middle, duplicate, split,
    delete. Drag a text on the preview; it snaps to the centre lines with a yellow guide and a
    trackpad tick. Its bar on the timeline moves it in time; the ends trim it. Overlapping texts
    stack in rows.
  - Captions: Apple's speech recogniser (on the Mac when the language supports it), the phone's
    line rules, style (font, weight, box, colour, spoken-word highlight, position, words per
    line), edit a line's words, Split here, Merge ↑, delete. A green lane on the timeline; drag
    a selected line's ends to retime it.
- **Captions follow the footage**: reorder, trim, split or delete clips after listening and every
  word moves with its footage (`Captions.follow`); words whose footage is cut go. Trims re-place
  from where the drag began, so dragging a handle back brings the words back.
- **Sound**: the export mixes to 48 kHz stereo itself, so a mono iPhone clip keeps its loudness
  (it used to lose 3 dB).
- **Undo**: ⌘Z or the Undo button, 50 steps per open draft; a drag or a run of typing is one step.
- Plain keys (Space, S, T, ⌫, arrows, Esc) are read only when no text field has focus.
- Text and captions are drawn by one renderer (`Overlay.swift`) for both the preview and the
  export, so they match.

## Layout

- `Sources/CutCore` — clip rules (move, trim, split, locate), ported from `:core`'s cut package.
- `Sources/CUT/Recipe.swift` — clips → AVMutableComposition + video composition (fill transform).
- `Sources/CUT/Exporter.swift` — reader → writer encode (the presets can't set the bitrate).
- `Sources/CUT/Editor.swift` — observable state, player, exact chase-seeking, thumbnails.
- `Sources/CUT/TimelineView.swift`, `EditorView.swift`, `PreviewView.swift`, `CutApp.swift`.

## Known gaps

- A draft whose source files moved opens without those clips (it says which).
