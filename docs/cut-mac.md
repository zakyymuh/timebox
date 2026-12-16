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

## Layout

- `Sources/CutCore` — clip rules (move, trim, split, locate), ported from `:core`'s cut package.
- `Sources/CUT/Recipe.swift` — clips → AVMutableComposition + video composition (fill transform).
- `Sources/CUT/Exporter.swift` — reader → writer encode (the presets can't set the bitrate).
- `Sources/CUT/Editor.swift` — observable state, player, exact chase-seeking, thumbnails.
- `Sources/CUT/TimelineView.swift`, `EditorView.swift`, `PreviewView.swift`, `CutApp.swift`.

## Next batches

- M2: crop / rotate / volume per clip.
- M3: text with the seven fonts, snapping, undo.
- M4: captions with Apple's on-device speech; drafts and templates.
