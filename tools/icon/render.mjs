// Draws the pictures of the launcher icon and of the store from icon.svg, the source of the icon:
//
//   node tools/icon/render.mjs [chrome]
//
// The background and the one-colour icon are vectors in android/app/src/main/res/drawable, written by hand. The foreground has
// a shadow and a glow, which a vector cannot have.

import { execFileSync } from 'node:child_process';
import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const ROOT = new URL('../../android/', import.meta.url);
const DENSITIES = { mdpi: 1, hdpi: 1.5, xhdpi: 2, xxhdpi: 3, xxxhdpi: 4 };
/** The canvas of an adaptive icon in dp, and how much smaller the marks get, so that they fit into its safe zone. */
const CANVAS = 108;
const SCALE = 0.88;

const svg = readFileSync(new URL('icon.svg', import.meta.url), 'utf8');
/** The marks in the safe zone, without the background. The line runs from edge to edge at every scale. */
const foreground = svg
  .replace(/<rect [^>]*fill="url\(#[ab]1\)"[^>]*\/>/g, '')
  .replace(/<rect x="10" y="51.2" width="88" height="5.6" rx="2.8"/, '<rect x="-10" y="51.2" width="128" height="5.6"')
  .replace(/<rect x="18" y="51.5" width="72" height="5" rx="2.5"/, '<rect x="-10" y="51.5" width="128" height="5"')
  .replace('id="l1"  x1="0" y1="0" x2="1" y2="0"', 'id="l1" gradientUnits="userSpaceOnUse" x1="10" y1="0" x2="98" y2="0"')
  .replace('id="f1" filterUnits="userSpaceOnUse" x="0" y="0" width="108"', 'id="f1" filterUnits="userSpaceOnUse" x="-20" y="0" width="148"')
  .replace('</defs>', `</defs><g transform="translate(54 54) scale(${SCALE}) translate(-54 -54)">`)
  .replace('</svg>', '</g></svg>');
/** What a mask shows of the icon. Stores round the corners themselves. */
const store = svg.replace('viewBox="0 0 108 108"', 'viewBox="18 18 72 72"');

const pictures = Object.entries(DENSITIES).map(([density, factor]) => ({
  path: `app/src/main/res/mipmap-${density}/ic_launcher_foreground.webp`,
  svg: foreground,
  size: CANVAS * factor,
  type: 'image/webp',
}));
pictures.push({ path: 'fastlane/metadata/android/en-US/images/icon.png', svg: store, size: 512, type: 'image/png' });

/** Runs in the browser. A WebP of the quality 1 has no losses. */
async function draw(pictures) {
  for (const { svg, size, type } of pictures) {
    const image = new Image();
    image.src = `data:image/svg+xml,${encodeURIComponent(svg.replace('width="1080" height="1080"', `width="${size}" height="${size}"`))}`;
    await image.decode();
    const canvas = Object.assign(document.createElement('canvas'), { width: size, height: size });
    canvas.getContext('2d').drawImage(image, 0, 0);
    document.body.append(Object.assign(document.createElement('p'), { textContent: canvas.toDataURL(type, 1) }));
  }
}

const folder = mkdtempSync(join(tmpdir(), 'icon-'));
const page = join(folder, 'page.html');
writeFileSync(page, `<body><script type="module">await (${draw})(${JSON.stringify(pictures)})</script>`);
const options = ['--headless', '--no-sandbox', '--disable-gpu', `--user-data-dir=${folder}/profile`, '--virtual-time-budget=10000'];
const html = execFileSync(process.argv[2] ?? 'google-chrome', [...options, '--dump-dom', page], { maxBuffer: 1 << 26, stdio: ['ignore', 'pipe', 'ignore'] });
const results = [...html.toString().matchAll(/<p>data:([^;]+);base64,([^<]+)<\/p>/g)];
if (results.length !== pictures.length) throw new Error(`${results.length} of ${pictures.length} pictures`);
results.forEach(([, type, data], index) => {
  if (type !== pictures[index].type) throw new Error(`no ${pictures[index].type}`);
  const path = new URL(pictures[index].path, ROOT);
  mkdirSync(new URL('.', path), { recursive: true });
  writeFileSync(path, Buffer.from(data, 'base64'));
});
rmSync(folder, { recursive: true, force: true });
