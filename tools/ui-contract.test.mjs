import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { indexedPhoneStrings, resolvePhoneUi, validateUiContract, validateUiGaps, validateUiChoiceGaps, uiChoices, renderUiCatalog, renderUiGaps, sharedUiMethodName } from './ui-contract.mjs';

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
  validateUiContract([picker], {...strings, [key]: translated});
  const reverseTogether = () => validateUiContract([reversed], {...strings, [key]: {choices: [...translated.choices].reverse()}});
  if (id === 'appearance.cycle') {
    reverseTogether();
    const overflow = [...translated.choices, {value: '35792', ar: '35792', en: '35792'}];
    assert.throws(() => validateUiContract([{...picker, choices: overflow.map(row => row.value)}],
      {...strings, [key]: {choices: overflow}}));
  } else assert.throws(reverseTogether, /Fixed reminder picker order/);
  const last = translated.choices.at(-1);
  const project = values => indexedPhoneStrings({[key]: translated}, [{semanticId: id, choices: values}])[key];
  assert.deepEqual(project([last.value]), {ar: [last.ar], en: [last.en]});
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
const sharedVolume = controls.find(c => c.id === 'reminders.volume');
const phoneVolume = resolvePhoneUi(controls, phone).controls.find(c => c.id === sharedVolume.id);
assert.deepEqual([phoneVolume.minimum, phoneVolume.maximum, phoneVolume.step], sharedVolume.bounds);
assert.equal(phoneVolume.label, sharedVolume.label);
assert.throws(() => resolvePhoneUi(controls, {...phone, shared: phone.shared.filter(binding => binding.id !== sharedVolume.id)}),
  /requires one phone binding/);
const gaps = phone.shared.map(binding => binding.id === sharedVolume.id
  ? {id: binding.id, state: 'unimplemented', reason: 'No phone playback implementation.'} : binding);
assert.equal(resolvePhoneUi(controls, {...phone, shared: gaps}).controls.some(c => c.id === sharedVolume.id), false);
assert.throws(() => resolvePhoneUi(controls, {...phone, shared: phone.shared.map(binding =>
  binding.id === sharedVolume.id ? {...binding, step: 10} : binding)}), /Invalid phone shared UI binding/);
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
const choiceGap = {id: 'display.digits', state: 'unimplemented', values: ['auto'], reason: 'Missing automatic mode.'};
validateUiChoiceGaps([choiceGap], controls, []);
for (const change of [g => { g.values = []; }, g => { g.values = ['unknown']; }, g => { g.values.push(g.values[0]); }]) {
  const modified = structuredClone(choiceGap); change(modified);
  assert.throws(() => validateUiChoiceGaps([modified], controls, []), /Invalid UI choice gap/);
}
profiles.push(['Phone', phone.shared.filter(binding => binding.state), phone.choiceGaps]);
profiles.push(['Android phone', phone.androidGaps], ['iPhone', phone.iosGaps]);
const projected = resolvePhoneUi(controls, phone);
const phoneControl = id => projected.controls.find(c => c.id === id);
assert.equal(phoneControl('appearance.preset').component, 'carousel');
assert.deepEqual(phoneControl('display.clock').choices, ['system', '12', '24']);
assert.ok(phoneControl('appearance.background').choices.includes('plain'));
assert.deepEqual(phoneControl('appearance.background').choices, uiChoices(controls.find(c => c.id === 'appearance.background'))
  .map(id => id === 'solid' ? 'plain' : id));
assert.deepEqual(projected.appearanceRows.map(row => row.component), ['carousel', 'disclosure', 'carousel', 'carousel', 'button']);
for (const [id, source] of [['prayer.location', 'cities'], ['reminders.voice', 'voices'], ['radio.station', 'stations']]) {
  assert.deepEqual(uiChoices(controls.find(c => c.id === id)), json('shared/data/' + source + '.json').map(c => c.id));
}
assert.equal(read('shared/core/src/commonMain/kotlin/tv/miqat/core/UiCatalog.kt'), renderUiCatalog(controls));
assert.equal(read('docs/UI-GAPS.md'), renderUiGaps(profiles));
console.log('PASS: semantic UI catalog, bilingual label references, explicit gap reasons and generated core/report.');
