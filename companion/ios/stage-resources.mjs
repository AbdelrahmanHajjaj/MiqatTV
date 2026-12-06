import { copyFileSync, cpSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { createHash } from 'node:crypto';
import { generate, generatePhone, shortTone } from '../generate.mjs';
import { uiChoices } from '../../tools/ui-contract.mjs';
import { renderIOSSharedUi } from '../../tools/ui-enforcement-ios.mjs';
import { readIOSSwiftSources, validateIOSRenderedUi } from '../../tools/validate-ios-rendered-ui.mjs';

const here = fileURLToPath(new URL('.', import.meta.url));
const root = resolve(here, '../..');
const destination = process.argv[2];
if (!destination) throw new Error('Missing iOS resource destination');

const { backgroundArt, voices, contract, themeGlassOpacity } = generatePhone('ios');
const { daylight, recipes, ...art } = backgroundArt;
const widgetOnly = process.argv[3] === '--widget';
const stagedRecipes = widgetOnly ? Object.fromEntries(Object.entries(recipes)
  .map(([theme, scenes]) => [theme, {daylight: scenes.daylight}])) : recipes;
mkdirSync(destination, {recursive: true});
writeFileSync(join(destination, 'phone-background-recipes.json'), JSON.stringify({daylight, recipes: stagedRecipes}));
if (widgetOnly) {
  mkdirSync(join(destination, 'masks'), {recursive: true});
  const masks = new Set(Object.values(stagedRecipes).flatMap(scenes => scenes.daylight.map(layer => layer.mask)));
  for (const mask of masks) {
    copyFileSync(join(root, 'shared/design/phone/masks', mask + '.png'), join(destination, 'masks', mask + '.png'));
  }
  process.exit(0);
}

const generatedContract = readFileSync(join(here, 'Sources/SharedPhoneUiContract.swift'), 'utf8').replaceAll('\r\n', '\n');
const definitions = JSON.parse(readFileSync(join(root, 'shared/data/ui-contract.json'), 'utf8'));
const phoneProfile = JSON.parse(readFileSync(join(root, 'shared/data/phone-ui-contract.json'), 'utf8'));
if (generatedContract !== renderIOSSharedUi(definitions, phoneProfile)) {
  throw new Error('iPhone shared UI bindings are stale. Run node tools/catalogs.mjs.');
}
validateIOSRenderedUi(definitions, phoneProfile, readIOSSwiftSources(join(here, 'Sources')));

mkdirSync(join(destination, 'Notices'), { recursive: true });
for (const name of [
  'cities', 'methods', 'strings', 'sacred-text', 'feedback',
  'hijri-events', 'stations', 'voices', 'tv-platforms',
]) {
  copyFileSync(join(root, 'shared/data', name + '.json'), join(destination, name + '.json'));
}
copyFileSync(join(root, 'companion/strings.json'), join(destination, 'phone-strings.json'));
for (const name of ['changelog', 'credits']) {
  copyFileSync(join(root, 'companion/android-shared/src/main/assets', name + '.json'), join(destination, name + '.json'));
}
copyFileSync(join(root, 'tools/setup-steps.txt'), join(destination, 'android-setup-steps.txt'));
copyFileSync(join(root, 'tools/clean-catalog.tsv'), join(destination, 'android-clean-catalog.tsv'));
const { themes, profiles, sections, themeKeys, themeSurfaces, demoSystemLanguage } = generate();
writeFileSync(join(destination, 'phone-ui-contract.json'), JSON.stringify(contract));
const options = id => contract.controls.find(control => control.id === id).choices;
writeFileSync(join(destination, 'phone-appearance.json'), JSON.stringify({
  themes, backgroundArt: art, themeOrder: options('appearance.preset'), themeKeys, themeSurfaces, themeGlassOpacity,
  themeBackgrounds: uiChoices(definitions.find(control => control.id === 'appearance.background')),
}));
writeFileSync(join(destination, 'tv-profiles.json'), JSON.stringify({ profiles, sections, themeKeys, themeSurfaces, demoSystemLanguage }));
copyFileSync(join(root, 'companion/protocol/lan.json'), join(destination, 'lan.json'));
copyFileSync(join(root, 'shared/design/mihrab.json'), join(destination, 'mihrab.json'));
copyFileSync(join(root, 'companion/qr.js'), join(destination, 'PairingQr.js'));
for (const id of backgroundArt.scenes) {
  copyFileSync(join(root, 'shared/design/assets/backgrounds', id + '.jpg'), join(destination, id + '.jpg'));
}
cpSync(join(root, 'shared/design/phone/masks'), join(destination, 'masks'), {recursive: true});
for (const id of backgroundArt.patterns) {
  copyFileSync(join(root, 'platforms/android-tv/src/main/res/drawable-nodpi', 'bg_' + id + '.png'), join(destination, 'masks', id + '.png'));
}
copyFileSync(join(root, 'shared/design/phone/portrait/miqat_signature.png'), join(destination, 'miqat_signature.png'));
writeFileSync(join(destination, 'miqat_short_tone.wav'), shortTone());
mkdirSync(join(destination, 'Adhan'), { recursive: true });
const checksums = new Map(readFileSync(join(root, 'shared/media/SHA256SUMS'), 'utf8').trim().split(/\r?\n/)
  .map(line => line.trim().split(/\s+/).reverse()));
for (const { id } of voices) {
  const path = 'shared/media/adhan/' + id + '.mp3';
  const bytes = readFileSync(join(root, path));
  if (createHash('sha256').update(bytes).digest('hex') !== checksums.get(path)) {
    throw new Error('Unapproved Adhan audio: ' + path);
  }
  writeFileSync(join(destination, 'Adhan', id + '.mp3'), bytes);
}
copyFileSync(join(root, 'LICENSE'), join(destination, 'Notices/Miqat.txt'));
copyFileSync(join(root, 'docs/CLEANYOURTV-LICENSE.txt'), join(destination, 'Notices/CleanYourTV-MIT.txt'));
cpSync(join(root, 'shared/core/assets/licenses/kotlin'), join(destination, 'Notices/Kotlin'), { recursive: true });
copyFileSync(join(here, 'node_modules/adhan/LICENSE'), join(destination, 'Notices/Adhan.txt'));
copyFileSync(join(here, 'node_modules/adhan/lib/bundles/adhan.umd.js'), join(destination, 'adhan.js'));
copyFileSync(join(here, 'Astronomy.js'), join(destination, 'Astronomy.js'));
