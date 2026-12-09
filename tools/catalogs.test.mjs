import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { mkdirSync, mkdtempSync, readFileSync, realpathSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { validateCatalog, validateCredits, validateMethods, validateStations, validateVoices, validateThemes } from './catalogs.mjs';
import { renderText, validateStrings, renderLiterals, validateFormatText, validateSacredText } from './strings.mjs';
import { validateIcons, validatePrayerIcons, validateAppearance } from './design.mjs';
import { checkGapApprovals } from './ui-gap-approvals.mjs';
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

const gapFixture = mkdtempSync(join(realpathSync(tmpdir()), 'miqat-gap-policy-'));
try {
  const contractPath = 'shared/data/ui-contract.json';
  const phonePath = 'shared/data/phone-ui-contract.json';
  const rangePath = 'shared/data/ui-number-ranges.json';
  const ranges = JSON.parse(readFileSync(new URL('../' + rangePath, import.meta.url), 'utf8'));
  const ledgerPath = 'shared/data/ui-gap-approvals.json';
  const protectionPath = '.agents/owner-approval';
  const androidTvPath = 'platforms/android-tv/src/androidTest/assets';
  const tvGapsPath = androidTvPath + '/ui-gaps.json';
  const existing = 'display.digits';
  const newControl = 'device.about';
  const clock = 'display.clock';
  const zone = 'prayer.zone';
  const background = 'appearance.background';
  const volume = 'reminders.volume';
  const lighting = 'appearance.lighting';
  const hijri = 'prayer.hijri';
  const offset = 'offsets.fajr';
  const weekStart = {id: 'prayer.week-start', kind: 'choice', choices: ['6', '7', '1', '2'], default: '7'};
  const prayerMode = {suffix: 'mode', kind: 'choice', choices: ['off', 'adhan', 'silent'], default: 'adhan'};
  const prayerVoice = {suffix: 'voice', kind: 'choice', choices: 'prayerVoices', default: 'inherit'};
  const prayerVolume = {suffix: 'volume', kind: 'number', minimum: 0, maximum: 100, step: 5, default: '70'};
  const location = 'prayer.location';
  const pauseMedia = 'reminders.pause-media';
  const gap = (id, state = 'unimplemented', reason = 'Fixture reason.') => ({id, state, reason});
  const ownerDecision = (platform, id, decision) => ({platform, id, decision, date: '2026-01-15', approver: 'AbdelrahmanHajjaj'});
  const controls = [existing, location, pauseMedia].map(id => ({id, shared: true}));
  controls.push({id: volume, shared: true, kind: 'number', bounds: [0, 100, 5]},
    {id: lighting, shared: true, kind: 'number', range: 'percent'},
    {id: hijri, shared: true, kind: 'number', range: 'hijri-offset'},
    {id: offset, shared: true, kind: 'number', range: 'prayer-offset'},
    {id: clock, shared: true, kind: 'choice', choices: ['system', '12', '24']},
    {id: zone, shared: true, kind: 'choice', choices: 'zones'},
    {id: background, shared: true, kind: 'choice', choices: ['solid', 'miqat_signature']});
  const phone = {
    version: 18, controls: [weekStart], perPrayer: [prayerMode, prayerVoice, prayerVolume],
    actions: [], choiceGaps: [], androidGaps: [], iosGaps: [gap(pauseMedia, 'os-unsupported')],
    shared: [{id: existing, section: 'display'}, {id: volume, section: 'audio', default: '70', since: 1},
      {id: lighting, section: 'appearance', default: '35'}, {id: hijri, section: 'calculation', default: '0'},
      {id: offset, section: 'offsets', default: '0', storageId: 'call.fajr.offset'},
      {id: location, section: 'calculation', native: true}, {id: pauseMedia, section: 'audio', default: 'false', since: 13},
      {id: clock, section: 'appearance', default: '12'},
      {id: zone, section: 'calculation', default: 'system', choiceSource: 'timezones'},
      {id: background, section: 'appearance', default: 'miqat_signature', choiceAliases: {solid: 'plain'}}],
  };
  const git = (...args) => execFileSync('git', ['-c', 'user.name=Fixture', '-c', 'user.email=fixture@example.invalid', ...args],
    {cwd: gapFixture, encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'], windowsHide: true}).trim();
  function write(path, contents) {
    const target = join(gapFixture, path);
    mkdirSync(dirname(target), {recursive: true});
    writeFileSync(target, contents);
  }
  const writeJson = (path, value) => write(path, JSON.stringify(value));
  const checkout = revision => git('switch', '--detach', revision);
  function commit(message) {
    git('add', '--', '.agents', 'platforms', 'shared');
    git('commit', '-m', message);
    return git('rev-parse', 'HEAD');
  }
  function event(base, head) {
    writeJson('event.json', {pull_request: {base: {sha: base}, head: {sha: head}}});
    return {GITHUB_EVENT_NAME: 'pull_request', GITHUB_JOB: 'changes', GITHUB_EVENT_PATH: join(gapFixture, 'event.json')};
  }
  function merge(base, head) {
    checkout(base);
    git('merge', '--no-ff', '--no-edit', head);
    return event(base, head);
  }

  git('init', '-b', 'main');
  write(protectionPath, 'shared/data/ui-contract.json\n');
  writeJson(contractPath, controls);
  writeJson(phonePath, phone);
  writeJson(rangePath, ranges);
  for (const name of ['cities', 'methods', 'stations']) writeJson('shared/data/' + name + '.json', []);
  const voicesPath = 'shared/data/voices.json';
  writeJson(voicesPath, [{id: 'fixture-voice'}]);
  writeJson('shared/design/themes.json', []);
  writeJson('shared/design/appearance.json', {defaultBackground: 'plain', proceduralBackgrounds: [], patterns: [], scenes: []});
  writeJson(tvGapsPath, [gap(existing)]);
  for (const path of [androidTvPath + '/ui-choice-gaps.json', 'platforms/webos/ui-gaps.json', 'platforms/webos/ui-choice-gaps.json'])
    writeJson(path, []);
  const base = commit('Grandfather existing gap declarations');
  writeJson(tvGapsPath, [gap(existing, 'unimplemented', 'Updated reason.')]);
  const reworded = commit('Reword a gap without changing its decision');
  assert.throws(() => checkGapApprovals(gapFixture, event(base, reworded)), /merge|parent/i);
  const rewordedMerge = merge(base, reworded);
  checkGapApprovals(gapFixture, rewordedMerge);
  writeJson(tvGapsPath, [gap(existing, 'os-unsupported')]);
  assert.throws(() => checkGapApprovals(gapFixture, rewordedMerge), /policy data differs/);
  writeJson(tvGapsPath, [gap(existing, 'unimplemented', 'Updated reason.')]);

  checkout(base);
  writeJson(tvGapsPath, [gap(existing, 'os-unsupported')]);
  const changed = commit('Change a gap state');
  assert.throws(() => checkGapApprovals(gapFixture, merge(base, changed)), /Missing owner decision: android-tv\/display\.digits/);
  checkout(changed);
  const approved = ownerDecision('android-tv', existing, 'os-unsupported');
  writeJson(ledgerPath, [approved]);
  write(protectionPath, '# ' + ledgerPath + '\nshared/data/*.json\n');
  assert.throws(() => checkGapApprovals(gapFixture, {}), /must list shared\/data\/ui-gap-approvals\.json/);
  write(protectionPath, ledgerPath + '\r\n');
  writeJson(ledgerPath, [{...approved, approver: 'fixture'}]);
  assert.throws(() => checkGapApprovals(gapFixture, {}), /owner decision|approval/i);
  writeJson(ledgerPath, [{...approved, decision: 'unimplemented'}]);
  assert.throws(() => checkGapApprovals(gapFixture, {}), /does not match|approval/i);
  writeJson(ledgerPath, [approved, approved]);
  assert.throws(() => checkGapApprovals(gapFixture, {}), /duplicate/i);
  writeJson(ledgerPath, [approved]);
  const approvedChange = commit('Record the decision under owner protection');
  checkGapApprovals(gapFixture, merge(base, approvedChange));

  checkout(base);
  writeJson(contractPath, controls.filter(control => control.id !== existing));
  writeJson(phonePath, {...phone, shared: phone.shared.filter(binding => binding.id !== existing)});
  writeJson(tvGapsPath, []);
  writeJson(ledgerPath, [ownerDecision('android-tv', existing, 'removed')]);
  write(protectionPath, ledgerPath + '\n');
  const realRemoval = commit('Record removal of a previously hidden control');
  checkGapApprovals(gapFixture, merge(base, realRemoval));
  checkout(realRemoval);
  writeJson(ledgerPath, [ownerDecision('android-tv', existing, 'removed'), ownerDecision('webos', existing, 'removed')]);
  const inventedRemoval = commit('Claim removal of a gap that was never declared');
  assert.throws(() => checkGapApprovals(gapFixture, merge(base, inventedRemoval)), /Unknown removed UI control: webos/);

  checkout(base);
  writeJson(contractPath, [...controls, {id: newControl, shared: true}]);
  writeJson(phonePath, {...phone, shared: [...phone.shared, {id: newControl, section: 'about'}]});
  const newerBase = commit('Add a control on main after the topic fork');
  writeJson(tvGapsPath, [gap(existing), gap(newControl)]);
  const initialGap = commit('Add a first gap for a brand-new control');
  checkGapApprovals(gapFixture, merge(base, initialGap));
  checkout(base);
  writeJson(tvGapsPath, [gap(existing), gap(newControl)]);
  const staleTopic = commit('Declare a gap for the new control from the older base');
  const staleMerge = merge(newerBase, staleTopic);
  assert.throws(() => checkGapApprovals(gapFixture, staleMerge), /Missing owner decision: android-tv\/device\.about/);

  for (const [platform, id, slot] of [['android-phone', volume, 'androidGaps'], ['iphone', location, 'iosGaps']]) {
    checkout(base);
    writeJson(phonePath, {...phone, [slot]: [...phone[slot], gap(id)]});
    write(protectionPath, ledgerPath + '\n');
    writeJson(ledgerPath, [ownerDecision(platform, id, 'unimplemented')]);
    const hidesPreference = commit('Approve hiding a saved preference on ' + platform);
    assert.throws(() => checkGapApprovals(gapFixture, merge(base, hidesPreference)),
      {message: 'Phone UI gap would remove a saved setting: ' + platform + '/' + id});
  }
  for (const replacement of [
    {...phone.shared[1], storageId: 'reminders.old-volume'},
    {id: volume, section: 'audio', native: true},
  ]) {
    checkout(base);
    writeJson(phonePath, {...phone, shared: phone.shared.map(binding => binding.id === volume ? replacement : binding)});
    const changesStorage = commit('Change the saved preference binding');
    assert.throws(() => checkGapApprovals(gapFixture, merge(base, changesStorage)),
      {message: 'Phone saved setting would change storage ownership or key: android-phone/' + volume});
  }
  for (const [id, bounds, mustReject] of [
    [volume, [0, 90, 5], true],
    [volume, [0, 100, 10], true],
    [volume, [1, 96, 5], true],
    [volume, [0, 100, 1], false],
    [lighting, [0, 90, 1], true],
    [lighting, [0, 100, 1], false],
  ]) {
    checkout(base);
    writeJson(contractPath, controls.map(control => control.id === id ? {...control, bounds} : control));
    if (bounds[0] === 1)
      writeJson(phonePath, {...phone, shared: phone.shared.map(binding => binding.id === id ? {...binding, default: '71'} : binding)});
    const changedBounds = commit('Change the grid of saved values for ' + id);
    const mergedBounds = merge(base, changedBounds);
    const checkBounds = () => checkGapApprovals(gapFixture, mergedBounds);
    if (mustReject) assert.throws(checkBounds, {message: 'Phone saved numeric values would change: android-phone/' + id});
    else checkBounds();
  }

  for (const [id, bounds] of [[volume, [-5, 105, 5]], [lighting, [-1, 100, 1]]]) {
    checkout(base);
    writeJson(contractPath, controls.map(control => control.id === id ? {...control, bounds} : control));
    const wider = commit('Extend the editor beyond the native iPhone reader');
    assert.throws(() => checkGapApprovals(gapFixture, merge(base, wider)),
      {message: 'Phone numeric editor exceeds its saved settings reader: iphone/' + id});
  }

  for (const [name, grid, error] of [
    ['hijri-offset', [-3, 3, 1], /exceeds its saved settings reader: iphone\/prayer\.hijri/],
    ['prayer-offset', [-35, 35, 1], /exceeds its saved settings reader: iphone\/offsets\.fajr/],
    ['mihrab-opacity', [50, 102, 5], /Invalid shared UI number ranges/],
    ['mihrab-opacity', [51, 101, 5], /Invalid shared UI number ranges/],
  ]) {
    checkout(base);
    writeJson(rangePath, {...ranges, [name]: grid});
    const changedRange = commit('Change the native input range for ' + name);
    assert.throws(() => checkGapApprovals(gapFixture, merge(base, changedRange)), error);
  }

  for (const [key, updated, error] of [
    ['controls', [{...weekStart, choices: ['7', '1', '2']}], /Missing stored phone choice: android-phone\/prayer\.week-start \(6\)/],
    ['perPrayer', [{...prayerMode, choices: ['adhan', 'silent']}, prayerVoice, prayerVolume],
      /Missing stored phone choice: android-phone\/call\.fajr\.mode \(off\)/],
    ['perPrayer', [prayerMode, prayerVoice, {...prayerVolume, step: 10}], /Phone saved numeric values would change: android-phone\/call\.fajr\.volume/],
    ['perPrayer', [prayerMode, prayerVoice, {...prayerVolume, minimum: -1, maximum: 104, default: '69'}],
      /Phone saved numeric values would change: android-phone\/call\.fajr\.volume/],
    ['perPrayer', [prayerMode, prayerVoice, {...prayerVolume, step: 1}]],
  ]) {
    checkout(base);
    writeJson(phonePath, {...phone, [key]: updated});
    const changedLocal = merge(base, commit('Change values of existing phone-only settings'));
    if (error) assert.throws(() => checkGapApprovals(gapFixture, changedLocal), error);
    else checkGapApprovals(gapFixture, changedLocal);
  }
  checkout(base);
  writeJson(voicesPath, []);
  const lostVoice = merge(base, commit('Remove a voice from the per-prayer catalog'));
  assert.throws(() => checkGapApprovals(gapFixture, lostVoice),
    /Missing stored phone choice: android-phone\/call\.fajr\.voice \(fixture-voice\)/);

  checkout(base);
  git('rm', '--', rangePath);
  const beforeRangeCatalog = commit('Use the historical built-in numeric ranges');
  writeJson(rangePath, ranges);
  const addedRangeCatalog = commit('Preserve the same numeric grids in canonical data');
  checkGapApprovals(gapFixture, merge(beforeRangeCatalog, addedRangeCatalog));
  const narrowerPercent = {...ranges, percent: [0, 90, 1]};
  for (const parent of [beforeRangeCatalog, base]) {
    checkout(parent);
    writeJson(rangePath, narrowerPercent);
    const narrowedRange = commit('Narrow a shared numeric range without modifying the contract');
    const mergedRange = merge(parent, narrowedRange);
    assert.throws(() => checkGapApprovals(gapFixture, mergedRange),
      {message: 'Phone saved numeric values would change: android-phone/' + lighting});
  }

  for (const [id, since, mustReject] of [[pauseMedia, 14, true], [pauseMedia, 12, true], [volume, undefined, false], [lighting, 1, false]]) {
    checkout(base);
    writeJson(phonePath, {...phone, shared: phone.shared.map(binding => binding.id === id ? {...binding, since} : binding)});
    const changedSince = commit('Change the saved schema entry for ' + id);
    const mergedSince = merge(base, changedSince);
    const checkSince = () => checkGapApprovals(gapFixture, mergedSince);
    if (mustReject) assert.throws(checkSince, {message: 'Phone saved setting would change its introduction version: android-phone/' + id});
    else checkSince();
  }

  const extraControl = {id: 'appearance.new-setting', shared: true, kind: 'toggle'};
  const newBinding = {id: extraControl.id, section: 'appearance', default: 'false', storageId: 'appearance.new-value'};
  for (const [version, since, mustReject] of [
    [19, undefined, true], [19, 17, true], [19, 18, true], [18, 18, true], [19, 19, false],
  ]) {
    checkout(base);
    writeJson(contractPath, [...controls, extraControl]);
    writeJson(phonePath, {...phone, version, shared: [...phone.shared, {...newBinding, since}]});
    const newPreference = commit('Add a shared preference with an effective introduction version');
    const mergedPreference = merge(base, newPreference);
    const checkPreference = () => checkGapApprovals(gapFixture, mergedPreference);
    if (mustReject) assert.throws(checkPreference,
      {message: 'Android phone saved schema would acquire a key: appearance.new-value'});
    else checkPreference();
  }

  checkout(base);
  writeJson(contractPath, [...controls, extraControl]);
  writeJson(phonePath, {...phone, shared: [...phone.shared, gap(extraControl.id)]});
  const hiddenPreference = commit('Declare a hidden preference on the old schema');
  write(protectionPath, ledgerPath + '\n');
  writeJson(ledgerPath, ['android-phone', 'iphone'].map(platform => ownerDecision(platform, extraControl.id, 'bound')));
  writeJson(phonePath, {...phone, shared: [...phone.shared, newBinding]});
  const enabledPreference = commit('Approve enabling a setting without an introduction version');
  assert.throws(() => checkGapApprovals(gapFixture, merge(hiddenPreference, enabledPreference)),
    {message: 'Android phone saved schema would acquire a key: appearance.new-value'});

  checkout(base);
  writeJson(phonePath, {...phone, version: 17});
  const loweredVersion = commit('Lower the supported settings schema version');
  assert.throws(() => checkGapApprovals(gapFixture, merge(base, loweredVersion)),
    {message: 'Android phone settings version would decrease'});

  for (const [id, field, message] of [
    [zone, 'choiceSource', 'Phone saved choice source would change: android-phone/' + zone],
    [background, 'choiceAliases', 'Missing stored phone choice: android-phone/' + background + ' (plain)'],
  ]) {
    checkout(base);
    const shared = structuredClone(phone.shared);
    delete shared.find(binding => binding.id === id)[field];
    writeJson(phonePath, {...phone, shared});
    const losesChoice = commit('Remove the saved choice mapping for ' + id);
    assert.throws(() => checkGapApprovals(gapFixture, merge(base, losesChoice)), {message});
  }

  checkout(base);
  const legacyPhone = {...phone, choiceGaps: [{...gap(clock), values: ['system']}]};
  delete legacyPhone.androidGaps;
  delete legacyPhone.iosGaps;
  writeJson(phonePath, legacyPhone);
  const legacyBase = commit('Use a historical phone profile without platform gap arrays');
  const currentPhone = {...phone, choiceGaps: legacyPhone.choiceGaps};
  writeJson(phonePath, currentPhone);
  const currentBase = commit('Add platform gap arrays on main');
  checkout(legacyBase);
  writeJson(tvGapsPath, [gap(existing, 'unimplemented', 'Reworded from the older topic.')]);
  const historicalTopic = commit('Reword a TV gap from the historical profile');
  checkGapApprovals(gapFixture, merge(currentBase, historicalTopic));

  checkout(currentBase);
  write(protectionPath, ledgerPath + '\n');
  function approveClockGap(values) {
    const decision = {state: 'os-unsupported', values};
    writeJson(phonePath, {...currentPhone, choiceGaps: [{...gap(clock, decision.state), values}]});
    writeJson(ledgerPath, ['android-phone', 'iphone'].map(platform => ownerDecision(platform, clock, decision)));
  }
  approveClockGap(['system']);
  const reclassifiedClockGap = commit('Approve reclassification of the existing phone choice gap');
  checkGapApprovals(gapFixture, merge(currentBase, reclassifiedClockGap));
  checkout(reclassifiedClockGap);
  approveClockGap(['system', '24']);
  const hidesSavedClock = commit('Approve hiding a previously saved phone clock choice');
  assert.throws(() => checkGapApprovals(gapFixture, merge(currentBase, hidesSavedClock)),
    {message: 'Missing stored phone choice: android-phone/display.clock (24)'});
  console.log('PASS: protected decisions and saved phone settings in pull request and merge catalogs');
} finally {
  rmSync(gapFixture, {recursive: true, force: true});
}
