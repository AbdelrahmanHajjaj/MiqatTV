import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { phoneUnavailable, resolvePhoneUi } from './phone-ui-profile.mjs';
import { tvCatalog } from './tv-ui-profile.mjs';
import { indexedPhoneStrings, validateUiContract, validateUiGaps, validateUiChoiceGaps, uiChoices, renderUiCatalog, renderUiGaps, sharedUiMethodName } from './ui-contract.mjs';

const read = path => readFileSync(new URL('../' + path, import.meta.url), 'utf8');
const json = path => JSON.parse(read(path));
const controls = json('shared/data/ui-contract.json'), strings = json('shared/data/strings.json');
validateUiContract(controls, strings);
for (const [id, key] of [['reminders.before', 'remindChoices'], ['reminders.close', 'callCloseChoices'],
  ['appearance.cycle', 'appearanceCycleChoices']]) {
  const picker = controls.find(control => control.id === id);
  const reversed = {...picker, choices: [...picker.choices].reverse()};
  assert.throws(() => validateUiContract([reversed], strings), /Minute picker labels/);
  const translated = structuredClone(strings[key]);
  translated.choices[0].ar += '!';
  translated.choices[0].en += '!';
  validateUiContract([picker], {...strings, [key]: translated});
  const reverseTogether = () => validateUiContract([reversed], {...strings, [key]: {choices: [...translated.choices].reverse()}});
  assert.throws(reverseTogether, /Fixed minute picker order/);
  const first = translated.choices[0], last = translated.choices.at(-1);
  const project = values => indexedPhoneStrings({[key]: translated}, [{semanticId: id, choices: values}])[key];
  assert.deepEqual(project([last.value, first.value]), {ar: [last.ar, first.ar], en: [last.en, first.en]});
  assert.deepEqual(indexedPhoneStrings({[key]: translated}, [])[key].ar, translated.choices.map(row => row.ar));
  assert.throws(() => project(['missing']), /Missing minute picker translation/);
  for (const value of ['01', '+1', '1.0', '2147483648']) {
    const rows = structuredClone(translated.choices);
    rows[0].value = value;
    assert.throws(() => validateUiContract([{...picker, choices: rows.map(row => row.value)}],
      {...strings, [key]: {choices: rows}}));
  }
}

const phone = json('shared/data/phone-ui-contract.json');
const bars = ['display.bar-mode', 'display.bar-position'];
const digits = 'display.digits';
const fixtureControls = controls.filter(control => bars.includes(control.id) || control.id === digits);
const fixture = {
  controls: [], actions: [], storage: [{id: digits, default: 'auto'}],
  layout: {
    sections: {appearance: [{id: digits, component: 'segments', choices: 'definition', defaultSource: 'storage'}]},
    choiceGaps: [], gaps: bars.map(id => ({id, state: 'unimplemented', reason: 'TV bar only.'})),
    platforms: {'android-phone': {gaps: [], excluded: []}, iphone: {gaps: [], excluded: []}},
  },
};
const split = structuredClone(fixture);
split.layout.gaps = [];
for (const [platform, decisions] of Object.entries(split.layout.platforms)) {
  decisions.excluded = bars.map(id => ({id, reason: platform + ' omits the TV bar.'}));
}
for (const platform of ['android', 'ios']) {
  assert.deepEqual(resolvePhoneUi(fixtureControls, split, platform), resolvePhoneUi(fixtureControls, fixture, platform));
  const hidden = phoneUnavailable(split, platform);
  assert.deepEqual(hidden.map(entry => entry.id), bars);
  assert.ok(hidden.every(entry => entry.state === 'excluded'));
}
const missingIosBar = structuredClone(split);
missingIosBar.layout.platforms.iphone.excluded.shift();
assert.throws(() => resolvePhoneUi(fixtureControls, missingIosBar), /Missing iphone presentation decision: display\.bar-mode/);
const hiddenChoice = {id: bars[0], values: ['tab'], state: 'unimplemented', reason: 'TV bar only.'};
const conflicting = structuredClone(split);
conflicting.layout.choiceGaps.push(hiddenChoice);
assert.throws(() => resolvePhoneUi(fixtureControls, conflicting), /Invalid UI choice gap/);
conflicting.layout.choiceGaps = [];
conflicting.layout.platforms.iphone.gaps.push({id: bars[0], state: 'unimplemented', reason: 'Missing TV bar.'});
assert.throws(() => resolvePhoneUi(fixtureControls, conflicting), /Conflicting phone decisions/);
assert.throws(() => validateUiGaps(split.layout.platforms.iphone.excluded, fixtureControls), /Invalid UI gap/);
assert.throws(() => validateUiChoiceGaps([{...hiddenChoice, state: 'excluded'}], fixtureControls, []), /Invalid UI gap/);
const singlePhone = structuredClone(fixture);
singlePhone.layout.platforms['android-phone'].excluded.push({id: digits, reason: 'Android omits its digit picker.'});
singlePhone.layout.choiceGaps.push({id: digits, values: ['eastern'], state: 'unimplemented', reason: 'Missing digit option.'});
assert.ok(!resolvePhoneUi(fixtureControls, singlePhone).controls.some(control => control.id === digits));
assert.deepEqual(resolvePhoneUi(fixtureControls, singlePhone, 'ios').controls.find(control => control.id === digits).choices,
  ['auto', 'western']);
const sharedVolume = controls.find(c => c.id === 'reminders.volume');
const phoneVolume = resolvePhoneUi(controls, phone).controls.find(c => c.id === sharedVolume.id);
assert.deepEqual([phoneVolume.minimum, phoneVolume.maximum, phoneVolume.step], sharedVolume.bounds);
assert.equal(phoneVolume.label, sharedVolume.label);
const reordered = structuredClone(phone);
reordered.layout.sections.appearance.reverse();
assert.deepEqual(resolvePhoneUi(controls, reordered).appearanceRows, resolvePhoneUi(controls, phone).appearanceRows.toReversed());
const changed = structuredClone(phone);
changed.layout.sections.audio = changed.layout.sections.audio.filter(row => row.id !== sharedVolume.id);
assert.throws(() => resolvePhoneUi(controls, changed), /Missing android-phone presentation decision/);
changed.layout.gaps.push({id: sharedVolume.id, state: 'unimplemented', reason: 'No phone playback implementation.'});
assert.ok(!resolvePhoneUi(controls, changed).controls.some(c => c.id === sharedVolume.id));
const invalidRow = structuredClone(phone);
invalidRow.layout.sections.audio.find(row => row.id === sharedVolume.id).step = 10;
assert.throws(() => resolvePhoneUi(controls, invalidRow), /Invalid phone row/);
const invalidStorage = structuredClone(phone);
invalidStorage.storage.find(binding => binding.id === sharedVolume.id).default = '101';
assert.throws(() => resolvePhoneUi(controls, invalidStorage), /Invalid phone numeric default/);
for (const change of [
  c => { c.id = '../invalid'; },
  c => { c.id = ['prayer.location']; },
  c => { c.section = 'unknown'; },
  c => { c.kind = 'widget'; },
  c => { c.label = 'unknownLabel'; },
  c => { c.label = 'prayerNames:6'; },
  c => { c.label = 'prayerNames:0:extra'; },
  c => { c.label = 'prayerNames'; },
  c => { c.save = 'action'; },
  c => { c.storageKey = 'home_layout'; },
  c => { c.range = 'percent'; },
  c => { c.choices = []; },
  c => { c.choices = '__proto__'; },
  c => { c.choices = ['same', 'same']; },
  c => { c.choices = ['bad/value']; },
  c => { c.component = 'toggle'; },
]) {
  const modified = structuredClone(controls); change(modified[0]);
  assert.throws(() => validateUiContract(modified, strings), /Invalid UI control/);
}
assert.throws(() => validateUiContract([...controls, controls[0]], strings), /Invalid UI control/);
assert.equal(sharedUiMethodName('tests.adhan-short'), 'bindTestsAdhanShort');
assert.throws(() => validateUiContract([
  ...controls,
  {...controls.find(control => control.id === 'tests.adhan-short'), id: 'tests.adhan.short'},
], strings), /Shared UI method name collision/);
assert.throws(() => validateUiContract([], strings), /Missing UI contract/);
for (const value of [undefined, 'unknown', ['prayer-offset']]) {
  const modified = structuredClone(controls);
  modified.find(c => c.kind === 'number').range = value;
  assert.throws(() => validateUiContract(modified, strings), /Invalid UI control/);
}
const profiles = [
  ['Android TV', json('platforms/android-tv/src/androidTest/assets/ui-gaps.json'), json('platforms/android-tv/src/androidTest/assets/ui-choice-gaps.json')],
  ['LG webOS', json('platforms/webos/ui-gaps.json'), json('platforms/webos/ui-choice-gaps.json')],
];
for (const [, gaps, choices] of profiles) {
  validateUiGaps(gaps, controls);
  validateUiChoiceGaps(choices, controls, gaps);
  for (const change of [g => { g.id = 'unknown.control'; }, g => { g.reason = ''; }, g => { g.state = 'supported'; }]) {
    const modified = structuredClone(gaps); change(modified[0]);
    assert.throws(() => validateUiGaps(modified, controls), /Invalid UI gap/);
  }
  assert.throws(() => validateUiGaps([...gaps, gaps[0]], controls), /Invalid UI gap/);
}
const previewUpdateGaps = json('site/src/screens/about-update-gaps.json');
validateUiGaps(previewUpdateGaps, controls);
assert.equal(previewUpdateGaps.find(gap => gap.id === 'about.auto-updates')?.state, 'os-unsupported');

const choiceGap = {id: 'display.digits', state: 'unimplemented', values: ['auto'], reason: 'Missing automatic mode.'};
validateUiChoiceGaps([choiceGap], controls, []);
for (const change of [g => { g.values = []; }, g => { g.values = ['unknown']; }, g => { g.values.push(g.values[0]); }]) {
  const modified = structuredClone(choiceGap); change(modified);
  assert.throws(() => validateUiChoiceGaps([modified], controls, []), /Invalid UI choice gap/);
}
profiles.push(['Phone', phone.layout.gaps, phone.layout.choiceGaps]);
profiles.push(['Android phone', phone.layout.platforms['android-phone'].gaps], ['iPhone', phone.layout.platforms.iphone.gaps]);
const projected = resolvePhoneUi(controls, phone);
const phoneControl = id => projected.controls.find(c => c.id === id);
assert.equal(phoneControl('appearance.preset').component, 'carousel');
assert.deepEqual(phoneControl('display.clock').choices, ['system', '12', '24']);
assert.ok(phoneControl('appearance.background').choices.includes('plain'));
assert.deepEqual(phoneControl('appearance.background').choices, uiChoices(controls.find(c => c.id === 'appearance.background'))
  .map(id => id === 'solid' ? 'plain' : id));
assert.deepEqual(projected.appearanceRows.map(row => row.component), ['carousel', 'disclosure', 'carousel', 'carousel', 'disclosure', 'button', 'button']);
for (const [id, source] of [['prayer.location', 'cities'], ['reminders.voice', 'voices'], ['radio.station', 'stations']]) {
  assert.deepEqual(uiChoices(controls.find(c => c.id === id)), json('shared/data/' + source + '.json').map(c => c.id));
}
assert.equal(read('shared/core/src/commonMain/kotlin/tv/miqat/core/UiCatalog.kt'), renderUiCatalog(tvCatalog(controls, json('shared/data/tv-ui-contract.json'))));
assert.equal(read('docs/UI-GAPS.md'), renderUiGaps(profiles));
console.log('PASS: semantic UI catalog, bilingual label references, explicit gap reasons and generated core/report.');
