# CUT: video editor, plan and progress

CUT (`:cut`, `dev.zakyymuh.cut`) is a personal Android video editor for Instagram Stories and Reels. It's the fourth app in this repo, after papacti, Daily and Motor, and it uses the same CI, the same signing key and the same `adb install -r` flow (see [BUILDING.md](BUILDING.md)).

**How to work on it:** one batch per session. Each batch is one branch → PR → merge → install on the phone. Start a fresh session for each batch with *"continue CUT, batch N (docs/cut.md)"*, so the context stays small. When a batch ships, tick it below and note anything the next batch needs to know.

## What was agreed (grilling, 2026-12-14)

- **Clips:** join several clips, reorder, trim, split. Straight cuts, no transitions.
- **Per clip:** fill to 9:16 with a drag-to-pick area, 90° buttons plus a free rotate slider (auto-zoom so no empty corners), volume 0–200% and mute. No music, no voice-over.
- **Text boxes:** several, each with its own start and end on the timeline, 3–4 bundled fonts, a color, an optional background box. Drag to move, pinch to resize.
- **Auto captions:** English only. On the phone with **Moonshine Small Streaming** (`ai.moonshine:moonshine-voice`, MIT, model about 164 MB, downloaded once with no login). Chunks of 3–5 words with the spoken word highlighted (can be switched off). Fix mistakes in a caption list, plus a saved word list (find and replace) for plant names. Burned in at export. **Fallback** if word timing fails: sherpa-onnx + Parakeet TDT 110m int8.
- **Export (fixed, no settings):** 1080×1920, H.264 at 15 Mbps, 30 fps (60 when every clip is ≥50 fps), HDR tone-mapped to SDR, saved to `Movies/CUT`, Share button.
- **Drafts:** autosave, with a draft list on Home.
- **Layout:** one editor screen with the 9:16 preview on top, a timeline with three tracks (clips, text, captions), and a tool bar for whatever is selected. Crop and rotate open full screen.
- **Not doing:** Hookbook link, transitions, music, iOS.

## Library facts (checked 2026-12-14)

- **Media3 1.11.1:** `Transformer` + `Composition` / `EditedMediaItemSequence` for export, and `MediaItem.ClippingConfiguration` for trim.
  - Fill to 9:16: `Presentation.createForWidthAndHeight(1080, 1920, LAYOUT_SCALE_TO_FIT_WITH_CROP)`.
  - Rotate: `ScaleAndRotateTransformation`. Crop: `Crop`.
  - Volume: `GainProcessor`.
  - Captions: `TextOverlay` (override `getText(presentationTimeUs)`) inside an `OverlayEffect`.
  - Preview in Compose: `ContentFrame` from `media3-ui-compose`.
  - `CompositionPlayer` (a preview that plays the same effects as the export) is still `@ExperimentalApi`.
- **Moonshine 0.1.6** (Maven Central):
  - Model: `ModelSpec.stt("en", JNI.MOONSHINE_MODEL_ARCH_SMALL_STREAMING, false, true)`. The last `true` adds the word-timestamp files.
  - Download: `AssetDownloader().ensureModelPresent(dir, spec, listener)`, with `dir = ModelCache.directoryFor(ctx, spec, null)`.
  - Load: `Transcriber(listOf(TranscriberOption("word_timestamps","true"))).loadFromFiles(dir + "/", arch)`.
  - Transcribe: `transcribeWithoutStreaming(float[] 16 kHz mono, 16000)` returns `Transcript.lines[].words[]`, each with `word`, `start` and `end` in seconds.
  - `setKeyterms(listOf("Gymnocalycium", …))` biases toward plant names (streaming models only).
- **Moonshine's AAR also pulls in** appcompat, material, okhttp and work-runtime.

## Design (approved 2026-12-14)

Open the mockups in a browser. They are the spec for how each screen looks and behaves, and each one has a "how it works" list under the phones:

- [1-editor.html](cut-design/1-editor.html): the editor
- [2-crop-rotate-volume.html](cut-design/2-crop-rotate-volume.html): crop, rotate and volume
- [3-drafts.html](cut-design/3-drafts.html): drafts on Home
- [4-text.html](cut-design/4-text.html): text boxes
- [5-captions.html](cut-design/5-captions.html): auto captions

**Look, for every screen:**
- Calm grey page `#E6E7EA`, cards `#F4F4F6`, ink `#2A2C31`, soft ink `#80838B`.
- Accent **soft blue `#5B8DEF`**, with `#E3ECFD` for selected items.
- The text track is purple (`#7A5AF8` / `#EBE4FF`) and the caption track is green (`#12B76A` / `#D1FADF`).
- Icons, not text, on buttons. The launcher icon's scissors become soft blue.

## Batches

- [x] **1. Clips + export.** (PR #19, then PR #20 for the timeline.)
  - Photo picker, reorder, trim, split, delete, 9:16 fill preview.
  - Export 1080×1920 H.264 15 Mbps to `Movies/CUT`, with Share.
  - Hidden caption test: long-press the CUT title.
  - Rules in `core/.../cut/`: `Timeline`, `ExportSpec`, `Pcm` (unit-tested).
- [x] **1b. New look** (see `1-editor.html`).
  - Grey and blue palette. The top bar is ‹ back · CUT · Export (a blue icon button).
  - The preview takes all the free height, with no side padding.
  - A small play button (32 dp) and small time text (13 sp, hundredths).
  - Timeline:
    - Remove the − / + zoom buttons, the ◀1f/1f▶ buttons, the Trim and Move buttons, and the hint text. Pinch zoom stays.
    - **Filmstrip:** one frame per second of each clip, roughly 87×160 px each. Use `MediaMetadataRetriever.getScaledFrameAtTime(us, OPTION_CLOSEST_SYNC, 320, 160)` with one retriever per source, in the background, cached in a state map keyed by `uri@second`. Zoomed out, show every Nth frame (at least 28 dp per tile). Zoomed in, repeat the frame across its second.
    - **CapCut trim handles:** 16 dp blue bars on both edges of the selected clip. Drag one to trim that end. Show a live preview while dragging, and commit on release through `Timeline.trim`. A touch on a handle must win over scrub, tap and long-press: put that `pointerInput` last and consume.
    - A small floating white **+** button at the right edge of the clip track adds clips at the end. It replaces "+ Clips" in the top bar.
  - **Floating bottom navbar:** inset, rounded at 22 dp, with a soft shadow, icon over label. Items: Split, Delete, then Crop, Rotate, Volume, Text and Captions greyed out until their batch.
- [x] **2. Crop, rotate, volume per clip** (see `2-crop-rotate-volume.html`).
  - Crop and Rotate open one full-screen view.
    - A fixed 9:16 box with a thirds grid. The video is dragged and pinched under it, and can never zoom out past fill.
    - An angle dial from −45° to +45° in 0.5° steps, snapping at 0°, with auto-zoom so no corners show.
    - 90° left, 90° right and Reset buttons. ✕ cancels and ✓ keeps.
  - Volume is a bottom sheet: mute icon, a 0–200% slider with a mark at 100%, and Apply to all clips.
  - Export applies `Crop`, `ScaleAndRotateTransformation` and `GainProcessor`, and the preview must match. Put the math in `:core`.
- [x] **3. Drafts** (see `3-drafts.html`).
  - Autosave every change, as JSON in app storage.
  - Home has a coral-free blue "New video" card, then the drafts as an **Instagram-profile grid**: 3 per row, 9:16 tiles, edge to edge with thin gaps, newest first. Each tile shows ▶ length, the name, and badges: amber ! for a missing clip, white ✓ for exported.
  - Long-press a tile to Rename, Duplicate or Delete (Delete asks first).
  - The default name is the date and time.
  - `takePersistableUriPermission` on picked clips. A missing clip shows as a grey block.
- [x] **4. Text boxes** (see `4-text.html`).
  - The Text navbar item adds a 3-second box at the playhead, centered, and opens the text sheet.
  - **The text sheet** has the input box at the top and the style options right under it (no tabs). Row 1 is the 4 fonts, a divider, then the background (none, solid or highlight). Row 2 is the colours (7 plus a custom picker). The sheet sits at the bottom, and the video fills the space above it at normal size and updates live.
  - Fonts: Inter Bold, Bebas Neue, Playfair Display italic, Caveat (OFL, bundled).
  - On the video, drag to move and pinch to resize, with a ✕ corner to delete and a ⤡ corner to resize with one finger.
  - Purple text track under the clips: pills with trim handles, long-press to move them in time.
  - When text is selected the navbar shows ‹, Edit, Style, Split, Copy and Delete.
  - Positions are stored as fractions of the frame, in `:core`, and burned in with `OverlayEffect`.
- [x] **5. Auto captions** (see `5-captions.html`).
  - The Captions navbar item runs Moonshine on all clips, offline, and shows "Listening to your clips…" with progress.
  - Green caption track. Chunks of 3–5 words in the lower third, with the spoken word highlighted (yellow by default, can be switched off).
  - When captions are selected the navbar shows ‹, Edit, Style, Redo and Delete.
  - **Edit:** a list of lines with their start times. Tap a line to seek there and **retype it inline**; the word timings spread evenly over the new words. Each line has Split here and Merge ↑.
  - **No saved word list and no `setKeyterms`.** The user decided fixes are per video, inline only.
  - **Style** (all captions): font or a dark box, text colour, highlight colour, highlight on or off, position (top, middle or bottom), and words per line (2–3, 3–5 or 6+).
  - Captions are burned in at export.

## Notes for the next batch

- **Batch 1 phone test (2026-12-14):** Moonshine **word timing is OK** on the phone, so there's no need for the sherpa-onnx fallback.
- **Timeline rework (after batch 1, at the user's request):**
  - Roomier layout (20 dp margins, about 16–20 dp between sections, 48 dp buttons). No thumbnails on the clips.
  - `ClipTimeline`: the playhead is fixed in the center and the clips slide under it. Drag to scrub, pinch to zoom (0.2×–8×, 60 dp per second at 1×). Batch 1b removes the − / + and 1f buttons.
  - Tap a block to select it (it doesn't seek). **Long-press and drag a block to reorder** (no Move buttons).
  - ◀ 1f / 1f ▶ step one frame. "✂ Split here" cuts at the playhead.
  - Batch 4 and 5 text and caption tracks should go into this same Canvas timeline, under the clip row.
- **Batches 1b + 2 (built together):**
  - `Clip` now carries `width`/`height` (display size after rotation metadata), `framing`, `volume` and `muted`.
  - `core/.../cut/Framing.kt`: `Frame.window()` gives the 9:16 window on the rotated source, `cropNdc()` gives the Media3 `Crop` arguments, `panBy()` clamps panning, and `angle()` steps and snaps the angle. A test checks that the window never leaves the video.
  - Export per clip: `ScaleAndRotateTransformation(totalDegrees, counterclockwise)`, then `Crop`, then `Presentation` at 1080×1920, then `GainProcessor` when the volume isn't 1.
  - Preview: `FramedVideo` uses a TextureView, because a SurfaceView can't rotate. It sizes the video so the window is the box, with `rotationZ = -degrees` and a translation of (−k·cx, +k·cy).
  - Volume preview tops out at 100%, because ExoPlayer's volume can't go above 1. The export applies up to 200%.
- **Batches 3 + 4 (built together):**
  - Drafts: `DraftStore` keeps one JSON file per draft in `filesDir/drafts` (written to a temp file, then renamed).
    - Autosave is a `snapshotFlow` over clips, texts, name and exported, saved 500 ms after it settles. Leaving the editor saves at once.
    - Home loads the drafts list and the first-frame thumbnails.
    - **Not done:** the amber "!" badge on Home tiles. Missing clips are only checked when a draft opens: a message shows over the video, and export is blocked until the clip is deleted.
  - Text:
    - `TextRender` draws each box to a bitmap at 1080×1920 scale (StaticLayout, bundled fonts, variable weights through `fontVariationSettings`). The preview shows that same bitmap scaled.
    - Export: one `OverlayEffect` of `TimedText` bitmap overlays on the **Composition**, so its times are whole-timeline times. Outside its time a box is hidden with alpha 0.
    - The custom colour is a tap-to-step hue swatch, not a full picker.
- **Batch 5 (auto captions):**
  - Rules in `core/.../cut/Captions.kt` (unit-tested): `place` moves the model's per-clip seconds onto the timeline, and `chunk` makes lines (2–3, 3–5 or 6+ words; a 700 ms pause always breaks, a sentence end breaks after 2 words). It also has `retype` (spreads the time evenly), `split`, `mergeUp`, `trim` (stays between the neighbours), `rechunk` and `fit`. `CaptionStyle` lives there too.
  - Listening: the model loads once per run (`SpeechEngine.open`) and each clip's trimmed sound is transcribed in turn. Muted clips and clips without sound are skipped. If word times look like they count from the start of their line, they're shifted.
  - `CaptionRender` draws one bitmap per line and spoken word (the highlight colours the word). The preview shows the same bitmap. The export uses one `CaptionOverlay` on the Composition that returns a new bitmap word by word (Media3's `BitmapOverlay` re-uploads when the bitmap changes).
  - Changing words per line rechunks every line. Edited words are kept, but timeline trims on lines are lost.
  - The hidden caption test (long-press CUT) is gone.
  - Captions don't follow when clips are reordered or trimmed afterwards: use Redo.
  - Also in this batch, at the user's request: the default navbar is Crop, Volume, **Split**, Text, Captions, Delete (Rotate was dropped: it lives in the Crop screen), and the items now share the bar's width instead of scrolling. Filmstrip frames are 64 px tall and 16-bit colour (`ClipProbe.STRIP_HEIGHT`), so they look softer and use much less memory.
- **Smoother preview (after batch 5, at the user's request):**
  - The phone gets a **release** build (`cut-apk`): debug Compose was a big part of the stutter. It's not shrunk (Moonshine's JNI reads its classes by name), it's signed with the shared debug key, and lint can't block it.
  - While playing, a `Choreographer` frame callback moves the playhead every frame, and a 100 ms loop does the rest. Only the time text, the timeline's draw pass (`position: () -> Long`) and derived states in the text and caption layers react to it, so the screen doesn't recompose every frame.
  - Timeline drags use ExoPlayer's scrubbing mode, which ends when the finger lifts. Playback starts after 0.5 s of buffer (1 s after a stall).
  - Not done: drawing video on a SurfaceView (the TextureView is needed to rotate the preview), keeping the next clip ready ahead of a cut, and low-resolution proxies for 4K.
- **Undo, templates, fonts (after batch 5, grilled 2026-12-15):**
  - **Undo** (no Redo): `core/.../cut/History.kt` (unit-tested) keeps up to 50 whole-edit snapshots (clips, texts, captions, caption style). `EditorViewModel.edit(key) { … }` wraps every change. Changes with the same key are one step until `endEditSession()`: the text sheet (`text-<id>`, which also covers adding the box), a drag on the video (`drag-<id>`, `resize-<id>`), retyping a caption line, and the volume sheet. History is cleared when a draft opens. The first clips of a draft aren't a step. A box added and left empty doesn't leave a step behind. Undo is the first navbar item in every bar. The captions "Redo" button is now **Listen**, so it can't be confused with undo.
  - **Edge scrolling:** while long-press dragging a clip or text, a finger in the 56 dp edge zones scrolls the timeline (up to 700 dp/s, faster deeper in). The item stays under the finger, and the drop uses the finger's spot on the scrolled timeline.
  - **Fonts:** seven, by stable number (`Fonts` in `Texts.kt`): 0 Inter, 1 Bebas Neue, 2 Playfair italic, 3 Caveat, 4 Montserrat, 5 Poppins (static Regular, Medium and Bold files), 6 Oswald. They're shown in the order Inter, Montserrat, Poppins, Oswald, Bebas, Playfair, Caveat. Weight is Regular, Medium or Bold (`weight` 0..2, through the `wght` axis, or Poppins' file). Bebas has no weights. New text starts at Medium. Drafts saved before weights load as Bold. Captions have the same weights (default Bold). The "Aa" buttons are drawn with the export typeface.
  - **Snap to centre:** a dragged text box snaps to the frame's vertical and horizontal centre lines within 10 dp, with a yellow guide line and a haptic tick, and lets go when dragged past.
  - **Templates:** `TemplateStore` (JSON in `filesDir/templates`) keeps the text boxes and caption style of a draft. To save one: long-press a draft → Save as template. Long-press a template to Rename or Delete it. Tapping one runs `newFromTemplate` (named "<template> · d MMM"), then the picker, and the boxes are fitted to the new video's length.
  - **Home:** Drafts and Templates are horizontal rows of 96 dp 9:16 tiles. A template tile shows its first text, drawn as it'll look.
- **SurfaceView preview (test, 2026-12-15):** two preview engines behind `PreviewEngine` (`Preview.kt`), switched by long-pressing the CUT title. The choice is remembered in the `cut` prefs under `surfacePreview`.
  - `ClassicPreview`: ExoPlayer, with the UI framing the picture on a TextureView. This is what we had.
  - `SurfacePreview`: Media3's `CompositionPlayer` plays the export's recipe (`clipEffects`, shared with `Exporter`) at 720×1280 onto a plain SurfaceView. Cuts switch framing on the exact frame, and volume above 100% can be heard. A framing or volume change rebuilds the recipe (`restyle`). The rounded corners are painted over, because a SurfaceView ignores clipping.
  - The crop screen always uses the classic player (`cropPlayer`). In surface mode it's loaded on `enterCrop` and cleared on `leaveCrop`.
  - **To decide:** keep whichever engine the user finds smoother, then delete the other one and the switch.
