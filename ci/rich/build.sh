#!/usr/bin/env bash
set -euo pipefail
out="$(realpath -m "$1")"
mkdir -p "$out/rich" build/rich-js
cp ci/rich/{package.json,rich.cjs} build/rich-js/
cd build/rich-js
npm install --ignore-scripts --no-fund --no-audit
./node_modules/.bin/esbuild rich.cjs --platform=browser --external:katex --target=es2019 --minify --bundle --outfile="$out/rich/render.js" --legal-comments=inline
node - "$out/rich/render.js" <<'NODE'
const fs=require('fs'),vm=require('vm'),assert=require('assert')
const ctx={};vm.runInNewContext(fs.readFileSync(process.argv[2],'utf8'),ctx)
assert(ctx.formula('x^2').includes('<svg'))
assert(ctx.inline('**bold**').includes('strong'))
assert(ctx.inline('test $x$').includes('math:'))
assert(ctx.highlight('const total = 3;', 'js').includes('font'))
NODE
for lib in markdown-it markdown-it-texmath highlight.js mathjax-full entities linkify-it mdurl punycode.js uc.micro;do
 for n in node_modules/"$lib"/LICENSE*;do
  if test -f "$n";then cp "$n" "$out/rich/$lib-${n##*/}.txt";fi
 done
done
