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
- Timeline with filmstrip thumbnails (one per second). The playhead sits at its time; the view
  scrolls on its own (two-finger scroll pans it; it pages along while playing, and scrolls to the
  playhead when it jumps out of view).
  - Drag empty space or the ruler to scrub (the playhead follows the pointer); a click anywhere on
    the timeline (ruler, empty space, a clip or any bar) puts the playhead exactly there (and
    selects what was clicked).
  - Click a clip to select; drag it to reorder.
  - Drag the selected clip's blue handles to trim (the preview shows the frame at the handle).
  - Pinch, ⌘-scroll, ⌘= / ⌘- or the slider to zoom (the playhead stays put on screen).
- Keys: Space play/pause, S split at playhead, ⌫ delete clip, ←/→ one frame, ⇧←/⇧→ one second,
  ⌘E export.
- Preview: 9:16, each clip scaled to fill (same recipe as the export, rendered at 720×1280).
- Export: 1080×1920 H.264 High 15 Mbps, AAC 48 kHz, BT.709 (HDR tone-mapped), 60 fps only if
  every clip is ~60, else 30. Export asks where to save first: it starts in the last folder used
  (`~/Movies/CUT` at first) with the name `CUT_yyyyMMdd_HHmmss.mp4`.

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

## Batch 5: audio lanes, overlays, safe zone (done)

- **Detach audio** (clip or overlay inspector, or Video › Detach Audio): the clip's sound moves onto
  an audio lane under the timeline and the picture plays silent. It stays **linked**, moving,
  trimming, splitting and deleting with its clip, until you drag or trim the sound piece itself.
  Re-attach puts it back.
- **Add audio** (toolbar, ⇧⌘O, or drop an audio file): music, voice-overs and sound effects go on a
  free audio lane at the playhead, cut at the end of the video. Shorter than the video, it just ends.
- **Audio lanes** appear as needed: pieces never overlap on one lane (an overlapping one goes to the
  next lane, a new one if needed) and empty lanes close up. Drag a piece in time or onto another
  lane (the empty lane under them makes a new one); drag its ends to trim. Each has volume 0–200%
  and fade in/out (0–5 s, drawn as slopes on the piece).
- **Overlays** (picture-in-picture): drag a clip up off the main line onto an overlay line (the
  empty line on top makes a new one). The main line closes up. Drag an overlay back down onto the
  clips to put it back in between them. Higher lines draw on top. An overlay is anchored to the
  main clip under its start and moves with that footage (deleted with it); dragging re-anchors it.
  Overlays play silent: Detach audio brings their sound onto a lane.
- **Box look**: drag the box on the preview, pinch to resize; size, corners, border (width +
  colour), shadow, fade in/out, and crop (rotate, straighten, zoom) in the inspector.
- **Safe zone magnet**: while you drag a text or a box on the preview, the area Instagram Reels and
  TikTok leave clear of their buttons shows as a dashed box (60 px left, 140 px right, 250 px top,
  480 px bottom of 1080×1920). An edge that comes near a line sticks to it (yellow, with a trackpad
  tick); drag on past to let go. Lines the item pokes out past turn red.
- **Templates** also keep the overlay look (the first overlay's, used for new overlays) and the
  added audio files (same lane and volume, cut to the new video's length).
- Rendering: `Compositor.swift` is a custom `AVVideoCompositing` (Core Image) that draws the main
  picture and every box for both the preview and the export. Each overlay line is a video track and
  each audio lane a pair of audio tracks (main + boost) in the composition (`Recipe.make`).
- `CUT --export --demo a.mov b.mov c.mov music.m4a` exercises all of it headless.
- **Edge auto-scroll**: dragging a clip, overlay, sound or text bar, or any trim handle (main clips too), near
  either end of the timeline scrolls it that way, faster the closer you get; the piece stays under
  the pointer.

## Batch 6: adjust, two columns, light look

- **Adjust** (clip and overlay inspector): brightness, contrast, saturation, warmth, highlights,
  shadows (−100…+100) and sharpen, vignette (0…100), with Reset; sliders stick to 0 near the
  middle. Drawn by `Compositor.adjusted` (Core Image), so preview and export match; split halves,
  lifted/lowered clips and undo keep them. Stored as `Clip.adjust` / `OverlayClip.adjust`
  (`Adjust.swift`); older drafts open untouched.
- **Two columns**: the 9:16 preview (with play/time under it) on the left, the timeline beside it
  filling the height (zoom in its header bar), the inspector on the right.
- **Light look always**: the app forces the light (Aqua) appearance, so buttons, sheets and menus
  stay readable when macOS is in dark mode. Export card and rename sheet use `CardButton`.

## Batch 7: rows, copies, freeze frames

- **Double-click** a clip, overlay, audio piece or text to copy it right after itself (main clips
  push later ones right; other pieces take the first free lane from theirs upwards). A clip with
  detached sound gets its own linked sound; a copied sound is free. One ⌘Z takes it back.
- **Right-click** menus: clip (Make Overlay, Freeze Frame, Duplicate, Split, Detach Audio, Mute,
  Delete), overlay (Move to Main Line, Duplicate, Detach Audio, Mute, Delete), sound (Duplicate,
  Re-attach, Mute, Delete), text (Duplicate, Delete).
- **Freeze frame**: splits the clip at the playhead (or where you right-clicked, when the playhead
  is on another clip) and puts a silent 3 s still of that frame between; trims out to 60 s, crops
  and adjusts like a clip. A still's own source range is made up past `Clip.stillBase`, so source-
  time rules (captions, anchors, linked sound) never confuse it with footage; the recipe holds one
  frame with `scaleTimeRange`.
- **Row column** left of the tracks: an icon per row and a speaker on overlay lines, the main
  clips and audio lanes. A row mute (`EditState.mainMuted/mutedLines/mutedLanes`) silences the row
  in preview and export, apart from each piece's own mute, and follows its row when lanes close up
  (`Lanes.settleMapping`).
- **Overlays have sound** now (volume and mute in their panel; detach still works). Overlays from
  older drafts open muted, as they played silent.
- **Empty overlay row**: drop videos on it, or click it and use Add clips, to add them as overlays at
  the playhead.
- **Timeline**: 0:00 is pinned 16 pt in from the left (the view never scrolls before it); more room
  around and between rows.

## Batch 8: reverse, clipboard, caption spot and per-line style

- **Trims at the shortest** stop: dragging an end handle left past the 0.1 s minimum no longer slides the start
  back (`right:` on `Timeline.trim`, `Texts.trim`, `Captions.trim`); edge auto-scroll stops when a
  trim stops changing.
- **Reverse** (clip/overlay panel, right-click, Video › Reverse): `Reverser` writes a backwards copy
  (picture .mov a second at a time from the end; sound as AAC .m4a) into
  ~/Library/Caches/CUT/Reversed, keyed by path+size+date. A reversed piece's times are in that
  copy (`t` ↔ `sourceMs − t`, `Clip.flipped`); `sourceKey` picks the copy in the sources. Its
  detached sound is reversed too. `CUT --export --reversed file` exports everything backwards.
- **⌘X / ⌘C / ⌘V** (Edit menu; text fields keep their own): clip, overlay, sound or text. Paste at
  the playhead — a clip at the nearest cut, others on their lane or the next free one up; works
  across drafts; a clip's detached sound comes along linked.
- **Captions** move together: drag one on the preview (snaps to centre lines and safe zone);
  `CaptionStyle.x/y`, presets still there. Each line can have its own look (`Caption.style`):
  with a line selected the style controls change only it ("custom" dot), **Apply to all** copies
  it everywhere; with none selected changes reach every line. Spoken-word effect: none, **pill**
  (box in the highlight colour) or **pop** (grows 18%).

## Layout

- `Sources/CutCore` — clip rules (move, trim, split, locate), ported from `:core`'s cut package;
  `Lanes.swift` has the audio-lane/overlay rules (settle, follow, anchors) and the safe zone.
- `Sources/CUT/Recipe.swift` — clips → AVMutableComposition + video composition (fill transform).
- `Sources/CUT/Exporter.swift` — reader → writer encode (the presets can't set the bitrate).
- `Sources/CUT/Editor.swift` — observable state, player, exact chase-seeking, thumbnails.
- `Sources/CUT/TimelineView.swift`, `EditorView.swift`, `PreviewView.swift`, `CutApp.swift`.

## Known gaps

- A draft whose source files moved opens without those clips (it says which).
