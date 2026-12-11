import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { mkdtempSync, mkdirSync, readFileSync, realpathSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { validateCatalog, validateCredits, validateMethods, validateStations, validateVoices, validateThemes } from './catalogs.mjs';
import { androidPhoneChoiceMigrationsPath, androidPhoneSavedChoiceHistoryPath,
  checkAndroidPhoneSavedChoiceHistory } from './android-phone-saved-choice-history.mjs';
import { projectAndroidPhoneChoiceMigrations } from './android-phone-choice-migrations.mjs';
import { renderText, validateStrings, renderLiterals, validateFormatText, validateSacredText } from './strings.mjs';
import { validateIcons, validatePrayerIcons, validateAppearance } from './design.mjs';
import './ui-contract.test.mjs';
import './changelog.test.mjs';

const cities = JSON.parse(readFileSync(new URL('../shared/data/cities.json', import.meta.url)));
const regions = JSON.parse(readFileSync(new URL('../shared/data/regions.json', import.meta.url)));
const methods = JSON.parse(readFileSync(new URL('../shared/data/methods.json', import.meta.url)));
validateMethods(methods);
for (const change of [
  method => { method.id = '../METHOD'; },
  method => { method.ar = ''; },
  method => { delete method.aladhanId; },
  method => { method.aladhanId = 99; },
  method => { method.aladhanId = 1.5; },
  method => { method.aladhanId = methods[0].aladhanId; },
  method => { method.preset = null; },
  method => { method.preset = {fajr: NaN, isha: 12, interval: 0}; },
  method => { method.preset = {fajr: 12, isha: 0, interval: 0}; },
  method => { method.preset = {fajr: 12, isha: 12, interval: -1}; },
  method => { method.methodAdjustments = [0, 1]; },
  method => { method.preset = {fajr: 12, isha: 12, interval: 0}; method.methodAdjustments = [0, 0, 0, 0, 0, 0.5]; },
]) {
  const modified = structuredClone(methods);
  change(modified[1]);
  assert.throws(() => validateMethods(modified), /Invalid method/);
}
assert.throws(() => validateMethods([...methods, methods[1]]), /Invalid method/);
assert.throws(() => validateMethods(methods.slice(1)), /fallback/);
validateCatalog(cities, regions);
const java = readFileSync(new URL('../platforms/android-tv/src/main/java/tv/miqat/home/CityCatalog.java', import.meta.url), 'utf8');
const quoted = String.raw`("(?:[^"\\]|\\.)*")`;
const cityRows = new RegExp(String.raw`new Prefs\.City\(${Array(5).fill(quoted).join(', ')}, ([-\d.eE+]+), ([-\d.eE+]+), PrayerMethod\.([A-Z_]+), Madhab\.(HANAFI|SHAFI)\)`, 'g');
const roundTrip = [...java.matchAll(cityRows)].map(m => ({
  id: JSON.parse(m[1]), ar: JSON.parse(m[2]), en: JSON.parse(m[3]),
  countryAr: JSON.parse(m[4]), countryEn: JSON.parse(m[5]),
  lat: +m[6], lng: +m[7], method: m[8], hanafi: m[9] === 'HANAFI',
}));
assert.deepEqual(roundTrip, cities, 'Java catalog must preserve every field and city order');
const regionRows = java.split('static final String[][] REGIONS = {')[1];
assert.deepEqual([...regionRows.matchAll(/^\s*\{(.*)\},$/gm)].map(m => JSON.parse('[' + m[1] + ']')), regions);
for (const change of [
  city => { city.id = '../cairo'; },
  city => { city.lat = 91; },
  city => { city.lng = -181; },
  city => { city.lat = NaN; },
  city => { city.method = 'UNKNOWN'; },
  city => { city.hanafi = 'false'; },
  city => { city.ar = ''; },
  city => { city.countryEn = 'Missing'; },
]) {
  const modified = structuredClone(cities);
  change(modified[1]);
  assert.throws(() => validateCatalog(modified, regions), /Invalid city/);
}
assert.throws(() => validateCatalog([...cities, cities[1]], regions), /Invalid city/);
assert.throws(() => validateCatalog(cities.slice(1), regions), /fallback/);
assert.throws(() => validateCatalog(cities, [...regions, [regions[0][0]]]), /duplicate/);
assert.throws(() => validateCatalog(cities, [...regions, []]), /Empty region/);

const stations = JSON.parse(readFileSync(new URL('../shared/data/stations.json', import.meta.url)));
validateStations(stations);
const credits = JSON.parse(readFileSync(new URL('../shared/data/credits.json', import.meta.url), 'utf8'));
validateCredits(credits);
assert.throws(() => validateCredits({sections: []}), /Credits need/);
assert.throws(() => validateCredits({sections: [{...credits.sections[0], items: [{en: 'Only English'}]}]}), /Credits need/);
assert.throws(() => validateCredits({sections: [{...credits.sections[0], title: {ar: 'x', en: 'a\nb'}}]}), /Credits need/);
for (const change of [
  station => { station.id = '../radio'; },
  station => { station.ar = ''; },
  station => { station.whereEn = ''; },
  station => { station.en = 'bad\nlabel'; },
  station => { station.reciter = 'false'; },
  station => { station.url = 'not a URL'; },
  station => { station.url = 'file:///radio.mp3'; },
  station => { station.url = 'https://user:secret@example.com/radio'; },
  station => { station.url = 'https://example.com/bad path'; },
]) {
  const modified = structuredClone(stations);
  change(modified[1]);
  assert.throws(() => validateStations(modified), /Invalid station/);
}
assert.throws(() => validateStations([...stations, stations[1]]), /Invalid station/);
assert.throws(() => validateStations(stations.slice(1)), /fallback/);
const radio = readFileSync(new URL('../platforms/android-tv/src/main/java/tv/miqat/home/RadioCatalog.java', import.meta.url), 'utf8');
const stationRows = new RegExp(String.raw`new Radio\.Station\(${Array(6).fill(quoted).join(', ')}, (true|false)\)`, 'g');
assert.deepEqual([...radio.matchAll(stationRows)].map(m => ({
  id: JSON.parse(m[1]), ar: JSON.parse(m[2]), en: JSON.parse(m[3]),
  whereAr: JSON.parse(m[4]), whereEn: JSON.parse(m[5]), url: JSON.parse(m[6]), reciter: m[7] === 'true',
})), stations, 'Java radio catalog must preserve all station/reciter fields and order');
const voices = JSON.parse(readFileSync(new URL('../shared/data/voices.json', import.meta.url)));
validateVoices(voices);
for (const change of [
  voice => { voice.id = '../voice'; },
  voice => { voice.ar = ''; },
  voice => { voice.en = 'bad\tlabel'; },
  voice => { voice.sourceFile = '../clip.mp3'; },
  voice => { voice.sourceFile = 'clip\t.mp3'; },
  voice => { voice.sourceFile = 'clip.wav'; },
]) {
  const modified = structuredClone(voices);
  change(modified[1]);
  assert.throws(() => validateVoices(modified), /Invalid voice/);
}
assert.throws(() => validateVoices([...voices, voices[1]]), /Invalid voice/);
assert.throws(() => validateVoices(voices.slice(1)), /defaults/);
assert.throws(() => validateVoices(voices.filter(voice => voice.id !== 'chebae_fajr')), /defaults/);
const voiceJava = readFileSync(new URL('../platforms/android-tv/src/main/java/tv/miqat/home/VoiceCatalog.java', import.meta.url), 'utf8');
const voiceRows = new RegExp(String.raw`\{${Array(3).fill(quoted).join(', ')}\},`, 'g');
assert.deepEqual([...voiceJava.matchAll(voiceRows)].map(m => ({id: JSON.parse(m[1]), ar: JSON.parse(m[2]), en: JSON.parse(m[3])})),
  voices.map(({id, ar, en}) => ({id, ar, en})), 'Java voice catalog must preserve all labels and order');
const downloads = readFileSync(new URL('./adhan-sources.tsv', import.meta.url), 'utf8').trimEnd().split('\n').slice(1);
assert.deepEqual(downloads.map(row => row.split('\t')), voices.map(voice => [voice.id, voice.sourceFile]));
console.log('PASS: canonical catalog validation and complete Java city/region/radio/voice fidelity');

const strings = JSON.parse(readFileSync(new URL('../shared/data/strings.json', import.meta.url)));
validateStrings(strings);
for (const invalid of [null, [], {}, {bad: null}, {bad: {ar: '', en: 'English'}},
  {bad: {ar: 'Arabic', en: 2}}, {bad: {ar: 'Arabic', en: 'English', d: 1}},
  {bad: {ar: 'Arabic', en: 'English', unknown: true}}, {bad: {ar: ['Arabic'], en: []}},
  {bad: {ar: ['Arabic'], en: 'English'}}, {bad: {ar: ['Arabic'], en: ['English'], d: true}},
  {bad: {ar: 'Bad\0text', en: 'English'}}, {bad: {ar: '{name}', en: 'English'}},
  {bad: {ar: '{bad-name}', en: '{bad-name}'}}, {bad: {ar: ['{name}'], en: ['{name}']}},
]) assert.throws(() => validateStrings(invalid));
const example = {greet: {ar: 'أهلًا {name}', en: 'Hello {name}', d: true}};
const marker = '    String greet(String name) { {{STRINGS:greet}} }';
assert.match(renderText(example, marker), /d\("Hello " \+ name\)/);
assert.throws(() => renderText(example, marker.replace('String name', 'String other')), /Undeclared/);
assert.throws(() => renderText(example, ''), /differ/);
assert.throws(() => renderText(example, marker + '\n' + marker), /duplicate/);
assert.throws(() => renderText(example, marker.replace('greet}}', 'missing}}')), /Missing/);
assert.throws(() => renderText(example, marker + '{{STRINGS:bad-key}}'), /differ/);
console.log('PASS: bilingual text values, list sizes, parameters, digit flags and adapter markers');

const format = JSON.parse(readFileSync(new URL('../shared/data/format-text.json', import.meta.url)));
validateFormatText(format);
for (const invalid of [null, {}, {ar: {}, en: {}}, {ar: {key: ''}, en: {key: 'Text'}},
  {ar: {key: []}, en: {key: 'Text'}}, {ar: {key: [null]}, en: {key: 'Text'}},
  {ar: {key: 4}, en: {key: 'Text'}}, {ar: {'bad-key': 'Text'}, en: {key: 'Text'}},
  {ar: {key: 'bad\0text'}, en: {key: 'Text'}},
]) assert.throws(() => validateFormatText(invalid));
const literal = {ar: {key: 'نص'}, en: {key: ['A', 'B']}};
assert.equal(renderLiterals(literal, '{{TEXT:ar:key}} + {{TEXT:en:key}}'), '"نص" + new String[] {"A", "B"}');
assert.throws(() => renderLiterals(literal, '{{TEXT:ar:missing}}'), /Missing/);
assert.throws(() => renderLiterals(literal, '{{TEXT:ar:key}}'), /differ/);
assert.throws(() => renderLiterals(literal, '{{TEXT:ar:key}} {{TEXT:en:key}} {{TEXT:bad:key}}'), /differ/);
console.log('PASS: locale-specific formatter literals and complete native marker coverage');

const sacred = JSON.parse(readFileSync(new URL('../shared/data/sacred-text.json', import.meta.url)));
validateSacredText(sacred);
for (const change of [
  text => { text.prayerVerse.pop(); },
  text => { text.prayerVerse[0] = ''; },
  text => { text.prayerVerse[0] += '\n'; },
  text => { text.adhanCall = '<b>Text</b>'; },
  text => { text.adhanCall = null; },
  text => { text.extra = 'Text'; },
]) {
  const modified = structuredClone(sacred); change(modified);
  assert.throws(() => validateSacredText(modified), /Invalid sacred/);
}
const hashes = JSON.parse(readFileSync(new URL('../tests/fixtures/sacred-text-hashes.json', import.meta.url)));
const sacredJava = readFileSync(new URL('../platforms/android-tv/src/main/java/tv/miqat/home/SacredText.java', import.meta.url), 'utf8');
for (const [key, field, text] of [
  ['prayerVerse', 'PRAYER_VERSE', sacred.prayerVerse.join('\n')], ['adhanCall', 'ADHAN_CALL', sacred.adhanCall],
]) {
  assert.equal(createHash('sha256').update(text).digest('hex'), hashes[key], 'Sacred text must match exact pre-extraction code points');
  const declaration = new RegExp('static final String ' + field + ' = ' + quoted + ';').exec(sacredJava);
  assert.equal(JSON.parse(declaration[1]), text, 'Native sacred constant must preserve exact text and breaks');
}
console.log('PASS: exact sacred text baseline, three verse lines and generated native constants');

const themes = JSON.parse(readFileSync(new URL('../shared/design/themes.json', import.meta.url)));
validateThemes(themes);
for (const invalid of [null, [], ['custom', 'mihrab'], ['mihrab', 'custom', 'other'], ['mihrab', '../theme', 'custom'],
  ['mihrab', 3, 'custom'], ['mihrab', 'mihrab', 'custom'], ['mihrab', 'custom', 'custom'],
]) assert.throws(() => validateThemes(invalid));
const themeJava = readFileSync(new URL('../platforms/android-tv/src/main/java/tv/miqat/home/ThemeCatalog.java', import.meta.url), 'utf8');
assert.deepEqual(JSON.parse('[' + /PRESETS = \{([^}]+)\}/.exec(themeJava)[1] + ']'), themes);
console.log('PASS: ordered theme IDs, default/custom slots and generated native registry');

const icons = JSON.parse(readFileSync(new URL('../shared/design/icons.json', import.meta.url)));
validateIcons(icons);
for (const geometry of [
  '<script/>', '<image href="https://example.com/icon.svg"/>', '<path d="M0 0" onclick="alert(1)"/>',
  '<path d="M0 0" fill="url(https://example.com)"/>', '<path d="M0 0" style="fill:red"/>',
  '<circle r="NaN"/>', '<path d="M0 0" d="M1 1"/>', '<path/>', '<path d="M0 0"/><text/>',
]) assert.throws(() => validateIcons({bad: geometry}));
for (const invalid of [null, {}, [], {'bad-id': '<path d="M0 0"/>'}, {bad: 1}]) assert.throws(() => validateIcons(invalid));
const prayerIcons = JSON.parse(readFileSync(new URL('../shared/design/prayer-icons.json', import.meta.url)));
validatePrayerIcons(prayerIcons);
for (const change of [
  data => { data.size = 0; }, data => { data.size = NaN; }, data => { data.strokeWidth = '1.7'; },
  data => { data.strokeWidth = 0; }, data => { data.strokeWidth = data.size + 1; },
  data => { data.prayers.reverse(); }, data => { data.prayers[0].id = '../fajr'; },
  data => { data.prayers[0].path = '"/><script/>'; }, data => { data.prayers[0].path = ''; },
  data => { data.prayers.pop(); }, data => { data.extra = true; },
]) {
  const modified = structuredClone(prayerIcons); change(modified);
  assert.throws(() => validatePrayerIcons(modified));
}
console.log('PASS: local SVG geometry allowlist and ordered prayer vector dimensions/paths');

const appearance = JSON.parse(readFileSync(new URL('../shared/design/appearance.json', import.meta.url)));
validateAppearance(appearance);
const savedPaletteFields = {
  colors: ['lapis-950', 'lapis-900', 'lapis-800', 'lapis-700', 'gold-400', 'gold-200', 'plaster-100', 'mist-400'],
  surfaces: ['classic', 'glass', 'cinema', 'outline', 'blocks', 'soft', 'frame'],
};
for (const [group, saved] of Object.entries(savedPaletteFields)) {
  for (const id of saved) assert.ok(appearance[group].includes(id), 'Cannot load saved custom palette ' + group + ': ' + id);
}
for (const change of [
  data => { data.defaultBackground = '../escape'; }, data => { data.extra = []; }, data => { data.colors.pop(); }, data => { data.patterns = []; },
  data => { data.patterns[0] = '../pattern'; }, data => { data.patterns[0] = 'bad-pattern'; }, data => { data.patterns.push(data.patterns[0]); },
  data => { data.patterns.push(data.proceduralBackgrounds[0]); }, data => { data.surfaces[0] = 'unknown'; },
  data => { data.scenes[0] = "../escape"; }, data => { data.scenes.push(data.patterns[0]); },
  data => { data.proceduralBackgrounds.reverse(); }, data => { data.colors[0] = 1; },
]) {
  const modified = structuredClone(appearance); change(modified);
  assert.throws(() => validateAppearance(modified));
}
for (const [name, expected] of Object.entries({BACKGROUNDS: [...appearance.proceduralBackgrounds, ...appearance.patterns, ...appearance.scenes], SURFACES: appearance.surfaces, COLORS: appearance.colors})) {
  assert.deepEqual(JSON.parse('[' + new RegExp(name + ' = \\{([^}]+)\\}').exec(themeJava)[1] + ']'), expected);
}
console.log('PASS: appearance defaults, unique background groups, color slots and generated native ID lists');

for (const base of ['shared/design/assets', 'installer/src/main/assets']) {
  for (const [name, source] of [['Miqat-MIT.txt', 'LICENSE'], ['CleanYourTV-MIT.txt', 'docs/CLEANYOURTV-LICENSE.txt']]) {
    assert.deepEqual(readFileSync(new URL('../' + base + '/licenses/' + name, import.meta.url)), readFileSync(new URL('../' + source, import.meta.url)));
  }
}
console.log('PASS: complete project and CleanYourTV MIT notices match their canonical source bytes');

const historyScratch = realpathSync(tmpdir());
const historyFixture = mkdtempSync(join(historyScratch, 'miqat-choice-history-'));
try {
  const historyFile = join(historyFixture, androidPhoneSavedChoiceHistoryPath);
  const migrationsFile = join(historyFixture, androidPhoneChoiceMigrationsPath);
  const profileFile = join(historyFixture, 'shared/data/phone-ui-contract.json');
  const eventFile = join(historyFixture, 'event.json');
  const git = (...args) => execFileSync('git', ['-c', 'user.name=Fixture', '-c', 'user.email=fixture@example.invalid', ...args],
    {cwd: historyFixture, encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'], windowsHide: true}).trim();
  const checkout = sha => git('switch', '--detach', sha);
  const writeHistory = history => writeFileSync(historyFile, JSON.stringify(history));
  const writeMigrations = rules => writeFileSync(migrationsFile, JSON.stringify(rules));
  function commitHistory(from, history, updates = {}) {
    checkout(from);
    mkdirSync(dirname(historyFile), {recursive: true});
    if (history === undefined) rmSync(historyFile);
    else writeHistory(history);
    if (Object.hasOwn(updates, 'migrations')) {
      if (updates.migrations === undefined) rmSync(migrationsFile);
      else writeMigrations(updates.migrations);
    }
    if (updates.version !== undefined) writeFileSync(profileFile, JSON.stringify({version: updates.version}));
    git('add', '-A', '--', 'shared/data');
    git('commit', '-m', 'Update saved choice history');
    return git('rev-parse', 'HEAD');
  }
  function event(base, head) {
    writeFileSync(eventFile, JSON.stringify({pull_request: {base: {sha: base}, head: {sha: head}}}));
    return {GITHUB_EVENT_NAME: 'pull_request', GITHUB_JOB: 'changes', GITHUB_EVENT_PATH: eventFile};
  }
  function merge(base, head, tree = head) {
    checkout(git('commit-tree', tree + '^{tree}', '-p', base, '-p', head, '-m', 'Merge saved choice history'));
    return event(base, head);
  }
  const without = (record, id) => Object.fromEntries(Object.entries(record).filter(([key]) => key !== id));

  const v18 = {
    version: 18,
    controls: {'appearance.background': ['dunes', 'plain', 'theme'], 'appearance.preset': ['ember'],
      'appearance.theme': ['custom', 'ember'], 'prayer.zone': 'timezones', 'quiet.mode': ['off', 'silent', 'vibration']},
    controlIntroductions: {'appearance.background': 1, 'appearance.preset': 12, 'appearance.theme': 1,
      'prayer.latitude': 1, 'prayer.zone': 1, 'quiet.mode': 2, 'quiet.start': 2},
    controlKinds: {'appearance.background': 'choice', 'appearance.preset': 'choice', 'appearance.theme': 'choice',
      'prayer.latitude': 'number', 'prayer.zone': 'choice', 'quiet.mode': 'choice', 'quiet.start': 'number'},
    perPrayer: {'day-0-sound': ['adhan', 'silent']},
    perPrayerIntroductions: {before: 1, 'day-0-sound': 4, weekdays: 2},
    perPrayerKinds: {before: 'number', 'day-0-sound': 'choice', weekdays: 'number'},
    defaults: {
      controls: {'appearance.background': 'plain', 'appearance.preset': 'ember', 'appearance.theme': 'ember',
        'prayer.zone': 'system', 'quiet.mode': 'silent'},
      perPrayer: {'day-0-sound': 'silent', weekdays: '127'},
      fajrVoice: null,
    },
    iphoneChoices: {
      controls: {'reminders.close': ['0', '5'], 'reminders.voice': ['alarkani', 'almalki']},
      paletteBackgrounds: ['dunes', 'solid'],
    },
    nativeFieldIntroductions: {'prayer.longitude': 1, 'audio.custom.fajr': 2},
    paletteBackgrounds: ['plain', 'dunes'],
    presetRecipes: {ember: {scene: 'dunes', artwork: 'a'.repeat(64)}},
    cityIds: ['london'],
  };
  const v19 = {...v18, version: 19};
  const expanded = {...v19, perPrayer: {'day-0-sound': ['adhan', 'silent', 'vibration']}, cityIds: ['london', 'manchester'],
    iphoneChoices: {...v19.iphoneChoices, controls: {...v19.iphoneChoices.controls, 'reminders.close': ['0', '1', '5']}}};
  const v20 = {...v19, version: 20, cityIds: expanded.cityIds,
    controls: {...v19.controls, 'appearance.background': ['plain', 'theme'], 'display.future': ['old', 'new']},
    perPrayer: {...v19.perPrayer, voice: ['inherit', 'chebae_fajr', 'almalki']},
    perPrayerIntroductions: {...v19.perPrayerIntroductions, voice: 20},
    perPrayerKinds: {...v19.perPrayerKinds, voice: 'choice'},
    defaults: {
      controls: {...v19.defaults.controls, 'display.future': 'old'},
      perPrayer: {...v19.defaults.perPrayer, voice: 'inherit'},
      fajrVoice: 'chebae_fajr',
    },
    paletteBackgrounds: ['plain'],
    controlIntroductions: {...v19.controlIntroductions, 'display.future': 20},
    controlKinds: {...v19.controlKinds, 'display.future': 'choice'}};
  const quietRule = {version: 19, id: 'quiet.mode', from: 'vibration', to: 'silent'};
  const dayRule = {version: 19, id: 'call.fajr.day-0-sound', from: 'adhan', to: 'silent'};
  const backgroundRule = {version: 20, id: 'appearance.background', from: 'dunes', to: 'plain'};
  const rules19 = [quietRule, dayRule];
  const paletteRule = {...backgroundRule, scope: 'palette'};
  const rules20 = [...rules19, backgroundRule, paletteRule];

  const projectedRecipes = (previous, current) =>
    projectAndroidPhoneChoiceMigrations([v18, previous], current, [backgroundRule]).presetBackgroundMigrations;
  assert.deepEqual(projectedRecipes(v19, v20), [{version: 20, recipes: {ember: 'dunes'}}]);
  const changedScene = {ember: {scene: 'halo', artwork: 'a'.repeat(64)}};
  assert.deepEqual(projectedRecipes({...v19, presetRecipes: changedScene}, v20), [{version: 20, recipes: {}}]);
  assert.deepEqual(projectedRecipes(v19, {...v20, presetRecipes: changedScene}), [{version: 20, recipes: {}}]);
  const changedArtwork = {ember: {scene: 'dunes', artwork: 'b'.repeat(64)}};
  assert.deepEqual(projectedRecipes(v19, {...v20, presetRecipes: changedArtwork}), [{version: 20, recipes: {}}]);

  git('init', '-b', 'main');
  writeFileSync(join(historyFixture, 'seed'), 'Initial tree before Android saved-choice history.');
  git('add', 'seed');
  git('commit', '-m', 'Initialize fixture');
  const initial = git('rev-parse', 'HEAD');
  const introduced = commitHistory(initial, [v18], {migrations: [], version: 18});
  assert.throws(() => checkAndroidPhoneSavedChoiceHistory(historyFixture, event(initial, introduced)), /merge checkout/);
  checkAndroidPhoneSavedChoiceHistory(historyFixture, merge(initial, introduced));
  const rewrittenV18Default = {...v18, defaults: {...v18.defaults, controls: {...v18.defaults.controls, 'quiet.mode': 'off'}}};
  const rewrittenSeed = commitHistory(introduced, [rewrittenV18Default]);
  assert.throws(() => checkAndroidPhoneSavedChoiceHistory(historyFixture, merge(introduced, rewrittenSeed)),
    /Android saved-choice history changed at schema 18/);
  const quietChoice = {
    ...v18,
    controls: {...v18.controls, 'quiet.start': ['1320', '1380']},
    controlKinds: {...v18.controlKinds, 'quiet.start': 'choice'},
    defaults: {...v18.defaults, controls: {...v18.defaults.controls, 'quiet.start': '1320'}},
  };
  const sameSchemaKind = commitHistory(introduced, [quietChoice]);
  assert.throws(() => checkAndroidPhoneSavedChoiceHistory(historyFixture, merge(introduced, sameSchemaKind)),
    /Android saved-choice history changed at schema 18/);
  const laterSchemaKind = commitHistory(introduced, [v18, {...quietChoice, version: 19}], {version: 19});
  assert.throws(() => checkAndroidPhoneSavedChoiceHistory(historyFixture, merge(introduced, laterSchemaKind)),
    /Android saved field kind changed: quiet\.start \(number to choice\) at schema 18/);

  checkout(initial);
  writeFileSync(join(historyFixture, 'seed'), 'Unrelated change before Android saved-choice history.');
  git('add', 'seed');
  git('commit', '-m', 'Change unrelated file on older base');
  const preHistoryTopic = git('rev-parse', 'HEAD');
  checkout(introduced);
  git('merge', '--no-ff', '--no-edit', preHistoryTopic);
  checkAndroidPhoneSavedChoiceHistory(historyFixture, event(introduced, preHistoryTopic));

  const retroactiveBootstrap = commitHistory(initial, [v18], {migrations: [{...quietRule, version: 18}]});
  assert.throws(() => checkAndroidPhoneSavedChoiceHistory(historyFixture, merge(initial, retroactiveBootstrap)),
    /newer than schema 18/);
  checkout(initial);
  mkdirSync(dirname(profileFile), {recursive: true});
  writeFileSync(profileFile, JSON.stringify({version: 19}));
  git('add', 'shared/data/phone-ui-contract.json');
  git('commit', '-m', 'Advance the phone version before introducing the history');
  const newerPreHistory = git('rev-parse', 'HEAD');
  const retroactiveToProfile = commitHistory(newerPreHistory, [v18, v19], {migrations: rules19});
  assert.throws(() => checkAndroidPhoneSavedChoiceHistory(historyFixture, merge(newerPreHistory, retroactiveToProfile)),
    /newer than schema 19/);

  const at19 = commitHistory(introduced, [v18, v19], {migrations: rules19, version: 19});
  checkAndroidPhoneSavedChoiceHistory(historyFixture, merge(introduced, at19));
  const at19Expanded = commitHistory(at19, [v18, expanded]);
  checkAndroidPhoneSavedChoiceHistory(historyFixture, merge(at19, at19Expanded));
  const changedDefault = {...expanded, defaults: {...expanded.defaults,
    controls: {...expanded.defaults.controls, 'quiet.mode': 'off'}}};
  const at19WithDefaultChange = commitHistory(at19Expanded, [v18, changedDefault]);
  checkAndroidPhoneSavedChoiceHistory(historyFixture, merge(at19Expanded, at19WithDefaultChange));
  const at20 = commitHistory(at19Expanded, [v18, expanded, v20], {migrations: rules20, version: 20});
  checkAndroidPhoneSavedChoiceHistory(historyFixture, merge(at19Expanded, at20));
  writeMigrations(rules19);
  assert.throws(() => checkAndroidPhoneSavedChoiceHistory(historyFixture, event(at19Expanded, at20)),
    /migration rules differ from the pull request merge checkout/);
  writeMigrations(rules20);

  for (const modified of [
    [{...quietRule, to: 'off'}, dayRule, backgroundRule],
    [{...quietRule, version: 20}, dayRule, backgroundRule],
    [dayRule, backgroundRule],
    [dayRule, quietRule, backgroundRule],
  ]) {
    const rewritten = commitHistory(at19Expanded, [v18, expanded, v20], {migrations: modified, version: 20});
    assert.throws(() => checkAndroidPhoneSavedChoiceHistory(historyFixture, merge(at19Expanded, rewritten)),
      /Android choice migration rule history changed/);
    assert.throws(() => checkAndroidPhoneSavedChoiceHistory(historyFixture, merge(at19Expanded, rewritten, at20)),
      /Android choice migration rule history changed/);
  }
  const removedPublishedPaletteRule = commitHistory(at20, [v18, expanded, v20],
    {migrations: [...rules19, backgroundRule]});
  assert.throws(() => checkAndroidPhoneSavedChoiceHistory(historyFixture, merge(at20, removedPublishedPaletteRule)),
    /Android choice migration rule history changed/);
  const removedRules = commitHistory(at19Expanded, [v18, expanded, v20], {migrations: undefined});
  assert.throws(() => checkAndroidPhoneSavedChoiceHistory(historyFixture, merge(at19Expanded, removedRules, at20)),
    /Missing Android choice migration rules/);
  const sameVersionRule = commitHistory(at19Expanded, [v18, expanded, v20],
    {migrations: [...rules19, {...backgroundRule, version: 19}]});
  assert.throws(() => checkAndroidPhoneSavedChoiceHistory(historyFixture, merge(at19Expanded, sameVersionRule)),
    /newer than schema 19/);
  const concurrentRule = commitHistory(at19Expanded, [v18, expanded, v20],
    {migrations: [...rules19, {...backgroundRule, to: 'lattice'}], version: 20});
  assert.throws(() => checkAndroidPhoneSavedChoiceHistory(historyFixture, merge(at20, concurrentRule)),
    /Android choice migration rule history changed/);
  for (const change of [
    {controls: {...v20.controls, 'appearance.background': ['dunes', 'plain', 'theme']}},
    {paletteBackgrounds: ['plain', 'dunes']},
    {presetRecipes: {ember: {scene: 'plain', artwork: 'a'.repeat(64)}}},
    {presetRecipes: changedArtwork},
    {defaults: {...v20.defaults, controls: {...v20.defaults.controls, 'display.future': 'new'}}},
    {defaults: {...v20.defaults, fajrVoice: 'almalki'}},
  ]) {
    const rewritten = commitHistory(at20, [v18, expanded, {...v20, ...change}]);
    assert.throws(() => checkAndroidPhoneSavedChoiceHistory(historyFixture, merge(at20, rewritten)),
      /Android saved-choice history changed at schema 20/);
  }
  for (const nativeFieldIntroductions of [
    {...v20.nativeFieldIntroductions, 'prayer.longitude': 20},
    without(v20.nativeFieldIntroductions, 'audio.custom.fajr'),
    {...v20.nativeFieldIntroductions, 'storage.future': 18},
    {...v20.nativeFieldIntroductions, 'storage.future': 20},
  ]) {
    const rewritten = commitHistory(at19Expanded, [v18, expanded, {...v20, nativeFieldIntroductions}],
      {migrations: rules20, version: 20});
    assert.throws(() => checkAndroidPhoneSavedChoiceHistory(historyFixture, merge(at19Expanded, rewritten)),
      /Android native saved field registry changed: .* at schema 19/);
  }
  const withoutTheme = {...v20, controls: {...v20.controls, 'appearance.background': ['plain']}};
  const at20WithoutTheme = commitHistory(at19Expanded, [v18, expanded, withoutTheme], {migrations: rules20, version: 20});
  const themeAdded = commitHistory(at20WithoutTheme, [v18, expanded, v20]);
  assert.throws(() => checkAndroidPhoneSavedChoiceHistory(historyFixture, merge(at20WithoutTheme, themeAdded)),
    /Android saved-choice history changed at schema 20/);

  for (const lost of [
    [v18, v20],
    [v18, v19, v20],
    [v18, {...expanded, controls: without(expanded.controls, 'prayer.zone'),
      controlIntroductions: without(expanded.controlIntroductions, 'prayer.zone'),
      controlKinds: without(expanded.controlKinds, 'prayer.zone'),
      defaults: {...expanded.defaults, controls: without(expanded.defaults.controls, 'prayer.zone')}}, v20],
    [v18, {...expanded, paletteBackgrounds: ['plain']}, v20],
    [v18, {...expanded, iphoneChoices: {...expanded.iphoneChoices, paletteBackgrounds: ['solid']}}, v20],
    [v18, {...expanded, cityIds: v19.cityIds}, v20],
  ]) {
    const rewritten = commitHistory(at19Expanded, lost);
    assert.throws(() => checkAndroidPhoneSavedChoiceHistory(historyFixture, merge(at19Expanded, rewritten)),
      /Android saved-choice history changed at schema 19/);
  }
  const backwards = commitHistory(at19Expanded, [v18, v19]);
  assert.throws(() => checkAndroidPhoneSavedChoiceHistory(historyFixture, merge(at19Expanded, backwards)),
    /Android saved-choice history changed at schema 19/);
  for (const change of [
    {controlIntroductions: {...expanded.controlIntroductions, 'display.future': 19},
      controlKinds: {...expanded.controlKinds, 'display.future': 'number'}},
    {controlIntroductions: without(expanded.controlIntroductions, 'prayer.latitude'),
      controlKinds: without(expanded.controlKinds, 'prayer.latitude')},
    {controlIntroductions: {...expanded.controlIntroductions, 'quiet.mode': 19}},
    {perPrayerIntroductions: {...expanded.perPrayerIntroductions, after: 19}, perPrayerKinds: {...expanded.perPrayerKinds, after: 'number'}},
    {perPrayerIntroductions: without(expanded.perPrayerIntroductions, 'before'),
      perPrayerKinds: without(expanded.perPrayerKinds, 'before')},
    {perPrayerIntroductions: {...expanded.perPrayerIntroductions, 'day-0-sound': 19}},
    {cityIds: v19.cityIds},
    {iphoneChoices: {...expanded.iphoneChoices, controls: {...expanded.iphoneChoices.controls, 'reminders.close': ['1', '5']}}},
    {iphoneChoices: {...expanded.iphoneChoices, controls: {...expanded.iphoneChoices.controls, 'reminders.voice': ['almalki']}}},
  ]) {
    const rewritten = commitHistory(at19Expanded, [v18, {...expanded, ...change}]);
    assert.throws(() => checkAndroidPhoneSavedChoiceHistory(historyFixture, merge(at19Expanded, rewritten)),
      /Android saved-choice history changed at schema 19/);
  }
  const lateNativeField = commitHistory(at19Expanded, [v18, {
    ...expanded, nativeFieldIntroductions: {...expanded.nativeFieldIntroductions, 'storage.future': 19},
  }]);
  assert.throws(() => checkAndroidPhoneSavedChoiceHistory(historyFixture, merge(at19Expanded, lateNativeField)),
    /Android native saved field registry changed: storage\.future at schema 18/);
  const absent = commitHistory(at19Expanded, undefined);
  assert.throws(() => checkAndroidPhoneSavedChoiceHistory(historyFixture, merge(at19Expanded, absent)), /Missing Android saved-choice history/);
  assert.throws(() => checkAndroidPhoneSavedChoiceHistory(historyFixture, merge(at19Expanded, absent, at19Expanded)),
    /Missing Android saved-choice history/);

  const stale20 = commitHistory(at19, [v18, v19, v20]);
  assert.throws(() => checkAndroidPhoneSavedChoiceHistory(historyFixture, merge(at19Expanded, stale20)),
    /Android saved-choice history changed at schema 19/);
  checkAndroidPhoneSavedChoiceHistory(historyFixture, merge(at19Expanded, stale20, at20));
  writeHistory([v18, v19, v20]);
  assert.throws(() => checkAndroidPhoneSavedChoiceHistory(historyFixture, event(at19Expanded, stale20)),
    /history differs from the pull request merge checkout/);
  writeHistory([v18, expanded, v20]);

  const badRawHead = commitHistory(at19Expanded, [v18, v19, v20]);
  assert.throws(() => checkAndroidPhoneSavedChoiceHistory(historyFixture, merge(at19Expanded, badRawHead, at20)),
    /Android saved-choice history changed at schema 19/);
  for (const malformed of [
    [],
    {},
    [v18, v18],
    [{...v18, nativeFieldIntroductions: undefined}],
    [{...v18, nativeFieldIntroductions: {'prayer.longitude': 19}}],
    [{...v18, cityIds: undefined}],
    [{...v18, cityIds: []}],
    [{...v18, cityIds: ['london', 'london']}],
    [{...v18, cityIds: ['']}],
    [{...v18, cityIds: [42]}],
    [{...v18, paletteBackgrounds: []}],
    [{...v18, presetRecipes: {}}],
    [{...v18, presetRecipes: {ember: 'dunes'}}],
    [{...v18, presetRecipes: {ember: {scene: 'theme', artwork: 'a'.repeat(64)}}}],
    [{...v18, presetRecipes: {ember: {scene: 'solid', artwork: 'a'.repeat(64)}}}],
    [{...v18, presetRecipes: {ember: {scene: 'dunes', artwork: 'unset'}}}],
    [{...v18, defaults: undefined}],
    [{...v18, defaults: {...v18.defaults, controls: {'quiet.mode': 'silent'}}}],
    [{...v18, defaults: {...v18.defaults, perPrayer: {...v18.defaults.perPrayer, weekdays: '128'}}}],
    [{...v18, defaults: {...v18.defaults, perPrayer: {...v18.defaults.perPrayer, 'day-0-sound': 'unknown'}}}],
    [{...v18, defaults: {...v18.defaults, fajrVoice: 'chebae_fajr'}}],
    [{...v18, iphoneChoices: undefined}],
    [{...v18, controlKinds: undefined}],
    [{...v18, controlKinds: {...v18.controlKinds, 'quiet.start': 'time'}}],
    [{...v18, controlKinds: {...v18.controlKinds, 'quiet.start': 'choice'}}],
    [{...v18, perPrayerKinds: without(v18.perPrayerKinds, 'before')}],
    [{...v18, controlIntroductions: ['quiet.mode']}],
    [{...v18, controlIntroductions: {'prayer.zone': 1}}],
    [{...v18, perPrayerIntroductions: {before: 1}}],
    ...[0, 1.5, 19, '2'].map(since => [{...v18, controlIntroductions: {...v18.controlIntroductions, 'quiet.mode': since}}]),
    [{...v18, perPrayerIntroductions: {...v18.perPrayerIntroductions, before: -1}}],
  ]) {
    writeHistory(malformed);
    assert.throws(() => checkAndroidPhoneSavedChoiceHistory(historyFixture, {}), /Invalid Android saved-choice history/);
  }
  writeHistory([v18, expanded, v20]);
  writeMigrations({});
  assert.throws(() => checkAndroidPhoneSavedChoiceHistory(historyFixture, {}), /Invalid Android choice migration rules/);
} finally {
  assert.equal(dirname(realpathSync(historyFixture)), historyScratch);
  rmSync(historyFixture, {recursive: true, force: true});
}
console.log('PASS: Android saved-choice history preserves additions across raw and merged pull request trees');
