// Pre-render theme-tinted masks; Android never parses the full ornament paths.
import { readFile, mkdir, writeFile } from 'node:fs/promises';
import sharp from 'sharp';
import { latticeSvg, phoneMaskSvg } from '../../shared/design/background-art.mjs';
import { validateAppearance } from '../../tools/design.mjs';
const tokens = JSON.parse(await readFile(new URL('../../shared/design/mihrab/tokens.json', import.meta.url), 'utf8'));
const appearance = JSON.parse(await readFile(new URL('../../shared/design/appearance.json', import.meta.url), 'utf8'));
validateAppearance(appearance);
const width = parseFloat(tokens.background['max-width'].$value);
const height = parseFloat(tokens.background['max-height'].$value);

const check = process.argv.includes('--check');
async function mask(svg, destinations, density = 72) {
  const png = await sharp(svg, {density}).resize(width, height).png({compressionLevel: 9, palette: true}).toBuffer();
  if (!check) {
    for (const destination of destinations) await writeFile(destination, png);
    return;
  }
  const alpha = input => sharp(input).ensureAlpha().extractChannel(3).raw().toBuffer({resolveWithObject: true});
  const expected = await alpha(png);
  for (const destination of destinations) {
    const actual = await alpha(await readFile(destination));
    if (actual.info.width !== expected.info.width || actual.info.height !== expected.info.height ||
        !actual.data.equals(expected.data)) throw new Error('Stale background mask: ' + destination.pathname);
  }
}

const source = new URL('../../shared/design/mihrab/patterns/', import.meta.url);
const output = new URL('../../platforms/android-tv/src/main/res/drawable-nodpi/', import.meta.url);
if (!check) await mkdir(output, { recursive: true });
for (const id of appearance.patterns.slice().sort()) {
  const svg = await readFile(new URL(id + '.svg', source));
  await mask(svg, [new URL(id + '.png', source), new URL('bg_' + id + '.png', output)],
    72 * width / parseFloat(tokens.background['preview-width'].$value));
}

const phone = new URL('../../shared/design/phone/masks/', import.meta.url);
if (!check) await mkdir(phone, { recursive: true });
const tile = JSON.parse(await readFile(new URL('../../shared/design/background-tile.json', import.meta.url)));
const lattice = latticeSvg({...tile, size: parseFloat(tokens.background['tile-size'].$value),
  stroke: parseFloat(tokens.background['tile-stroke'].$value), opacity: 1}, {'lapis-900': 'none', 'gold-400': 'white'});
for (const id of ['base', 'lattice', 'mountains', 'dunes', 'panorama', 'stars', 'glow', 'halo']) {
  const svg = id === 'lattice' ? lattice : phoneMaskSvg(id);
  await mask(Buffer.from(svg), [new URL(id + '.png', phone)]);
}
