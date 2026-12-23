#!/bin/bash
# Render frames of one shot into a PNG strip with headless Chrome, and report script errors.
# Usage: render-frames.sh <shotId> <out.png> [lensId] [aperture] [frames]
#   e.g. render-frames.sh push-low-macro /tmp/strip.png t16 8 6
set -euo pipefail
D="$(cd "$(dirname "$0")" && pwd)"; HTML="$D/../shots.html"
SHOT="$1"; OUT="$2"; LENS="${3:-}"; AP="${4:-}"; N="${5:-6}"
CHROME="${CHROME:-/Applications/Google Chrome.app/Contents/MacOS/Google Chrome}"
TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
python3 - "$HTML" "$TMP/t.html" "$SHOT" "$LENS" "$AP" "$N" <<'PY'
import sys, json
src, out, shot, lens, ap, n = sys.argv[1:7]
s = open(src).read()
beat = {'shot': shot}
if lens: beat['lens'] = lens
if ap: beat['N'] = float(ap)
snip = f'''
if (!SHOT[{json.dumps(shot)}]) console.error('RENDER-ERROR unknown shot {shot}');
else {{
  document.body.innerHTML = '<div id=g style="display:flex;gap:4px;background:#000"></div>';
  for (let k = 0; k < {int(n)}; k++) {{
    const t = (k + 0.5) / {int(n)}, c = document.createElement('canvas'); c.width = 225; c.height = 400;
    document.getElementById('g').appendChild(c);
    renderBeat(c.getContext('2d'), 450, 800, {json.dumps(beat)}, t, t * 4);
  }}
  console.log('RENDER-OK');
}}
'''
i = s.rindex('}\n</script>')
open(out, 'w').write(s[:i] + snip + s[i:])
PY
W=$(( N * 229 ))
LOG="$("$CHROME" --headless=new --use-angle=swiftshader --enable-unsafe-swiftshader --user-data-dir="$TMP/prof" \
  --enable-logging=stderr --virtual-time-budget=9000 --screenshot="$OUT" --window-size="$W,404" "file://$TMP/t.html" 2>&1 || true)"
ERR="$(echo "$LOG" | grep -E 'Uncaught|RENDER-ERROR|variation skipped' || true)"
if [ -n "$ERR" ]; then echo "$ERR" >&2; exit 1; fi
echo "$LOG" | grep -q 'RENDER-OK' || { echo "render did not finish" >&2; exit 1; }
echo "frames: $OUT ($N frames, t = $(python3 -c "print(', '.join(f'{(k+.5)/$N:.2f}' for k in range($N)))"))"
