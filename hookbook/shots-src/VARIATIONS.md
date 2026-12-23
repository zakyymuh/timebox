# Shot variations from a screenshot

A variation is an extra shot in Hookbook Shots, made to match a reference screenshot (a frame from a TikTok, a photo, a mock-up). It shows up in the Shots tab and in every shot dropdown, with its own animation, M100 how-to and context.

The workflow `.claude/workflows/shot-from-screenshot.js` makes one per run. These are the rules it follows, and the rules for doing it by hand.

## Files

- `variations/<id>.js`: one file per variation, holding a single `variation({...})` call and any props it adds. **Only touch your own file.** Never edit `parts/` to make a variation.
- `refs/<id>.<ext>`: a copy of the reference screenshot.
- `build.sh`: rebuilds `hookbook/shots.html`. Always run it after a change; it fails on a syntax error.
- `render-frames.sh <id> <out.png> [lens] [aperture] [frames]`: renders frames of a shot in headless Chrome into one PNG strip, and exits non-zero on any script error. Look at the PNG to judge the animation.

## The variation call

```js
variation({
  id: 'push-low-macro',            // kebab-case, starts with the base shot id, unique
  base: 'push',                    // the closest of the 10 shots
  name: 'Low macro push-in',       // 2–5 words, sentence case
  line: 'Camera at pot height, plant fills the frame',   // one short line, no full stop
  subject: 'plant',                // what you focus on; reads after "the" in the how-to
  lens: 't16',                     // k15 k25 k45 t10 t16 t26 (see "Lens" below)
  moving: false,                   // true if the camera-to-subject distance changes (tubes then warn)
  from: 'refs/push-low-macro.png', // the screenshot copy
  context: 'Why this framing works and what the screenshot does, in 2–3 plain sentences.',
  look: 'What to copy from the screenshot: light, background, colour, pace.',   // optional
  tips: ['How to move with the kit lens.', 'How to do it with tubes (or why not).'],
  pose: (t, T) => ({                // t: 0→1 over the beat, T: seconds (for loops like breathing)
    target: V3(0, 0.09, 0),        // the point the camera looks at
    dir: V3(0, 0.05, 1),           // from target toward the camera (any length)
    frameH: lerp(0.07, 0.055, ease(t)),   // metres of frame height wanted at the subject
    // focus: V3(...),             // optional: focus point if not the target (rack focus)
    // up: V3(1, 0, 0),            // optional: camera up (overhead shots)
    // yaw: 0.3,                   // optional: swing the look sideways (whip pans)
    // after: cam => V3(...)       // optional: place props once the camera position is known; may return a focus point
  }),
});
```

The camera **distance is not yours to set**: it comes from the lens and `frameH` through the M100 optics, so the preview and the how-to stay honest. Pick `frameH` for the framing, and `lens` for the look.

## The set (what a pose can use)

Units are metres. The table top is y = 0. The hero pot sits at the origin, with its plant's centre at `HERO_C` = (0, 0.09, 0). Each pot is 7 cm tall.

| Name | What it is | Notes |
|---|---|---|
| `hero` | the middle plant in pot | move it or rotate it inside your pose; reset each frame |
| `row[0..4]` | five pots along x at −0.27, −0.135, 0, 0.135, 0.27 | `row[2]` is `hero` |
| `sad` | a yellowed, tilted Gymno | hidden unless shown |
| `mug`, `steam` | mug at (0.33, 0, 0.2) | visible by default |
| `can`, `water`, `drops`, `SPOUT_TIP` | watering can, stream, droplets | see the `pour` pose in `parts/5-render.js` |
| `handR`, `handL` | hands with sleeves | `placeHand(hand, tip, yaw, pitch, roll)` puts a fingertip at `tip`; `hand.userData.curl(0..1)` |
| `fig`, `head`, `figArms(rHand, lHand)` | faceless figure (built facing +z) | arms take hand points in the figure's own space |
| background | wall at z −0.82, window at left, shelf at y 0.27, three strands of fairy lights | lights turn into bokeh when out of focus |

Helpers: `V3`, `ease`, `lerp`, `clay(hex)`, `mesh(geo, mat, parent)`, `span(mesh, a, b)`, `prop(obj)`.

**New props.** If the screenshot needs something the set lacks (a tray, a jar, a label), build it in your file from low-poly `THREE` geometry with `clay()` materials, wrap it in `prop(...)` (hidden by default, re-hidden every frame), and set `.visible = true` inside your pose. Keep it under about 30 meshes. No textures, no images, no new libraries.

## Lens

| id | Setup | Frame height range at the subject | Use for |
|---|---|---|---|
| `k15` | kit 15 mm | ≥ ~37 cm | wide rooms, desk shots |
| `k25` | kit 25 mm | ≥ ~20 cm | over-the-shoulder, talking |
| `k45` | kit 45 mm | ≥ ~9 cm | pots, pours, raise to camera |
| `t10` | 45 mm + 10 mm tube | ~4.7–10 cm | a whole small plant, very soft background |
| `t16` | 45 mm + 16 mm tube | ~3.7–6.2 cm | the top of a plant |
| `t26` | 45 mm + both tubes | ~2.7–3.8 cm | areoles, flecks, spines |

A `frameH` outside the lens's range is clamped (the preview shows what the lens really does) and the how-to warns. Tubes can't follow a moving subject: if the distance changes, use a kit lens and set `moving: true`.

## Reading a screenshot

1. **Subject and size.** What fills the frame, and how tall is the frame at the subject in real life? A Gymno is about 6–7 cm across, a pot 7 cm tall, a hand 18 cm long, a face 22 cm tall. That gives `frameH`.
2. **Angle.** Camera height and direction relative to the subject: eye level (`dir` y ≈ 0), slightly above (y 0.2–0.4), steep (y ≥ 1), overhead (`dir` (0,1,0) with `up`).
3. **Lens feel.** Strong background blur with a tiny subject means tubes; a deep, sharp room means a wide kit lens; flattened background means 45 mm.
4. **Motion.** A still frame implies a move only if there are clues (motion blur, a hand mid-action). If none, pick the gentlest move of the base shot.
5. **Match.** Rank the 10 shots by fit and take the best as `base`. Make a new variation only if the screenshot differs from the base in framing, angle, lens or action; if it is the base shot as is, say so and don't add a file.

## Checking the result

- `build.sh` passes and `render-frames.sh` exits 0.
- The middle frame matches the screenshot's subject, size in frame (±25%), camera height and blur.
- Nothing intersects (hands through pots, the can through the table), and the subject stays in frame for the whole beat.
- At most **2 fix rounds** after the first render. If it still doesn't match, keep the best version and say what's off.

## Efficiency rules

- One variation per run, one file. Don't refactor shared code, restyle the page or touch other variations.
- Look at the screenshot once, carefully, and write down the numbers (`frameH`, angle, lens) before writing code.
- Render 5–6 frames, not more. Render the middle frame bigger only if a detail is in doubt.
- Don't commit or push. The person or the main session does that after looking.
