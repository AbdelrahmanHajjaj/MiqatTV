// Compile light and shadow masks once. Targets composite them over lapis-900
// without decoding pixels in JavaScript or storing one image per theme.
import sharp from 'sharp';
import {fileURLToPath} from 'node:url';

const design = new URL('../../shared/design/', import.meta.url);
for (const [source, output] of [
  ['assets/backgrounds/miqat_signature.jpg', 'assets/signature-relief.png'],
  ['phone/portrait/miqat_signature.png', 'phone/portrait/signature-relief.png'],
]) {
  const {data, info} = await sharp(fileURLToPath(new URL(source, design))).ensureAlpha()
    .raw().toBuffer({resolveWithObject: true});
  for (let i = 0; i < data.length; i += 4) {
    const r = data[i], g = data[i + 1], b = data[i + 2];
    // The teal ceramic's green channel carries the relief. Keep warm metal
    // inlays in colour and feather their edges into the neutral shading.
    const metal = Math.min(1, Math.max(0, (r - b + 6) / 18)) * Math.min(1, g / 48);
    const light = g > 44 ? 255 : 0;
    const shade = g > 44 ? (g - 44) / 211 : (44 - g) / 44;
    const alpha = metal + (1 - metal) * shade;
    for (let c = i; c < i + 3; c++) {
      data[c] = alpha ? Math.round((metal * data[c] + (1 - metal) * shade * light) / alpha) : 0;
    }
    data[i + 3] = Math.round(255 * alpha);
  }
  await sharp(data, {raw: info}).png({palette: true, colours: 256, dither: 0, effort: 8})
    .toFile(fileURLToPath(new URL(output, design)));
}
