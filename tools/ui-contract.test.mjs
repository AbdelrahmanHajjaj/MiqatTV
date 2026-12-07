import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { effectivePhoneGaps, phoneGapReport, phoneGapStates, readUiStorageSchema, resolvePhoneUi, resolveUiNumberBounds, validateUiContract, validateUiGaps, validateUiChoiceGaps, uiChoices, uiStorageSchemaPath, renderUiCatalog, renderUiGaps, sharedUiMethodName } from './ui-contract.mjs';
import { renderAndroidBindings } from './ui-enforcement-android.mjs';
import { renderIOSSharedUi } from './ui-enforcement-ios.mjs';
import { indexedText } from './strings.mjs';
import './ui-gap-approvals.test.mjs';

const read = path => readFileSync(new URL('../' + path, import.meta.url), 'utf8');
const json = path => JSON.parse(read(path));
const controls = json('shared/data/ui-contract.json'), strings = json('shared/data/strings.json');
validateUiContract(controls, strings);
const storage = readUiStorageSchema(path => {
  assert.equal(path, uiStorageSchemaPath);
  return json(path);
});
assert.deepEqual(storage.prayers, ['fajr', 'sunrise', 'dhuhr', 'asr', 'maghrib', 'isha']);
assert.deepEqual(storage.prayerModes, ['off', 'notification', 'adhan', 'vibration', 'silent']);
const definition = id => controls.find(control => control.id === id);
for (const [id, key, additional] of [
  ['appearance.cycle', 'appearanceCycleChoices', '45'],
  ['reminders.before', 'remindChoices', '40'],
  ['reminders.close', 'callCloseChoices', '15'],
]) {
  const expandedControls = controls.map(control => control.id === id
    ? {...control, choices: [...control.choices, additional]} : control);
  const reordered = controls.map(control => control.id === id
    ? {...control, choices: [control.choices[1], control.choices[0], ...control.choices.slice(2)]} : control);
  const error = {message: 'Invalid bilingual picker labels: ' + id};
  assert.throws(() => validateUiContract(reordered, strings), error);
  assert.throws(() => validateUiContract(expandedControls, strings), error);
  const appendChoice = label => ({...strings, [key]: {choices: [...strings[key].choices, label]}});
  const label = {value: additional, en: additional + ' min'};
  assert.throws(() => validateUiContract(expandedControls, appendChoice(label)), error);
  const expandedStrings = appendChoice({...label, ar: additional + ' دقيقة'});
  const swap = ([first, second, ...rest]) => [second, first, ...rest];
  const indexed = indexedText(strings[key]);
  assert.throws(() => validateUiContract(controls, {...strings, [key]: {...indexed, en: swap(indexed.en)}}), error);
  if (id === 'appearance.cycle') {
    validateUiContract(expandedControls, expandedStrings);
  } else {
    const fixed = {message: 'Unsupported fixed reminder picker choices: ' + id};
    assert.throws(() => validateUiContract(reordered, {...strings, [key]: {choices: swap(strings[key].choices)}}), fixed);
    assert.throws(() => validateUiContract(expandedControls, expandedStrings), fixed);
  }
}
for (const [id, bounds] of [
  ['appearance.mihrab-opacity', [50, 100, 5]],
  ['appearance.lighting', [0, 100, 1]],
  ['offsets.fajr', [-30, 30, 1]],
  ['prayer.hijri', [-2, 2, 1]],
  ['prayer.facing', [0, 359, 5]],
  ['reminders.volume', [0, 100, 5]],
  ['display.size', [80, 150, 10]],
]) assert.deepEqual(resolveUiNumberBounds(definition(id), storage), bounds, id);
const revisedStorage = structuredClone(storage);
revisedStorage.ranges['mihrab-opacity'][1] = 95;
revisedStorage.ranges.percent[1] = 90;
revisedStorage.steps['appearance.lighting'] = 5;
revisedStorage.steps['reminders.volume'] = 10;
assert.deepEqual(resolveUiNumberBounds(definition('appearance.mihrab-opacity'), revisedStorage), [50, 95, 5]);
assert.deepEqual(resolveUiNumberBounds(definition('appearance.lighting'), revisedStorage), [0, 90, 5]);
assert.deepEqual(resolveUiNumberBounds(definition('reminders.volume'), revisedStorage), [0, 100, 5]);
assert.throws(() => resolveUiNumberBounds({id: 'fixture.number', range: 'constructor'}, storage), /Unknown UI number range/);
for (const change of [
  schema => { schema.prayers[0] = 'sunrise'; },
  schema => { schema.prayers[1] = 'noon'; },
  schema => { schema.prayerModes.pop(); },
  schema => { schema.prayerModes[0] = schema.prayerModes[1]; },
  schema => { schema.prayerModes[0] = 'not/a/mode'; },
  schema => { delete schema.ranges['mihrab-opacity']; },
  schema => { schema.ranges['prayer-offset'][0] = -29; },
  schema => { schema.ranges.percent[1] = 101.5; },
  schema => { schema.steps['prayer.facing'] = 0; },
]) {
  const invalid = structuredClone(storage);
  change(invalid);
  assert.throws(() => readUiStorageSchema(() => invalid), /Invalid UI storage/);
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
assert.throws(() => resolvePhoneUi(controls, {...phone, choiceGaps: [choiceGap]}),
  {message: 'Phone choice gap excludes the default: display.digits'});
const savedChoice = {...choiceGap, id: 'reminders.before', state: 'product-hidden', values: ['5']};
assert.throws(() => resolvePhoneUi(controls, {...phone, choiceGaps: [savedChoice]}),
  {message: 'Phone choice gap would change saved-value validation: reminders.before'});
for (const id of ['display.language', 'prayer.zone']) {
  const gap = {...choiceGap, id, values: ['system']};
  assert.throws(() => resolvePhoneUi(controls, {...phone, choiceGaps: [gap]}),
    {message: 'Unsupported phone choice gap: ' + id});
}
for (const change of [g => { g.values = []; }, g => { g.values = ['unknown']; }, g => { g.values.push(g.values[0]); }]) {
  const modified = structuredClone(choiceGap); change(modified);
  assert.throws(() => validateUiChoiceGaps([modified], controls, []), /Invalid UI choice gap/);
}
profiles.push(...phoneGapReport(phone));
const splitId = 'device.home';
const otherGaps = gaps => gaps.filter(gap => gap.id !== splitId);
const withSplit = profile => ({...profile,
  shared: profile.shared.map(binding => binding.id === splitId ? {id: splitId} : binding),
  androidGaps: [...otherGaps(profile.androidGaps), {id: splitId, state: 'product-hidden', reason: 'Android fixture.'}],
  iosGaps: [...otherGaps(profile.iosGaps), {id: splitId, state: 'os-unsupported', reason: 'iPhone fixture.'}],
});
const split = withSplit(phone);
assert.deepEqual(withSplit(split), split);
for (const platform of ['android', 'ios']) {
  const profile = resolvePhoneUi(controls, split, platform);
  assert.ok(![...profile.controls, ...profile.actions].some(control => (control.semanticId ?? control.id) === splitId));
  assert.equal(effectivePhoneGaps(split, platform).find(gap => gap.id === splitId).reason,
    platform === 'ios' ? 'iPhone fixture.' : 'Android fixture.');
}
const [commonReport, androidReport, iphoneReport] = phoneGapReport(split);
assert.ok(!commonReport[1].some(gap => gap.id === splitId));
assert.equal(androidReport[1].find(gap => gap.id === splitId).state, 'product-hidden');
assert.equal(iphoneReport[1].find(gap => gap.id === splitId).state, 'os-unsupported');
const splitAndroid = Object.fromEntries(renderAndroidBindings(controls, effectivePhoneGaps(split, 'android'), phoneGapStates));
assert.ok(splitAndroid['DeclaredUiGaps.java'].includes('control.hidden("product-hidden", "Android fixture.")'));
assert.match(renderIOSSharedUi(controls, split), /id: "device\.home", state: "os-unsupported",\s*reason: "iPhone fixture\."/);
assert.throws(() => resolvePhoneUi(controls, {...split, iosGaps: otherGaps(split.iosGaps)}), /Both phone platforms/);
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
