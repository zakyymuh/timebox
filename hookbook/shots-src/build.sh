#!/bin/bash
# Build hookbook/shots.html from shots-src: parts + Hookbook's content bank + variations + three.js r149 inlined.
# Usage: hookbook/shots-src/build.sh   (from anywhere)
set -euo pipefail
D="$(cd "$(dirname "$0")" && pwd)"; P="$D/parts"; OUT="$D/../shots.html"; T="$D/vendor/three-r149.min.js"
python3 "$D/extract-bank.py" "$D/../index.html" "$P/3-bank.js"
grep -qi '</script' "$T" && { echo "three.js contains </script" >&2; exit 1; }
TMPD="$(mktemp -d)"; JS="$TMPD/app.js"; trap 'rm -rf "$TMPD"' EXIT
{
  echo '{'
  cat "$P/2-model.js" "$P/3-bank.js" "$P/3-clips-a.js" "$P/3-clips-b.js" "$P/3-clips-c.js" "$P/3-scripts.js" "$P/4-scene.js" "$P/5-render.js" "$P/5b-variations-api.js"
  for f in "$D"/variations/*.js; do [ -e "$f" ] || continue; printf '\n/* variation: %s */\n' "$(basename "$f")"; cat "$f"; done
  cat "$P/6-ui.js"
  echo '}'
} > "$JS"
node --check "$JS" || { echo "build failed: syntax error above (in the joined app code)" >&2; exit 1; }
{
  cat "$P/1-head.html"
  printf '<script>/* three.js r149, MIT License, https://threejs.org */\n'; cat "$T"; printf '\n</script>\n<script>\n'
  cat "$JS"
  printf '</script>\n</body>\n</html>\n'
} > "$OUT"
echo "built $(cd "$D/.." && pwd)/shots.html ($(wc -c < "$OUT" | tr -d ' ') bytes, $(ls "$D"/variations/*.js 2>/dev/null | wc -l | tr -d ' ') variations)"
