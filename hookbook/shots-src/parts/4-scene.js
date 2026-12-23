/* ------------------------------------------------------------------ */
/* The set: a desk by a window, fairy lights, clay-style plants.       */
/* Units are metres. The table top is y = 0, the hero pot at origin.   */
/* ------------------------------------------------------------------ */
THREE.ColorManagement.legacyMode = false;   // hex colours are sRGB, the render is linear
const V3 = (x, y, z) => new THREE.Vector3(x, y, z);
const scene = new THREE.Scene();
scene.background = new THREE.Color('#2b2520');

const clay = (hex, extra) => new THREE.MeshStandardMaterial(Object.assign({ color: hex, roughness: 0.88, metalness: 0, flatShading: true }, extra || {}));
function mesh(geo, mat, parent, shadow = true) {
  const m = new THREE.Mesh(geo, mat);
  m.castShadow = shadow; m.receiveShadow = true;
  if (parent) parent.add(m);
  return m;
}
// Point a Y-up mesh (cylinder, capsule) from a to b.
function span(m, a, b) {
  const d = b.clone().sub(a);
  m.position.copy(a).addScaledVector(d, 0.5);
  m.quaternion.setFromUnitVectors(V3(0, 1, 0), d.clone().normalize());
  return d.length();
}

// Lights: soft sky fill plus warm sun from the window side.
scene.add(new THREE.HemisphereLight('#fff4e2', '#6e5c4a', 0.85));
const sun = new THREE.DirectionalLight('#ffe2b8', 2.4);
sun.position.set(-0.7, 1.3, -0.5);
sun.castShadow = true;
sun.shadow.mapSize.set(1024, 1024);
Object.assign(sun.shadow.camera, { left: -0.8, right: 0.8, top: 0.8, bottom: -0.8, near: 0.1, far: 3.5 });
sun.shadow.bias = -0.0006;
scene.add(sun);
const fill = new THREE.PointLight('#ffd9a8', 0.35, 3);
fill.position.set(0.5, 0.5, 0.6);
scene.add(fill);

// Room: table, wall, window, shelf.
mesh(new THREE.BoxGeometry(1.9, 0.04, 1.2), clay('#a9825c'), scene).position.set(0, -0.02, -0.05);
const wall = mesh(new THREE.PlaneGeometry(5, 3), clay('#d8cfc0'), scene, false);
wall.position.set(0, 0.6, -0.82);
const win = new THREE.Mesh(new THREE.PlaneGeometry(0.75, 0.62), new THREE.MeshBasicMaterial({ color: new THREE.Color(2.4, 2.3, 2.1) }));
win.position.set(-0.45, 0.62, -0.815); scene.add(win);
for (const [w, h, x, y] of [[0.78, 0.03, -0.45, 0.31], [0.78, 0.03, -0.45, 0.93], [0.03, 0.64, -0.83, 0.62], [0.03, 0.64, -0.07, 0.62], [0.02, 0.62, -0.45, 0.62], [0.75, 0.02, -0.45, 0.62]])
  mesh(new THREE.BoxGeometry(w, h, 0.02), clay('#efe9df'), scene, false).position.set(x, y, -0.805);
mesh(new THREE.BoxGeometry(1.7, 0.022, 0.2), clay('#8d6a49'), scene).position.set(0.15, 0.27, -0.66);

// Fairy lights: bright bulbs (HDR colour) so they bloom into bokeh balls when out of focus.
const bulbMat = new THREE.MeshBasicMaterial({ color: new THREE.Color(6, 3.6, 1.6) });
const bulbGeo = new THREE.SphereGeometry(0.0055, 6, 4);
function strand(pts, n) {
  const curve = new THREE.CatmullRomCurve3(pts);
  for (let i = 0; i < n; i++) { const b = new THREE.Mesh(bulbGeo, bulbMat); b.position.copy(curve.getPoint(i / (n - 1))); scene.add(b); }
  const wire = new THREE.Mesh(new THREE.TubeGeometry(curve, 60, 0.0012, 3), new THREE.MeshBasicMaterial({ color: '#2e2a25' }));
  scene.add(wire);
}
strand([V3(-0.75, 0.36, -0.57), V3(-0.4, 0.31, -0.56), V3(0, 0.35, -0.56), V3(0.4, 0.31, -0.56), V3(0.85, 0.36, -0.57)], 26);
strand([V3(-0.6, 0.07, -0.5), V3(-0.3, 0.16, -0.47), V3(0, 0.1, -0.5), V3(0.3, 0.17, -0.47), V3(0.6, 0.08, -0.5)], 24);
strand([V3(-0.95, 1.0, -0.79), V3(-0.3, 0.86, -0.79), V3(0.3, 0.98, -0.79), V3(1.0, 0.86, -0.79)], 22);

// ---- Plants ----
const potGeo = new THREE.LatheGeometry([
  new THREE.Vector2(0, 0), new THREE.Vector2(0.031, 0), new THREE.Vector2(0.033, 0.004), new THREE.Vector2(0.041, 0.058),
  new THREE.Vector2(0.047, 0.06), new THREE.Vector2(0.047, 0.07), new THREE.Vector2(0.042, 0.07), new THREE.Vector2(0.041, 0.065)], 16);
const soilGeo = new THREE.CircleGeometry(0.041, 16).rotateX(-Math.PI / 2).translate(0, 0.064, 0);
const potMat = clay('#c4714a'), soilMat = clay('#4a3527');
const dotGeo = new THREE.SphereGeometry(0.0016, 7, 5), dotMat = clay('#e9e2d2', { flatShading: false });

// A ribbed cactus body: a sphere pushed out along ribs (and tubercles for Gymno).
function cactusGeo(r, ribs, depth, squash, tuber) {
  const g = new THREE.SphereGeometry(r, ribs * 4, 14), p = g.attributes.position, v = new THREE.Vector3();
  for (let i = 0; i < p.count; i++) {
    v.fromBufferAttribute(p, i);
    const phi = Math.atan2(v.z, v.x), th = Math.acos(Math.max(-1, Math.min(1, v.y / r)));
    let k = 1 + depth * Math.cos(ribs * phi);
    if (tuber) k += tuber * Math.max(0, Math.cos(ribs * phi)) * Math.cos(th * 10);
    v.x *= k; v.z *= k; v.y *= v.y > 0 ? squash : 0.45;
    p.setXYZ(i, v.x, v.y, v.z);
  }
  g.computeVertexNormals();
  return g;
}
function speckle(g, base, spot, share) {   // Astro's white flecks as vertex colours
  const n = g.attributes.position.count, col = new Float32Array(n * 3), a = new THREE.Color(base), b = new THREE.Color(spot), c = new THREE.Color();
  let seed = 7;
  for (let i = 0; i < n; i++) { seed = (seed * 16807) % 2147483647; c.copy(a).lerp(b, (seed / 2147483647) < share ? 0.85 : 0); col.set([c.r, c.g, c.b], i * 3); }
  g.setAttribute('color', new THREE.BufferAttribute(col, 3));
  return g;
}
function areoles(group, r, ribs, squash, y0) {
  for (let i = 0; i < ribs; i++) for (const th of [0.45, 0.85, 1.25]) {
    const phi = i / ribs * Math.PI * 2, rr = r * (1.08 + 0.02);
    const d = mesh(dotGeo, dotMat, group, false);
    d.position.set(Math.cos(phi) * rr * Math.sin(th), y0 + Math.cos(th) * r * squash, Math.sin(phi) * rr * Math.sin(th));
  }
}
function body(type, sad) {
  const g = new THREE.Group(), y0 = 0.068;
  if (type === 'greenovia') {
    const leafGeo = new THREE.SphereGeometry(1, 7, 5), mat = clay(sad ? '#9b9467' : '#7fa596');
    for (let i = 0; i < 38; i++) {
      const ring = Math.sqrt(i / 38), piv = new THREE.Group(), len = 0.011 + ring * 0.017;
      piv.rotation.order = 'YXZ'; piv.rotation.y = i * 2.39996; piv.rotation.x = -(1.45 * (1 - ring)) - 0.12;
      const leaf = mesh(leafGeo, mat, piv);
      leaf.scale.set(len * 0.45, len * 0.16, len * 0.6); leaf.position.z = len * 0.55;
      piv.position.y = y0 + 0.006; g.add(piv);
    }
  } else if (type === 'astro') {
    const geo = speckle(cactusGeo(0.034, 5, 0.2, 0.85, 0), sad ? '#8f8a5a' : '#6d8466', '#eeeee6', 0.38);
    mesh(geo, clay('#ffffff', { vertexColors: true }), g).position.y = y0 + 0.012;
    areoles(g, 0.034, 5, 0.85, y0 + 0.012);
  } else {
    const geo = cactusGeo(0.033, 9, 0.07, 0.72, 0.05);
    mesh(geo, clay(sad ? '#9c8a4e' : '#4f7a4c'), g).position.y = y0 + 0.012;
    areoles(g, 0.033, 9, 0.72, y0 + 0.012);
  }
  return g;
}
function makePlant(type, sad) {
  const g = new THREE.Group();
  mesh(potGeo, potMat, g); mesh(soilGeo, soilMat, g, false);
  g.add(body(type, sad));
  if (sad) { g.children[2].scale.setScalar(0.82); g.children[2].rotation.z = 0.28; }
  return g;
}

// The row on the table: hero in the middle (type follows the "Plant in preview" picker).
const ROW = [[-0.27, -0.03, 'astro'], [-0.135, 0.03, 'greenovia'], [0, 0, 'hero'], [0.135, 0.025, 'gymno'], [0.27, -0.035, 'astro']];
const row = ROW.map(([x, z, t]) => { const p = makePlant(t === 'hero' ? 'gymno' : t); p.position.set(x, 0, z); scene.add(p); return p; });
let hero = row[2];
function setHeroType(type) {
  const g = makePlant(type);
  g.position.copy(hero.position); scene.remove(hero); hero = g; row[2] = g; scene.add(g);
}
const sad = makePlant('gymno', true); scene.add(sad);

// Background plants on the shelf and at the back of the table.
[[-0.6, 'astro'], [-0.35, 'gymno'], [-0.1, 'greenovia'], [0.2, 'astro'], [0.45, 'gymno'], [0.7, 'greenovia']].forEach(([x, t], i) => {
  const p = makePlant(t); p.position.set(x, 0.281, -0.66); p.scale.setScalar(0.9 + (i % 3) * 0.12); scene.add(p);
});
[[-0.42, -0.36, 'greenovia'], [0.38, -0.32, 'gymno'], [-0.05, -0.42, 'astro']].forEach(([x, z, t]) => {
  const p = makePlant(t); p.position.set(x, 0, z); p.scale.setScalar(1.25); scene.add(p);
});

// Mug with steam.
const mug = new THREE.Group();
mesh(new THREE.CylinderGeometry(0.036, 0.032, 0.09, 14), clay('#ece6db'), mug).position.y = 0.045;
mesh(new THREE.CircleGeometry(0.032, 14).rotateX(-Math.PI / 2), clay('#3b2618'), mug).position.y = 0.084;
mesh(new THREE.TorusGeometry(0.022, 0.006, 6, 12), clay('#ece6db'), mug).position.set(0.04, 0.048, 0);
const steamMat = new THREE.MeshBasicMaterial({ color: '#ffffff', transparent: true, opacity: 0.18, depthWrite: false });
const steam = [0, 1, 2, 3, 4].map(() => { const s = new THREE.Mesh(new THREE.SphereGeometry(0.012, 6, 4), steamMat); mug.add(s); return s; });
mug.position.set(0.33, 0, 0.2); scene.add(mug);

// Watering can.
const can = new THREE.Group();
const canMat = clay('#7f9c94');
// Pivot at the body's centre so it tilts in the air instead of rolling into the table.
mesh(new THREE.CylinderGeometry(0.045, 0.05, 0.09, 14), canMat, can);
mesh(new THREE.CylinderGeometry(0.03, 0.045, 0.012, 14), canMat, can).position.y = 0.05;
const spout = mesh(new THREE.CylinderGeometry(0.004, 0.008, 1, 6), canMat, can);
const SPOUT_A = V3(-0.035, -0.02, 0), SPOUT_TIP = V3(-0.15, 0.07, 0);
spout.scale.y = span(spout, SPOUT_A, SPOUT_TIP);
mesh(new THREE.CylinderGeometry(0.011, 0.007, 0.012, 8), canMat, can).position.copy(SPOUT_TIP);   // the rose
mesh(new THREE.TorusGeometry(0.032, 0.007, 6, 12, Math.PI), canMat, can).position.set(0.03, 0.05, 0);
scene.add(can);
const waterMat = new THREE.MeshStandardMaterial({ color: '#d6ecf7', transparent: true, opacity: 0.75, roughness: 0.05, depthWrite: false });
const water = new THREE.Mesh(new THREE.CylinderGeometry(0.0022, 0.0045, 1, 6), waterMat);
scene.add(water);
const drops = [0, 1, 2, 3, 4, 5, 6].map(() => { const d = new THREE.Mesh(new THREE.SphereGeometry(0.0022, 6, 4), waterMat); scene.add(d); return d; });

// Hands: low-poly palm, fingers and a sleeve. Built as a right hand: fingers toward -z, arm toward +z.
const skin = clay('#cf9a77', { side: THREE.DoubleSide }), sleeve = clay('#55644f', { side: THREE.DoubleSide });
function makeHand(left) {
  const h = new THREE.Group(), fingers = [];
  mesh(new THREE.BoxGeometry(0.072, 0.022, 0.08), skin, h);
  [-0.026, -0.009, 0.009, 0.026].forEach((x, i) => {
    const piv = new THREE.Group(); piv.position.set(x, 0, -0.04); h.add(piv);
    const f = mesh(new THREE.CapsuleGeometry(0.0085, 0.036 - Math.abs(i - 1.5) * 0.004, 3, 6), skin, piv);
    f.rotation.x = Math.PI / 2; f.position.z = -0.024; fingers.push(piv);
  });
  const th = new THREE.Group(); th.position.set(0.036, 0, -0.005); th.rotation.y = -0.9; h.add(th);
  const t = mesh(new THREE.CapsuleGeometry(0.009, 0.03, 3, 6), skin, th); t.rotation.x = Math.PI / 2; t.position.z = -0.02;
  const arm = mesh(new THREE.CylinderGeometry(0.03, 0.036, 0.45, 10), sleeve, h); arm.rotation.x = Math.PI / 2; arm.position.z = 0.27;
  mesh(new THREE.CylinderGeometry(0.026, 0.03, 0.06, 10), skin, h).rotation.x = Math.PI / 2;
  h.children[h.children.length - 1].position.z = 0.06;
  if (left) h.scale.x = -1;
  h.userData.curl = a => fingers.forEach((p, i) => p.rotation.x = -a * (0.9 + i * 0.05));
  scene.add(h);
  return h;
}
const handR = makeHand(false), handL = makeHand(true);
// Put a hand so its middle fingertip sits at tip, coming in at yaw (around Y) and pitch (fingers down).
function placeHand(h, tip, yaw, pitch, roll) {
  h.rotation.set(pitch, yaw, roll || 0, 'YXZ');
  h.updateMatrix();
  const off = V3(0, 0, -0.085).applyEuler(h.rotation);
  h.position.copy(tip).sub(off);
}

// Figure: faceless, hair at the back so you can tell which way it faces. Built facing +z.
const fig = new THREE.Group();
const top = clay('#55644f');
const torso = mesh(new THREE.CapsuleGeometry(0.12, 0.16, 4, 10), top, fig); torso.position.y = 0.14; torso.scale.z = 0.68;
mesh(new THREE.CylinderGeometry(0.035, 0.04, 0.06, 8), skin, fig).position.y = 0.33;
const head = new THREE.Group(); head.position.y = 0.42; fig.add(head);
mesh(new THREE.SphereGeometry(0.085, 14, 10), skin, head).scale.set(0.9, 1.05, 0.95);
const hair = mesh(new THREE.SphereGeometry(0.09, 14, 10, 0, Math.PI * 2, 0, Math.PI * 0.6), clay('#2f241c'), head);
hair.rotation.x = -0.75; hair.position.set(0, 0.008, -0.01);
const armR = mesh(new THREE.CapsuleGeometry(0.035, 1, 3, 8), top, fig), armL = mesh(new THREE.CapsuleGeometry(0.035, 1, 3, 8), top, fig);
function figArms(rHand, lHand) {   // hand points in the figure's own space
  armR.scale.y = Math.max(0.05, span(armR, V3(0.15, 0.26, 0), rHand) - 0.07);
  armL.scale.y = Math.max(0.05, span(armL, V3(-0.15, 0.26, 0), lHand) - 0.07);
}
scene.add(fig);
