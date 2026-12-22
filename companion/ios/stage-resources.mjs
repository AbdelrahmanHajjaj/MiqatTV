import { copyFileSync, cpSync, mkdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { createHash } from 'node:crypto';
import { execFileSync } from 'node:child_process';
import { generate, generatePhone, shortTone } from '../generate.mjs';
import { validateCredits } from '../../tools/catalogs.mjs';
import { indexedPhoneStrings, uiBounds, uiChoices } from '../../tools/ui-contract.mjs';
import { signature, signatureRidges } from '../../shared/design/background-art.mjs';

const here = fileURLToPath(new URL('.', import.meta.url));
const root = resolve(here, '../..');
const destination = process.argv[2];
if (!destination) throw new Error('Missing iOS resource destination');

const { backgroundArt, voices, contract, themeOrder, themeGlassOpacity, lightColors } = generatePhone('ios');
const { daylight, recipes, recipeAliases, groundRoles, ...art } = backgroundArt;
const widgetOnly = process.argv[3] === '--widget';
const stagedRecipes = widgetOnly ? Object.fromEntries(Object.entries(recipes)
  .map(([theme, scenes]) => [theme, {daylight: scenes.daylight}])) : recipes;
mkdirSync(destination, {recursive: true});
writeFileSync(join(destination, 'phone-background-recipes.json'), JSON.stringify({daylight, recipeAliases, groundRoles, recipes: stagedRecipes}));
if (widgetOnly) {
  mkdirSync(join(destination, 'masks'), {recursive: true});
  const masks = new Set(Object.values(stagedRecipes).flatMap(scenes => scenes.daylight.map(layer => layer.mask)));
  for (const mask of masks) {
    copyFileSync(join(root, 'shared/design/phone/masks', mask + '.png'), join(destination, 'masks', mask + '.png'));
  }
  process.exit(0);
}

const definitions = JSON.parse(readFileSync(join(root, 'shared/data/ui-contract.json'), 'utf8'));

mkdirSync(join(destination, 'Notices'), { recursive: true });
for (const name of [
  'cities', 'methods', 'sacred-text', 'feedback',
  'hijri-events', 'stations', 'voices', 'tv-platforms',
]) {
  copyFileSync(join(root, 'shared/data', name + '.json'), join(destination, name + '.json'));
}
const strings = JSON.parse(readFileSync(join(root, 'shared/data/strings.json'), 'utf8'));
writeFileSync(join(destination, 'strings.json'), JSON.stringify(indexedPhoneStrings(strings, contract.controls), null, 2) + '\n');
copyFileSync(join(root, 'companion/strings.json'), join(destination, 'phone-strings.json'));
copyFileSync(join(root, 'companion/android-shared/src/main/assets/changelog.json'), join(destination, 'changelog.json'));
const credits = JSON.parse(readFileSync(join(root, 'shared/data/credits.json'), 'utf8'));
writeFileSync(join(destination, 'credits.json'), validateCredits(credits));
copyFileSync(join(root, 'tools/setup-steps.txt'), join(destination, 'android-setup-steps.txt'));
copyFileSync(join(root, 'tools/clean-catalog.tsv'), join(destination, 'android-clean-catalog.tsv'));
const { themes, profiles, sections, themeKeys, themeSurfaces, demoSystemLanguage } = generate();
const storage = contract.storage.map(({id, default: value, choices}) =>
  ({id, default: value, choices: Array.isArray(choices) ? choices : undefined}));
const rows = [...contract.controls, ...contract.actions.filter(row => row.kind && row.kind !== 'action'),
  ...contract.perPrayer].map(row => {
  const {id, suffix, label, default: value, choices, kind, minimum, maximum, step} = row;
  const bounds = kind === 'number' ? uiBounds(row) ?? [minimum, maximum, step] : undefined;
  return [id ?? suffix, {label, kind, default: value, choices: Array.isArray(choices) ? choices : undefined, bounds}];
});
writeFileSync(join(destination, 'phone-ui-contract.json'), JSON.stringify({defaultCity: contract.defaultCity,
  defaultFajrVoice: contract.defaultFajrVoice, storage, rows: Object.fromEntries(rows),
  choiceLabels: Object.fromEntries(contract.controls.filter(c => c.choiceLabels).map(c => [c.id, c.choiceLabels]))}));
writeFileSync(join(destination, 'phone-appearance.json'), JSON.stringify({
  themes, lightColors, backgroundArt: art, themeOrder, themeKeys, themeSurfaces, themeGlassOpacity,
  themeBackgrounds: uiChoices(definitions.find(control => control.id === 'appearance.background')),
}));
writeFileSync(join(destination, 'tv-profiles.json'), JSON.stringify({ profiles, sections, themeKeys, themeSurfaces, demoSystemLanguage }));
copyFileSync(join(root, 'companion/protocol/lan.json'), join(destination, 'lan.json'));
copyFileSync(join(root, 'shared/design/mihrab.json'), join(destination, 'mihrab.json'));
writeFileSync(join(destination, 'skyline.json'), JSON.stringify({...signature, ridges: signatureRidges()}));
copyFileSync(join(root, 'companion/qr.js'), join(destination, 'PairingQr.js'));
for (const id of backgroundArt.scenes) {
  copyFileSync(join(root, 'shared/design/assets/backgrounds', id + '.jpg'), join(destination, id + '.jpg'));
}
cpSync(join(root, 'shared/design/phone/masks'), join(destination, 'masks'), {recursive: true});
for (const id of backgroundArt.patterns) {
  copyFileSync(join(root, 'shared/design/mihrab/patterns', id + '.png'), join(destination, 'masks', id + '.png'));
}
copyFileSync(join(root, 'shared/design/phone/portrait/miqat_signature.png'), join(destination, 'miqat_signature.png'));
copyFileSync(join(root, 'shared/design/assets/signature-relief.png'), join(destination, 'signature-relief.png'));
copyFileSync(join(root, 'shared/design/phone/portrait/signature-relief.png'), join(destination, 'signature-portrait-relief.png'));
writeFileSync(join(destination, 'miqat_short_tone.wav'), shortTone());
mkdirSync(join(destination, 'Adhan'), { recursive: true });
const checksums = new Map(readFileSync(join(root, 'shared/media/SHA256SUMS'), 'utf8').trim().split(/\r?\n/)
  .map(line => line.trim().split(/\s+/).reverse()));
function approvedAudio(path) {
  const bytes = readFileSync(join(root, path));
  if (createHash('sha256').update(bytes).digest('hex') !== checksums.get(path)) {
    throw new Error('Unapproved audio: ' + path);
  }
  return bytes;
}
for (const { id } of voices) {
  writeFileSync(join(destination, 'Adhan', id + '.mp3'), approvedAudio('shared/media/adhan/' + id + '.mp3'));
}
const announcements = [...checksums.keys()].filter(path => path.startsWith('shared/media/announce/'));
if (announcements.length !== 12) throw new Error('Incomplete spoken notice recordings');
for (const path of announcements) {
  approvedAudio(path);
  if (process.platform !== 'darwin') continue;
  const target = join(destination, path.split('/').at(-1).replace(/\.mp3$/, '.wav'));
  rmSync(target, { force: true });
  execFileSync('/usr/bin/afconvert', ['-f', 'WAVE', '-d', 'LEI16', join(root, path), target]);
  const wav = readFileSync(target);
  let bytesPerSecond = 0;
  let audioBytes = 0;
  for (let offset = 12; offset + 8 <= wav.length;) {
    const type = wav.toString('ascii', offset, offset + 4);
    const size = wav.readUInt32LE(offset + 4);
    if (offset + 8 + size > wav.length) break;
    if (type === 'fmt ' && size >= 16 && wav.readUInt16LE(offset + 8) === 1)
      bytesPerSecond = wav.readUInt32LE(offset + 16);
    if (type === 'data') audioBytes = size;
    offset += 8 + size + (size % 2);
  }
  if (!bytesPerSecond || !audioBytes || audioBytes >= 30 * bytesPerSecond)
    throw new Error('Spoken notice requires PCM audio under 30 seconds: ' + path);
}
copyFileSync(join(root, 'LICENSE'), join(destination, 'Notices/Miqat.txt'));
copyFileSync(join(root, 'docs/CLEANYOURTV-LICENSE.txt'), join(destination, 'Notices/CleanYourTV-MIT.txt'));
cpSync(join(root, 'shared/core/assets/licenses/kotlin'), join(destination, 'Notices/Kotlin'), { recursive: true });
copyFileSync(join(here, 'node_modules/adhan/LICENSE'), join(destination, 'Notices/Adhan.txt'));
copyFileSync(join(here, 'node_modules/adhan/lib/bundles/adhan.umd.js'), join(destination, 'adhan.js'));
copyFileSync(join(here, 'Astronomy.js'), join(destination, 'Astronomy.js'));
