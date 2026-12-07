import assert from 'node:assert/strict';
import { execFileSync, spawnSync } from 'node:child_process';
import { existsSync, mkdirSync, mkdtempSync, readFileSync, realpathSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { androidPhoneChoiceMigrationsPath, migrateAndroidPhoneChoice, validateAndroidPhoneChoiceMigrations } from './android-phone-choice-migrations.mjs';
import { effectivePhoneGaps, readUiChoiceSources, readUiStorageSchema, savedPhoneChoices, uiStorageSchemaPath } from './ui-contract.mjs';
import { checkGapApprovals, readGapCatalog, validateGapApprovals } from './ui-gap-approvals.mjs';

const id = 'display.digits', reason = 'Fixture gap.';
const gap = state => ({id, state, reason});
const choice = (state, values) => ({...gap(state), values});
const approval = (platform, decision, controlId = id) =>
  ({platform, id: controlId, decision, date: '2025-01-14', approver: 'AbdelrahmanHajjaj'});
const hidden = 'os-unsupported', product = 'product-hidden';
const appearance = JSON.parse(readFileSync(new URL('../shared/design/appearance.json', import.meta.url)));
const base = {controls: [{id}], phone: {version: 18, shared: [gap(hidden)], androidGaps: [], iosGaps: [], choiceGaps: []},
  storageSchema: readUiStorageSchema(), androidMigrations: [],
  paletteChoices: {colorRoles: appearance.colors, surfaces: appearance.surfaces},
  androidTv: [[], []], webos: [[], []]};
const split = {...base, phone: {...base.phone, shared: [{id}], androidGaps: [gap(product)], iosGaps: [gap(hidden)]}};
const approveSplit = [approval('android-phone', product), approval('iphone', hidden)];
const check = (after, records, before = base, previous = []) =>
  validateGapApprovals(after, records, {catalog: before, records: previous});

check(base, []);
check(split, approveSplit);
for (const platform of ['android-phone', 'iphone']) {
  assert.throws(() => check(split, approveSplit.filter(record => record.platform !== platform)), /Missing owner/);
}
assert.throws(() => check(split, [...approveSplit, approveSplit[0]]), /duplicate owner/);
for (const change of [{id: 'unknown.id'}, {platform: 'all'}, {decision: 'unimplemented'},
  {date: '2025-02-30'}, {date: '2025-2-3'}, {approver: 'someone-else'}, {approvalRef: 'external'}]) {
  assert.throws(() => check(split, [{...approveSplit[0], ...change}, approveSplit[1]]), /decision|approval/);
}
check(split, [{...approveSplit[0], date: '2400-02-29'}, approveSplit[1]]);
const bound = {...base, phone: {...base.phone, shared: [{id, section: 'display'}]}};
assert.throws(() => check(bound, []), /Missing owner/);
check(bound, [approval('android-phone', 'bound'), approval('iphone', 'bound')]);
assert.throws(() => check(base, [], bound), /Missing owner/);
check(base, [approval('android-phone', hidden), approval('iphone', hidden)], bound);
check({...base, phone: {...base.phone, shared: [{...gap(hidden), reason: 'Reworded.'}]}}, []);
const removed = {...base, controls: [], phone: {...base.phone, shared: []}};
const removalRecords = [approval('android-phone', 'removed'), approval('iphone', 'removed')];
assert.throws(() => check(removed, []), /Missing owner/);
check(removed, removalRecords);
check(removed, removalRecords, removed, removalRecords);
check(removed, [], bound);
assert.throws(() => check(removed, [approval('android-tv', 'removed')], bound, [approval('android-tv', 'bound')]),
  {message: 'Unknown removed UI control: android-tv/' + id});
assert.throws(() => check(base, [{...approval('iphone', 'removed'), id: 'unknown.id'}]), /Unknown removed/);
assert.throws(() => check(split, [], split, approveSplit), /Missing owner/);
check(bound, [], bound, [approval('iphone', 'bound')]);
const stored = {...bound, phone: {...bound.phone, shared: [{id, section: 'display', default: 'auto'}]}};
assert.throws(() => check(split, approveSplit, stored),
  {message: 'Phone UI gap would remove a saved setting: android-phone/' + id});
assert.throws(() => check(removed, [approval('android-phone', 'removed'), approval('iphone', 'removed')], stored),
  {message: 'Phone UI gap would remove a saved setting: android-phone/' + id});
const generatedDigits = {...stored, controls: [{id, kind: 'choice', choices: ['auto', 'western']}]};
const nativeDigits = {...generatedDigits, phone: {...generatedDigits.phone,
  shared: [{id, section: 'display', native: true}]}};
assert.throws(() => check(nativeDigits, [], generatedDigits),
  {message: 'Phone generated setting requires a settings migration: android-phone/display.digits'});
assert.throws(() => check(generatedDigits, [], nativeDigits),
  {message: 'Phone generated setting requires a settings migration: android-phone/display.digits'});
check({...generatedDigits, phone: {...generatedDigits.phone,
  shared: [{id, section: 'display', default: 'western'}]}}, [], generatedDigits);
const hiddenDigits = {...base, phone: {...base.phone, version: 18}};
const openedDigits = {...generatedDigits, phone: {...generatedDigits.phone, version: 18}};
const openedApprovals = [approval('android-phone', 'bound'), approval('iphone', 'bound')];
assert.throws(() => check(openedDigits, openedApprovals, hiddenDigits),
  {message: 'New Android phone setting requires a settings migration: android-phone/display.digits'});
const migratedDigits = {...openedDigits, phone: {...openedDigits.phone, version: 19,
  shared: [{...openedDigits.phone.shared[0], since: 19}]}};
check(migratedDigits, openedApprovals, hiddenDigits);
assert.throws(() => check({...migratedDigits, phone: {...migratedDigits.phone,
  shared: [{...migratedDigits.phone.shared[0], since: 18}]}}, openedApprovals, hiddenDigits),
  {message: 'New Android phone setting requires a settings migration: android-phone/display.digits'});
assert.throws(() => check({...openedDigits, phone: {...openedDigits.phone,
  shared: [{...openedDigits.phone.shared[0], since: 2}]}}, [], openedDigits),
  {message: 'Phone setting history requires a settings migration: android-phone/display.digits'});
const backgroundId = 'appearance.home-background';
const oldBackground = {id: backgroundId, kind: 'toggle', default: 'true', since: 5};
const backgroundControl = {...base, controls: [], phone: {...base.phone,
  version: 18, controls: [oldBackground], shared: []}};
const sharedBackground = {...backgroundControl, controls: [{id: backgroundId, kind: 'toggle'}],
  phone: {...backgroundControl.phone, controls: [],
    shared: [{id: backgroundId, default: 'true', since: 5}]}};
check(sharedBackground, [], backgroundControl);
assert.throws(() => check({...sharedBackground, phone: {...sharedBackground.phone,
  shared: [{id: backgroundId, default: 'true', since: 18}]}}, [], backgroundControl),
  {message: 'Phone setting history requires a settings migration: android-phone/appearance.home-background'});

const nativeAndroidKeys = {
  'prayer.location': 1, 'prayer.latitude': 1, 'prayer.longitude': 1, 'prayer.location-ready': 1,
  'audio.custom.default': 2, 'audio.custom.fajr': 2, 'audio.custom.dhuhr': 2, 'audio.custom.asr': 2,
  'audio.custom.maghrib': 2, 'audio.custom.isha': 2, 'appearance.custom-palette': 18,
};
for (const [nativeId, since] of Object.entries(nativeAndroidKeys)) {
  const withNativeCollision = {...backgroundControl, phone: {...backgroundControl.phone, version: 19,
    controls: [...backgroundControl.phone.controls, {...oldBackground, id: nativeId, since: 19}]}};
  const error = {message: 'Android phone setting collides with native storage since version ' + since + ': ' + nativeId};
  assert.throws(() => check(withNativeCollision, [], backgroundControl), error);
  assert.throws(() => validateGapApprovals(withNativeCollision, []), error);
}
const aliasedNativeCollision = {...sharedBackground, phone: {...sharedBackground.phone, version: 19,
  shared: [{...sharedBackground.phone.shared[0], storageId: 'prayer.latitude', since: 19}]}};
assert.throws(() => check(aliasedNativeCollision, [], backgroundControl),
  /collides with native storage since version 1: prayer.latitude/);
const recordingNamespaceCollision = {...backgroundControl, phone: {...backgroundControl.phone, version: 19,
  controls: [{...oldBackground, id: 'audio.custom.future', since: 19}]}};
assert.throws(() => check(recordingNamespaceCollision, [], backgroundControl),
  /reserved for native storage: audio.custom.future/);

const lightingId = 'appearance.lighting';
const lighting = {...stored, controls: [{id: lightingId, kind: 'number', range: 'percent'}],
  phone: {...stored.phone, shared: [{id: lightingId, default: '35', since: 15}]}};
const withLightingBounds = bounds => ({...lighting, controls: [{id: lightingId, kind: 'number', bounds}]});
const lightingMigration = {message: 'Phone saved numbers require a settings migration: android-phone/appearance.lighting'};
assert.throws(() => check(withLightingBounds([1, 100, 1]), [], lighting), lightingMigration);
assert.throws(() => check(withLightingBounds([0, 100, 10]), [], withLightingBounds([0, 100, 5])), lightingMigration);
assert.throws(() => check(withLightingBounds([-1, 101, 3]), [], withLightingBounds([0, 100, 5])), lightingMigration);
check(withLightingBounds([0, 110, 1]), [], withLightingBounds([0, 100, 5]));
const mihrabId = 'appearance.mihrab-opacity';
const mihrab = {...lighting, controls: [{id: mihrabId, kind: 'number', range: 'mihrab-opacity'}],
  phone: {...lighting.phone, shared: [{id: mihrabId, default: '75'}]}};
const mihrabStorage = {...mihrab.storageSchema, ranges: {...mihrab.storageSchema.ranges, 'mihrab-opacity': [50, 95]}};
assert.throws(() => check({...mihrab, storageSchema: mihrabStorage}, [], mihrab),
  {message: 'Phone saved numbers require a settings migration: android-phone/' + mihrabId});
assert.throws(() => check({...mihrab, storageSchema: {...mihrab.storageSchema, steps: {[mihrabId]: 10}}}, [], mihrab),
  {message: 'Phone saved numbers require a settings migration: android-phone/' + mihrabId});
check(mihrab, [], {...mihrab, storageSchema: mihrabStorage});
const iosOnly = (id, kind, constraints) => ({...stored, controls: [{id, kind, ...constraints}],
  phone: {...stored.phone, shared: [{id, default: '0'}], androidGaps: [{id, state: hidden, reason}]}});
const hijriId = 'prayer.hijri';
const iphoneHijri = iosOnly(hijriId, 'number', {range: 'hijri-offset'});
const widenHijri = {...iphoneHijri, storageSchema: {...iphoneHijri.storageSchema,
  ranges: {...iphoneHijri.storageSchema.ranges, 'hijri-offset': [-3, 3]}}};
const hijriBounds = {message: 'iPhone numeric editor can save values the settings reader rejects: ' + hijriId};
assert.throws(() => check(widenHijri, [], iphoneHijri), hijriBounds);
assert.throws(() => validateGapApprovals(widenHijri, []), hijriBounds);
check(iosOnly(hijriId, 'number', {bounds: [-1, 2, 1]}), [], iphoneHijri);
for (const offset of ['fajr', 'sunrise', 'dhuhr', 'asr', 'maghrib', 'isha']) {
  const id = 'offsets.' + offset;
  const previous = iosOnly(id, 'number', {range: 'prayer-offset'});
  assert.throws(() => check(iosOnly(id, 'number', {bounds: [-31, 30, 1]}), [], previous),
    {message: 'iPhone numeric editor can save values the settings reader rejects: ' + id});
  check(iosOnly(id, 'number', {bounds: [-30, 30, 5]}), [], previous);
}
const iphoneLighting = iosOnly(lightingId, 'number', {range: 'percent'});
assert.throws(() => check(iosOnly(lightingId, 'number', {bounds: [0, 95, 1]}), [], iphoneLighting),
  {message: 'Phone saved numbers require a settings migration: iphone/' + lightingId});
assert.throws(() => check(iosOnly(lightingId, 'number', {bounds: [-1, 100, 1]}), [], iphoneLighting),
  {message: 'iPhone numeric editor can save values the settings reader rejects: ' + lightingId});
check(iosOnly(lightingId, 'number', {bounds: [0, 100, 5]}), [], iphoneLighting);
const iphoneMihrab = iosOnly(mihrabId, 'number', {range: 'mihrab-opacity'});
assert.throws(() => check({...iphoneMihrab, storageSchema: mihrabStorage}, [], iphoneMihrab),
  {message: 'Phone saved numbers require a settings migration: iphone/' + mihrabId});
assert.throws(() => check(iosOnly(mihrabId, 'number', {bounds: [50, 100, 1]}), [], iphoneMihrab),
  {message: 'iPhone numeric editor can save values the settings reader rejects: ' + mihrabId});
const iosVolume = 'reminders.volume';
assert.throws(() => check(iosOnly(iosVolume, 'number', {bounds: [0, 105, 5]}), [],
  iosOnly(iosVolume, 'number', {bounds: [0, 100, 5]})),
  {message: 'iPhone numeric editor can save values the settings reader rejects: ' + iosVolume});

const standaloneDuration = (maximum, step = 30) => ({...base,
  phone: {...base.phone, controls: [{id: 'reminders.duration', kind: 'number', minimum: 0, maximum, step, default: '0'}]}});
const durationError = {message: 'Android numeric editor can save values the settings reader rejects: reminders.duration'};
assert.throws(() => check(standaloneDuration(630), [], standaloneDuration(600)), durationError);
assert.throws(() => check(standaloneDuration(610), [], standaloneDuration(600)),
  {message: 'Invalid Android phone numeric bounds: reminders.duration'});
assert.throws(() => validateGapApprovals(standaloneDuration(600, 15), []), durationError);
check(standaloneDuration(600), [], standaloneDuration(570));
const newNumber = ([minimum, maximum, step]) => ({...base,
  phone: {...base.phone, version: 19, controls: [{id: 'fixture.number', kind: 'number', since: 19,
    minimum, maximum, step, default: '0'}]}});
check(newNumber([0, 2147483647, 1]), []);
for (const bounds of [[0, 2147483648, 1], [-2147483649, 0, 1], [0, 200, 2147483648], [-1073741824, 1073741824, 1],
  [0, 11, 5]]) {
  const error = {message: 'Invalid Android phone numeric bounds: fixture.number'};
  assert.throws(() => check(newNumber(bounds), []), error);
  assert.throws(() => validateGapApprovals(newNumber(bounds), []), error);
}
for (const [field, perPrayer, reader, rejected] of [
  ['reminders.volume', false, [0, 100, 1], [0, 101, 1]],
  ['reminders.length-percent', false, [5, 100, 5], [5, 100, 1]],
  ['quiet.start', false, [0, 1439, 1], [0, 1440, 1]],
  ['quiet.end', false, [0, 1439, 1], [-1, 1439, 1]],
  ['fasting.eve-time', false, [0, 1439, 1], [0, 1440, 1]],
  ['fasting.suhoor-minutes', false, [0, 120, 1], [0, 125, 1]],
  ['before', true, [0, 60, 1], [0, 61, 1]],
  ['after', true, [0, 60, 1], [-1, 60, 1]],
  ['volume', true, [0, 100, 1], [0, 105, 1]],
  ['duration', true, [0, 600, 1], [0, 630, 1]],
  ['length-percent', true, [5, 100, 5], [5, 105, 5]],
  ['weekdays', true, [0, 127, 1], [0, 128, 1]],
]) {
  const id = perPrayer ? 'call.fajr.' + field : field;
  function numericEditor([minimum, maximum, step]) {
    const key = perPrayer ? {suffix: field} : {id: field};
    const control = {...key, kind: 'number', minimum, maximum, step, default: String(minimum)};
    return {...base, phone: {...base.phone, [perPrayer ? 'perPrayer' : 'controls']: [control]}};
  }
  const previous = numericEditor(reader);
  check(previous, [], previous);
  assert.throws(() => check(numericEditor(rejected), [], previous),
    {message: 'Android numeric editor can save values the settings reader rejects: ' + id});
}
for (const [id, storageId] of [['offsets.fajr', 'call.fajr.offset'], ['offsets.sunrise', 'prayer.sunrise-offset']]) {
  const androidOffset = {...base, controls: [{id, kind: 'number', range: 'prayer-offset'}],
    phone: {...base.phone, shared: [{id, storageId, default: '0'}], iosGaps: [{id, state: hidden, reason}]}};
  const widerEditor = {...androidOffset, controls: [{id, kind: 'number', bounds: [-30, 31, 1]}]};
  assert.throws(() => check(widerEditor, [], androidOffset),
    {message: 'Android numeric editor can save values the settings reader rejects: ' + storageId});
  check({...androidOffset, storageSchema: {...androidOffset.storageSchema,
    ranges: {...androidOffset.storageSchema.ranges, 'prayer-offset': [-35, 35]}}}, [], androidOffset);
}

const quiet = {id: 'quiet.mode', kind: 'choice', choices: ['off', 'vibration', 'silent'], default: 'silent', since: 2};
const prayerVolume = {suffix: 'volume', kind: 'number', minimum: 0, maximum: 100, step: 5, default: '70', since: 2};
const generatedLocal = {...base, controls: [{id: 'prayer.adhan-fajr'}],
  phone: {...base.phone, controls: [quiet], perPrayer: [prayerVolume], shared: []}};
assert.throws(() => check({...generatedLocal, phone: {...generatedLocal.phone,
  controls: [{...quiet, choices: ['vibration', 'silent']}]}}, [], generatedLocal),
  {message: 'Phone saved choices require a settings migration: android-phone/quiet.mode (off)'});
assert.throws(() => check({...generatedLocal, phone: {...generatedLocal.phone,
  perPrayer: [{...prayerVolume, minimum: 5}]}}, [], generatedLocal),
  {message: 'Phone saved numbers require a settings migration: android-phone/call.fajr.volume'});
const sunriseId = 'prayer.adhan-sunrise';
const withSunriseControl = {...generatedLocal, controls: [...generatedLocal.controls, {id: sunriseId}],
  phone: {...generatedLocal.phone, shared: [{id: sunriseId, state: hidden, reason}]}};
check(withSunriseControl, [approval('android-phone', hidden, sunriseId), approval('iphone', hidden, sunriseId)], generatedLocal);
const retiredQuiet = {...generatedLocal, phone: {...generatedLocal.phone, version: 19,
  controls: [{...quiet, choices: ['vibration', 'silent']}]}};
const migrateQuiet = {version: 19, id: quiet.id, from: 'off', to: 'silent'};
const migratedQuiet = {...retiredQuiet, androidMigrations: [migrateQuiet]};
check(migratedQuiet, [], generatedLocal);
assert.throws(() => check({...retiredQuiet, androidMigrations: [{...migrateQuiet, to: 'unknown'}]}, [], generatedLocal),
  /resolve to an accepted saved value: quiet.mode \(off\)/);
assert.throws(() => check({...retiredQuiet, androidMigrations: [{...migrateQuiet, from: 'mistyped'}]}, [], generatedLocal),
  /must replace a retired saved value in a newer version: quiet.mode/);
assert.throws(() => check({...retiredQuiet, androidMigrations: [{...migrateQuiet, version: 18}]}, [], generatedLocal),
  /must replace a retired saved value in a newer version: quiet.mode/);
assert.throws(() => check({...retiredQuiet, androidMigrations: [{...migrateQuiet, id: 'quiet.other'}]}, [], generatedLocal),
  /resolve to an accepted saved value: quiet.other/);
assert.throws(() => check({...migratedQuiet, androidMigrations: []}, [], migratedQuiet), /migration history cannot change/);
assert.throws(() => check({...migratedQuiet, androidMigrations: [{...migrateQuiet, to: 'vibration'}]}, [], migratedQuiet),
  /migration history cannot change/);
assert.throws(() => check({...generatedLocal, phone: {...generatedLocal.phone, version: 17}}, [], generatedLocal),
  /settings version cannot decrease/);
const quietNext = {...migratedQuiet, phone: {...migratedQuiet.phone, version: 20,
  controls: [{...quiet, choices: ['vibration'], default: 'vibration'}]},
  androidMigrations: [migrateQuiet, {version: 20, id: quiet.id, from: 'silent', to: 'vibration'}]};
check(quietNext, [], migratedQuiet);
const generatedChoiceId = 'fixture.choice';
const generatedChoice = (option, version, androidMigrations) => ({...generatedLocal,
  phone: {...generatedLocal.phone, version,
    controls: [{id: generatedChoiceId, kind: 'choice', default: 'kept', choices: ['kept', option]}]},
  androidMigrations,
});
const originalChoice = {version: 18, id: generatedChoiceId, from: 'original', to: 'retired'};
const retiredChoice = {version: 19, id: generatedChoiceId, from: 'retired', to: 'replacement'};
const olderGeneratedChoice = generatedChoice('retired', 18, [originalChoice]);
check(generatedChoice('replacement', 19, [originalChoice, retiredChoice]), [], olderGeneratedChoice);
assert.throws(() => check(generatedChoice('replacement', 19, [originalChoice, {...retiredChoice, to: 'missing'}]),
  [], olderGeneratedChoice), /resolve to an accepted saved value: fixture.choice/);
for (const [source, from, to, excluded] of [
  ['methods', 'FRANCE', 'EGYPTIAN', 'city-default'],
  ['themes', 'forest', 'mihrab', 'custom'],
]) {
  const before = {...generatedLocal, choiceSources: {[source]: [from, to, excluded]},
    phone: {...generatedLocal.phone, controls: [{id: generatedChoiceId, kind: 'choice', default: to, choices: source}]}};
  const after = {...before, choiceSources: {[source]: [to, excluded]}, phone: {...before.phone, version: 19}};
  const migration = {version: 19, id: generatedChoiceId, from, to};
  assert.throws(() => check(after, [], before),
    {message: 'Phone saved choices require a settings migration: android-phone/fixture.choice (' + from + ')'});
  check({...after, androidMigrations: [migration]}, [], before);
  assert.throws(() => check({...after, androidMigrations: [{...migration, to: excluded}]}, [], before),
    /resolve to an accepted saved value: fixture.choice/);
}
{
  const id = 'appearance.background', from = 'theme', to = 'plain';
  const backgrounds = [from, 'solid', 'daylight'];
  const before = {...generatedLocal, controls: [{id, kind: 'choice', choices: backgrounds}],
    choiceSources: {backgrounds}, phone: {...generatedLocal.phone,
      shared: [{id, section: 'appearance', default: to, choiceAliases: {solid: to}}],
      iosGaps: [{id, state: hidden, reason}],
      controls: [{id: generatedChoiceId, kind: 'choice', default: to, choices: 'backgrounds'}]}};
  const sharedMigration = {version: 19, id, from, to};
  const after = {...before, controls: [{...before.controls[0], choices: backgrounds.filter(value => value !== from)}],
    phone: {...before.phone, version: 19}, androidMigrations: [sharedMigration]};
  const localMigration = {...sharedMigration, id: generatedChoiceId};
  assert.throws(() => check(after, [], before),
    {message: 'Phone saved choices require a settings migration: android-phone/fixture.choice (theme)'});
  check({...after, androidMigrations: [sharedMigration, localMigration]}, [], before);
  assert.throws(() => check({...after, androidMigrations: [sharedMigration, {...localMigration, to: 'solid'}]}, [], before),
    /resolve to an accepted saved value: fixture.choice/);
}
const highLatitudeId = 'prayer.high-latitude';
const highLatitude = {...generatedLocal, phone: {...generatedLocal.phone,
  controls: [{id: highLatitudeId, kind: 'choice', choices: ['middle', 'seventh', 'angle'], default: 'middle'}]}};
const migrateHighLatitude = (id, to) => ({...highLatitude, phone: {...highLatitude.phone, version: 19,
  controls: [{...highLatitude.phone.controls[0], id, choices: [...new Set(['middle', 'angle', to])]}]},
  androidMigrations: [{version: 19, id, from: 'seventh', to}]});
check(migrateHighLatitude(highLatitudeId, 'middle'), [], highLatitude);
check(migrateHighLatitude(highLatitudeId, 'angle'), [], highLatitude);
assert.throws(() => check(migrateHighLatitude(highLatitudeId, 'one_seventh'), [], highLatitude),
  /resolve to an accepted saved value: prayer.high-latitude \(seventh\)/);
const unknownChoiceMigration = {...migrateHighLatitude(highLatitudeId, 'angle'),
  androidMigrations: [{version: 19, id: 'prayer.unrecognized-mode', from: 'seventh', to: 'angle'}]};
assert.throws(() => validateGapApprovals(unknownChoiceMigration, []),
  /resolve to an accepted saved value: prayer.unrecognized-mode \(seventh\)/);
const schoolId = 'prayer.asr';
const schools = ['shafi', 'hanafi'];
const schoolCatalog = {...generatedLocal, phone: {...generatedLocal.phone,
  controls: [{id: schoolId, kind: 'choice', choices: schools, default: 'shafi'}]}};
for (const from of schools) {
  const to = schools.find(school => school !== from);
  const retirement = {...schoolCatalog, phone: {...schoolCatalog.phone, version: 19,
    controls: [{id: schoolId, kind: 'choice', choices: [to], default: to}]},
  androidMigrations: [{version: 19, id: schoolId, from, to}]};
  assert.throws(() => check(retirement, [], schoolCatalog),
    {message: 'Android city selection requires saved choices: prayer.asr (' + from + ')'});
}
for (const [indexes, index] of [['prayers', 2], ['prayerModes', 1]]) {
  const order = [...generatedLocal.storageSchema[indexes]];
  [order[index], order[index + 1]] = [order[index + 1], order[index]];
  assert.throws(() => check({...generatedLocal, storageSchema: {...generatedLocal.storageSchema, [indexes]: order}},
    [], generatedLocal), {message: 'Android phone settings must preserve runtime indices: ' + indexes});
}
const unsupportedMode = {...generatedLocal, phone: {...generatedLocal.phone, version: 19,
  perPrayer: [{suffix: 'mode', kind: 'choice', choices: ['adhan', 'notification', 'silent', 'tone']}]},
  androidMigrations: [{version: 19, id: 'call.fajr.mode', from: 'off', to: 'tone'}]};
assert.throws(() => validateGapApprovals(unsupportedMode, []),
  {message: 'Android prayer mode rejected by its settings reader: call.fajr.mode (tone)'});
const androidPrayers = generatedLocal.storageSchema.prayers.filter(prayer => prayer !== 'sunrise');
const prayerEditorModes = ['adhan', 'notification', 'silent'];
const legacyPrayerMode = {suffix: 'mode', kind: 'choice', choices: [...prayerEditorModes, 'off', 'vibration'],
  default: 'adhan'};
const previousPrayerMode = {...generatedLocal, phone: {...generatedLocal.phone, perPrayer: [legacyPrayerMode]}};
for (const defaultMode of ['adhan', 'tone']) {
  const unknown = {...previousPrayerMode, phone: {...previousPrayerMode.phone,
    perPrayer: [{...legacyPrayerMode, choices: [...legacyPrayerMode.choices, 'tone'], default: defaultMode}]}};
  const error = {message: 'Android prayer mode rejected by its settings reader: call.fajr.mode (tone)'};
  assert.throws(() => validateGapApprovals(unknown, []), error);
  assert.throws(() => check(unknown, [], previousPrayerMode), error);
}
const migratePrayerMode = (from, to) => ({...previousPrayerMode, phone: {...previousPrayerMode.phone, version: 19,
  perPrayer: [{...legacyPrayerMode, choices: legacyPrayerMode.choices.filter(mode => mode !== from), default: to}]},
  androidMigrations: androidPrayers.map(prayer => ({version: 19, id: 'call.' + prayer + '.mode', from, to}))});
check(migratePrayerMode('off', 'adhan'), [], previousPrayerMode);
check(migratePrayerMode('vibration', 'silent'), [], previousPrayerMode);
for (const mode of prayerEditorModes)
  assert.throws(() => check(migratePrayerMode(mode, 'off'), [], previousPrayerMode),
    {message: 'Android prayer mode editor requires saved choices: call.fajr.mode (' + mode + ')'});
const weekdayEditorModes = [...prayerEditorModes, 'inherit'];
const weekdayControls = Array.from({length: 7}, (_, day) =>
  ({suffix: 'day-' + day + '-sound', kind: 'choice', choices: [...weekdayEditorModes, 'off'], default: 'inherit', since: 4}));
const previousWeekdays = {...generatedLocal, phone: {...generatedLocal.phone, perPrayer: weekdayControls}};
const unknownWeekday = {...previousWeekdays, phone: {...previousWeekdays.phone, perPrayer: weekdayControls.map(control =>
  control.suffix === 'day-3-sound' ? {...control, choices: [...control.choices, 'tone']} : control)}};
assert.throws(() => validateGapApprovals(unknownWeekday, []),
  {message: 'Android prayer mode rejected by its settings reader: call.fajr.day-3-sound (tone)'});
const migrateWeekday = (suffix, from, to) => ({...previousWeekdays, phone: {...previousWeekdays.phone, version: 19,
  perPrayer: weekdayControls.map(control => control.suffix === suffix ? {...control,
    choices: [...new Set([...control.choices.filter(value => value !== from), to])],
    default: control.default === from ? to : control.default} : control)},
  androidMigrations: androidPrayers.map(prayer => ({version: 19, id: 'call.' + prayer + '.' + suffix, from, to}))});
for (const {suffix} of weekdayControls) {
  check(migrateWeekday(suffix, 'off', 'inherit'), [], previousWeekdays);
  for (const mode of weekdayEditorModes) {
    const retirement = migrateWeekday(suffix, mode, mode === 'inherit' ? 'adhan' : 'inherit');
    const error = {message: 'Android weekday override editor requires saved choices: call.fajr.' + suffix + ' (' + mode + ')'};
    assert.throws(() => check(retirement, [], previousWeekdays), error);
    assert.throws(() => validateGapApprovals(retirement, []), error);
  }
}
assert.throws(() => check(migrateWeekday('day-0-sound', 'off', 'tone'), [], previousWeekdays),
  {message: 'Android prayer mode rejected by its settings reader: call.fajr.day-0-sound (tone)'});
const themeId = 'appearance.theme';
const invalidThemeMigration = {...retiredQuiet, phone: {...retiredQuiet.phone,
  controls: [{id: themeId, kind: 'choice', choices: ['daylight', 'custom']}]},
  androidMigrations: [{version: 19, id: themeId, from: 'old-theme', to: 'custom'}]};
assert.throws(() => validateGapApprovals(invalidThemeMigration, []),
  {message: 'Android phone choice migration must resolve to an accepted saved value: appearance.theme (old-theme)'});
const presetId = 'appearance.preset';
const appearanceWriters = {...generatedLocal, phone: {...generatedLocal.phone,
  controls: [{id: themeId, kind: 'choice', choices: ['mihrab', 'forest', 'custom'], default: 'mihrab'},
    {id: presetId, kind: 'choice', choices: ['mihrab', 'forest'], default: 'mihrab', since: 12}]},
choiceSources: {themes: ['mihrab', 'forest', 'custom'], presets: ['mihrab', 'forest']}};
const retireAppearance = (from, keys) => ({...appearanceWriters, phone: {...appearanceWriters.phone, version: 19,
  controls: appearanceWriters.phone.controls.map(control => keys.includes(control.id)
    ? {...control, choices: control.choices.filter(value => value !== from)} : control)},
androidMigrations: keys.map(id => ({version: 19, id, from, to: 'mihrab'}))});
for (const from of ['forest', 'custom'])
  assert.throws(() => check(retireAppearance(from, [themeId]), [], appearanceWriters),
    {message: 'Android appearance editor requires saved choices: appearance.theme (' + from + ')'});
check(retireAppearance('forest', [themeId, presetId]), [], appearanceWriters);

const methodId = 'prayer.method', backgroundStorageId = 'appearance.background';
const methodChoice = {id: methodId, kind: 'choice', choices: ['city-default', 'EGYPTIAN', 'UMM_AL_QURA']};
const backgroundChoice = {id: backgroundStorageId, kind: 'choice', choices: ['miqat_signature', 'plain', 'tea_hills'],
  default: 'tea_hills'};
const controlsPath = 'shared/data/ui-contract.json', profilePath = 'shared/data/phone-ui-contract.json';
const stringsPath = 'shared/data/strings.json';
const citiesPath = 'shared/data/cities.json', appearancePath = 'shared/design/appearance.json';
const forestPath = 'shared/design/assets/themes/forest.json';
const appearanceDesign = {defaultBackground: 'miqat_signature', proceduralBackgrounds: ['solid'], patterns: [],
  scenes: ['miqat_signature', 'tea_hills']};
const writerProfile = {...appearanceWriters.phone, shared: [{id: methodId, default: 'EGYPTIAN'}],
  iosGaps: [{id: methodId, state: hidden, reason}],
  controls: [...appearanceWriters.phone.controls, backgroundChoice]};
const writerFiles = {
  [controlsPath]: [methodChoice], [profilePath]: writerProfile,
  [stringsPath]: {},
  [uiStorageSchemaPath]: base.storageSchema, [androidPhoneChoiceMigrationsPath]: [],
  [citiesPath]: [{id: 'cairo', method: 'EGYPTIAN'}, {id: 'mecca', method: 'UMM_AL_QURA'}],
  'shared/data/methods.json': [{id: 'EGYPTIAN'}, {id: 'UMM_AL_QURA'}],
  'shared/data/voices.json': [], 'shared/data/stations.json': [],
  'shared/design/themes.json': ['mihrab', 'forest', 'custom'], [appearancePath]: appearanceDesign,
  [forestPath]: {background: 'solid'},
  'platforms/android-tv/src/androidTest/assets/ui-gaps.json': [],
  'platforms/android-tv/src/androidTest/assets/ui-choice-gaps.json': [],
  'platforms/webos/ui-gaps.json': [], 'platforms/webos/ui-choice-gaps.json': [],
};
function writerRevision(changes = {}) {
  const files = {...writerFiles, ...changes};
  return readGapCatalog(path => {
    assert.notEqual(files[path], undefined, 'Missing fixture recipe: ' + path);
    return files[path];
  });
}
const beforeWriters = writerRevision();
validateGapApprovals(beforeWriters, []);
const readCanonical = path => JSON.parse(readFileSync(new URL('../' + path, import.meta.url)));
const canonicalPickerCatalog = readGapCatalog(readCanonical);
const canonicalApprovalsPath = 'shared/data/ui-gap-approvals.json';
const canonicalApprovals = existsSync(new URL('../' + canonicalApprovalsPath, import.meta.url)) ? readCanonical(canonicalApprovalsPath) : [];
const checkPicker = catalog => check(catalog, canonicalApprovals, canonicalPickerCatalog, canonicalApprovals);
for (const [id, unsupported, name] of [
  [highLatitudeId, 'one_seventh', 'phone high-latitude'],
  [quiet.id, 'notification', 'Android quiet mode'],
]) {
  const profile = canonicalPickerCatalog.phone;
  const setting = profile.controls.find(control => control.id === id);
  const withSetting = change => readGapCatalog(path => path === profilePath
    ? {...profile, controls: profile.controls.map(control => control.id === id ? {...control, ...change} : control)}
    : readCanonical(path));
  for (const initial of setting.choices) checkPicker(withSetting({default: initial}));
  const choices = [...setting.choices, unsupported];
  for (const initial of [setting.default, unsupported]) {
    const altered = withSetting({choices, default: initial});
    const error = {message: 'Invalid ' + name + ' choice: ' + unsupported};
    assert.throws(() => checkPicker(altered), error);
    assert.throws(() => validateGapApprovals(altered, canonicalApprovals), error);
  }
  assert.throws(() => checkPicker(withSetting({default: unsupported})),
    {message: 'Invalid ' + name + ' default: ' + unsupported});
}
for (const [id, source] of [['appearance.theme', 'themes'], ['appearance.background', 'backgrounds']]) {
  const options = canonicalPickerCatalog.choiceSources[source];
  const withChoices = choices => readGapCatalog(path => path === controlsPath
    ? canonicalPickerCatalog.controls.map(control => control.id === id ? {...control, choices} : control)
    : readCanonical(path));
  checkPicker(withChoices([...options].reverse()));
  assert.throws(() => checkPicker(withChoices([...options, 'missing_art'])),
    {message: 'Android appearance choice is not available: ' + id + ' (missing_art)'});
}
for (const [id, key, additional] of [
  ['appearance.cycle', 'appearanceCycleChoices', '45'],
  ['reminders.before', 'remindChoices', '40'],
  ['reminders.close', 'callCloseChoices', '15'],
]) {
  const reorder = canonicalPickerCatalog.controls.map(control => control.id === id
    ? {...control, choices: [control.choices[1], control.choices[0], ...control.choices.slice(2)]} : control);
  assert.throws(() => checkPicker(readGapCatalog(path => path === controlsPath ? reorder : readCanonical(path))),
    {message: 'Invalid bilingual picker labels: ' + id});
  const controls = canonicalPickerCatalog.controls.map(control => control.id === id
    ? {...control, choices: [...control.choices, additional]} : control);
  const strings = readCanonical(stringsPath);
  const expanded = labels => readGapCatalog(path => {
    if (path === controlsPath) return controls;
    if (path === stringsPath) return {...strings, [key]: labels};
    return readCanonical(path);
  });
  assert.throws(() => checkPicker(expanded(strings[key])),
    {message: 'Invalid bilingual picker labels: ' + id});
  const appendChoice = () => checkPicker(expanded({choices: [...strings[key].choices,
    {value: additional, en: additional + ' min', ar: additional + ' دقيقة'}]}));
  if (id === 'appearance.cycle') {
    appendChoice();
  } else {
    const fixed = {message: 'Unsupported fixed reminder picker choices: ' + id};
    const swap = ([first, second, ...rest]) => [second, first, ...rest];
    assert.throws(() => readGapCatalog(path => {
      if (path === controlsPath) return reorder;
      if (path === stringsPath) return {...strings, [key]: {choices: swap(strings[key].choices)}};
      return readCanonical(path);
    }), fixed);
    assert.throws(appendChoice, fixed);
  }
}
const withoutCityMethod = {
  [controlsPath]: [{...methodChoice, choices: ['city-default', 'EGYPTIAN']}],
  [profilePath]: {...writerProfile, version: 19},
  [androidPhoneChoiceMigrationsPath]: [{version: 19, id: methodId, from: 'UMM_AL_QURA', to: 'EGYPTIAN'}],
};
assert.throws(() => check(writerRevision(withoutCityMethod), [], beforeWriters),
  {message: 'Android city selection requires saved choices: prayer.method (UMM_AL_QURA)'});
check(writerRevision({...withoutCityMethod, [citiesPath]: writerFiles[citiesPath].map(city =>
  ({...city, method: 'EGYPTIAN'}))}), [], beforeWriters);
check(writerRevision({
  [controlsPath]: [{...methodChoice, choices: ['city-default']}],
  [profilePath]: {...writerProfile, version: 19, shared: [{id: methodId, default: 'city-default'}]},
  [androidPhoneChoiceMigrationsPath]: ['EGYPTIAN', 'UMM_AL_QURA']
    .map(from => ({version: 19, id: methodId, from, to: 'city-default'})),
}), [], beforeWriters);
const locationId = 'prayer.location';
const savedCity = {id: 'leamingtonspa', method: 'EGYPTIAN'};
const knownCities = [...writerFiles[citiesPath], savedCity];
const locationDefinition = {id: locationId, kind: 'choice', choices: knownCities.map(city => city.id)};
const locationBinding = {id: locationId, native: true};
const cityRevision = cities => writerRevision({
  [controlsPath]: [methodChoice, locationDefinition],
  [profilePath]: {...writerProfile, shared: [...writerProfile.shared, locationBinding]},
  [citiesPath]: cities,
});
const beforeCities = cityRevision(knownCities);
const withoutSavedCity = cityRevision(writerFiles[citiesPath]);
assert.deepEqual(savedPhoneChoices(locationDefinition, locationBinding, withoutSavedCity.choiceSources),
  savedPhoneChoices(locationDefinition, locationBinding, beforeCities.choiceSources));
assert.throws(() => check(withoutSavedCity, [], beforeCities),
  {message: 'Android phone saved city IDs require a settings migration: leamingtonspa'});
check(cityRevision([...knownCities].reverse()), [], beforeCities);
const franceMethod = {...methodChoice, shared: true, label: 'method', choices: [...methodChoice.choices, 'FRANCE']};
const franceBinding = {id: methodId, section: 'calculation', default: 'EGYPTIAN'};
const franceProfile = {...writerProfile, iosGaps: [], shared: [franceBinding]};
const franceCatalog = writerRevision({
  [controlsPath]: [franceMethod],
  [profilePath]: franceProfile,
  'shared/data/methods.json': [...writerFiles['shared/data/methods.json'], {id: 'FRANCE'}],
});
const aliasedFrance = {...franceCatalog,
  controls: [{...franceMethod, choices: franceMethod.choices.map(value => value === 'FRANCE' ? 'france-renamed' : value)}],
  phone: {...franceProfile, shared: [{...franceBinding, choiceAliases: {'france-renamed': 'FRANCE'}}]},
};
for (const platform of ['android', 'ios'])
  for (const catalog of [franceCatalog, aliasedFrance])
    assert.ok(!effectivePhoneGaps(catalog.phone, platform).some(gap => gap.id === methodId));
const projectedMethods = catalog => savedPhoneChoices(catalog.controls[0], catalog.phone.shared[0], catalog.choiceSources).values;
assert.ok(projectedMethods(franceCatalog).includes('FRANCE'));
assert.deepEqual(projectedMethods(aliasedFrance), projectedMethods(franceCatalog));
validateGapApprovals(franceCatalog, []);
const methodRuntimeError = {message: 'Phone saved prayer method cannot resolve at runtime: FRANCE'};
assert.throws(() => check(aliasedFrance, [], franceCatalog), methodRuntimeError);
assert.throws(() => validateGapApprovals(aliasedFrance, []), methodRuntimeError);
const sharedPresetId = 'appearance.presets';
const sharedPresetDefinition = {id: sharedPresetId, kind: 'choice', choices: ['mihrab', 'forest']};
const sharedPresetBinding = {id: sharedPresetId, storageId: presetId, default: 'mihrab', since: 12};
const beforeAliasPreset = writerRevision({
  [controlsPath]: [methodChoice, sharedPresetDefinition],
  [profilePath]: {...writerProfile, controls: writerProfile.controls.filter(control => control.id !== presetId),
    shared: [...writerProfile.shared, sharedPresetBinding]},
});
const aliasedPreset = {...beforeAliasPreset,
  controls: [methodChoice, {...sharedPresetDefinition, choices: ['mihrab', 'forest-renamed']}],
  phone: {...beforeAliasPreset.phone, shared: [writerProfile.shared[0],
    {...sharedPresetBinding, choiceAliases: {'forest-renamed': 'forest'}}]},
};
assert.deepEqual(savedPhoneChoices(aliasedPreset.controls[1], aliasedPreset.phone.shared[1], aliasedPreset.choiceSources),
  savedPhoneChoices(sharedPresetDefinition, sharedPresetBinding, beforeAliasPreset.choiceSources));
assert.throws(() => check(aliasedPreset, [], beforeAliasPreset),
  {message: 'Phone saved appearance preset cannot resolve at runtime: forest'});
check(beforeAliasPreset, [], beforeAliasPreset);
for (const [from, newRecipe] of [
  ['plain', {[forestPath]: {background: 'tea_hills'}}],
  ['miqat_signature', {[appearancePath]: {...appearanceDesign, defaultBackground: 'tea_hills'}}],
]) {
  const withoutBackground = {
    [profilePath]: {...writerProfile, version: 19, controls: writerProfile.controls.map(control =>
      control.id === backgroundStorageId ? {...control, choices: control.choices.filter(value => value !== from)} : control)},
    [androidPhoneChoiceMigrationsPath]: [{version: 19, id: backgroundStorageId, from, to: 'tea_hills'}],
  };
  assert.throws(() => check(writerRevision(withoutBackground), [], beforeWriters),
    {message: 'Android preset editor requires saved choices: appearance.background (' + from + ')'});
  check(writerRevision({...withoutBackground, ...newRecipe}), [], beforeWriters);
}
check(writerRevision({[forestPath]: {}}), [], beforeWriters);
assert.throws(() => validateGapApprovals(writerRevision({[forestPath]: undefined}), []), /Missing fixture recipe: .*forest\.json/);
const paletteBackground = {id: backgroundStorageId, kind: 'choice', choices: 'backgrounds'};
const projectedBackground = {id: backgroundStorageId, default: 'tea_hills'};
const paletteProfile = {...writerProfile,
  controls: writerProfile.controls.filter(control => control.id !== backgroundStorageId)};
const paletteRevision = (backgroundBinding, changes = {}) => writerRevision({
  [controlsPath]: [methodChoice, paletteBackground],
  [profilePath]: {...paletteProfile, shared: [...paletteProfile.shared, backgroundBinding]},
  ...changes,
});
const beforePalette = paletteRevision({...projectedBackground, choiceAliases: {solid: 'plain'}});
const renamedPalette = paletteRevision(projectedBackground, {
  [appearancePath]: {...appearanceDesign, proceduralBackgrounds: ['plain']},
  [forestPath]: {background: 'plain'},
});
const projectedPaletteChoices = catalog => savedPhoneChoices(paletteBackground,
  catalog.phone.shared.find(binding => binding.id === backgroundStorageId), catalog.choiceSources).values;
assert.deepEqual(projectedPaletteChoices(renamedPalette), projectedPaletteChoices(beforePalette));
const paletteRetirementError = {message: 'Phone saved Custom palette backgrounds require a settings migration: solid'};
assert.throws(() => check(renamedPalette, [], beforePalette), paletteRetirementError);
check(paletteRevision({...projectedBackground, choiceAliases: {solid: 'plain'}}, {
  [appearancePath]: {...appearanceDesign, proceduralBackgrounds: ['solid', 'halo']},
}), [], beforePalette);
const embeddedOnly = writerRevision({[controlsPath]: [methodChoice, paletteBackground]});
check(writerRevision({[controlsPath]: [methodChoice, {...paletteBackground,
  choices: embeddedOnly.choiceSources.backgrounds.filter(value => value !== 'theme')}]}), [], embeddedOnly);
const paletteDesign = {...appearanceDesign, colors: ['gold-400', 'lapis-900'], surfaces: ['classic', 'glass']};
const withPaletteDesign = change => paletteRevision({...projectedBackground, choiceAliases: {solid: 'plain'}},
  {[appearancePath]: {...paletteDesign, ...change}});
const previousPaletteDesign = withPaletteDesign({});
for (const [key, field] of [['colors', 'color roles'], ['surfaces', 'surfaces']]) {
  const [removed, preserved] = paletteDesign[key];
  const withoutValue = withPaletteDesign({[key]: [preserved]});
  assert.deepEqual(projectedPaletteChoices(withoutValue), projectedPaletteChoices(previousPaletteDesign));
  assert.throws(() => check(withoutValue, [], previousPaletteDesign),
    {message: 'Phone saved Custom palette ' + field + ' require a settings migration: ' + removed});
}
const voiceId = 'reminders.voice';
const fajrVoiceId = 'reminders.fajr-voice';
const fajrVoiceStorageId = 'call.fajr.voice';
const voiceIds = [voiceId, ...androidPrayers.map(prayer => 'call.' + prayer + '.voice')];
for (const named of [true, false]) {
  const voiceCatalog = (voices, version) => ({...base,
    controls: [{id: voiceId, kind: 'choice', choices: named ? 'voices' : [...voices, 'custom']},
      {id: fajrVoiceId, kind: 'choice', choices: named ? 'voices' : voices}],
    choiceSources: {voices},
    phone: {...base.phone, version,
      shared: [{id: voiceId, default: 'almalki', ...(named ? {choiceSource: 'voices'} : {})},
        {id: fajrVoiceId, section: 'audio', native: true}],
      iosGaps: [voiceId, fajrVoiceId].map(id => ({id, state: hidden, reason})),
      perPrayer: [{suffix: 'voice', kind: 'choice', choices: named ? 'prayerVoices' : ['inherit', ...voices, 'custom']}]},
  });
  const olderVoices = voiceCatalog(['almalki', 'alarkani'], 18);
  const remainingVoices = voiceCatalog(['almalki'], 19);
  const migrations = voiceIds.map(id => ({version: 19, id, from: 'alarkani', to: 'almalki'}));
  const migratedVoices = {...remainingVoices, androidMigrations: migrations};
  check(migratedVoices, [], olderVoices);
  const inheritedFajrVoice = {...migratedVoices, androidMigrations: migrations.map(entry => entry.id === fajrVoiceStorageId
    ? {...entry, to: 'inherit'} : entry)};
  check(inheritedFajrVoice, [], olderVoices);
  const missingFajrMigration = {...migratedVoices, androidMigrations: migrations.filter(entry => entry.id !== fajrVoiceStorageId)};
  assert.throws(() => check(missingFajrMigration, [], olderVoices),
    {message: 'Phone saved choices require a settings migration: android-phone/call.fajr.voice (alarkani)'});
  const withIphoneFajr = catalog => ({...catalog, phone: {...catalog.phone,
    iosGaps: catalog.phone.iosGaps.filter(gap => gap.id !== fajrVoiceId)}});
  for (const migrated of [migratedVoices, inheritedFajrVoice])
    assert.throws(() => check(withIphoneFajr(migrated), [], withIphoneFajr(olderVoices)),
      {message: 'Phone saved choices require a settings migration: iphone/reminders.fajr-voice (alarkani)'});
  const withoutGeneratedVoices = catalog => ({...catalog, phone: {...catalog.phone, perPrayer: []}});
  const migratedDefaultVoice = {...migratedVoices, androidMigrations: migrations.filter(entry => entry.id === voiceId)};
  assert.throws(() => check(withoutGeneratedVoices(migratedDefaultVoice), [], withoutGeneratedVoices(olderVoices)),
    {message: 'Phone saved choices require a settings migration: android-phone/reminders.fajr-voice (alarkani)'});
  assert.throws(() => check({...migratedVoices, phone: {...migratedVoices.phone,
    androidGaps: [{id: fajrVoiceId, state: hidden, reason}]}}, [], olderVoices),
    {message: 'Phone UI gap would remove a saved setting: android-phone/reminders.fajr-voice'});
  assert.throws(() => check({...migratedVoices, phone: {...migratedVoices.phone,
    shared: migratedVoices.phone.shared.map(binding => binding.id === fajrVoiceId
      ? {...binding, storageId: 'call.dhuhr.voice'} : binding)}}, [], olderVoices),
    {message: 'Phone saved setting key requires a settings migration: android-phone/reminders.fajr-voice'});
  for (const id of voiceIds) {
    const androidMigrations = migrations.map(migration => migration.id === id ? {...migration, to: 'custom'} : migration);
    assert.throws(() => check({...remainingVoices, androidMigrations}, [], olderVoices),
      {message: 'Android phone choice migration must resolve to an accepted saved value: ' + id + ' (alarkani)'});
  }
  if (!named) {
    for (const extra of ['unbundled', 'inherit']) {
      const expandedDefault = {...olderVoices, controls: olderVoices.controls.map(control => control.id === voiceId
        ? {...control, choices: [...control.choices, extra]} : control)};
      assert.throws(() => check(expandedDefault, [], olderVoices),
        {message: 'Android voice choice is not available: reminders.voice (' + extra + ')'});
    }
    const expandedPerPrayer = {...olderVoices, phone: {...olderVoices.phone,
      perPrayer: olderVoices.phone.perPrayer.map(control => ({...control, choices: [...control.choices, 'unbundled']}))}};
    assert.throws(() => check(expandedPerPrayer, [], olderVoices),
      {message: 'Android voice choice is not available: call.fajr.voice (unbundled)'});
    const unbundledVoice = {...voiceCatalog(['almalki', 'outside-voice'], 19), choiceSources: remainingVoices.choiceSources};
    for (const id of voiceIds) {
      const androidMigrations = migrations.map(entry => entry.id === id ? {...entry, to: 'outside-voice'} : entry);
      assert.throws(() => check({...unbundledVoice, androidMigrations}, [], olderVoices),
        {message: 'Android phone choice migration must resolve to an accepted saved value: ' + id + ' (alarkani)'});
    }
    const aliasedDefaultVoice = {...unbundledVoice, phone: {...unbundledVoice.phone,
      shared: unbundledVoice.phone.shared.map(binding => binding.id === voiceId
        ? {...binding, choiceAliases: {'outside-voice': 'fake-voice'}} : binding)},
    androidMigrations: migrations.map(entry => entry.id === voiceId ? {...entry, to: 'fake-voice'} : entry)};
    assert.throws(() => check(aliasedDefaultVoice, [], olderVoices),
      {message: 'Android phone choice migration must resolve to an accepted saved value: reminders.voice (alarkani)'});
    const customMigration = id => ({version: 19, id, from: 'custom', to: 'almalki'});
    const withoutCustomDefault = {...migratedVoices, controls: migratedVoices.controls.map(control => control.id === voiceId
      ? {...control, choices: control.choices.filter(value => value !== 'custom')} : control),
    androidMigrations: [...migrations, customMigration(voiceId)]};
    assert.throws(() => check(withoutCustomDefault, [], olderVoices),
      {message: 'Android recording editor requires saved choices: reminders.voice (custom)'});
    const withoutCustomPrayer = {...migratedVoices, phone: {...migratedVoices.phone,
      perPrayer: migratedVoices.phone.perPrayer.map(control => ({...control,
        choices: control.choices.filter(value => value !== 'custom')}))},
    androidMigrations: [...migrations, ...voiceIds.filter(id => id !== voiceId).map(customMigration)]};
    assert.throws(() => check(withoutCustomPrayer, [], olderVoices),
      {message: 'Android recording editor requires saved choices: call.fajr.voice (custom)'});
    const omittedFajrDefault = {...migratedVoices,
      choiceSources: {voices: [...remainingVoices.choiceSources.voices, 'chebae_fajr']},
      phone: {...migratedVoices.phone, defaultFajrVoice: 'chebae_fajr'}};
    assert.throws(() => check(omittedFajrDefault, [], olderVoices),
      {message: 'Android recording editor requires saved choices: call.fajr.voice (chebae_fajr)'});
    check({...omittedFajrDefault, phone: {...omittedFajrDefault.phone,
      perPrayer: omittedFajrDefault.phone.perPrayer.map(control => ({...control, choices: [...control.choices, 'chebae_fajr']}))}},
    [], olderVoices);
  }
}

function legacyVoiceCatalog(voices, defaultVoice, defaultFajrVoice, version, androidMigrations = []) {
  return {...base, controls: [{id: voiceId, kind: 'choice', choices: 'voices'}], choiceSources: {voices},
    phone: {...base.phone, version, defaultFajrVoice,
      shared: [{id: voiceId, default: defaultVoice, choiceSource: 'voices'}],
      iosGaps: [{id: voiceId, state: hidden, reason}],
      perPrayer: [{suffix: 'voice', kind: 'choice', choices: 'prayerVoices'}]},
    androidMigrations};
}
const dhuhrVoice = 'call.dhuhr.voice';
const legacyVoices = legacyVoiceCatalog(['almalki', 'alarkani', 'chebae_fajr'], 'almalki', 'chebae_fajr', 18);
const aliasRetirement = voiceIds.flatMap(id => [
  {version: 19, id, from: 'almalki', to: 'chebae_fajr'},
  {version: 19, id, from: 'alarkani', to: id === dhuhrVoice ? 'alafasy' : 'chebae_fajr'},
]);
const unstableVoices = legacyVoiceCatalog(['alafasy', 'chebae_fajr'], 'chebae_fajr', 'chebae_fajr', 19, aliasRetirement);
assert.throws(() => check(unstableVoices, [], legacyVoices), /Android legacy voice alias cannot be saved/);
assert.throws(() => validateGapApprovals({...unstableVoices, androidMigrations: []}, []),
  {message: 'Android legacy voice alias cannot be saved: call.fajr.voice (alafasy)'});
for (const id of [voiceId, fajrVoiceStorageId, dhuhrVoice]) {
  assert.throws(() => validateAndroidPhoneChoiceMigrations([{version: 19, id, from: 'alarkani', to: 'alafasy'}], 19),
    {message: 'Android phone choice migration cannot target a legacy alias: ' + id + ' (alafasy)'});
}
const stableHistory = voiceIds.flatMap(id => ['almalki', 'chebae_fajr']
  .map(from => ({version: 19, id, from, to: 'alhamathani'})));
const stableVoices = legacyVoiceCatalog(['alarkani', 'alhamathani'], 'alhamathani', 'alhamathani', 19, stableHistory);
check(stableVoices, [], legacyVoices);
for (const [id, loaded] of [[voiceId, 'almalki'], [fajrVoiceStorageId, 'chebae_fajr'], [dhuhrVoice, 'almalki']]) {
  const saved = migrateAndroidPhoneChoice(stableHistory, id, loaded, 18, 19);
  assert.equal(saved, 'alhamathani');
  assert.equal(migrateAndroidPhoneChoice(stableHistory, id, saved, 19, 19), saved);
}

const weekStartId = 'prayer.week-start';
const weekStart = {id: weekStartId, kind: 'choice', choices: ['6', '7', '1', '2'], default: '7', since: 11};
const storedWeekStart = {...base, phone: {...base.phone, controls: [weekStart]}};
const migratedWeekStart = to => ({...storedWeekStart,
  phone: {...storedWeekStart.phone, version: 19,
    controls: [{...weekStart, choices: [...new Set(['7', '1', '2', to])]}]},
  androidMigrations: [{version: 19, id: weekStartId, from: '6', to}],
});
for (const to of ['1', '5', '7']) check(migratedWeekStart(to), [], storedWeekStart);
for (const to of ['0', '8']) {
  assert.throws(() => check(migratedWeekStart(to), [], storedWeekStart),
    {message: 'Android phone choice migration must resolve to an accepted saved value: prayer.week-start (6)'});
}
for (const [id, choices, from, since, valid, invalid] of [
  ['reminders.before', ['5', '10', '15', '20', '30', '0'], '5', 14, ['0', '60'], ['-1', '61', 'soon']],
  ['reminders.close', ['0', '1', '5', '10'], '1', 16,
    ['0', '11', '-2147483648', '2147483647'], ['soon', '-2147483649', '2147483648']],
]) {
  const reminder = (values, version) => ({...base,
    controls: [{id, kind: 'choice', choices: values}],
    phone: {...base.phone, version, shared: [{id, default: '0', since}],
      iosGaps: [{id, state: hidden, reason}]},
  });
  const before = reminder(choices, 18);
  const migrated = to => ({...reminder([...new Set([...choices.filter(value => value !== from), to])], 19),
    androidMigrations: [{version: 19, id, from, to}]});
  for (const to of valid) check(migrated(to), [], before);
  for (const to of invalid) assert.throws(() => check(migrated(to), [], before),
    {message: 'Android phone choice migration must resolve to an accepted saved value: ' + id + ' (' + from + ')'});
}
for (const {id, storageId = id, sources, choices, defaultValue, from, since, aliases, replacementAlias, valid, invalid} of [
  {id: 'appearance.cycle', choices: ['0', '15', '30'], defaultValue: '0', from: '15', since: 15,
    valid: [['30'], ['45', '045'], ['35791']], invalid: [['soon'], ['45', '25'], ['35792']]},
  {id: 'appearance.theme', sources: {themes: ['mihrab', 'forest', 'custom']},
    choices: ['mihrab', 'old-theme', 'forest', 'custom'], defaultValue: 'mihrab', from: 'old-theme',
    valid: [['mihrab'], ['forest']], invalid: [['outside-theme'], ['custom']]},
  {id: 'appearance.presets', storageId: 'appearance.preset', since: 12, sources: {presets: ['mihrab', 'forest']},
    choices: ['mihrab', 'old-preset', 'forest'], defaultValue: 'mihrab', from: 'old-preset',
    valid: [['mihrab'], ['forest']], invalid: [['outside-preset'], ['custom']]},
  {id: 'appearance.background',
    sources: {backgrounds: ['miqat_signature', 'theme', 'solid', 'daylight', 'halo', 'panorama']},
    choices: ['miqat_signature', 'theme', 'halo', 'solid', 'daylight'], defaultValue: 'miqat_signature',
    from: 'halo', aliases: {solid: 'plain'}, replacementAlias: 'panorama',
    valid: [['solid', 'plain'], ['daylight'], ['theme']], invalid: [['outside-scene'], ['pane', 'solid']]},
]) {
  const appearance = (values, version, choiceAliases = aliases) => ({...base,
    controls: [{id, kind: 'choice', choices: values}],
    choiceSources: sources,
    phone: {...base.phone, version, shared: [{id, storageId, default: defaultValue, since, choiceAliases}],
      iosGaps: [{id, state: hidden, reason}]},
  });
  const before = appearance(choices, 18);
  const migrated = (option, to = option) => ({...appearance(
    [...new Set([...choices.filter(value => value !== from || replacementAlias), option])], 19,
    {...aliases, ...(replacementAlias ? {[from]: replacementAlias} : {}), ...(to !== option ? {[option]: to} : {})}),
    androidMigrations: [{version: 19, id: storageId, from, to}]});
  for (const pair of valid) check(migrated(...pair), [], before);
  for (const pair of invalid) assert.throws(() => check(migrated(...pair), [], before),
    {message: 'Android phone choice migration must resolve to an accepted saved value: ' + storageId + ' (' + from + ')'});
}

const iphoneAlreadyHidden = {...stored, phone: {...stored.phone, iosGaps: [gap(hidden)]}};
const iphoneReclassified = {...stored, phone: {...stored.phone, iosGaps: [gap(product)]}};
assert.throws(() => check(iphoneAlreadyHidden, [approval('iphone', hidden)], stored),
  {message: 'Phone UI gap would remove a saved setting: iphone/' + id});
check(iphoneReclassified, [approval('iphone', product)], iphoneAlreadyHidden);

for (const [id, choices, additions, invalid] of [
  ['reminders.before', ['5', '10', '15', '20', '30', '0'], ['45', '60'], ['61']],
  ['reminders.close', ['0', '1', '5', '10'], ['45', '-1', '2147483647'], ['2147483648', '-2147483649']],
  ['appearance.cycle', ['0', '15', '30'], ['45', '35791'], ['35792']],
]) {
  const options = (added = [], choiceAliases = {}) => ({...stored,
    controls: [{id, kind: 'choice', choices: [...choices, ...added]}],
    phone: {...stored.phone, shared: [{id, default: '0', choiceAliases}]}});
  const earlier = options();
  check(options(additions), [], earlier);
  for (const [raw, projected] of [['45', '045'], ['45', '+45'], ['45', '45.0'], ...invalid.map(value => [value, value])]) {
    const catalog = options([raw], raw === projected ? {} : {[raw]: projected});
    const error = {message: 'iPhone numeric choice cannot round-trip through settings: ' + id + ' (' + projected + ')'};
    assert.throws(() => check(catalog, [], earlier), error);
    assert.throws(() => validateGapApprovals(catalog, []), error);
  }
  const androidOnly = catalog => ({...catalog, phone: {...catalog.phone, iosGaps: [{id, state: hidden, reason}]}});
  check(androidOnly(options(['45'], {'45': '045'})), [], androidOnly(earlier));
  assert.throws(() => check(androidOnly(options([invalid[0]])), [], androidOnly(earlier)),
    {message: 'Android numeric editor choice rejected by its settings reader: ' + id + ' (' + invalid[0] + ')'});
}

const savedChoiceId = 'reminders.before';
const savedChoice = {...stored, controls: [{id: savedChoiceId, kind: 'choice', choices: ['0', '5', '10']}],
  phone: {...stored.phone, shared: [{id: savedChoiceId, default: '0', choiceAliases: {'10': '12'}}]}};
const withChoices = (values, entry = savedChoice) => ({...entry, controls: [{...entry.controls[0], choices: values}]});
const retiredShared = withChoices(['0', '10'], {...savedChoice, phone: {...savedChoice.phone, version: 19},
  androidMigrations: [{version: 19, id: savedChoiceId, from: '5', to: '12'}]});
assert.throws(() => check(retiredShared, [], savedChoice),
  {message: 'Phone saved choices require a settings migration: iphone/reminders.before (5)'});
const aliasedStorageId = 'reminders.lead';
function androidOnlyChoice(catalog, storageId = savedChoiceId) {
  return {...catalog, phone: {...catalog.phone, iosGaps: [{id: savedChoiceId, state: hidden, reason}],
    shared: [{...catalog.phone.shared[0], storageId}]}};
}
check(androidOnlyChoice(retiredShared), [], androidOnlyChoice(savedChoice));
const androidChoice = androidOnlyChoice(savedChoice, aliasedStorageId);
const retiredAndroidChoice = androidOnlyChoice({...retiredShared,
  androidMigrations: [{...retiredShared.androidMigrations[0], id: aliasedStorageId}]}, aliasedStorageId);
assert.throws(() => check(retiredAndroidChoice, [], androidChoice),
  /resolve to an accepted saved value: reminders.lead/);
assert.throws(() => check(androidOnlyChoice(retiredShared, aliasedStorageId), [], androidChoice),
  /resolve to an accepted saved value: reminders.before/);
assert.throws(() => check(withChoices(['0', '10']), [], savedChoice),
  {message: 'Phone saved choices require a settings migration: android-phone/reminders.before (5)'});
check(withChoices(['5', '10', '0', '15']), [], savedChoice);
const newOptionLabels = {...savedChoice, phone: {...savedChoice.phone,
  shared: [{id: savedChoiceId, default: '0', choiceAliases: {'20': '12'}}]}};
check(withChoices(['0', '5', '20'], newOptionLabels), [], savedChoice);
const newStorage = {...savedChoice, phone: {...savedChoice.phone,
  shared: [{...savedChoice.phone.shared[0], storageId: 'reminders.new-before'}]}};
assert.throws(() => check(newStorage, [], savedChoice),
  {message: 'Phone saved setting key requires a settings migration: android-phone/reminders.before'});
for (const [id, kind, value] of [['reminders.volume', 'number', '100'], ['reminders.enabled', 'toggle', 'true']]) {
  const previous = {...stored, controls: [{id, kind, ...(kind === 'number' ? {bounds: [0, 100, 5]} : {})}],
    phone: {...stored.phone, shared: [{id, default: value}]}};
  const changed = {...previous, phone: {...previous.phone, shared: [{id, default: value, storageId: 'reminders.replaced'}]}};
  assert.throws(() => check(changed, [], previous),
    {message: 'Phone saved setting key requires a settings migration: android-phone/' + id});
  check({...previous, phone: {...previous.phone, shared: [{id, default: value, storageId: id}]}}, [], previous);
}

const zoneId = 'prayer.zone';
const systemZones = {...stored, controls: [{id: zoneId, kind: 'choice', choices: 'zones'}],
  choiceSources: {zones: ['system', '0', '60']},
  phone: {...stored.phone, shared: [{id: zoneId, default: 'system', choiceSource: 'timezones'}]}};
const staticZones = {...systemZones, phone: {...systemZones.phone, shared: [{id: zoneId, default: 'system'}]}};
assert.throws(() => check(staticZones, [], systemZones),
  {message: 'Phone time zone source requires a settings migration: android-phone/prayer.zone'});
check({...systemZones, choiceSources: {zones: ['system', '0']}}, [], systemZones);

const nativePrayerId = 'tests.prayer';
const nativePrayer = {...bound, controls: [{id: nativePrayerId, kind: 'choice', choices: ['0', '2', '3', '4', '5']}],
  phone: {...bound.phone, shared: [{id: nativePrayerId, section: 'tests', native: true}]}};
for (const platform of ['android-phone', 'iphone']) {
  const previous = platform === 'android-phone' ? nativePrayer : {...nativePrayer, phone: {...nativePrayer.phone,
    androidGaps: [{id: nativePrayerId, state: hidden, reason}]}};
  assert.throws(() => check(withChoices(['0', '3', '4', '5'], previous), [], previous),
    {message: 'Phone saved choices require a settings migration: ' + platform + '/tests.prayer (2)'});
  check(withChoices(['5', '4', '3', '2', '0'], previous), [], previous);
}

const nativeRadioIds = ['radio.resume', 'radio.playback'];
const nativeRadio = {...base, controls: nativeRadioIds.map(id => ({id})),
  phone: {...base.phone, shared: nativeRadioIds.map(id => ({id, section: 'radio', native: true}))}};
for (const [platform, key] of [['android-phone', 'androidGaps'], ['iphone', 'iosGaps']]) {
  const hideRadioControl = id => ({...nativeRadio,
    phone: {...nativeRadio.phone, [key]: [{id, state: product, reason}]}});
  assert.throws(() => check(hideRadioControl('radio.resume'), [approval(platform, product, 'radio.resume')], nativeRadio),
    {message: 'Phone UI gap would remove a saved setting: ' + platform + '/radio.resume'});
  check(hideRadioControl('radio.playback'), [approval(platform, product, 'radio.playback')], nativeRadio);
}

const values = ['western', 'eastern'];
const missing = choice(hidden, values);
const limited = {...bound, androidTv: [[], [missing]], webos: [[], [missing]]};
const platforms = ['android-tv', 'webos'];
const limitedRecords = platforms.map(platform => approval(platform, {state: hidden, values: [...values].reverse()}));
check(limited, limitedRecords, bound);
for (const platform of platforms) {
  assert.throws(() => check(limited, limitedRecords.filter(record => record.platform !== platform), bound),
    new RegExp('Missing owner decision: ' + platform));
}
check({...limited, webos: [[], [choice(hidden, [...values].reverse())]]}, limitedRecords, limited, limitedRecords);
for (const changed of [choice('unimplemented', values), choice(hidden, ['western'])]) {
  assert.throws(() => check({...limited, webos: [[], [changed]]}, limitedRecords, limited, limitedRecords), /does not match/);
}
check(bound, platforms.map(platform => approval(platform, 'bound')), limited, limitedRecords);
assert.throws(() => check(bound, [], limited, limitedRecords), /Missing owner/);

const scratch = realpathSync(tmpdir());
const directory = mkdtempSync(join(scratch, 'miqat-gap-decisions-'));
try {
  const write = (path, value) => {
    mkdirSync(dirname(join(directory, path)), {recursive: true});
    writeFileSync(join(directory, path), JSON.stringify(value));
  };
  const runGit = (args, env = process.env) =>
    execFileSync('git', ['-c', 'user.name=Fixture', '-c', 'user.email=fixture@example.invalid', ...args],
      {cwd: directory, env, encoding: 'utf8', windowsHide: true, stdio: ['ignore', 'pipe', 'pipe']}).trim();
  const git = (...args) => runGit(args);
  function commit(message, ...paths) {
    git('add', '--', 'shared', 'platforms', '.agents', ...paths);
    git('commit', '-m', message);
    return git('rev-parse', 'HEAD');
  }
  git('init', '-b', 'main');
  const protection = join(directory, '.agents/owner-approval');
  mkdirSync(dirname(protection));
  writeFileSync(protection, '# shared/data/ui-gap-approvals.json\nshared/data/*.json\n');
  write('shared/data/ui-contract.json', base.controls);
  write('shared/data/phone-ui-contract.json', base.phone);
  write(uiStorageSchemaPath, base.storageSchema);
  write(androidPhoneChoiceMigrationsPath, []);
  for (const path of ['data/cities.json', 'data/methods.json', 'data/voices.json', 'data/stations.json', 'data/strings.json',
    'design/themes.json', 'design/appearance.json']) {
    write('shared/' + path, JSON.parse(readFileSync(new URL('../shared/' + path, import.meta.url))));
  }
  for (const path of ['platforms/android-tv/src/androidTest/assets', 'platforms/webos']) {
    write(path + '/ui-gaps.json', []);
    write(path + '/ui-choice-gaps.json', []);
  }
  const ancestor = commit('base');
  write('platforms/webos/ui-gaps.json', [gap(hidden)]);
  const target = commit('unrelated base branch decision');
  const packagedThemes = JSON.parse(readFileSync(new URL('../shared/design/themes.json', import.meta.url)));
  const packagedRecipes = packagedThemes.filter(id => id !== 'mihrab' && id !== 'custom')
    .map(id => 'shared/design/assets/themes/' + id + '.json');
  const gapPaths = ['platforms/android-tv/src/androidTest/assets', 'platforms/webos']
    .flatMap(path => ['ui-gaps.json', 'ui-choice-gaps.json'].map(name => path + '/' + name));
  for (const path of [controlsPath, profilePath, androidPhoneChoiceMigrationsPath, ...gapPaths, ...packagedRecipes])
    write(path, readCanonical(path));
  if (canonicalApprovals.length) {
    write(canonicalApprovalsPath, canonicalApprovals);
    writeFileSync(protection, canonicalApprovalsPath + '\n');
  }
  const catalogTarget = commit('match the checked-out catalog for the integration check');
  git('switch', '-c', 'topic', ancestor);
  write('shared/data/phone-ui-contract.json', bound.phone);
  const unapproved = commit('remove a common gap');
  const event = {GITHUB_EVENT_NAME: 'pull_request', GITHUB_JOB: 'changes', GITHUB_EVENT_PATH: join(directory, 'event.json')};
  const fixtureChoiceSources = readUiChoiceSources(path =>
    JSON.parse(readFileSync(new URL('../shared/' + path, import.meta.url))));
  const mergedWithTarget = {...bound, webos: [[gap(hidden)], []]};
  function checkEvent(head, base = target, catalog = base === target ? mergedWithTarget : bound) {
    write('event.json', {pull_request: {base: {sha: base}, head: {sha: head}}});
    checkGapApprovals(directory, {choiceSources: fixtureChoiceSources, ...catalog}, event);
  }
  const checkCatalog = () => spawnSync(process.execPath,
    [fileURLToPath(new URL('./catalogs.mjs', import.meta.url)), '--check'],
    {env: {...process.env, ...event, GIT_DIR: join(directory, '.git')}, encoding: 'utf8'});
  assert.throws(() => checkEvent('HEAD'), /full base and head SHAs/);
  checkGapApprovals(directory, bound, {...event, GITHUB_JOB: 'preview'});
  assert.throws(() => checkEvent(unapproved), /Missing owner decision: android-phone/);
  write('shared/data/ui-gap-approvals.json', []);
  assert.throws(() => checkGapApprovals(directory, bound, {}), /must list shared\/data\/ui-gap-approvals\.json/);
  write('shared/data/ui-gap-approvals.json', [approval('android-phone', 'bound'), approval('iphone', 'bound')]);
  const unprotected = commit('record both decisions');
  assert.throws(() => checkGapApprovals(directory, bound, {}), /must list shared\/data\/ui-gap-approvals\.json/);
  writeFileSync(protection, 'shared/data/ui-gap-approvals.json\r\n');
  checkGapApprovals(directory, bound, {});
  assert.throws(() => checkEvent(unprotected), /must list shared\/data\/ui-gap-approvals\.json/);
  const rejected = checkCatalog();
  assert.equal(rejected.status, 1);
  assert.match(rejected.stderr, /must list shared\/data\/ui-gap-approvals\.json/);
  const approved = commit('protect owner decisions');
  checkEvent(approved);
  write('event.json', {pull_request: {base: {sha: catalogTarget}, head: {sha: approved}}});
  const accepted = checkCatalog();
  assert.equal(accepted.status, 0, accepted.stderr);
  checkEvent(approved, unprotected);
  assert.throws(() => checkEvent(unapproved), /Missing owner decision: android-phone/);
  write('shared/data/phone-ui-contract.json', stored.phone);
  const persisted = commit('add a stored choice');
  write('shared/data/phone-ui-contract.json', split.phone);
  write('shared/data/ui-gap-approvals.json', approveSplit);
  const storageRemoved = commit('approve hiding a stored choice');
  assert.throws(() => checkEvent(storageRemoved, persisted, split), /Phone UI gap would remove a saved setting/);
  const rejectedStorage = checkCatalog();
  assert.equal(rejectedStorage.status, 1);
  assert.match(rejectedStorage.stderr, /Phone UI gap would remove a saved setting/);

  git('switch', '-c', 'persist-on-main', approved);
  write('shared/data/phone-ui-contract.json', stored.phone);
  const concurrentTarget = commit('persist an existing control on main');
  git('switch', '-c', 'hide-on-iphone', approved);
  const hiddenWhileStateless = {...bound, phone: {...bound.phone, iosGaps: [gap(product)]}};
  write('shared/data/phone-ui-contract.json', hiddenWhileStateless.phone);
  write('shared/data/ui-gap-approvals.json', [approval('android-phone', 'bound'), approval('iphone', product)]);
  const concurrentHead = commit('approve hiding the stateless iPhone control');
  checkEvent(concurrentHead, approved, hiddenWhileStateless);
  const merged = {...stored, phone: {...stored.phone, iosGaps: [gap(product)]}};
  assert.throws(() => checkEvent(concurrentHead, concurrentTarget, merged),
    {message: 'Phone UI gap would remove a saved setting: iphone/' + id});

  const addedControl = {id: 'fixture.new-control'};
  const addedGap = {...gap('unimplemented'), id: addedControl.id};
  const combined = {...bound, controls: [...bound.controls, addedControl], androidTv: [[addedGap], []]};
  const androidGaps = 'platforms/android-tv/src/androidTest/assets/ui-gaps.json';
  git('switch', '-c', 'add-control-on-main', approved);
  write(controlsPath, combined.controls);
  const newControlTarget = commit('add a shared control on main');
  git('switch', '-c', 'hide-new-control-from-old-topic', approved);
  write(androidGaps, [addedGap]);
  const oldTopic = commit('add gap on a branch without the control');
  assert.throws(() => checkEvent(oldTopic, newControlTarget, combined),
    {message: 'Missing owner decision: android-tv/' + addedControl.id});
  git('switch', '-c', 'approve-new-gap-on-current-main', newControlTarget);
  write(androidGaps, [addedGap]);
  write('shared/data/ui-gap-approvals.json', [
    approval('android-phone', 'bound'), approval('iphone', 'bound'),
    approval('android-tv', 'unimplemented', addedControl.id),
  ]);
  const approvedNewGap = commit('approve the new control gap');
  checkEvent(approvedNewGap, newControlTarget, combined);

  git('switch', '-c', 'initial-choices', approved);
  write('shared/data/ui-contract.json', [{id, kind: 'choice', choices: 'methods'}]);
  write('shared/data/phone-ui-contract.json', {...stored.phone, shared: [{id, default: 'city-default'}]});
  write('shared/data/methods.json', [{id: 'old-choice'}]);
  const originalChoices = commit('persist a choice from its named catalog');
  write('shared/data/methods.json', [{id: 'new-choice'}]);
  const missingChoice = commit('remove a value from its named catalog');
  const choiceCatalog = {...stored, controls: [{id, kind: 'choice', choices: 'methods'}]};
  assert.throws(() => checkEvent(missingChoice, originalChoices, choiceCatalog),
    {message: 'Phone saved choices require a settings migration: android-phone/' + id + ' (old-choice)'});
  const rejectedChoice = checkCatalog();
  assert.equal(rejectedChoice.status, 1);
  assert.match(rejectedChoice.stderr, /settings migration: android-phone\/display\.digits \(old-choice\)/);

  const phoneStoreSource = 'companion/android/src/main/java/tv/miqat/companion/PhoneStore.java';
  const phoneDataSource = 'companion/android/src/main/java/tv/miqat/companion/PhoneData.java';
  const phoneThemeSource = 'companion/android/src/main/java/tv/miqat/companion/PhoneTheme.java';
  const legacyRuntime = {
    'shared/core/src/commonMain/kotlin/tv/miqat/core/UiContract.kt': '9b8ace5a56cea5a51bfda664bfce8a5f71336542',
    'shared/core/src/commonMain/kotlin/tv/miqat/core/PrayerRules.kt': 'f02ed4796d0e7e0ac77f9a8122703d700cf8840a',
    [phoneStoreSource]: 'e60da74164e11b32d3c7ac46917213389e2f034e',
    [phoneDataSource]: '3a523e9a18f2ac57d1ba3d2dd9747a85e1e7d7d0',
    [phoneThemeSource]: '21743401d2f701b5d9616553ea06334bccc5311a',
  };
  const earlierRuntimes = [
    ['e8f38bfd94619c584c6f5e4913b2503f8277e65e', '6f0af30b5ac29af788c08d991769fdb5d53d715b'],
    ['6f98eefa21fe54bb2c7bf10fcd2da0280abaf47c', '3b9ce83e58ac0dff0fd2c02e09d8e23b7dceb304'],
    ['be6bf33f9fb05889cd9580a3b00d2c0b3114ab12', '10d9e125e6cc63d2491efb64516ed6fcfa344cd4'],
  ].map(([store, data]) => ({...legacyRuntime, [phoneStoreSource]: store, [phoneDataSource]: data,
    [phoneThemeSource]: 'aa9f9a6f234de230a59c5214670d44f58810a908'}));
  const fixtureFiles = new Map();
  readGapCatalog(path => {
    const content = git('show', ancestor + ':' + path);
    fixtureFiles.set(path, content);
    return JSON.parse(content);
  });
  const manifests = [uiStorageSchemaPath, androidPhoneChoiceMigrationsPath];
  const writeFile = (path, content) => {
    const file = join(directory, path);
    mkdirSync(dirname(file), {recursive: true});
    writeFileSync(file, content);
  };
  function snapshot(revision, message, parents, fingerprints = {}) {
    const env = {...process.env, GIT_INDEX_FILE: join(directory, '.git', 'rollout-index')};
    const indexed = (...args) => runGit(args, env);
    indexed('read-tree', revision);
    for (const [path, hash] of Object.entries(fingerprints))
      indexed('update-index', '--add', '--cacheinfo', '100644,' + hash + ',' + path);
    const tree = indexed('write-tree', '--missing-ok');
    return indexed('commit-tree', tree, ...parents.flatMap(parent => ['-p', parent]), '-m', message);
  }
  git('switch', '--orphan', 'legacy-storage');
  for (const [path, content] of fixtureFiles)
    if (!manifests.includes(path)) writeFile(path, content);
  writeFile('.agents/owner-approval', git('show', ancestor + ':.agents/owner-approval'));
  for (const path of Object.keys(legacyRuntime)) writeFile(path, 'Rollout runtime fixture\n');
  const fixtureBase = commit('fixture catalogs before adding storage manifests', 'companion');
  const legacyBase = snapshot(fixtureBase, 'recognized legacy storage', [], legacyRuntime);
  git('switch', '-c', 'legacy-test-topic', fixtureBase);
  write('tests/legacy-topic.json', {testOnly: true});
  const fixtureHead = commit('add only an unrelated test on the legacy branch', 'tests');
  const legacyHead = snapshot(fixtureHead, 'topic changing only tests', [legacyBase], legacyRuntime);
  git('switch', '-c', 'storage-rollout', fixtureBase);
  for (const path of manifests) writeFile(path, fixtureFiles.get(path));
  const fixtureTarget = commit('adopt fixture storage manifests');
  const rolloutTarget = snapshot(fixtureTarget, 'target after the storage rollout', [legacyBase]);
  git('merge', '--no-edit', fixtureHead);
  const rolloutMerge = git('rev-parse', 'HEAD');
  const mergedCatalog = readGapCatalog(path => JSON.parse(readFileSync(join(directory, path), 'utf8')));
  checkEvent(legacyHead, rolloutTarget, mergedCatalog);
  for (const runtime of earlierRuntimes) {
    const earlierBase = snapshot(fixtureBase, 'recognized earlier v18 base', [], runtime);
    const earlierHead = snapshot(fixtureHead, 'topic keeps the earlier v18 loaders', [earlierBase], runtime);
    const laterTarget = snapshot(fixtureTarget, 'target adopts the manifests after the earlier fork', [earlierBase], legacyRuntime);
    checkEvent(earlierHead, laterTarget, mergedCatalog);
  }
  const mixedLegacyHead = snapshot(fixtureHead, 'topic mixes source blobs from two snapshots', [legacyBase],
    {...legacyRuntime, [phoneDataSource]: earlierRuntimes[0][phoneDataSource]});
  assert.throws(() => checkEvent(mixedLegacyHead, rolloutTarget, mergedCatalog), /Unrecognized Android phone storage baseline/);
  const swappedLegacyHead = snapshot(fixtureHead, 'topic substitutes a different reviewed runtime', [legacyBase], earlierRuntimes[0]);
  assert.throws(() => checkEvent(swappedLegacyHead, rolloutTarget, mergedCatalog),
    /Android phone storage sources changed on a pre-schema topic/);

  git('switch', '-c', 'drop-manifest-after-rollout', fixtureTarget);
  git('rm', '--', androidPhoneChoiceMigrationsPath);
  const missingManifest = snapshot(commit('remove the required migration manifest'),
    'post-schema head with a missing manifest', [rolloutTarget]);
  assert.throws(() => checkEvent(missingManifest, rolloutTarget, mergedCatalog), /Missing Android phone storage manifests/);

  git('switch', '-c', 'adopt-then-drop-manifests', fixtureHead);
  for (const path of manifests) writeFile(path, fixtureFiles.get(path));
  const adoptedManifests = snapshot(commit('adopt both storage manifests on the topic'),
    'topic adopts the storage manifests', [legacyHead], legacyRuntime);
  git('rm', '--', ...manifests);
  const deletedManifests = snapshot(commit('drop both while keeping the legacy runtime fingerprints'),
    'topic removes both already adopted manifests', [adoptedManifests], legacyRuntime);
  assert.throws(() => checkEvent(deletedManifests, rolloutTarget, mergedCatalog), /Missing Android phone storage manifests/);

  const changedRuntime = {...legacyRuntime};
  delete changedRuntime['shared/core/src/commonMain/kotlin/tv/miqat/core/UiContract.kt'];
  const changedLegacy = snapshot(fixtureHead, 'change the legacy range resolver', [legacyHead], changedRuntime);
  assert.throws(() => checkEvent(changedLegacy, rolloutTarget, mergedCatalog), /Unrecognized Android phone storage baseline/);

  git('switch', '-c', 'unprotected-legacy-ledger', fixtureHead);
  write('shared/data/ui-gap-approvals.json', []);
  const uncheckedLedger = snapshot(commit('add an unprotected ledger on the legacy topic'),
    'legacy topic adds an unprotected ledger', [legacyHead], legacyRuntime);
  git('switch', '--detach', rolloutMerge);
  assert.throws(() => checkEvent(uncheckedLedger, rolloutTarget, mergedCatalog),
    /must list shared\/data\/ui-gap-approvals\.json/);

  git('switch', '-c', 'palette-compatibility-base', ancestor);
  const paletteAncestorFiles = {...writerFiles, [controlsPath]: beforePalette.controls,
    [profilePath]: renamedPalette.phone, [appearancePath]: {...appearanceDesign, proceduralBackgrounds: []},
    [forestPath]: {background: 'tea_hills'}};
  for (const [path, value] of Object.entries(paletteAncestorFiles)) write(path, value);
  const paletteAncestor = commit('support Custom palettes before adding solid artwork');
  git('switch', '-c', 'palette-compatibility-target');
  write(profilePath, beforePalette.phone);
  write(appearancePath, appearanceDesign);
  write(forestPath, writerFiles[forestPath]);
  const paletteTarget = commit('accept solid in Custom palettes');
  git('switch', '-c', 'palette-compatibility-topic', paletteAncestor);
  write('tests/palette-topic.json', {testOnly: true});
  const paletteTopic = commit('add an unrelated test', 'tests');
  checkEvent(paletteTopic, paletteTarget, beforePalette);
  assert.throws(() => checkEvent(paletteTopic, paletteTarget, renamedPalette), paletteRetirementError);
} finally {
  assert.equal(dirname(realpathSync(directory)), scratch);
  rmSync(directory, {recursive: true, force: true});
}
