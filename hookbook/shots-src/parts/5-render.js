/* ------------------------------------------------------------------ */
/* Shot poses: where the subject is, which way the camera looks from,  */
/* and how the props move. t runs 0 -> 1 over the beat; T is seconds.  */
/* The camera distance comes from the lens (optics), not from here.    */
/* ------------------------------------------------------------------ */
const ease = t => t * t * (3 - 2 * t);
const lerp = (a, b, t) => a + (b - a) * t;
const HERO_C = V3(0, 0.09, 0);

function resetScene(T) {
  EXTRA_PROPS.forEach(o => o.visible = false);
  row.forEach((p, i) => { p.visible = true; p.position.set(ROW[i][0], 0, ROW[i][1]); p.rotation.set(0, 0, 0); });
  sad.visible = false; sad.position.set(0, 0, 0);
  can.visible = water.visible = false; drops.forEach(d => d.visible = false);
  handR.visible = handL.visible = false; handR.userData.curl(0.3); handL.userData.curl(0.3);
  fig.visible = false; fig.rotation.set(0, 0, 0); head.rotation.set(0, 0, 0);
  mug.visible = true;
  steam.forEach((s, i) => { const k = (T * 0.35 + i / 5) % 1; s.position.set(Math.sin(k * 6 + i) * 0.01, 0.1 + k * 0.12, 0); s.scale.setScalar(0.6 + k * 1.4); });
}

const POSE = {
  overhead: t => ({ target: V3(lerp(-0.02, 0.02, t), 0.05, 0), dir: V3(0.0, 1, 0.0001), up: V3(1, 0, 0), frameH: 0.6 }),

  push: t => ({ target: HERO_C, dir: V3(0.05, 0.16, 1), frameH: lerp(0.1, 0.062, ease(t)) }),

  hands: (t) => {
    hero.rotation.y = t * 1.1;
    handR.visible = handL.visible = true;
    const w = Math.sin(t * Math.PI * 2) * 0.004;
    placeHand(handR, V3(0.016 + w, 0.06, 0.045), 0.55, -0.45, -0.5); handR.userData.curl(0.55);
    placeHand(handL, V3(-0.022, 0.057, 0.046), -0.5, -0.4, 0.5); handL.userData.curl(0.7);
    return { target: V3(0, 0.072, 0.01), dir: V3(0.25, 0.42, 1), frameH: 0.095 };
  },

  pour: (t, T) => {
    // The can comes in from the right, held up behind the plant, tips its spout over the soil and pours.
    can.visible = true;
    const inT = ease(Math.min(1, t / 0.15)), outT = ease(Math.max(0, (t - 0.85) / 0.15));
    const tilt = 0.62 * Math.min(ease(Math.min(1, Math.max(0, (t - 0.12) / 0.16))), 1 - outT);
    can.position.set(0.135 + (1 - inT) * 0.16 + outT * 0.16, 0.205 + (1 - inT) * 0.03, -0.055);
    can.rotation.set(0, 0, tilt);
    can.updateMatrixWorld(true);
    const tip = SPOUT_TIP.clone().applyMatrix4(can.matrixWorld);
    const soil = V3(tip.x + 0.004, 0.066, tip.z * 0.4);
    if (tilt > 0.42) {
      water.visible = true; water.scale.y = span(water, tip, soil);
      drops.forEach((d, i) => {   // droplets running down the stream
        const k = (T * 2.2 + i / drops.length) % 1;
        d.visible = true; d.position.copy(tip).lerp(soil, k).add(V3(Math.sin(i * 7.1) * 0.004, 0, Math.cos(i * 3.3) * 0.004));
      });
    }
    const rack = ease(Math.min(1, Math.max(0, (t - 0.32) / 0.22)));
    return { target: V3(0.045, 0.125, -0.01), dir: V3(0.04, 0.2, 1), frameH: 0.32, focus: tip.clone().lerp(HERO_C, rack) };
  },

  ots: (t, T) => ({
    target: HERO_C, dir: V3(0.32, 0.55, 1), frameH: 0.4,
    after: cam => {   // put your head and shoulder between camera and plant, a bit to the left
      fig.visible = true;
      const toCam = cam.clone().sub(HERO_C), right = V3(0, 1, 0).cross(toCam).normalize();
      const headAt = HERO_C.clone().addScaledVector(toCam, 0.8).addScaledVector(right, -0.085).add(V3(0, -0.06, 0));
      fig.position.copy(headAt).sub(V3(0, 0.42, 0));
      const look = HERO_C.clone().sub(headAt);
      fig.rotation.y = Math.atan2(look.x, look.z);
      head.rotation.x = 0.35 + Math.sin(T * 0.8) * 0.03;
      figArms(V3(0.08, 0.0, 0.3), V3(-0.1, 0.0, 0.3));
    },
  }),

  pan: t => ({ target: V3(lerp(-0.2, 0.2, ease(t)), 0.09, 0), dir: V3(0, 0.25, 1), frameH: 0.2 }),

  wide: (t, T) => {
    fig.visible = true; fig.position.set(-0.52, -0.06, 0.14); fig.rotation.y = 1.25;
    head.rotation.x = 0.25; head.rotation.y = Math.sin(T * 0.5) * 0.1;
    figArms(V3(0.06, 0.08, 0.32), V3(-0.12, 0.06, 0.3));
    return { target: V3(-0.05, 0.16, -0.1), dir: V3(0.45, 0.42, 1), frameH: lerp(1.05, 0.95, t) };
  },

  reveal: t => {
    const before = t < 0.5;
    hero.visible = !before; sad.visible = before;
    const w = t < 0.42 || t > 0.58 ? 0 : Math.sin((t - 0.42) / 0.16 * Math.PI);
    return { target: HERO_C, dir: V3(-0.05, 0.18, 1), frameH: before ? 0.095 : lerp(0.095, 0.085, ease((t - 0.5) * 2)), yaw: (t < 0.5 ? 1 : -1) * w * 0.9 };
  },

  raise: t => {
    handR.visible = true; handR.userData.curl(0.35);
    return {
      target: V3(0, 0.1, 0), dir: V3(0, 0.3, 1), frameH: 0.3,
      after: cam => {
        const home = V3(0, 0, 0), d = cam.distanceTo(home), k = ease(Math.min(1, t / 0.75));
        const travel = Math.max(0, Math.min(0.55 * d, d - 0.24)) * k;
        hero.position.copy(home).addScaledVector(cam.clone().sub(home).normalize(), travel).add(V3(0, -0.05 * k, 0));
        handR.position.copy(hero.position).add(V3(0.005, -0.012, 0.02)); handR.rotation.set(-0.15, 0.2, 0.05);
        return hero.position.clone().add(V3(0, 0.09, 0));
      },
    };
  },

  talk: (t, T) => {
    fig.visible = true; fig.position.set(0, -0.02, -0.3); fig.rotation.y = 0;
    head.rotation.x = Math.sin(T * 2.1) * 0.05; head.rotation.y = Math.sin(T * 0.9) * 0.12;
    const g = Math.max(0, Math.sin(T * 1.6));
    figArms(V3(0.2, 0.08 + g * 0.18, 0.18 + g * 0.06), V3(-0.12, 0.04, 0.3));
    return { target: V3(0, 0.4, -0.3), dir: V3(0.08, 0.04, 1), frameH: 0.62 };
  },
};

/* ------------------------------------------------------------------ */
/* Renderer and the depth-of-field pass                                */
/* Blur per pixel follows the thin-lens circle of confusion for the    */
/* chosen focal length, extension, aperture and focus distance.        */
/* ------------------------------------------------------------------ */
const MAXW = 450, MAXH = 800;
let renderer = null, glOK = true;
try {
  renderer = new THREE.WebGLRenderer({ antialias: false, alpha: false, powerPreference: 'high-performance' });
  renderer.setPixelRatio(1); renderer.setSize(MAXW, MAXH, false);
  renderer.shadowMap.enabled = true; renderer.shadowMap.type = THREE.PCFSoftShadowMap;
} catch (e) { glOK = false; }
const HDR = glOK && renderer.capabilities.isWebGL2 ? THREE.HalfFloatType : THREE.UnsignedByteType;
const cam = new THREE.PerspectiveCamera(30, 9 / 16, 0.004, 12);

const COC_GLSL = `
  uniform float uF, uN, uS, uSensor, uNear, uFar, uResY, uMaxR;
  float lin(float d) { return uNear * uFar / (uFar - d * (uFar - uNear)); }
  float coc(float zm) {                       // signed blur radius in px: + behind focus, - in front
    float D = max(zm * 1000.0, uF * 1.02);
    float vd = uF * D / (D - uF), vs = uF * uS / (uS - uF);
    float c = (uF / uN) * (vd - vs) / vd;     // blur circle diameter on the sensor, mm
    return clamp(-c / uSensor * uResY * 0.5, -uMaxR, uMaxR);
  }`;
const VERT = 'varying vec2 vUv; void main() { vUv = uv; gl_Position = vec4(position.xy, 0.0, 1.0); }';
const lensUniforms = () => ({ uF: { value: 45 }, uN: { value: 8 }, uS: { value: 300 }, uSensor: { value: SENSOR }, uNear: { value: 0.01 }, uFar: { value: 12 }, uResY: { value: 800 }, uMaxR: { value: 30 } });

// Pass 1 (1/8 size): the biggest foreground blur that can reach each tile, so near blur spills over sharp areas.
const tileMat = new THREE.ShaderMaterial({
  uniforms: Object.assign(lensUniforms(), { tDepth: { value: null }, uRes: { value: new THREE.Vector2() } }),
  vertexShader: VERT, depthTest: false, depthWrite: false,
  fragmentShader: COC_GLSL + `
  uniform sampler2D tDepth; uniform vec2 uRes; varying vec2 vUv;
  void main() {
    float m = 0.0;
    for (int y = -4; y <= 4; y++) for (int x = -4; x <= 4; x++) {
      vec2 o = vec2(float(x), float(y)) / 4.0 * uMaxR;
      float c = coc(lin(texture2D(tDepth, vUv + o / uRes).x));
      if (c < 0.0 && -c >= length(o) * 0.9) m = max(m, -c);
    }
    gl_FragColor = vec4(m / uMaxR, 0.0, 0.0, 1.0);
  }`,
});

// Pass 2: gather blur with a golden-angle disc, bright lights weighted up so they bloom into bokeh balls.
const dofMat = new THREE.ShaderMaterial({
  uniforms: Object.assign(lensUniforms(), { tColor: { value: null }, tDepth: { value: null }, tTile: { value: null }, uRes: { value: new THREE.Vector2() }, uTime: { value: 0 } }),
  vertexShader: VERT, depthTest: false, depthWrite: false,
  defines: { NS: 48 },
  fragmentShader: COC_GLSL + `
  uniform sampler2D tColor, tDepth, tTile; uniform vec2 uRes; uniform float uTime; varying vec2 vUv;
  vec3 aces(vec3 x) { return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }
  float hash(vec2 p) { return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453); }
  void main() {
    float cd = lin(texture2D(tDepth, vUv).x), cc = coc(cd), ac = abs(cc);
    float R = clamp(max(ac, texture2D(tTile, vUv).r * uMaxR), 0.0, uMaxR);
    vec3 col = texture2D(tColor, vUv).rgb;
    if (R > 0.75) {
      vec3 acc = col; float ws = 1.0;
      float rot = hash(gl_FragCoord.xy + uTime) * 6.2832;
      for (int i = 0; i < NS; i++) {
        float fi = float(i) + 0.5, r = sqrt(fi / float(NS)) * R, a = fi * 2.39996 + rot;
        vec2 suv = vUv + vec2(cos(a), sin(a)) * r / uRes;
        vec3 sc = texture2D(tColor, suv).rgb;
        float sd = lin(texture2D(tDepth, suv).x), sr = abs(coc(sd));
        if (sd > cd) sr = min(sr, ac);              // what's behind can't blur over a sharper pixel
        float w = smoothstep(r - 1.0, r + 0.5, sr);
        w *= 1.0 + 3.0 * smoothstep(1.0, 3.5, dot(sc, vec3(0.3, 0.59, 0.11)));
        acc += sc * w; ws += w;
      }
      col = acc / ws;
    }
    col = aces(col * 1.05);
    vec2 q = vUv - 0.5; col *= 1.0 - dot(q, q) * 0.55;  // soft vignette
    col = pow(col, vec3(1.0 / 2.2));
    col += (hash(gl_FragCoord.xy * 1.7 + uTime * 3.1) - 0.5) * 0.025;  // a little grain
    gl_FragColor = vec4(col, 1.0);
  }`,
});
const dofSmall = dofMat.clone(); dofSmall.defines = { NS: 28 };
const quadScene = new THREE.Scene(), quadCam = new THREE.OrthographicCamera(-1, 1, 1, -1, 0, 1);
const quad = new THREE.Mesh(new THREE.PlaneGeometry(2, 2), dofMat); quad.frustumCulled = false; quadScene.add(quad);

const targets = {};
function rtFor(w, h) {
  const k = w + 'x' + h;
  if (!targets[k]) {
    const rt = new THREE.WebGLRenderTarget(w, h, { type: HDR, depthTexture: new THREE.DepthTexture(w, h, THREE.UnsignedIntType) });
    const tile = new THREE.WebGLRenderTarget(Math.ceil(w / 8), Math.ceil(h / 8), { minFilter: THREE.LinearFilter, magFilter: THREE.LinearFilter });
    targets[k] = { rt, tile };
  }
  return targets[k];
}

// The lens + framing for one beat at progress t (used by the renderer and the how-to card).
function beatLens(beat) { const id = beat.lens || SHOT[beat.shot].lens; return { id, N: beat.N || defaultN(id) }; }
function frameAt(shotId, t) { resetScene(0); return POSE[shotId](t, 0).frameH; }

// Render one beat at progress t into a 2D canvas of size w x h.
function renderBeat(ctx, w, h, beat, t, T) {
  if (!glOK) return;
  resetScene(T);
  const p = POSE[beat.shot](t, T), { id, N } = beatLens(beat), o = optics(id, p.frameH, N);
  const dir = p.dir.clone().normalize();
  cam.fov = o.fov; cam.aspect = 9 / 16;
  cam.position.copy(p.target).addScaledVector(dir, o.u / 1000);
  cam.up.copy(p.up || V3(0, 1, 0));
  const focusOverride = p.after ? p.after(cam.position) : null;
  let look = p.target.clone();
  if (p.yaw) look.sub(cam.position).applyAxisAngle(V3(0, 1, 0), p.yaw).add(cam.position);
  cam.lookAt(look);
  const dist = cam.position.distanceTo(p.target);
  cam.near = Math.max(0.003, dist * 0.05); cam.far = Math.max(4, dist * 12);
  cam.updateProjectionMatrix(); cam.updateMatrixWorld();
  const fwd = V3(0, 0, -1).applyQuaternion(cam.quaternion);
  const focus = focusOverride || p.focus || p.target;
  const S = Math.max(o.f * 1.05, focus.clone().sub(cam.position).dot(fwd) * 1000);

  const { rt, tile } = rtFor(w, h), maxR = Math.round(h * 0.045), dof = w < 300 ? dofSmall : dofMat;
  for (const mat of [tileMat, dof]) {
    const u = mat.uniforms;
    u.uF.value = o.f; u.uN.value = N; u.uS.value = S; u.uNear.value = cam.near; u.uFar.value = cam.far;
    u.uResY.value = h; u.uMaxR.value = maxR; u.uRes.value.set(w, h); u.tDepth.value = rt.depthTexture;
  }
  dof.uniforms.tColor.value = rt.texture; dof.uniforms.tTile.value = tile.texture; dof.uniforms.uTime.value = T % 10;

  renderer.setRenderTarget(rt); renderer.render(scene, cam);
  quad.material = tileMat; renderer.setRenderTarget(tile); renderer.render(quadScene, quadCam);
  quad.material = dof; renderer.setRenderTarget(null); renderer.setViewport(0, 0, w, h); renderer.render(quadScene, quadCam);
  ctx.drawImage(renderer.domElement, 0, MAXH - h, w, h, 0, 0, ctx.canvas.width, ctx.canvas.height);
}
