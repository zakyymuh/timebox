/* ------------------------------------------------------------------ */
/* Scripts: Hookbook's content bank (copied from index.html at build   */
/* time), your Hookbook drafts if this browser shares them, and the    */
/* viral clips. Each beat's written shot is matched to one of the 10   */
/* shots so the whole script plays as one video.                       */
/* ------------------------------------------------------------------ */
const SHOT_RULES = [
  ['ots', /over[- ]the[- ]shoulder|\bots\b|from behind/i],
  ['overhead', /overhead|top[- ]down|flat[- ]?lay|from above|bird'?s[- ]eye/i],
  ['reveal', /before|after|reveal|transform|glow[- ]?up|side[- ]by[- ]side|then and now/i],
  ['pour', /pour|watering|water(s|ed)? (it|the)|soak|drench|spray|mist|dunk/i],
  ['raise', /lift|raise|hold(s|ing)? (it |them |the \w+ )?up|to (the )?(camera|lens)|toward(s)? (the )?(camera|lens)|hands? it/i],
  ['talk', /talk|speak|to camera|selfie|your face|face (to|on) camera|creator (says|speaks)/i],
  ['pan', /\bpan\b|glide|slide along|dolly|track(ing)? (shot|along)|walk(ing)? (along|past|through|down)|rows? of|along the (shelf|bench|row)/i],
  ['pan', /montage|quick cuts|cuts of|series of/i],
  ['wide', /\bwide\b|among the|across the (bench|nursery|greenhouse)|establish|whole (desk|bench|shelf|room|nursery|greenhouse|collection)|full (shelf|bench|collection)|room shot/i],
  ['hands', /hand|finger|unpot|repot|trim|\bcut(s|ting)? (the|off|away|it|into|back|a|out)|pinch|tweez|brush|pack|wrap|tape|rotat|turn(s|ing)? |graft|sow|sprinkle|label|scoop|pot(s|ting)? up|box/i],
  ['push', /close[- ]?up|macro|detail|push[- ]?in|zoom|spine|areole|flower|bloom|texture|slow/i],
];
const KIND_DEFAULT = { hook: 'push', body: 'push', cta: 'talk' };
function matchShot(text, kind, i, n) {
  for (const [id, re] of SHOT_RULES) if (re.test(text || '')) return id;
  return KIND_DEFAULT[kind] || (i === 0 ? 'push' : i === n - 1 ? 'talk' : 'hands');
}
const beatFromRow = ([label, secs, kind, say, screen, shot], i, rows) => {
  const id = matchShot(shot, kind, i, rows.length);
  return { label, secs: +secs || 3, shot: id, say: say || '', screen: screen || '', note: shot || '', lens: SHOT[id].lens, N: defaultN(SHOT[id].lens) };
};

// Registry: key -> { key, kind, title, from, beats (to play), source beats (to adapt from) }
const SCRIPTS = [];
CONTENT_BANK.forEach(it => {
  const beats = it.beats.map(beatFromRow);
  SCRIPTS.push({ key: 'bank-' + it.id, kind: 'bank', title: it.title, from: 'Hookbook content bank · ' + (PILLARS[it.pillar] || it.formatName), beats, adaptBeats: beats });
});
let hookbookMine = [];
try { const v = JSON.parse(localStorage.getItem('hookbook.scripts.v1')); if (Array.isArray(v)) hookbookMine = v; } catch (e) {}
hookbookMine.filter(s => s && Array.isArray(s.beats) && s.beats.length).forEach(s => {
  const beats = s.beats.map((b, i, all) => beatFromRow([b.label, b.secs, b.kind, b.say, b.screen, b.shot], i, all));
  SCRIPTS.push({ key: 'mine-' + s.id, kind: 'mine', title: s.title || 'Untitled script', from: 'My Hookbook scripts', beats, adaptBeats: beats });
});
CLIPS.forEach(c => {
  const lensed = b => ({ ...b, lens: SHOT[b.shot].lens, N: defaultN(SHOT[b.shot].lens) });
  SCRIPTS.push({
    key: c.id, kind: 'clip', title: c.title, from: `${ACCOUNTS[c.acc]} · ${fmtViews(c.views)} views · reconstructed`, clip: c,
    beats: c.beats.map(b => lensed({ ...b, say: asExample(b.say), screen: asExample(b.screen) })),
    adaptBeats: c.beats.map(b => lensed({ ...b, say: asBlank(b.say), screen: asBlank(b.screen), eg: asExample(b.say) || asExample(b.screen) })),
  });
});
const SCRIPT = Object.fromEntries(SCRIPTS.map(s => [s.key, s]));
