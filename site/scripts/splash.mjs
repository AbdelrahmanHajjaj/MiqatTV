// Generate every runtime identity from the approved C2 master.
import assert from 'node:assert/strict';
import { mkdir, readFile } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
import sharp from 'sharp';

const root = new URL('../../', import.meta.url);
const master = await readFile(new URL('shared/design/branding/c2.svg', root), 'utf8');
const mark = master.slice(master.indexOf('<g '), master.indexOf('</g>') + 4);
const gradient = master.slice(master.indexOf('<defs>'), master.indexOf('</defs>') + 7);
// Launchers apply their own masks. Extend the background to the corners.
const icon = master.replace(' rx="225.28"', '');
const transparent = master.replace(/<rect [^>]*\/>/, '');
function wide(content) {
  return '<svg xmlns="http://www.w3.org/2000/svg" width="1920" height="1080">' +
    gradient + '<rect width="1920" height="1080" fill="url(#teal)"/>' + content + '</svg>';
}
const splash = wide('<g transform="translate(704 284) scale(.5)">' + mark + '</g>');
// Outlined lettering keeps the TV launcher label independent of host fonts.
const banner = wide('<g transform="translate(182 220) scale(.625)">' + mark + '</g>' +
  '<g transform="translate(842 404) scale(2.15)" fill="none" stroke="#fff6e5" stroke-width="13" stroke-linejoin="round">' +
  '<path d="M7 114V6L51 86 95 6V114 M130 38V114 M130 5V21"/>' +
  '<circle cx="196" cy="76" r="36"/><path d="M232 38V151"/>' +
  '<circle cx="296" cy="76" r="36"/><path d="M332 38V114 M376 12V89Q376 119 409 109 M354 42H407"/></g>');
for (const [input, output, width, height] of [
  // In-app surfaces show the theme behind C2. Only launcher icons keep the tile.
  [transparent, 'platforms/android-tv/src/main/res/drawable-nodpi/miqat_mark.png', 160, 160],
  [transparent, 'platforms/webos/app/mark.png', 160, 160],
  [transparent, 'site/public/branding/transparent.png', 160, 160],
  [transparent, 'shared/design/assets/qr-mark.png', 1254, 1254],
  [master, 'site/public/branding/mark.png', 256, 256],
  [splash, 'shared/design/artwork/splash.png', 1920, 1080],
  [icon, 'shared/design/artwork/icon.png', 512, 512],
  [icon, 'companion/ios/Sources/Assets.xcassets/AppIcon.appiconset/Miqat.png', 1024, 1024],
  [icon, 'platforms/webos/app/icon.png', 80, 80],
  [icon, 'platforms/webos/app/icon-large.png', 130, 130],
  [icon, 'platforms/android-tv/src/main/res/drawable-nodpi/miqat_icon.png', 512, 512],
  [splash, 'platforms/android-tv/src/main/res/drawable-nodpi/miqat_splash.png', 1280, 720],
  [banner, 'platforms/android-tv/src/main/res/drawable-xhdpi/miqat_banner.png', 320, 180],
  [icon, 'site/public/branding/icon.png', 130, 130],
  [splash, 'site/public/branding/splash.png', 1920, 1080],
]) {
  const destination = new URL(output, root);
  await mkdir(new URL('./', destination), {recursive: true});
  const raster = sharp(Buffer.from(input)).resize(width, height);
  const alpha = input === transparent || input === master;
  if (!alpha) raster.removeAlpha();
  const info = await raster.png({compressionLevel: 9}).toFile(fileURLToPath(destination));
  assert.equal(info.width, width);
  assert.equal(info.height, height);
  assert.equal(info.channels, alpha ? 4 : 3);
}
console.log('Generated C2 icons, pairing artwork, splash screens and TV banner.');
