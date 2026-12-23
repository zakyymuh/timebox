/* ------------------------------------------------------------------ */
/* Shot variations: extra shots made from a reference screenshot.      */
/* Each lives in shots-src/variations/<id>.js and calls variation().   */
/* Rules: shots-src/VARIATIONS.md                                      */
/* ------------------------------------------------------------------ */
const EXTRA_PROPS = [];   // props a variation adds: hidden on every reset, shown by its pose
function prop(obj) { obj.visible = false; scene.add(obj); EXTRA_PROPS.push(obj); return obj; }
function variation(v) {
  const need = ['id', 'base', 'name', 'line', 'subject', 'lens', 'pose', 'context', 'tips'];
  const miss = need.filter(k => v[k] == null);
  if (miss.length || SHOT[v.id] || !SHOT[v.base] || !LENSES[v.lens]) { console.warn('variation skipped', v.id, miss); return; }
  const s = { id: v.id, base: v.base, name: v.name, line: v.line, subject: v.subject, lens: v.lens, moving: !!v.moving,
    from: v.from || '', context: v.context, look: v.look || '' };
  SHOTS.push(s); SHOT[v.id] = s; POSE[v.id] = v.pose; TIPS[v.id] = v.tips;
}
