/* ------------------------------------------------------------------ */
/* Shots, lenses and the M100 optics model                             */
/* ------------------------------------------------------------------ */

// frameH: how tall (metres) the frame is at the subject; [a, b] animates a -> b over the beat.
// lens: default lens for the shot. subject: what you focus on.
const SHOTS = [
  { id: 'overhead', name: 'Overhead flat-lay', line: 'Top-down over pots lined up', subject: 'pots', lens: 'k25', moving: false },
  { id: 'push', name: 'Close-up push-in', line: 'Slow move in on one plant', subject: 'plant', lens: 't10', moving: false },
  { id: 'hands', name: 'Hands at work', line: 'Close on hands turning, unpotting, trimming', subject: 'spot where your fingers work', lens: 't10', moving: false },
  { id: 'pour', name: 'Pour / water', line: 'Watering, focus racks from spout to plant', subject: 'spout, then the plant', lens: 'k45', moving: true },
  { id: 'ots', name: 'Over-the-shoulder', line: 'From behind you, looking at the plants', subject: 'plant', lens: 'k25', moving: true },
  { id: 'pan', name: 'Slow pan', line: 'Sideways glide along the pots', subject: 'pots', lens: 'k45', moving: false },
  { id: 'wide', name: 'Wide establishing', line: 'The whole desk in morning light', subject: 'desk', lens: 'k15', moving: true },
  { id: 'reveal', name: 'Before → after reveal', line: 'The sad plant, a whip, the fresh one', subject: 'plant', lens: 't10', moving: false },
  { id: 'raise', name: 'Raise to camera', line: 'Plant lifted toward the lens', subject: 'plant', lens: 'k45', moving: true },
  { id: 'talk', name: 'Talking to camera', line: 'You facing the lens, plants in front', subject: 'your face', lens: 'k25', moving: true },
];
const SHOT = Object.fromEntries(SHOTS.map(s => [s.id, s]));

const LENSES = {
  k15: { f: 15, e: 0, name: 'Kit 15 mm' },
  k25: { f: 25, e: 0, name: 'Kit 25 mm' },
  k45: { f: 45, e: 0, name: 'Kit 45 mm' },
  t10: { f: 45, e: 10, name: '45 mm + 10 mm tube' },
  t16: { f: 45, e: 16, name: '45 mm + 16 mm tube' },
  t26: { f: 45, e: 26, name: '45 mm + both tubes (26 mm)' },
};
const MAX_AP = { 15: 3.5, 25: 5, 45: 6.3 };      // EF-M 15-45 f/3.5-6.3 at each zoom stop
const STOPS = [3.5, 4, 4.5, 5, 5.6, 6.3, 7.1, 8, 11, 16];
const apertures = id => STOPS.filter(n => n >= MAX_AP[LENSES[id].f]);
const defaultN = id => LENSES[id].e ? 8 : MAX_AP[LENSES[id].f];

const SENSOR = 22.3;   // mm: the long side, vertical when the camera is turned to portrait
const D_MIN = 280;     // mm: object-to-sensor at the kit lens's closest focus (gives 0.25x at 45 mm)
const COC = 0.019;     // mm: acceptable blur circle on APS-C
const FLANGE = 18, LENS_LEN = 60;

// Magnification range a lens setup can focus over.
function mRange(id) {
  const L = LENSES[id];
  const vk = (D_MIN - Math.sqrt(D_MIN * D_MIN - 4 * L.f * D_MIN)) / 2;   // image distance at closest focus
  return [Math.max(L.e / L.f, 0.0015), (vk + L.e) / L.f - 1];
}

// Everything the preview and the how-to card need for one lens + framing + aperture.
function optics(id, frameH, N) {
  const L = LENSES[id], f = L.f, [lo, hi] = mRange(id);
  const want = SENSOR / (frameH * 1000);
  const m = Math.min(hi, Math.max(lo, want));
  const v = f * (1 + m), u = f * (1 + 1 / m);
  const fov = 2 * Math.atan(SENSOR / (2 * v)) * 180 / Math.PI;
  const H = f * f / (N * COC) + f;
  const near = u * (H - f) / (H + u - 2 * f);
  const far = H > u ? u * (H - f) / (H - u) : Infinity;
  return {
    m, v, u, fov, f, N, e: L.e,
    frame: SENSOR / m,                                   // mm tall at the subject
    work: Math.max(10, u + v - (FLANGE + LENS_LEN + L.e)), // mm from lens front to subject
    depth: far - near,                                   // mm in acceptable focus
    clamped: want > hi * 1.02 ? 'close' : want < lo * 0.98 ? 'far' : '',
  };
}

const fmtLen = mm => !isFinite(mm) ? 'everything to the background'
  : mm < 10 ? mm.toFixed(1) + ' mm'
  : mm < 100 ? (mm / 10).toFixed(1).replace(/\.0$/, '') + ' cm'
  : mm < 1000 ? Math.round(mm / 10) + ' cm'
  : (mm / 1000).toFixed(1) + ' m';

// Per-shot movement tips: [kit lens, with tubes].
const TIPS = {
  overhead: ['Hold the camera flat above the pots, or bridge it across two stacks of books with the lens pointing down. Keep the table edges straight in the frame.',
    'Bridge the camera across two book stacks, lens down, and slide the pots underneath until they snap sharp.'],
  push: ['Rest the camera on a book and slide the book forward 3–5 cm over about 3 seconds. Slow and even.',
    'Don\'t push the camera: at this magnification 1 cm throws everything out of focus. Start a little too close and pull back slowly until the plant snaps sharp, or slide the plant toward the lens on a sheet of paper.'],
  hands: ['Camera on books at table height, angled slightly down. Keep your hands in the lower half of the frame.',
    'Lock the camera down on books, focus on the spot where your fingers will work, and keep the action in that thin slice.'],
  pour: ['Camera low at table height, the spout coming in from the side. Tap the spout on the screen first, then tap the plant: Movie Servo AF racks the focus smoothly.',
    'The tubes can\'t rack this far. Switch to the kit lens, or film only the water hitting the soil.'],
  ots: ['Put a mini tripod or a stack of books behind your shoulder, or ask someone to hold it. Keep your head and shoulder soft in the left third.',
    'With tubes the shoulder and the plant can\'t both fit. Use the kit lens.'],
  pan: ['Slide the camera along the table edge on a cloth or a book, about 20 cm in 5 seconds.',
    'Keep the camera still and glide the plants past it instead: put them on a tray and slide it slowly.'],
  wide: ['Tripod or shelf 60–80 cm back, lens at 15 mm, window light from the side. Let the scene play; don\'t move the camera.',
    'Tubes can\'t do a wide shot. Use the kit lens at 15 mm.'],
  reveal: ['Tape the camera\'s spot so before and after match. For the whip, swing the camera fast to one side at the end of the before clip, and in from the same side at the start of the after clip; cut in the middle of the swing.',
    'Tape the camera\'s spot and mark where the pot sits: with tubes the plant must be at exactly the same distance in both clips.'],
  raise: ['Camera still, Face+Tracking on. Lift the plant toward the lens over 2–3 seconds and stop about 25 cm away, the closest it focuses at 45 mm.',
    'Tubes can\'t follow a moving plant. Use the kit lens at 45 mm.'],
  talk: ['Camera at eye level about 70 cm away, screen flipped up so you see yourself. Plants on the table in front, soft at the bottom of the frame.',
    'Tubes can\'t focus on a face this far away. Use the kit lens.'],
};

// The "How to shoot this on the M100" card, as [label, text] rows plus an optional warning.
function howTo(shotId, lensId, N, frameH) {
  const s = SHOT[shotId], L = LENSES[lensId], o = optics(lensId, frameH, N);
  const tube = L.e > 0;
  const rows = [];
  rows.push(['Lens', tube ? `Kit lens zoomed all the way to 45 mm on the ${L.e === 26 ? '10 + 16 mm tubes stacked' : L.e + ' mm tube'}`
    : `Kit lens at ${L.f} mm${L.f === 15 ? ' (zoom ring all the way out)' : L.f === 45 ? ' (zoom ring all the way in)' : ''}`]);
  rows.push(['Distance', `Front of the lens about ${fmtLen(o.work)} from the ${s.subject}`]);
  rows.push(['Frame', `About ${fmtLen(o.frame)} tall at the subject. Turn the camera to portrait for 9:16.`]);
  const eff = N * (1 + o.m), stops = 2 * Math.log2(1 + o.m);
  rows.push(['Aperture', `f/${N}` + (tube ? ` (through the tubes it works like f/${eff.toFixed(1)}, ${stops.toFixed(1)} stops darker)` : N === MAX_AP[L.f] ? ' (wide open, the most blur this lens gives)' : '')]);
  rows.push(['In focus', `A slice about ${fmtLen(o.depth)} deep`]);
  rows.push(['Video', 'FHD 25p (Menu: Video system → PAL, then Movie rec. size → FHD 25.00P). Shutter 1/50 s.']);
  rows.push(['Exposure', 'Movie mode. If your menu offers Manual movie exposure, set 1/50 s there; otherwise press * to lock exposure before you roll.']);
  rows.push(['ISO', tube ? 'Put a desk lamp or small LED close to the plant; expect ISO 800–3200.' : 'Auto ISO is fine; by a window it usually sits around 400–1600.']);
  rows.push(['Focus', tube
    ? `Set Focus mode to MF in the menu (the lens has no AF/MF switch) and turn on MF peaking. Move the whole camera until the ${s.subject} lights up with peaking.`
    : shotId === 'talk' ? 'AF method Face+Tracking with Movie Servo AF on; it holds your face. Flip the screen up to check framing.'
    : `AF method Face+Tracking, Movie Servo AF on. Tap the ${s.subject} on the screen.`]);
  rows.push(['Steady', tube ? 'Rest the camera on a beanbag or books; handheld shake is huge at this size. IS on.' : 'IS on. Rest the camera on something whenever you can.']);
  rows.push(['How', TIPS[shotId][tube ? 1 : 0]]);
  let warn = '';
  if (tube && s.moving) warn = 'Not a tube shot: the distance changes during it, and tubes only focus in a thin slice a few cm from the lens. Pick a kit lens setting.';
  else if (o.clamped === 'close') warn = `This lens can't get that close, so the frame is wider than the shot wants. Try ${tube ? 'more tube' : 'a tube'} for a tighter frame.`;
  else if (o.clamped === 'far' && tube) warn = 'With tubes the frame can\'t get this wide, so the preview is tighter than the shot wants.';
  return { rows, warn, o };
}

// Blanks in clip text: "[plant|aloe]" shows "aloe" in the clip, "[plant]" once adapted.
const asExample = t => String(t || '').replace(/\[([^\]|]+)\|([^\]]+)\]/g, '$2');
const asBlank = t => String(t || '').replace(/\[([^\]|]+)\|([^\]]+)\]/g, '[$1]');
