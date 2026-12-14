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

## Batches

- [x] **1. Clips + export.** (PR #19; the timeline was reworked after it: see notes) Add clips (photo picker), reorder, trim, split, delete, preview in 9:16 fill, export 1080×1920 H.264 15 Mbps, save to `Movies/CUT`, Share. Hidden caption test (long-press the CUT title): download the Moonshine model, transcribe a clip, show word timings.
  - Rules in `core/.../cut/`: `Timeline` (lengths, move, trim, split, locate) and `ExportSpec` (size, bitrate, fps rule), plus `Pcm` (downmix and resample to 16 kHz). All unit-tested.
- [ ] **2. Crop, rotate, volume per clip.** A full-screen crop view with a 9:16 box, 90° buttons, a free angle slider with auto-zoom (math in `:core`), volume 0–200% and mute. Export applies `Crop`, `ScaleAndRotateTransformation` and `GainProcessor`. The preview has to match.
- [ ] **3. Drafts.** Serialize the edit to JSON in app storage, autosave on every change, draft list on Home. Photo-picker URIs need `takePersistableUriPermission` so a draft can reopen its clips. Show "missing clip" if one was deleted.
- [ ] **4. Text boxes.** A text track on the timeline: add, edit, move, pinch, start and end, 3–4 fonts, color, background box. Burned in with `OverlayEffect`. Positions are stored as fractions of the frame, in `:core`.
- [ ] **5. Auto captions.** Generate with Moonshine, split into 3–5 word chunks (in `:core`), highlight the spoken word, edit in a caption list (spread retyped words evenly), merge and split, saved word list plus `setKeyterms`, caption style, burned in.

## Notes for the next batch

- **Batch 1 phone test (2026-12-14):** Moonshine **word timing is OK** on the phone, so there's no need for the sherpa-onnx fallback.
- **Timeline rework (after batch 1, at the user's request):**
  - Roomier layout (20 dp margins, about 16–20 dp between sections, 48 dp buttons). No thumbnails on the clips.
  - `ClipTimeline`: the playhead is fixed in the center and the clips slide under it. Drag to scrub, pinch or − / + to zoom (0.2×–8×, 60 dp per second at 1×).
  - Tap a block to select it (it doesn't seek). **Long-press and drag a block to reorder** (no Move buttons).
  - ◀ 1f / 1f ▶ step one frame. "✂ Split here" cuts at the playhead.
  - Batch 4 and 5 text and caption tracks should go into this same Canvas timeline, under the clip row.
