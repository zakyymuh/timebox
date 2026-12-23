/* ------------------------------------------------------------------ */
/* UI: gallery -> shot -> clip -> adapt. Routes are plain #names.      */
/* ------------------------------------------------------------------ */
const app = document.getElementById('app');
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const markBlanks = s => esc(s).replace(/\[([^\]]+)\]/g, '<mark>[$1]</mark>');
const reduced = matchMedia('(prefers-reduced-motion: reduce)').matches;
const store = {
  get(k, d) { try { const v = localStorage.getItem('hookbook-shots:' + k); return v ? JSON.parse(v) : d; } catch (e) { return d; } },
  set(k, v) { try { localStorage.setItem('hookbook-shots:' + k, JSON.stringify(v)); } catch (e) {} },
};
const hot = window.claude?.hot;
let adapts = Object.assign(store.get('adapts', {}), hot?.data?.adapts || {});
const saveAdapts = () => { store.set('adapts', adapts); };
hot?.snapshot?.(() => ({ adapts }));


function toast(msg) {
  const t = document.createElement('div'); t.className = 'toast'; t.textContent = msg; document.body.appendChild(t);
  setTimeout(() => t.remove(), 1800);
}

// ---- Animated canvases ----
// minis: small looping previews (gallery and adapt cards). player: the big one.
let minis = [], player = null;
const seen = new IntersectionObserver(es => es.forEach(e => { const m = minis.find(x => x.canvas === e.target); if (m) m.visible = e.isIntersecting; }));
function addMini(canvas, beatFn, phase, beatsFn) {
  canvas.width = 144; canvas.height = 256;
  const m = { canvas, ctx: canvas.getContext('2d'), beatFn, beatsFn, phase, visible: false, drawn: false };
  minis.push(m); seen.observe(canvas);
}

function makePlayer(el, beats, opts) {
  const p = {
    el, beats, loop: !!opts.loop, captions: !!opts.captions, playing: !reduced || !!opts.autoplay, elapsed: 0,
    canvas: el.querySelector('canvas'), onBeat: opts.onBeat || null, onTick: opts.onTick || null, beatIx: -1,
  };
  p.canvas.width = MAXW; p.canvas.height = MAXH; p.ctx = p.canvas.getContext('2d');
  p.total = () => p.beats.reduce((a, b) => a + (+b.secs || 1), 0);
  p.at = e => { let acc = 0; for (let i = 0; i < p.beats.length; i++) { const s = +p.beats[i].secs || 1; if (e < acc + s || i === p.beats.length - 1) return { i, t: Math.min(1, (e - acc) / s) }; acc += s; } };
  p.seek = i => { p.elapsed = p.beats.slice(0, i).reduce((a, b) => a + (+b.secs || 1), 0) + 0.001; p.playing = true; p.draw(); };
  p.draw = () => {
    if (!p.beats.length) return;
    const { i, t } = p.at(p.elapsed), b = p.beats[i];
    renderBeat(p.ctx, MAXW, MAXH, b, t, p.elapsed);
    if (i !== p.beatIx) {
      p.beatIx = i;
      if (p.captions) {
        const scr = el.querySelector('.cap-screen'), say = el.querySelector('.cap-say');
        scr.innerHTML = b.screen ? `<span>${esc(b.screen)}</span>` : '';
        say.textContent = b.say || '';
        el.querySelector('.cap-beat').textContent = `${b.label || 'Beat ' + (i + 1)} · ${SHOT[b.shot].name}`;
      }
      p.onBeat?.(i);
    }
    const strip = el.querySelectorAll('.strip i b');
    strip.forEach((s, k) => s.style.width = (k < i ? 100 : k > i ? 0 : t * 100) + '%');
    p.onTick?.(i, t);
  };
  return p;
}
function playerHTML(beats, captions) {
  return `<div class="player"><canvas aria-label="3D preview of the shot"></canvas>
    ${captions ? '<div class="cap-screen"></div><div class="cap-say"></div><div class="cap-beat"></div>' : ''}
    ${beats.length > 1 ? `<div class="strip">${beats.map(() => '<i><b></b></i>').join('')}</div>` : ''}</div>`;
}

let lastNow = 0, rr = 0;
function frame(now) {
  requestAnimationFrame(frame);
  if (document.hidden || !glOK) { lastNow = now; return; }
  const dt = Math.min(0.1, (now - lastNow) / 1000); lastNow = now;
  if (player && document.body.contains(player.el)) {
    if (player.playing) {
      player.elapsed += dt;
      const tot = player.total();
      if (player.elapsed >= tot) { if (player.loop) player.elapsed %= tot; else { player.elapsed = tot - 0.001; player.playing = false; updatePlayBtn(); } }
      player.draw();
    }
  }
  const vis = minis.filter(m => m.visible && document.body.contains(m.canvas));
  const n = Math.min(vis.length, player?.playing ? 1 : 3);
  for (let k = 0; k < n; k++) {
    const m = vis[rr++ % vis.length];
    if (reduced && m.drawn) continue;
    const T = now / 1000 + m.phase;
    if (m.beatsFn) {   // a whole video: walk its beats
      const bs = m.beatsFn(), tot = bs.reduce((a, b) => a + (+b.secs || 1), 0);
      let e = reduced ? 0.5 : T % tot, i = 0;
      while (i < bs.length - 1 && e >= (+bs[i].secs || 1)) { e -= +bs[i].secs || 1; i++; }
      renderBeat(m.ctx, 144, 256, bs[i], Math.min(1, e / (+bs[i].secs || 1)), T);
    } else {
      const b = m.beatFn(), dur = 4;
      renderBeat(m.ctx, 144, 256, b, reduced ? 0.6 : (T % dur) / dur, T);
    }
    m.drawn = true;
  }
}
function updatePlayBtn() { const b = document.getElementById('playbtn'); if (b && player) b.textContent = player.playing ? 'Pause' : 'Play'; }
function bindPlayer() {
  document.getElementById('playbtn')?.addEventListener('click', () => {
    if (!player) return;
    if (!player.playing && player.elapsed >= player.total() - 0.01) player.elapsed = 0;
    player.playing = !player.playing; updatePlayBtn();
  });
  document.getElementById('restart')?.addEventListener('click', () => { if (player) { player.elapsed = 0; player.playing = true; player.beatIx = -1; updatePlayBtn(); } });
}

// ---- Shared bits ----
const lensSelect = (id, val) => `<select id="${id}">${Object.entries(LENSES).map(([k, l]) => `<option value="${k}"${k === val ? ' selected' : ''}>${esc(l.name)}</option>`).join('')}</select>`;
const apSelect = (id, lens, val) => `<select id="${id}">${apertures(lens).map(n => `<option value="${n}"${n === val ? ' selected' : ''}>f/${n}</option>`).join('')}</select>`;
const shotSelect = (id, val) => `<select id="${id}">${SHOTS.map(s => `<option value="${s.id}"${s.id === val ? ' selected' : ''}>${esc(s.name)}</option>`).join('')}</select>`;
function howToHTML(shotId, lensId, N) {
  const h = howTo(shotId, lensId, N, frameAt(shotId, 0.5));
  return `<dl>${h.rows.map(([k, v]) => `<dt>${esc(k)}</dt><dd>${esc(v)}</dd>`).join('')}</dl>${h.warn ? `<div class="warn">${esc(h.warn)}</div>` : ''}`;
}
const clipsWith = id => CLIPS.filter(c => c.beats.some(b => b.shot === id)).sort((a, b) => b.views - a.views);
const clipCard = (c, hl) => `<a class="clip" href="#watch-${c.id}"><b>${esc(c.title)}</b>
  <small>${esc(ACCOUNTS[c.acc])} · ${fmtViews(c.views)} views · ${fmtViews(c.saves)} saves · ${c.beats.reduce((a, b) => a + b.secs, 0)} s</small>
  <div class="chips">${c.beats.map(b => `<span class="chip${b.shot === hl ? ' on' : ''}">${esc(SHOT[b.shot].name)}</span>`).join('')}</div></a>`;

// ---- Views ----
function viewGallery() {
  app.innerHTML = `<h1>The shots</h1>
    <p class="lede">Each card plays a sample through the lens of a Canon M100 with the kit lens or extension tubes. Tap one to see how to film it and which viral clips use it.</p>
    <div class="grid">${SHOTS.map(s => `<a class="shot-card" href="#shot-${s.id}"><canvas></canvas><div class="meta"><b>${esc(s.name)}</b><small>${s.base ? 'Variation · ' + esc(s.line) : esc(s.line) + ' · ' + clipsWith(s.id).length + ' clips'}</small></div></a>`).join('')}</div>`;
  app.querySelectorAll('.shot-card canvas').forEach((c, i) => addMini(c, () => ({ shot: SHOTS[i].id }), i * 0.37));
}

let lastShot = null;
function viewShot(id) {
  const s = SHOT[id]; if (!s) return viewGallery();
  lastShot = id;
  const pref = store.get('lens:' + id, null) || { lens: s.lens, N: defaultN(s.lens) };
  const beat = { shot: id, lens: pref.lens, N: pref.N, secs: 4 };
  app.innerHTML = `<a class="back" href="#shots">← All shots</a>
    <div class="split">
      <div>${playerHTML([beat], false)}</div>
      <div><h1>${esc(s.name)}</h1><p class="lede">${esc(s.line)}.</p>
        ${s.base ? `<p><span class="tag">Variation of ${esc(SHOT[s.base].name)}</span>${s.from ? ` <span class="tag">From a screenshot</span>` : ''}</p><p>${esc(s.context)}</p>${s.look ? `<p class="muted">${esc(s.look)}</p>` : ''}` : ''}
        <div class="lens-row"><label for="lens">Lens${lensSelect('lens', beat.lens)}</label><label for="ap">Aperture${apSelect('ap', beat.lens, beat.N)}</label></div>
        <h2 style="margin-top:4px">How to shoot this on the M100</h2>
        <div class="howto" id="howto">${howToHTML(id, beat.lens, beat.N)}</div></div>
    </div>
    <h2>Viral clips with this shot</h2>
    <div class="clips">${clipsWith(id).map(c => clipCard(c, id)).join('') || '<p class="muted">None yet.</p>'}</div>`;
  player = makePlayer(app.querySelector('.player'), [beat], { loop: true, autoplay: true });
  player.playing = true; player.draw();
  const refresh = () => {
    store.set('lens:' + id, { lens: beat.lens, N: beat.N });
    document.getElementById('howto').innerHTML = howToHTML(id, beat.lens, beat.N);
    player.draw();
  };
  document.getElementById('lens').addEventListener('change', e => {
    beat.lens = e.target.value; beat.N = defaultN(beat.lens);
    document.getElementById('ap').outerHTML = apSelect('ap', beat.lens, beat.N);
    document.getElementById('ap').addEventListener('change', onAp);
    refresh();
  });
  const onAp = e => { beat.N = +e.target.value; refresh(); };
  document.getElementById('ap').addEventListener('change', onAp);
}

function viewClip(id) {
  const c = CLIP[id]; if (!c) return viewHome();
  const beats = c.beats.map(b => ({ ...b, say: asExample(b.say), screen: asExample(b.screen) }));
  const tot = beats.reduce((a, b) => a + b.secs, 0);
  app.innerHTML = `<a class="back" href="${lastShot ? '#shot-' + lastShot : '#shots'}">← ${lastShot ? esc(SHOT[lastShot].name) : 'All shots'}</a>
    <div class="split">
      <div>${playerHTML(beats, true)}
        <div class="pctl"><button class="btn" id="playbtn">Pause</button><button class="btn" id="restart">Replay</button></div></div>
      <div><h1>${esc(c.title)}</h1>
        <p class="muted">${esc(ACCOUNTS[c.acc])} · ${fmtViews(c.views)} views · ${fmtViews(c.saves)} saves · ${tot} s
          · <a href="${esc(clipUrl(c))}" target="_blank" rel="noopener">Watch the original</a></p>
        <p><span class="tag">Reconstructed from notes</span> The beats, shots and timings are a rebuild from the Stars notes; the real edit may differ.</p>
        <p>${esc(c.why)}</p>
        <div class="row"><button class="btn pri" id="adapt">Adapt this for my video</button></div>
        <h2>Beats</h2><div class="beats">${beats.map((b, i) => `<button class="beat" data-i="${i}">
          <span class="t">${esc(b.label)}<br>${b.secs} s</span>
          <span><b>${esc(SHOT[b.shot].name)}</b>${b.say ? `<div class="say">“${esc(b.say)}”</div>` : ''}${b.screen ? `<div class="scr">On screen: ${esc(b.screen)}</div>` : ''}</span></button>`).join('')}</div>
      </div></div>`;
  player = makePlayer(app.querySelector('.player'), beats, { captions: true, autoplay: true, onBeat: i => app.querySelectorAll('.beat').forEach((el, k) => el.classList.toggle('now', k === i)) });
  player.playing = true; player.draw(); bindPlayer();
  app.querySelectorAll('.beat').forEach(el => el.addEventListener('click', () => { player.seek(+el.dataset.i); updatePlayBtn(); }));
  document.getElementById('adapt').addEventListener('click', () => makeAdapt(id));
}

function viewAdapt(id) {
  const c = SCRIPT[id], a = adapts[id];
  if (!c || !a) { location.hash = c ? 'watch-' + id : ''; return; }
  app.innerHTML = `<a class="back" href="#watch-${esc(id)}">← ${esc(c.title)}</a>
    <h1>Your script</h1>
    <label for="vtitle" class="muted" style="display:grid;gap:2px;max-width:520px;margin-bottom:8px">Video title<input class="text" id="vtitle" value="${esc(a.title || 'My take: ' + c.title)}"></label>
    <p class="lede">Adapted from “${esc(c.title)}” (${esc(c.from)}). Fill the <mark>[blanks]</mark>, change any shot or lens, then play it back.</p>
    <div class="row" style="margin-bottom:14px"><a class="btn pri" id="watchit" href="#video-${id}" style="display:inline-flex;align-items:center;text-decoration:none">▶ Watch my video</a><button class="btn" id="playall">Quick play</button><button class="btn" id="copy">Copy script</button>
      <button class="btn" id="reset">Start over from the clip</button><span class="muted" id="total"></span></div>
    <div class="beats" id="acards"></div>
    <div class="row" style="margin-top:12px"><button class="btn" id="addbeat">+ Add beat</button></div>`;
  const total = () => document.getElementById('total').textContent = a.beats.reduce((s, b) => s + (+b.secs || 0), 0) + ' s total';
  const draw = () => {
    minis = minis.filter(m => document.body.contains(m.canvas));
    const box = document.getElementById('acards');
    box.innerHTML = a.beats.map((b, i) => `<div class="acard" data-i="${i}">
      <div class="mini"><canvas></canvas></div>
      <div class="fields">
        <div class="top2"><label for="lb${i}">Beat<input class="text" id="lb${i}" data-k="label" value="${esc(b.label)}"></label>
          <label for="sc${i}">Seconds<input class="text" id="sc${i}" data-k="secs" type="number" min="1" max="60" inputmode="numeric" value="${esc(b.secs)}"></label>
          <button class="x" data-del="${i}" aria-label="Remove beat">×</button></div>
        <div class="opts"><label for="sh${i}">Shot${shotSelect('sh' + i, b.shot)}</label>
          <label for="ln${i}">Lens${lensSelect('ln' + i, b.lens)}</label>
          <label for="ap${i}">Aperture${apSelect('ap' + i, b.lens, b.N)}</label></div>
        <label for="sy${i}">Say<textarea id="sy${i}" data-k="say" rows="2">${esc(b.say)}</textarea></label>
        <label for="os${i}">On screen<textarea id="os${i}" data-k="screen" rows="2">${esc(b.screen)}</textarea></label>
        ${b.eg ? `<div class="hint">In the original: “${esc(b.eg)}”</div>` : ''}${b.note ? `<div class="hint">Script's shot: ${esc(b.note)}</div>` : ''}
        <details><summary>How to shoot this on the M100</summary><div class="howto">${howToHTML(b.shot, b.lens, b.N)}</div></details>
      </div></div>`).join('');
    box.querySelectorAll('.acard').forEach(card => {
      const i = +card.dataset.i, b = a.beats[i];
      addMini(card.querySelector('canvas'), () => a.beats[i] || b, i * 0.5);
      card.querySelectorAll('[data-k]').forEach(el => el.addEventListener('input', () => {
        b[el.dataset.k] = el.dataset.k === 'secs' ? Math.max(1, Math.min(60, +el.value || 1)) : el.value; saveAdapts(); total();
      }));
      const reHow = () => { card.querySelector('.howto').innerHTML = howToHTML(b.shot, b.lens, b.N); saveAdapts(); };
      card.querySelector('#sh' + i).addEventListener('change', e => { b.shot = e.target.value; b.lens = SHOT[b.shot].lens; b.N = defaultN(b.lens); draw(); saveAdapts(); });
      card.querySelector('#ln' + i).addEventListener('change', e => {
        b.lens = e.target.value; b.N = defaultN(b.lens);
        card.querySelector('#ap' + i).outerHTML = apSelect('ap' + i, b.lens, b.N);
        card.querySelector('#ap' + i).addEventListener('change', onAp); reHow();
      });
      const onAp = e => { b.N = +e.target.value; reHow(); };
      card.querySelector('#ap' + i).addEventListener('change', onAp);
      card.querySelector('[data-del]').addEventListener('click', () => { if (a.beats.length > 1) { a.beats.splice(i, 1); saveAdapts(); draw(); } });
    });
    total();
  };
  draw();
  document.getElementById('vtitle').addEventListener('input', e => { a.title = e.target.value; saveAdapts(); });
  document.getElementById('addbeat').addEventListener('click', () => { a.beats.push({ label: 'Beat ' + (a.beats.length + 1), shot: 'push', secs: 4, say: '', screen: '', lens: 't10', N: 8 }); saveAdapts(); draw(); });
  document.getElementById('reset').addEventListener('click', () => { delete adapts[id]; saveAdapts(); location.hash = 'clip-' + id; });
  document.getElementById('copy').addEventListener('click', async () => {
    const txt = scriptText(c, a);
    try { await navigator.clipboard.writeText(txt); toast('Script copied'); }
    catch (e) { showCopyBox(txt); }
  });
  document.getElementById('playall').addEventListener('click', () => openOverlay(a.beats));
}

const fmtT = s => Math.floor(s / 60) + ':' + String(Math.floor(s % 60)).padStart(2, '0');

const videoIds = () => Object.keys(adapts).filter(k => SCRIPT[k]).sort((x, y) => (adapts[y].made || 0) - (adapts[x].made || 0));
const vTitle = id => adapts[id].title || 'My take: ' + SCRIPT[id].title;
const secsOf = beats => beats.reduce((s, b) => s + (+b.secs || 1), 0);
function makeAdapt(id) {
  const s = SCRIPT[id];
  if (!adapts[id]) {
    adapts[id] = { title: 'My take: ' + s.title, made: Date.now(),
      beats: s.adaptBeats.map(b => ({ label: b.label, shot: b.shot, secs: b.secs, say: b.say, screen: b.screen, lens: b.lens, N: b.N, eg: b.eg || '', note: b.note || '' })) };
    saveAdapts();
  }
  location.hash = 'adapt-' + id;
}

// Home: pick a script. Every tile plays the whole script as one video made of its shots.
let homeFilter = 'all', playList = [];
function viewHome(filter) {
  if (filter) homeFilter = filter;
  const mine = videoIds().map(k => ({ key: k, mine: true, title: vTitle(k), beats: adapts[k].beats, from: 'My video' }));
  const of = kind => SCRIPTS.filter(s => s.kind === kind).map(s => ({ key: s.key, mine: false, title: s.title, beats: s.beats, from: s.from }));
  const groups = [
    ['mine', 'My videos', mine],
    ['hookbook', 'My Hookbook scripts', of('mine')],
    ['bank', 'Hookbook content bank', of('bank')],
    ['clip', 'Viral clips', of('clip').sort((a, b) => SCRIPT[b.key].clip.views - SCRIPT[a.key].clip.views)],
  ].filter(g => g[2].length || g[0] === 'mine');
  const shown = groups.filter(g => homeFilter === 'all' || g[0] === homeFilter);
  playList = shown.flatMap(g => g[2].map(t => ({ key: t.key, mine: t.mine })));
  const tile = t => `<a class="vtile" href="#${t.mine ? 'video-' : 'watch-'}${esc(t.key)}"><canvas></canvas><span class="dur">${fmtT(secsOf(t.beats))}</span>
    <div class="vt"><b>${esc(t.title)}</b><small>${t.beats.length} shots</small></div></a>`;
  app.innerHTML = `<h1>Pick a script</h1>
    <p class="lede">Each script plays as one video made of its shots. Tap one to watch it with the shot list that makes it, then make it yours.</p>
    <div class="chips" style="margin-bottom:14px">${[['all', 'All'], ...groups.map(g => [g[0], g[1]])].map(([k, l]) =>
      `<button class="chip${homeFilter === k ? ' on' : ''}" data-f="${k}" style="border:0;min-height:36px;padding:0 14px;font-size:14px">${esc(l)}</button>`).join('')}</div>
    ${shown.map(([k, label, items]) => `<h2>${esc(label)} <span class="muted">· ${items.length}</span></h2>
      <div class="vgrid">${items.map(tile).join('')}${k === 'mine' ? '<a class="vnew" href="#bank">+ New video<br><small style="font-weight:400">Pick any script below and tap “Make it mine”</small></a>' : ''}</div>`).join('')}`;
  app.querySelectorAll('[data-f]').forEach(b => b.addEventListener('click', () => { viewHome(b.dataset.f); minisRefresh(); }));
  const items = shown.flatMap(g => g[2]);
  app.querySelectorAll('.vtile canvas').forEach((cv, i) => { const t = items[i]; addMini(cv, null, (i % 7) * 1.3, () => t.mine ? (adapts[t.key]?.beats || []) : t.beats); });
}
function minisRefresh() { minis = minis.filter(m => document.body.contains(m.canvas)); }

// Watch one script as a video, TikTok style, with its shot list.
function viewWatch(key, mine) {
  const s = SCRIPT[key];
  if (!s || (mine && !adapts[key])) { location.hash = ''; return; }
  const beats = (mine ? adapts[key].beats : s.beats).map(b => ({ ...b }));
  const title = mine ? vTitle(key) : s.title;
  if (!playList.length) playList = (mine ? videoIds().map(k => ({ key: k, mine: true })) : SCRIPTS.map(x => ({ key: x.key, mine: false })));
  const k = playList.findIndex(p => p.key === key && p.mine === !!mine), prev = playList[k - 1], next = playList[k + 1];
  const href = p => '#' + (p.mine ? 'video-' : 'watch-') + p.key;
  let acc = 0;
  const starts = beats.map(b => { const st = acc; acc += +b.secs || 1; return st; });
  const edit = mine ? `<a href="#adapt-${esc(key)}"><span class="ic">✎</span>Edit</a>`
    : adapts[key] ? `<a href="#video-${esc(key)}"><span class="ic">★</span>Mine</a>` : `<button id="makeit"><span class="ic">＋</span>Make it mine</button>`;
  app.classList.add('wmode');
  app.innerHTML = `<div class="watch" id="watch">
    <div class="wvid">${playerHTML(beats, true)}<div class="paused" hidden>❚❚</div>
      <div class="winfo"><b>${esc(title)}</b><small>${beats.length} shots · ${fmtT(acc)} · ${esc(mine ? 'from “' + s.title + '”' : s.from)}</small></div>
      <div class="rail">
        <button class="shots-btn" id="openl"><span class="ic">☰</span>Shots</button>
        ${edit}
        <button id="copyv"><span class="ic">⧉</span>Copy</button>
        ${s.clip ? `<a href="${esc(clipUrl(s.clip))}" target="_blank" rel="noopener"><span class="ic">↗</span>Original</a>` : ''}
        ${prev ? `<a href="${href(prev)}"><span class="ic">▲</span>Prev</a>` : ''}
        ${next ? `<a href="${href(next)}"><span class="ic">▼</span>Next</a>` : ''}
        <a href="#"><span class="ic">✕</span>Close</a>
      </div></div>
    <aside class="slist"><header><b>Shot list · ${beats.length} shots</b><button class="btn small closel" id="closel">Close</button></header>
      <div class="rows">${beats.map((b, i) => `<button class="srow" data-i="${i}"><span class="n">${i + 1}</span>
        <span><b>${esc(SHOT[b.shot].name)}</b><small>${fmtT(starts[i])}–${fmtT(starts[i] + (+b.secs || 1))} · ${esc(b.label)} · ${esc(LENSES[b.lens].name)}, f/${b.N}</small>
        ${b.note ? `<small>Script's shot: ${esc(b.note)}</small>` : ''}
        ${b.say ? `<small>Say: ${markBlanks(b.say)}</small>` : ''}${b.screen ? `<small>On screen: ${markBlanks(b.screen)}</small>` : ''}</span><i class="bar"></i></button>`).join('')}</div>
      <div class="howto" id="whow"></div></aside></div>`;
  const rows = [...app.querySelectorAll('.srow')], how = document.getElementById('whow');
  const showHow = i => { const b = beats[i]; how.innerHTML = `<h4>How to shoot shot ${i + 1}: ${esc(SHOT[b.shot].name)}</h4>` + howToHTML(b.shot, b.lens, b.N); };
  player = makePlayer(app.querySelector('.player'), beats, {
    captions: true, loop: true, autoplay: true,
    onBeat: i => { rows.forEach((r, j) => { r.classList.toggle('now', j === i); if (j !== i) r.querySelector('.bar').style.width = '0'; }); rows[i].scrollIntoView({ block: 'nearest' }); showHow(i); },
    onTick: (i, t) => { rows[i].querySelector('.bar').style.width = t * 100 + '%'; },
  });
  player.playing = true; player.draw();
  const paused = app.querySelector('.paused');
  app.querySelector('.player').addEventListener('click', () => { player.playing = !player.playing; paused.hidden = player.playing; });
  rows.forEach(r => r.addEventListener('click', () => { player.seek(+r.dataset.i); paused.hidden = true; }));
  const w = document.getElementById('watch');
  document.getElementById('openl').addEventListener('click', () => w.classList.add('open'));
  document.getElementById('closel').addEventListener('click', () => w.classList.remove('open'));
  document.getElementById('makeit')?.addEventListener('click', () => makeAdapt(key));
  document.getElementById('copyv').addEventListener('click', async () => {
    const txt = scriptText(s, { title, beats });
    try { await navigator.clipboard.writeText(txt); toast('Script and shot list copied'); } catch (e) { showCopyBox(txt); }
  });
}

function scriptText(c, a) {
  const lines = [a.title || c.title, a.title && a.title !== c.title ? `From "${c.title}" (${c.from})` : c.from, `Total ${a.beats.reduce((s, b) => s + (+b.secs || 0), 0)} s`, ''];
  a.beats.forEach((b, i) => {
    const o = optics(b.lens, frameAt(b.shot, 0.5), b.N);
    lines.push(`${i + 1}. ${b.label} · ${b.secs} s · ${SHOT[b.shot].name} · ${LENSES[b.lens].name}, f/${b.N}, lens front ~${fmtLen(o.work)} from the ${SHOT[b.shot].subject}`);
    if (b.say) lines.push(`   Say: ${b.say}`);
    if (b.note) lines.push(`   Script's shot: ${b.note}`);
    if (b.screen) lines.push(`   On screen: ${b.screen}`);
  });
  return lines.join('\n');
}
function showCopyBox(txt) {
  const o = document.createElement('div'); o.className = 'overlay';
  o.innerHTML = `<div style="background:var(--card);padding:16px;border-radius:14px;width:min(560px,100%)"><p>Select all and copy:</p><textarea rows="12" readonly>${esc(txt)}</textarea><div class="row" style="margin-top:8px"><button class="btn">Close</button></div></div>`;
  document.body.appendChild(o); o.querySelector('textarea').select();
  o.querySelector('button').addEventListener('click', () => o.remove());
}
let pagePlayer = null;
function openOverlay(beats) {
  const o = document.createElement('div'); o.className = 'overlay';
  o.innerHTML = `<div>${playerHTML(beats, true)}<div class="pctl"><button class="btn" id="playbtn">Pause</button><button class="btn" id="restart">Replay</button><button class="btn" id="closeov">Close</button></div></div>`;
  document.body.appendChild(o);
  pagePlayer = player;
  player = makePlayer(o.querySelector('.player'), beats.map(b => ({ ...b })), { captions: true, autoplay: true });
  player.playing = true; player.draw(); bindPlayer();
  const close = () => { o.remove(); player = pagePlayer; removeEventListener('keydown', onKey); };
  const onKey = e => { if (e.key === 'Escape') close(); };
  addEventListener('keydown', onKey);
  document.getElementById('closeov').addEventListener('click', close);
}

// ---- Router ----
function route() {
  minis = []; seen.disconnect(); player = null;
  app.classList.remove('wmode');
  document.documentElement.style.setProperty('--hh', document.querySelector('header.top').offsetHeight + 'px');
  document.querySelectorAll('.overlay').forEach(o => o.remove());
  const h = decodeURIComponent(location.hash.slice(1));
  if (!glOK) { app.innerHTML = '<div class="fail">This browser can\'t draw 3D (WebGL is off or missing), so the shot previews can\'t play here.</div>'; return; }
  if (h.startsWith('shot-')) viewShot(h.slice(5));
  else if (h.startsWith('clip-')) viewClip(h.slice(5));
  else if (h.startsWith('adapt-')) viewAdapt(h.slice(6));
  else if (h.startsWith('video-')) viewWatch(h.slice(6), true);
  else if (h.startsWith('watch-')) viewWatch(h.slice(6), false);
  else if (h === 'shots') viewGallery();
  else viewHome({ videos: 'mine', bank: 'bank', clips: 'clip' }[h]);
  const onShots = h === 'shots' || h.startsWith('shot-') || h.startsWith('clip-');
  document.getElementById('nav-videos').classList.toggle('on', !onShots);
  document.getElementById('nav-shots').classList.toggle('on', onShots);
  scrollTo(0, 0);
}
addEventListener('hashchange', route);
route();
requestAnimationFrame(frame);
