// Makes Android drawables of Lucide icons (https://lucide.dev, ISC licence): node tools/icons.mjs <folder of lucide-static/icons> name...
import { readFileSync, writeFileSync } from 'node:fs'
const [folder, ...names] = process.argv.slice(2)
const out = new URL('../app/src/main/res/drawable/', import.meta.url)
const shapes = {
  path: (a) => a.d,
  line: (a) => `M${a.x1},${a.y1}L${a.x2},${a.y2}`,
  polyline: (a) => 'M' + a.points.trim(),
  polygon: (a) => 'M' + a.points.trim() + 'z',
  ellipse: ({ cx, cy, rx, ry }) => `M${+cx - +rx},${cy}a${rx},${ry} 0,1 0,${2 * rx},0a${rx},${ry} 0,1 0,${-2 * rx},0`,
  circle: ({ cx, cy, r }) => `M${+cx - +r},${cy}a${r},${r} 0,1 0,${2 * r},0a${r},${r} 0,1 0,${-2 * r},0`,
  rect: ({ x = 0, y = 0, width: w, height: h, rx = 0 }) => `M${+x + +rx},${y}h${w - 2 * rx}a${rx},${rx} 0,0 1,${rx},${rx}v${h - 2 * rx}a${rx},${rx} 0,0 1,${-rx},${rx}h${-(w - 2 * rx)}a${rx},${rx} 0,0 1,${-rx},${-rx}v${-(h - 2 * rx)}a${rx},${rx} 0,0 1,${rx},${-rx}z`,
}
for (const name of names) {
  const svg = readFileSync(`${folder}/${name}.svg`, 'utf8').replace(/<!--.*?-->/gs, '').replace(/<svg[^>]*>/, '')
  const paths = [...svg.matchAll(/<(path|line|polyline|polygon|ellipse|circle|rect)\s([^>]*?)\/?>/g)].map(([, tag, attrs]) =>
    shapes[tag](Object.fromEntries([...attrs.matchAll(/([\w-]+)="([^"]*)"/g)].map((m) => [m[1], m[2]]))))
  writeFileSync(new URL(`ic_${name.replace(/-/g, '_')}.xml`, out), `<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">
${paths.map((d) => `    <path android:pathData="${d}" android:strokeColor="#000" android:strokeWidth="2" android:strokeLineCap="round" android:strokeLineJoin="round" />`).join('\n')}
</vector>
`)
}
