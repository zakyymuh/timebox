# Copy Hookbook's FORMATS, STARTER_PACK, tags and CONTENT_BANK out of index.html (data only).
import sys, re
src = open(sys.argv[1]).read()
def block(start, end_pat=r'\n\];?[^\n]*\n'):
    i = src.index(start); m = re.compile(end_pat).search(src, i); return src[i:m.end()]
parts = [re.search(r'const B = .*\n', src).group(0), re.search(r'const HOOK = .*\n', src).group(0), re.search(r'const CTA = .*\n', src).group(0), block('const FORMATS = ['), block('const STARTER_PACK = ['),
         re.search(r'const PILLARS = .*\n', src).group(0), re.search(r'const PLANTS = .*\n', src).group(0),
         block('const PACK_TAGS = {', r'\n\};\n'), block('const BANK_EXTRA = ['),
         block('const CONTENT_BANK = [', r"\n\]\.map\(it => .*\n")]
open(sys.argv[2], 'w').write('/* Copied from hookbook/index.html at build time. */\n' + ''.join(parts))
