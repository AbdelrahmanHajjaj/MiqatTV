import assert from 'node:assert/strict';
import fs,{readFileSync,readdirSync} from 'node:fs';
import {syncBuiltinESMExports} from 'node:module';
import {test} from 'node:test';
import {fileURLToPath} from 'node:url';
import {captureAndroidPhoneSavedChoices,generate,generatePhone,recordAndroidPhoneSavedChoices,shortTone} from './generate.mjs';
import {vectorIcon} from './icons.mjs';
import {firstAndroidPhoneSavedChoiceVersion} from '../tools/android-phone-saved-choice-history.mjs';
import {androidPhoneBackgroundChoice,migrateAndroidPhoneChoice,recordAndroidPhoneChoiceHistory} from '../tools/android-phone-choice-migrations.mjs';
import {phoneGapStates,renderUiCatalog,uiChoices} from '../tools/ui-contract.mjs';
import {renderAndroidBindings} from '../tools/ui-enforcement-android.mjs';
import {renderIOSSharedUi} from '../tools/ui-enforcement-ios.mjs';
import {readIOSSwiftSources, validateIOSRenderedUi} from '../tools/validate-ios-rendered-ui.mjs';
const data=generate();
const androidSavedChoices = JSON.parse(readFileSync(
  new URL('../shared/data/android-phone-saved-choice-history.json', import.meta.url), 'utf8'));
const phoneProfile = JSON.parse(readFileSync(new URL('../shared/data/phone-ui-contract.json', import.meta.url), 'utf8'));
const sharedUiControls = JSON.parse(readFileSync(new URL('../shared/data/ui-contract.json', import.meta.url), 'utf8'));

const migrationBindings = [
  {id: 'prayer.zone', section: 'calculation', default: 'system', choiceSource: 'timezones'},
  {id: 'prayer.method', section: 'calculation', default: 'EGYPTIAN'},
  {id: 'prayer.asr', section: 'calculation', default: 'shafi'},
  {id: 'reminders.enabled', section: 'audio', default: 'false'},
  {id: 'reminders.voice', section: 'audio', default: 'almalki', choiceSource: 'voices'},
  {id: 'reminders.close', section: 'audio', default: '0', since: 16},
  {id: 'appearance.presets', section: 'appearance', default: 'mihrab', storageId: 'appearance.preset', since: 12},
  {id: 'appearance.theme', section: 'appearance', default: 'mihrab'},
  {id: 'appearance.background', section: 'appearance', default: 'miqat_signature', choiceAliases: {solid: 'plain'}},
  {id: 'appearance.cycle', section: 'appearance', default: '0', since: 15},
];
const migrationProfile = {
  version: firstAndroidPhoneSavedChoiceVersion,
  defaultCity: 'cairo',
  defaultFajrVoice: 'chebae_fajr',
  choiceGaps: [],
  actions: [],
  shared: sharedUiControls.filter(control => control.shared).map(({id}) =>
    migrationBindings.find(binding => binding.id === id) ??
    {id, state: 'unimplemented', reason: 'Outside the migration fixture.'}),
  controls: [
    {id: 'quiet.mode', section: 'audio', kind: 'choice', label: 'phone_quiet_mode',
      choices: ['off', 'vibration', 'silent'], default: 'silent', since: 2},
    {id: 'quiet.start', section: 'audio', kind: 'number', editor: 'time', label: 'phone_quiet_start',
      minimum: 0, maximum: 1439, step: 1, default: '1320', since: 2},
  ],
  perPrayer: [
    {suffix: 'mode', kind: 'choice', label: 'phone_mode',
      choices: ['off', 'notification', 'adhan', 'vibration', 'silent'], default: 'adhan'},
    {suffix: 'voice', kind: 'choice', label: 'phone_prayer_voice', choices: 'prayerVoices', default: 'inherit'},
    {suffix: 'before', kind: 'number', label: 'phone_before', minimum: 0, maximum: 60, step: 1, default: '0'},
    {suffix: 'weekdays', kind: 'number', label: 'phone_weekdays',
      minimum: 0, maximum: 127, step: 1, default: '127', since: 2},
    {suffix: 'day-0-sound', kind: 'choice', label: 'phone_day_sound',
      choices: ['inherit', 'adhan', 'notification', 'silent'], default: 'inherit', since: 4},
  ],
};
const migrationHistory = [captureAndroidPhoneSavedChoices(migrationProfile)];

function generateAndroidFixture(profile, migrations, archived = []) {
  const history = profile.version > migrationProfile.version
    ? [...migrationHistory, ...archived, captureAndroidPhoneSavedChoices(profile)] : migrationHistory;
  return generatePhone('android', profile, migrations, history);
}
test('phone controls retain independent defaults, real canonical locations/voices and bilingual metadata',()=>{
  const phone=generatePhone();
  assert.equal(phone.contract.controls.find(c=>c.id==='reminders.enabled').default,'false');
  assert.equal(phone.contract.controls.find(c=>c.id==='display.clock').default,'12');
  assert.ok(phone.cities.some(c=>c.id===phone.contract.defaultCity&&Number.isFinite(c.lat)&&Number.isFinite(c.lng)));
  assert.deepEqual(phone.voices,JSON.parse(readFileSync(new URL('../shared/data/voices.json',import.meta.url))));
  const method=phone.contract.controls.find(c=>c.id==='prayer.method');
  assert.equal(method.default,'EGYPTIAN');
  assert.deepEqual(method.choices,['city-default',...JSON.parse(readFileSync(new URL('../shared/data/methods.json',import.meta.url))).map(m=>m.id)]);
  assert.deepEqual(data.text.cityDefaultMethod,{ar:'حسب المدينة',en:'City default'});
  assert.ok(phone.contract.perPrayer.some(c=>c.suffix==='before'));
  assert.ok(phone.contract.perPrayer.some(c=>c.suffix==='after'));
  assert.ok(phone.backgrounds.includes(phone.contract.controls.find(c=>c.id==='appearance.background').default));
});
test('Android keeps the choices used by theme import and city selection', () => {
  const published = JSON.parse(readFileSync(new URL('../shared/data/android-phone-choice-migrations.json', import.meta.url), 'utf8'));
  const version = phoneProfile.version + 1;
  const next = () => ({...structuredClone(phoneProfile), version});
  const retire = (id, from, to) => {
    const profile = next();
    const gap = profile.choiceGaps.find(gap => gap.id === id);
    if (gap) gap.values.push(from);
    else profile.choiceGaps.push({id, values: [from], state: 'unimplemented', reason: 'Fixture choice retirement.'});
    return {profile, rules: [...published, {version, id, from, to}]};
  };
  for (const [id, from, to, error] of [
    ['appearance.theme', 'custom', 'mihrab', /Android theme import requires the Custom choice/],
    ['prayer.method', 'MUSLIM_WORLD_LEAGUE', 'EGYPTIAN', /prayer\.method \(MUSLIM_WORLD_LEAGUE\)/],
    ['prayer.asr', 'hanafi', 'shafi', /prayer\.asr \(hanafi\)/],
  ]) {
    const {profile, rules} = retire(id, from, to);
    assert.throws(() => recordAndroidPhoneSavedChoices(profile, rules, androidSavedChoices), error);
    assert.throws(() => generatePhone('android', profile, rules, androidSavedChoices), error);
  }

  const freshCustom = next();
  freshCustom.shared.find(binding => binding.id === 'appearance.theme').default = 'custom';
  const error = /Android default theme requires a built-in palette/;
  assert.throws(() => recordAndroidPhoneSavedChoices(freshCustom, published, androidSavedChoices), error);
  assert.throws(() => generatePhone('android', freshCustom, published, androidSavedChoices), error);

  const available = generatePhone('android');
  const cityMethods = new Set(available.cities.map(city => city.method));
  const unused = available.contract.controls.find(control => control.id === 'prayer.method').choices
    .find(method => method !== 'city-default' && !cityMethods.has(method));
  assert.ok(unused);
  const {profile, rules} = retire('prayer.method', unused, 'EGYPTIAN');
  const history = recordAndroidPhoneSavedChoices(profile, rules, androidSavedChoices);
  assert.deepEqual(generatePhone('android', profile, rules, history).choiceMigrations, rules);
});
test('Android voice choices preserve audio import and playable defaults', () => {
  const published = JSON.parse(readFileSync(new URL('../shared/data/android-phone-choice-migrations.json', import.meta.url), 'utf8'));
  const version = phoneProfile.version + 1;
  const available = generatePhone('android');
  const choices = available.contract.perPrayer.find(setting => setting.suffix === 'voice').choices;
  const withVoice = change => {
    const profile = {...structuredClone(phoneProfile), version};
    const voice = profile.perPrayer.find(setting => setting.suffix === 'voice');
    voice.choices = Array.isArray(choices) ? [...choices] : ['inherit', ...available.voices.map(item => item.id), 'custom'];
    change(voice);
    return profile;
  };
  const reject = (profile, error, rules = published) => {
    assert.throws(() => recordAndroidPhoneSavedChoices(profile, rules, androidSavedChoices), error);
    assert.throws(() => generatePhone('android', profile, rules, androidSavedChoices), error);
  };
  const retired = withVoice(voice => { voice.choices = voice.choices.filter(value => value !== 'custom'); });
  const rules = [...published, ...['fajr', 'dhuhr', 'asr', 'maghrib', 'isha'].map(prayer => ({
    version, id: 'call.' + prayer + '.voice', from: 'custom', to: phoneProfile.defaultFajrVoice,
  }))];
  reject(retired, /Android audio import requires the Custom choice: voice/, rules);
  for (const [change, unavailable] of [
    [voice => { voice.default = 'custom'; }, /Invalid Android voice choices: voice/],
    [voice => { voice.choices.push('unbundled_recording'); }, /Invalid Android voice choices: voice/],
    [voice => { voice.choices = voice.choices.filter(value => value !== phoneProfile.defaultFajrVoice); },
      /Android Fajr default voice must be available/],
  ]) reject(withVoice(change), unavailable);

  const customDefault = {...structuredClone(phoneProfile), version};
  customDefault.shared.find(binding => binding.id === 'reminders.voice').default = 'custom';
  reject(customDefault, /Invalid Android voice choices: reminders\.voice/);
});
test('only Android packages well-formed versioned choice migrations', () => {
  const original = structuredClone(migrationProfile);
  const profile = {...structuredClone(original), version: original.version + 1};
  const quiet = profile.controls.find(item => item.id === 'quiet.mode');
  quiet.choices = ['off', 'silent'];
  const migration = {version: profile.version, id: quiet.id, from: 'vibration', to: 'silent'};
  assert.deepEqual(generateAndroidFixture(profile, [migration]).choiceMigrations, [migration]);
  const android = generateAndroidFixture(original, []);
  assert.deepEqual(android.paletteChoiceMigrations, []);
  assert.deepEqual(android.presetBackgroundMigrations, []);
  assert.deepEqual(android.choiceMigrationDefaults.find(seed => seed.id === 'reminders.close'),
    {since: 16, id: 'reminders.close', value: '0'});
  assert.ok(android.choiceMigrationDefaults.every(seed => seed.since >= 2));
  const ios = generatePhone('ios', profile, [migration], [...migrationHistory, captureAndroidPhoneSavedChoices(profile)]);
  for (const field of ['choiceMigrations', 'paletteChoiceMigrations', 'presetBackgroundMigrations', 'choiceMigrationDefaults', 'nativeFieldIntroductions'])
    assert.equal(Object.hasOwn(ios, field), false);
  for (const [history, message] of [
    [[migration], /Invalid Android phone choice migration version/],
    [[{...migration, note: 'extra'}], /Invalid Android phone choice migration fields/],
    [[{...migration, to: migration.from}], /Invalid Android phone choice migration/],
    [[{...migration, id: 'reminders.voice', from: 'alafasy'}], /normalized voice IDs/],
    [[migration, migration], /Duplicate Android phone choice migration/]
  ]) {
    const candidate = history.length === 1 && history[0] === migration ? original : profile;
    assert.throws(() => generateAndroidFixture(candidate, history), message);
  }
});
test('Android packages only migrations that end at a supported saved choice', () => {
  const middle = {...structuredClone(migrationProfile), version: migrationProfile.version + 1};
  const firstQuiet = middle.controls.find(item => item.id === 'quiet.mode');
  firstQuiet.choices = ['off', 'silent'];
  const profile = {...structuredClone(middle), version: middle.version + 1};
  const latestQuiet = profile.controls.find(item => item.id === firstQuiet.id);
  latestQuiet.choices = ['off', 'vibration'];
  latestQuiet.default = 'vibration';
  const initial = {version: middle.version, id: firstQuiet.id, from: 'vibration', to: 'silent'};
  const finishing = {version: profile.version, id: initial.id, from: initial.to, to: 'off'};
  const middleHistory = recordAndroidPhoneSavedChoices(middle, [initial], migrationHistory);
  const migrations = [initial, finishing];
  const history = recordAndroidPhoneSavedChoices(profile, migrations, middleHistory);
  const first = generatePhone('android', middle, [initial], middleHistory);
  const latest = generatePhone('android', profile, migrations, history);
  assert.deepEqual(latest.choiceMigrations, migrations);
  const savedVersion = migrationProfile.version;
  const step = migrateAndroidPhoneChoice(first.choiceMigrations, initial.id, 'vibration', savedVersion);
  assert.equal(step, 'silent');
  assert.equal(migrateAndroidPhoneChoice(latest.choiceMigrations, initial.id, step, middle.version), 'off');
  assert.equal(migrateAndroidPhoneChoice(latest.choiceMigrations, initial.id, 'vibration', savedVersion), 'off');
  assert.equal(migrateAndroidPhoneChoice(latest.choiceMigrations, initial.id, 'vibration', profile.version), 'vibration');
  assert.throws(() => recordAndroidPhoneSavedChoices(profile, migrations, migrationHistory),
    /Android choice migration requires an exact saved-choice snapshot for schema 19/);

  const invalidIntermediate = {...initial, to: 'unavailable'};
  for (const rules of [
    [invalidIntermediate],
    [initial, {...finishing, version: middle.version}],
    [initial, {...finishing, id: 'call.fajr.voice', to: 'inherit'}],
    [initial, {...finishing, to: 'unavailable'}],
    [invalidIntermediate, {...finishing, from: invalidIntermediate.to}],
  ]) {
    assert.throws(() => generatePhone('android', profile, rules, history),
      /Invalid Android phone choice migration destination: quiet\.mode/);
  }
  for (const id of ['unknown.choice', 'reminders.enabled', 'call.sunrise.voice', 'call.fajr.unknown']) {
    assert.throws(() => generatePhone('android', profile, [{...initial, id}], history),
      /Invalid Android phone choice migration control/);
  }
});
test('phone generation preserves the current saved format and canonical rotation intervals', () => {
  const original = structuredClone(migrationProfile);
  for (const platform of ['android', 'ios']) {
    assert.throws(() => generatePhone(platform, {...original, version: 17}, [], migrationHistory),
      /Unsupported phone settings version: 17/);
  }
  const profile = structuredClone(original);
  profile.version += 1;
  profile.shared.find(binding => binding.id === 'appearance.cycle').choiceAliases = {'15': '10'};
  const migration = {version: profile.version, id: 'appearance.cycle', from: '15', to: '10'};
  assert.throws(() => generateAndroidFixture(profile, [migration]),
    /Invalid Android phone choice migration destination: appearance\.cycle \(10\)/);
  const valid = {...migration, to: '30'};
  assert.deepEqual(generateAndroidFixture(profile, [valid]).choiceMigrations, [valid]);
});
test('Android migration destinations must satisfy the reader as well as inline choices', () => {
  const profile = structuredClone(migrationProfile);
  profile.version += 1;
  const mode = profile.perPrayer.find(control => control.suffix === 'mode');
  mode.choices = mode.choices.filter(choice => choice !== 'off');
  const quiet = profile.controls.find(control => control.id === 'quiet.mode');
  quiet.choices = ['off', 'silent', 'notification'];
  for (const [id, from, to] of [
    ['call.fajr.mode', 'off', 'inherit'],
    ['quiet.mode', 'vibration', 'notification']
  ]) {
    const migration = {version: profile.version, id, from, to};
    assert.throws(() => generateAndroidFixture(profile, [migration]),
      {message: 'Invalid Android phone choice migration destination: ' + id + ' (' + to + ')'});
  }
  quiet.choices.pop();
  const prayerRules = ['fajr', 'dhuhr', 'asr', 'maghrib', 'isha'].map(prayer => ({
    version: profile.version, id: 'call.' + prayer + '.mode', from: 'off', to: 'silent',
  }));
  const rules = [...prayerRules, {version: profile.version, id: quiet.id, from: 'vibration', to: 'silent'}];
  assert.deepEqual(generateAndroidFixture(profile, rules).choiceMigrations, rules);
});

test('Android rules cannot rewrite choices that are still offered or were never saved', () => {
  const profile = {...structuredClone(migrationProfile), version: migrationProfile.version + 1};
  const history = recordAndroidPhoneSavedChoices(profile, [], migrationHistory);
  const rule = {version: profile.version, id: 'call.fajr.mode', from: 'off', to: 'silent'};
  for (const candidate of [rule, {...rule, from: 'never-saved'}]) {
    const error = {message: 'Android choice migration does not retire a saved choice at schema 19: ' +
      candidate.id + ' (' + candidate.from + ')'};
    assert.throws(() => recordAndroidPhoneSavedChoices(profile, [candidate], migrationHistory), error);
    assert.throws(() => generatePhone('android', profile, [candidate], history), error);
  }

  const next = {...structuredClone(profile), version: profile.version + 1};
  const mode = next.perPrayer.find(control => control.suffix === 'mode');
  mode.choices = mode.choices.filter(choice => choice !== 'off');
  assert.throws(() => recordAndroidPhoneSavedChoices(next, [rule], history),
    /does not retire a saved choice at schema 19: call\.fajr\.mode \(off\)/);
});
test('Android retires a choice only with a migration newer than the saved schema', () => {
  const profile = structuredClone(migrationProfile);
  const savedVersion = profile.version;
  const quiet = profile.controls.find(item => item.id === 'quiet.mode');
  quiet.choices = quiet.choices.filter(value => value !== 'vibration');
  const oldRule = {version: savedVersion, id: quiet.id, from: 'vibration', to: 'silent'};
  const savedChoice = {message: 'Saved Android choice requires a migration: quiet.mode (vibration) from schema ' + savedVersion};
  assert.throws(() => generateAndroidFixture(profile, []), savedChoice);
  const unrecorded = /Android choice migration requires an exact saved-choice snapshot for schema 18/;
  assert.throws(() => generateAndroidFixture(profile, [oldRule]), unrecorded);
  const next = {...profile, version: savedVersion + 1};
  assert.throws(() => generateAndroidFixture(next, [oldRule]), unrecorded);
  const applicable = {...oldRule, version: next.version};
  assert.deepEqual(generateAndroidFixture(next, [applicable]).choiceMigrations, [applicable]);
  const modes = next.perPrayer.find(item => item.suffix === 'mode');
  modes.choices = modes.choices.filter(value => value !== 'off');
  const prayerRules = ['fajr', 'dhuhr', 'asr', 'maghrib', 'isha'].map(prayer => ({
    ...applicable, id: 'call.' + prayer + '.mode', from: 'off',
  }));
  assert.throws(() => generateAndroidFixture(next, [applicable, ...prayerRules.slice(0, -1)]),
    {message: 'Saved Android choice requires a migration: call.isha.mode (off) from schema ' + savedVersion});
  const allRules = [applicable, ...prayerRules];
  assert.deepEqual(generateAndroidFixture(next, allRules).choiceMigrations, allRules);
});
test('Android quiet hours Off cannot migrate to a mode that enables alerts', () => {
  const profile = {...structuredClone(migrationProfile), version: 19};
  const quiet = profile.controls.find(item => item.id === 'quiet.mode');
  quiet.choices = quiet.choices.filter(value => value !== 'off');
  const id = quiet.id;
  const rule = {version: 19, id, from: 'off', to: 'silent'};
  const error = {message: 'Android quiet hours Off must continue to suppress alerts'};
  assert.throws(() => generateAndroidFixture(profile, []),
    /Saved Android choice requires a migration: quiet\.mode \(off\) from schema 18/);
  assert.throws(() => generateAndroidFixture(profile, [rule]), error);
  assert.throws(() => generateAndroidFixture(profile, [{...rule, to: 'vibration'}]), error);
  const later = {...profile, version: 20};
  assert.throws(() => generateAndroidFixture(later, [
    {...rule, to: 'retired-middle'},
    {version: 20, id, from: 'retired-middle', to: 'silent'},
  ], [captureAndroidPhoneSavedChoices(profile)]), error);
});
test('Android history preserves choices first saved in a newer schema', () => {
  const profile = structuredClone(migrationProfile);
  profile.version += 1;
  profile.perPrayer.find(item => item.suffix === 'day-0-sound').choices.push('vibration');
  assert.throws(() => generatePhone('android', profile, [], migrationHistory), /saved-choice history is stale/);
  const history = [...migrationHistory, captureAndroidPhoneSavedChoices(profile)];
  generatePhone('android', profile, [], history);

  const next = structuredClone(profile);
  next.version += 1;
  next.perPrayer.find(item => item.suffix === 'day-0-sound').choices.pop();
  const updatedHistory = [...history, captureAndroidPhoneSavedChoices(next)];
  const rules = ['fajr', 'dhuhr', 'asr', 'maghrib', 'isha'].map(prayer => ({
    version: next.version, id: 'call.' + prayer + '.day-0-sound', from: 'vibration', to: 'silent',
  }));
  const missing = {message: 'Saved Android choice requires a migration: call.fajr.day-0-sound (vibration) from schema ' + profile.version};
  assert.throws(() => generatePhone('android', next, [], updatedHistory), missing);
  assert.throws(() => generatePhone('android', next, rules.map(rule => ({...rule, version: profile.version})), updatedHistory),
    /Android choice migration does not retire a saved choice at schema 19: call\.fajr\.day-0-sound \(vibration\)/);
  assert.deepEqual(generatePhone('android', next, rules, updatedHistory).choiceMigrations, rules);
});
test('Android sound controls retain the choices required to edit saved modes', () => {
  const profile = structuredClone(migrationProfile);
  profile.version += 1;
  const day = profile.perPrayer.find(item => item.suffix === 'day-0-sound');
  const modes = day.choices;
  day.choices = ['inherit'];
  assert.throws(() => generatePhone('android', profile, [], migrationHistory), /Invalid Android weekday sound choices/);
  day.choices = ['adhan', 'notification', 'silent'];
  day.default = 'silent';
  assert.throws(() => generatePhone('android', profile, [], migrationHistory), /Invalid Android weekday sound choices/);
  day.default = 'inherit';
  day.choices = ['inherit', 'adhan', 'notification'];
  assert.throws(() => generatePhone('android', profile, [], migrationHistory), /Invalid Android weekday sound choices/);
  day.choices = ['inherit', 'adhan', 'off'];
  const retirement = ['fajr', 'dhuhr', 'asr', 'maghrib', 'isha'].flatMap(prayer =>
    [['notification', 'adhan'], ['silent', 'off']].map(([from, to]) => ({
      version: profile.version, id: 'call.' + prayer + '.day-0-sound', from, to,
    })));
  assert.deepEqual(generateAndroidFixture(profile, retirement).choiceMigrations, retirement);
  day.choices = ['inherit', 'adhan', 'off', 'vibration'];
  assert.deepEqual(generateAndroidFixture(profile, retirement).contract.perPrayer
    .find(item => item.suffix === day.suffix).choices, day.choices);
  day.choices = modes;
  const primary = profile.perPrayer.find(item => item.suffix === 'mode');
  primary.choices = primary.choices.filter(mode => mode !== 'notification');
  assert.throws(() => generatePhone('android', profile, [], migrationHistory), /Missing Android prayer mode editor choice/);
});
test('Android history preserves every saved schema and its native city IDs', () => {
  const source = migrationHistory[0];
  const next = {...structuredClone(source), version: source.version + 1};
  next.controlIntroductions['quiet.mode'] = next.version;
  assert.throws(() => recordAndroidPhoneChoiceHistory(migrationHistory, next, []),
    /Android saved field introduction changed: quiet\.mode/);
  next.controlIntroductions['quiet.mode'] = source.controlIntroductions['quiet.mode'];
  next.perPrayerIntroductions.mode = next.version;
  assert.throws(() => recordAndroidPhoneChoiceHistory(migrationHistory, next, []),
    /Android saved field introduction changed: mode/);
  next.perPrayerIntroductions.mode = source.perPrayerIntroductions.mode;
  next.controlKinds['quiet.fixture'] = 'toggle';
  next.controlIntroductions['quiet.fixture'] = source.version;
  assert.throws(() => recordAndroidPhoneChoiceHistory(migrationHistory, next, []),
    /Android saved schema would acquire a field: quiet\.fixture/);
  next.controlIntroductions['quiet.fixture'] = next.version;
  assert.deepEqual(recordAndroidPhoneChoiceHistory(migrationHistory, next, []).at(-1), next);

  const removed = {...next, cityIds: next.cityIds.filter(id => id !== 'manchester')};
  assert.throws(() => recordAndroidPhoneChoiceHistory(migrationHistory, removed, []),
    /Android saved city must remain available: manchester/);
});
test('Android cannot change the kind of an existing saved setting', () => {
  const initial = migrationHistory[0];
  assert.equal(initial.controlKinds['quiet.start'], 'number');
  assert.equal(initial.perPrayerKinds.before, 'number');
  for (const version of [18, 19]) {
    const profile = {...structuredClone(migrationProfile), version};
    const quiet = profile.controls.find(control => control.id === 'quiet.start');
    Object.assign(quiet, {kind: 'choice', choices: ['1320', '1380']});
    const changed = captureAndroidPhoneSavedChoices(profile);
    assert.ok(!changed.controls['quiet.start'].includes('1321'));
    const error = /Android saved field kind changed: quiet\.start \(number to choice\) at schema 18/;
    assert.throws(() => recordAndroidPhoneChoiceHistory(migrationHistory, changed, []), error);
    assert.throws(() => generatePhone('android', profile, [], migrationHistory), error);
    if (version > initial.version)
      assert.throws(() => generatePhone('android', profile, [], [initial, changed]), error);
  }
  const perPrayer = {...structuredClone(migrationProfile), version: 19};
  const before = perPrayer.perPrayer.find(control => control.suffix === 'before');
  Object.assign(before, {kind: 'choice', choices: ['0', '15']});
  const error = /Android saved field kind changed: before \(number to choice\) at schema 18/;
  assert.throws(() => recordAndroidPhoneChoiceHistory(migrationHistory, captureAndroidPhoneSavedChoices(perPrayer), []), error);
  assert.throws(() => generatePhone('android', perPrayer, [], migrationHistory), error);

  const next = {...structuredClone(migrationProfile), version: 19};
  next.controls.push({id: 'quiet.fixture', section: 'audio', kind: 'toggle', label: 'phone_quiet_enabled',
    default: 'false', since: 19});
  const recorded = recordAndroidPhoneChoiceHistory(migrationHistory, captureAndroidPhoneSavedChoices(next), []);
  assert.equal(recorded.at(-1).controlKinds['quiet.start'], 'number');
  assert.equal(recorded.at(-1).controlKinds['quiet.fixture'], 'toggle');
  const valid = generatePhone('android', next, [], recorded);
  assert.equal(valid.contract.controls.find(control => control.id === 'quiet.start').kind, 'number');
  assert.equal(valid.contract.controls.find(control => control.id === 'quiet.fixture').kind, 'toggle');
});
test('Android choice migrations keep the historical default for settings introduced after the saved record', () => {
  const id = 'reminders.close';
  const profile = {...structuredClone(migrationProfile), version: 19};
  profile.shared.find(binding => binding.id === id).default = '5';
  profile.choiceGaps.push({id, values: ['0'], state: 'unimplemented', reason: 'Fixture retires the original timer default.'});
  const rule = {version: 19, id, from: '0', to: '1'};
  assert.throws(() => generatePhone('android', profile, [rule], migrationHistory), /saved-choice history is stale/);
  const migrated = generateAndroidFixture(profile, [rule]);
  const seed = migrated.choiceMigrationDefaults.find(item => item.id === id);
  assert.deepEqual(seed, {since: 16, id, value: '0'});
  assert.equal(migrated.contract.controls.find(item => item.id === id).default, '5');
  assert.ok(seed.since > 15);
  assert.equal(migrateAndroidPhoneChoice(migrated.choiceMigrations, id, seed.value, 15), '1');
  assert.equal(migrateAndroidPhoneChoice(migrated.choiceMigrations, id, seed.value, 18), '1');
});
test('Android timer migrations cannot remove a shared choice from existing iPhone saves', () => {
  const id = 'reminders.close';
  const profile = {...structuredClone(migrationProfile), version: 19};
  profile.shared.find(binding => binding.id === id).default = '5';
  profile.choiceGaps.push({id, values: ['0'], state: 'unimplemented', reason: 'Fixture retires the original timer default.'});
  const rule = {version: 19, id, from: '0', to: '1'};
  const history = [...migrationHistory, captureAndroidPhoneSavedChoices(profile)];
  const android = generatePhone('android', profile, [rule], history);
  assert.deepEqual(android.choiceMigrations, [rule]);
  assert.ok(!android.contract.controls.find(item => item.id === id).choices.includes('0'));
  assert.throws(() => generatePhone('ios', profile, [rule], history),
    /iPhone saved choice must remain available: reminders\.close \(0\) from schema 18/);

  const iosGap = {id, state: 'unimplemented', reason: 'Fixture iPhone never saved the timer setting.'};
  const older = {...migrationProfile, iosGaps: [iosGap]};
  const next = {...profile, iosGaps: [iosGap]};
  const safeHistory = [older, next].map(captureAndroidPhoneSavedChoices);
  assert.deepEqual(generatePhone('android', next, [rule], safeHistory).choiceMigrations, [rule]);
  const ios = generatePhone('ios', next, [rule], safeHistory);
  assert.ok(!ios.contract.controls.some(item => item.id === id));
  assert.equal(Object.hasOwn(ios, 'choiceMigrations'), false);
});
test('a full schema 19 Android mode retirement preserves the independent iPhone mode reader', () => {
  const original = phoneProfile.version === 18 ? phoneProfile : migrationProfile;
  const profile = {...structuredClone(original), version: 19};
  const mode = profile.perPrayer.find(item => item.suffix === 'mode');
  assert.ok(mode.choices.includes('off'));
  mode.choices = [...new Set([...mode.choices.filter(value => value !== 'off'), 'vibration'])];
  const rules = ['fajr', 'dhuhr', 'asr', 'maghrib', 'isha'].map(prayer =>
    ({version: 19, id: 'call.' + prayer + '.mode', from: 'off', to: 'silent'}));
  const previous = [captureAndroidPhoneSavedChoices(original)];
  const history = recordAndroidPhoneSavedChoices(profile, rules, previous);
  assert.deepEqual(history.at(-1).iphoneChoices, previous[0].iphoneChoices);
  const android = generatePhone('android', profile, rules, history);
  assert.deepEqual(android.choiceMigrations, rules);
  assert.ok(android.contract.perPrayer.find(item => item.suffix === 'mode').choices.includes('vibration'));
  assert.ok(!generatePhone('ios', profile, rules, history).contract.perPrayer
    .find(item => item.suffix === 'mode').choices.includes('off'));

  for (const [choice, defaultMode] of [['inherit', mode.default], ['inherit', 'inherit'], ['unknown', mode.default]]) {
    const invalid = structuredClone(profile);
    const invalidMode = invalid.perPrayer.find(item => item.suffix === 'mode');
    invalidMode.choices.push(choice);
    invalidMode.default = defaultMode;
    const error = /Invalid Android prayer mode choices: mode/;
    assert.throws(() => recordAndroidPhoneSavedChoices(invalid, rules, previous), error);
    assert.throws(() => generatePhone('android', invalid, rules, history), error);
  }
});

test('Android reserves native saved settings across contract generation and recording', () => {
  const android = generatePhone();
  assert.deepEqual(android.nativeFieldIntroductions, JSON.parse(readFileSync(
    new URL('../shared/data/android-phone-native-fields.json', import.meta.url), 'utf8')));
  for (const [id, since] of [['prayer.latitude', 1], ['audio.custom.fajr', 2], ['appearance.custom-palette', 18]])
    assert.equal(android.nativeFieldIntroductions[id], since);
  for (const id of ['prayer.latitude', 'audio.custom.fajr']) {
    const profile = {...structuredClone(phoneProfile), version: phoneProfile.version + 1};
    profile.controls.push({id, section: 'calculation', kind: 'choice', label: 'phone_mode', choices: ['silent'],
      default: 'silent', since: profile.version});
    const error = {message: 'Android contract shadows a native saved field: ' + id};
    assert.throws(() => generatePhone('android', profile, []), error);
    assert.throws(() => captureAndroidPhoneSavedChoices(profile), error);
    assert.throws(() => recordAndroidPhoneSavedChoices(profile, [], androidSavedChoices), error);
  }
  const next = captureAndroidPhoneSavedChoices({...migrationProfile, version: 19});
  const prior = next.nativeFieldIntroductions;
  const withoutLatitude = {...prior};
  delete withoutLatitude['prayer.latitude'];
  for (const [id, nativeFieldIntroductions] of [
    ['prayer.latitude', {...prior, 'prayer.latitude': 19}],
    ['prayer.latitude', withoutLatitude],
    ['prayer.future', {...prior, 'prayer.future': 18}],
    ['prayer.future', {...prior, 'prayer.future': 19}],
  ]) {
    const error = {message: 'Android native saved field registry changed: ' + id + ' at schema 18'};
    assert.throws(() => recordAndroidPhoneChoiceHistory(migrationHistory, {...next, nativeFieldIntroductions}, []), error);
    assert.throws(() => generatePhone('android', {...migrationProfile, version: 19}, [], [
      ...migrationHistory, {...next, nativeFieldIntroductions},
    ]), error);
  }
  assert.deepEqual(recordAndroidPhoneChoiceHistory(migrationHistory, next, []), [...migrationHistory, next]);
});

test('Android saved setting IDs are unique after expanding per-prayer choices', () => {
  const profile = {...structuredClone(migrationProfile), version: migrationProfile.version + 1};
  const setting = {id: 'call.fajr.mode', section: 'audio', kind: 'choice', label: 'phone_mode',
    choices: ['silent'], default: 'silent', since: profile.version};
  profile.controls.push(setting);
  for (const id of ['call.fajr.mode', 'call.isha.voice', 'call.maghrib.day-0-sound']) {
    setting.id = id;
    const error = {message: 'Duplicate Android saved setting ID: ' + id};
    assert.throws(() => recordAndroidPhoneSavedChoices(profile, [], migrationHistory), error);
    assert.throws(() => generatePhone('android', profile, [], migrationHistory), error);
  }

  setting.id = 'call.sunrise.mode';
  const history = recordAndroidPhoneSavedChoices(profile, [], migrationHistory);
  const android = generatePhone('android', profile, [], history);
  assert.deepEqual(android.contract.controls.find(item => item.id === setting.id), setting);
  assert.equal(history.at(-1).controlIntroductions[setting.id], profile.version);
  assert.equal(history.at(-1).perPrayerIntroductions.mode, migrationHistory[0].perPrayerIntroductions.mode);
});

test('iPhone history records data-driven additions and protects earlier timer and palette choices', () => {
  const expanded = structuredClone(migrationProfile);
  expanded.perPrayer.find(item => item.suffix === 'day-0-sound').choices.push('vibration');
  expanded.controls.find(item => item.id === 'quiet.mode').choices = ['vibration', 'silent'];
  const prior = captureAndroidPhoneSavedChoices(migrationProfile);
  const voices = JSON.parse(readFileSync(new URL('../shared/data/voices.json', import.meta.url), 'utf8'));
  assert.deepEqual(prior.iphoneChoices.controls['reminders.voice'], voices.map(voice => voice.id).sort());
  assert.deepEqual(captureAndroidPhoneSavedChoices(expanded).iphoneChoices, prior.iphoneChoices);
  assert.ok(generatePhone('ios', expanded, [], migrationHistory).contract.perPrayer
    .find(item => item.suffix === 'day-0-sound').choices.includes('vibration'));

  const later = {...migrationProfile, version: 19};
  const latest = captureAndroidPhoneSavedChoices(later);
  const timerId = 'reminders.close';
  const limited = structuredClone(later);
  limited.choiceGaps.push({id: timerId, values: ['10'], state: 'unimplemented', reason: 'Fixture before another interval.'});
  const limitedHistory = [captureAndroidPhoneSavedChoices({...limited, version: 18}), captureAndroidPhoneSavedChoices(limited)];
  assert.throws(() => generatePhone('ios', later, [], limitedHistory), /iPhone saved-choice history is stale/);
  assert.ok(generatePhone('ios', later, [], [limitedHistory[0], latest])
    .contract.controls.find(item => item.id === timerId).choices.includes('10'));
  assert.throws(() => generatePhone('ios', limited, [], [limitedHistory[0], latest]),
    /iPhone saved choice must remain available: reminders\.close \(10\) from schema 19/);

  const previousPalette = structuredClone(migrationHistory[0]);
  previousPalette.iphoneChoices.paletteBackgrounds.push('fixture-palette-scene');
  assert.throws(() => generatePhone('ios', later, [], [previousPalette, latest]),
    /iPhone saved choice must remain available: appearance\.custom-palette \(fixture-palette-scene\) from schema 18/);

  const previousVoice = structuredClone(prior);
  previousVoice.iphoneChoices.controls['reminders.voice'].push('retired-built-in-voice');
  const missingVoice = /iPhone saved choice must remain available: reminders\.voice \(retired-built-in-voice\) from schema 18/;
  assert.throws(() => generatePhone('ios', later, [], [previousVoice, latest]), missingVoice);
  assert.throws(() => recordAndroidPhoneSavedChoices(later, [], [previousVoice]), missingVoice);
});
test('Android rule-free upgrades retain introduced defaults for a later choice migration', () => {
  const id = 'reminders.close';
  const before = structuredClone(migrationProfile);
  const close = before.shared.findIndex(binding => binding.id === id);
  before.shared[close] = {id, state: 'unimplemented', reason: 'Fixture before the setting was introduced.'};
  const introduced = {...structuredClone(migrationProfile), version: 19};
  introduced.shared.find(binding => binding.id === id).since = 19;
  const history = [captureAndroidPhoneSavedChoices(before), captureAndroidPhoneSavedChoices(introduced)];
  const bumpedDefault = {...structuredClone(introduced), version: 20};
  bumpedDefault.shared.find(binding => binding.id === id).default = '5';
  history.push(captureAndroidPhoneSavedChoices(bumpedDefault));
  const ruleFree = generatePhone('android', bumpedDefault, [], history);
  assert.equal(ruleFree.contract.controls.find(item => item.id === id).default, '5');
  const oldSeed = ruleFree.choiceMigrationDefaults.find(item => item.id === id);
  assert.deepEqual(oldSeed, {since: 19, id, value: '0'});
  assert.equal(migrateAndroidPhoneChoice(ruleFree.choiceMigrations, id, oldSeed.value, 18), '0');

  const retired = {...structuredClone(bumpedDefault), version: 21};
  retired.choiceGaps.push({id, values: ['0'], state: 'unimplemented', reason: 'Fixture retires the original timer default.'});
  const rule = {version: 21, id, from: '0', to: '1'};
  const later = generatePhone('android', retired, [rule], [...history, captureAndroidPhoneSavedChoices(retired)]);
  const laterSeed = later.choiceMigrationDefaults.find(item => item.id === id);
  assert.deepEqual(laterSeed, oldSeed);
  assert.equal(migrateAndroidPhoneChoice(later.choiceMigrations, id, laterSeed.value, 18), '1');
  assert.equal(migrateAndroidPhoneChoice(later.choiceMigrations, id, oldSeed.value, 20), '1');
});
test('Android introduction defaults preserve weekday masks and the Fajr voice override', () => {
  const before = structuredClone(migrationProfile);
  before.perPrayer.find(item => item.suffix === 'voice').since = 2;
  const withOff = {...structuredClone(before), version: 19};
  withOff.perPrayer.find(item => item.suffix === 'day-0-sound').choices.push('off');
  const after = {...structuredClone(before), version: 20};
  after.perPrayer.find(item => item.suffix === 'weekdays').default = '63';
  const prayers = ['fajr', 'dhuhr', 'asr', 'maghrib', 'isha'];
  const rules = prayers.map(prayer => ({
    version: 20, id: 'call.' + prayer + '.day-0-sound', from: 'off', to: 'silent',
  }));
  const history = [before, withOff, after].map(captureAndroidPhoneSavedChoices);
  assert.equal(history[0].defaults.perPrayer.voice, 'inherit');
  assert.equal(history[0].defaults.fajrVoice, 'chebae_fajr');
  const phone = generatePhone('android', after, rules, history);
  assert.deepEqual(phone.choiceMigrationDefaults.filter(seed => ['call.fajr.voice', 'call.dhuhr.voice',
    'call.fajr.weekdays', 'call.fajr.day-0-sound'].includes(seed.id)), [
    {since: 2, id: 'call.dhuhr.voice', value: 'inherit'},
    {since: 4, id: 'call.fajr.day-0-sound', value: 'inherit'},
    {since: 2, id: 'call.fajr.voice', value: 'chebae_fajr'},
    {since: 2, id: 'call.fajr.weekdays', value: '127'},
  ]);
  assert.deepEqual(phone.choiceMigrations.find(rule => rule.id === 'call.fajr.day-0-sound'), rules[0]);
});
test('Android choice migrations end at choices that can load independently', () => {
  const original = structuredClone(migrationProfile);
  const profile = {...original, version: original.version + 2};
  const theme = {version: profile.version - 1, id: 'appearance.theme', from: 'aurora', to: 'custom'};
  const zone = {version: profile.version, id: 'prayer.zone', from: 'Europe/London', to: 'system'};
  assert.throws(() => generateAndroidFixture(profile, [theme]),
    /Invalid Android phone choice migration destination: appearance\.theme/);
  for (const id of ['reminders.voice', 'call.fajr.voice']) {
    assert.throws(() => generateAndroidFixture(profile, [{...theme, id, from: 'almalki'}]),
      {message: 'Invalid Android phone choice migration destination: ' + id + ' (custom)'});
  }
  assert.throws(() => generateAndroidFixture(profile, [{...zone, to: 'Asia/Riyadh'}]),
    /Invalid Android phone choice migration destination: prayer\.zone/);
  const inlineZone = structuredClone(profile);
  delete inlineZone.shared.find(binding => binding.id === zone.id).choiceSource;
  assert.throws(() => generateAndroidFixture(inlineZone, [{...zone, to: '60'}]),
    /Invalid Android phone choice migration destination: prayer\.zone/);
  const background = {...theme, id: 'appearance.background', from: 'dunes', to: 'plain'};
  const standaloneRetirement = {...structuredClone(profile), version: background.version};
  standaloneRetirement.choiceGaps.push({id: background.id, values: ['dunes'], state: 'unimplemented', reason: 'Fixture standalone gap.'});
  const withEmbeddedDunes = generateAndroidFixture(standaloneRetirement, [background]);
  assert.equal(withEmbeddedDunes.backgrounds.includes('dunes'), false);
  assert.ok(withEmbeddedDunes.themeBackgrounds.includes('dunes'));
  assert.equal(data.themes.ember.background, 'dunes');
  assert.equal(withEmbeddedDunes.presetBackgroundMigrations[0].recipes.ember, 'dunes');
  assert.throws(() => generateAndroidFixture(profile, [{...background, to: 'theme'}]),
    /Invalid Android phone choice migration destination: appearance\.background/);
  for (const alias of [{...background, from: 'solid'}, {...background, to: 'solid'}]) {
    assert.throws(() => generateAndroidFixture(profile, [alias]),
      /Android phone choice migration must use normalized background IDs/);
  }
  const plainRetirement = {...structuredClone(original), version: background.version};
  delete plainRetirement.shared.find(binding => binding.id === background.id).choiceAliases;
  plainRetirement.choiceGaps.push({id: background.id, values: ['solid'], state: 'unimplemented', reason: 'Fixture standalone gap.'});
  const replacesPlain = {...background, from: 'plain', to: 'dunes'};
  assert.deepEqual(generateAndroidFixture(plainRetirement, [replacesPlain]).choiceMigrations, [replacesPlain]);
  assert.throws(() => generateAndroidFixture(profile, [zone]),
    /Android choice migration does not retire a saved choice at schema 20: prayer\.zone \(Europe\/London\)/);
});
test('Android cannot retain a preset without its matching saved theme', () => {
  const profile = {...structuredClone(migrationProfile), version: migrationProfile.version + 1};
  const themeId = 'appearance.theme';
  const presetId = 'appearance.presets';
  const savedPreset = 'appearance.preset';
  const retirement = {id: themeId, values: ['ember'], state: 'unimplemented', reason: 'Fixture Ember retirement.'};
  const themeRule = {version: profile.version, id: themeId, from: 'ember', to: 'mihrab'};
  profile.choiceGaps.push(retirement);

  const error = /Android preset requires a matching theme choice: ember/;
  assert.throws(() => recordAndroidPhoneSavedChoices(profile, [themeRule], migrationHistory), error);
  assert.throws(() => generatePhone('android', profile, [themeRule], migrationHistory), error);

  profile.choiceGaps.push({...retirement, id: presetId});
  const presetRule = {...themeRule, id: savedPreset};
  const rules = [themeRule, presetRule];
  const history = recordAndroidPhoneSavedChoices(profile, rules, migrationHistory);
  const android = generatePhone('android', profile, rules, history);
  const iphone = generatePhone('ios', profile, [], history);
  for (const phone of [android, iphone]) {
    for (const id of [savedPreset, themeId])
      assert.ok(!phone.contract.controls.find(control => control.id === id).choices.includes('ember'));
  }
  assert.deepEqual(android.choiceMigrations, rules);
  const earlierAndroid = generatePhone('android', migrationProfile, [], migrationHistory);
  assert.ok(earlierAndroid.backgroundArt.recipes.ember.dunes.length > 0);
  assert.deepEqual(android.backgroundArt.recipes.ember, earlierAndroid.backgroundArt.recipes.ember);
  assert.equal(Object.hasOwn(history.at(-1).presetRecipes, 'ember'), false);
  const earlierIphone = generatePhone('ios', migrationProfile, [], migrationHistory);
  assert.ok(earlierIphone.backgroundArt.recipes.ember.dunes.length > 0);
  assert.deepEqual(iphone.backgroundArt.recipes, earlierIphone.backgroundArt.recipes);
  assert.deepEqual(iphone.themeOrder, earlierIphone.themeOrder);
});
test('the portable recipe catalog retains Ember after shared chooser retirement', () => {
  const retired = sharedUiControls.map(control => ['appearance.presets', 'appearance.theme'].includes(control.id)
    ? {...control, choices: uiChoices(control).filter(id => id !== 'ember')} : control);
  const catalog = renderUiCatalog(retired);
  const recipes = Object.keys(generatePhone('ios').backgroundArt.recipes);
  assert.ok(recipes.includes('ember'));
  assert.ok(catalog.includes('    val builtInThemeIds = arrayOf(' + recipes.map(id => JSON.stringify(id)).join(', ') + ')\n'));
});
test('a retired preset keeps the artwork needed by its standalone theme', () => {
  const profile = {...structuredClone(migrationProfile), version: migrationProfile.version + 1};
  profile.choiceGaps.push({id: 'appearance.presets', values: ['ember'], state: 'unimplemented', reason: 'Fixture preset retirement.'});
  const rule = {version: profile.version, id: 'appearance.preset', from: 'ember', to: 'mihrab'};
  const history = recordAndroidPhoneSavedChoices(profile, [rule], migrationHistory);
  for (const platform of ['android', 'ios']) {
    const baseline = generatePhone(platform, migrationProfile, [], migrationHistory);
    const candidate = generatePhone(platform, profile, [rule], history);
    const options = id => candidate.contract.controls.find(control => control.id === id).choices;
    assert.ok(!options('appearance.preset').includes('ember'));
    assert.ok(options('appearance.theme').includes('ember'));
    assert.ok(baseline.backgroundArt.recipes.ember.dunes.length > 0);
    assert.deepEqual(candidate.backgroundArt.recipes.ember, baseline.backgroundArt.recipes.ember);
    assert.equal(Object.hasOwn(candidate.backgroundArt.recipeAliases, 'ember'), false);
    if (platform === 'ios') {
      assert.deepEqual(candidate.themeOrder, Object.keys(data.themes));
      assert.deepEqual(candidate.themeOrder, baseline.themeOrder);
    }
  }
});

test('Android keeps Dunes when its preset and standalone choice retire together or separately', () => {
  const preset = {version: 19, id: 'appearance.preset', from: 'ember', to: 'mihrab'};
  const background = {version: 19, id: 'appearance.background', from: 'dunes', to: 'plain'};
  const v19 = {...structuredClone(migrationProfile), version: 19};
  v19.choiceGaps.push({id: 'appearance.presets', values: ['ember'], state: 'unimplemented', reason: 'Fixture preset retirement.'});
  const afterPreset = recordAndroidPhoneSavedChoices(v19, [preset], migrationHistory);
  const retireDunes = {id: background.id, values: ['dunes'], state: 'unimplemented', reason: 'Fixture background retirement.'};
  for (const [version, earlier, rules] of [
    [19, migrationHistory, [preset, background]],
    [20, afterPreset, [preset, {...background, version: 20}]],
  ]) {
    const profile = {...v19, version, choiceGaps: [...v19.choiceGaps, retireDunes]};
    const history = recordAndroidPhoneSavedChoices(profile, rules, earlier);
    const [frame] = generatePhone('android', profile, rules, history).presetBackgroundMigrations;
    assert.equal(frame.version, version);
    assert.equal(frame.recipes.ember, 'dunes');
  }
});

test('Android standalone background aliases must name drawable scenes', () => {
  const profile = {...structuredClone(migrationProfile), version: migrationProfile.version + 1};
  const id = 'appearance.background';
  const background = profile.shared.find(control => control.id === id);
  background.choiceAliases.dunes = 'android_dunes';
  const rule = {version: profile.version, id, from: 'dunes', to: 'android_dunes'};
  const error = /Android standalone background has no packaged artwork or recipe: android_dunes/;
  for (const migrations of [[], [rule]]) {
    assert.throws(() => recordAndroidPhoneSavedChoices(profile, migrations, migrationHistory), error);
    assert.throws(() => generatePhone('android', profile, migrations, migrationHistory), error);
  }

  background.choiceAliases.dunes = 'golden_coast';
  profile.choiceGaps.push({id, values: ['golden_coast'], state: 'unimplemented', reason: 'Fixture avoids a duplicate alias.'});
  const replacement = {...rule, to: 'golden_coast'};
  const history = recordAndroidPhoneSavedChoices(profile, [replacement], migrationHistory);
  const phone = generatePhone('android', profile, [replacement], history);
  assert.deepEqual(phone.choiceMigrations, [replacement]);
  assert.ok(!phone.backgrounds.includes('dunes'));
  assert.ok(['golden_coast', 'halo', 'plain', 'theme'].every(scene => phone.backgrounds.includes(scene)));
});

test('Android standalone backgrounds store Plain under one canonical ID', () => {
  const profile = {...structuredClone(migrationProfile), version: migrationProfile.version + 1};
  const id = 'appearance.background';
  const aliases = profile.shared.find(control => control.id === id).choiceAliases;
  aliases.halo = 'solid';
  const rule = {version: profile.version, id, from: 'halo', to: 'plain'};
  const error = /Android standalone background must use a canonical ID: solid/;
  assert.throws(() => recordAndroidPhoneSavedChoices(profile, [rule], migrationHistory), error);
  assert.throws(() => generatePhone('android', profile, [rule], migrationHistory), error);

  delete aliases.halo;
  profile.choiceGaps.push({id, values: ['halo'], state: 'unimplemented', reason: 'Fixture standalone retirement.'});
  const history = recordAndroidPhoneSavedChoices(profile, [rule], migrationHistory);
  const phone = generatePhone('android', profile, [rule], history);
  assert.ok(phone.backgrounds.includes('plain') && !phone.backgrounds.includes('solid'));
  assert.ok(history.at(-1).controls[id].includes('plain') && !history.at(-1).controls[id].includes('solid'));
  assert.ok(phone.themeBackgrounds.includes('solid'));
  assert.deepEqual(phone.choiceMigrations, [rule]);
});

test('Android can retire an imported palette scene without removing it elsewhere', () => {
  const profile = {...structuredClone(migrationProfile), version: migrationProfile.version + 1};
  const nativeRule = {version: profile.version, id: 'appearance.background', from: 'dunes', to: 'halo'};
  const rule = {...nativeRule, scope: 'palette'};
  const history = recordAndroidPhoneSavedChoices(profile, [rule], migrationHistory);
  const android = generatePhone('android', profile, [rule], history);
  const iphone = generatePhone('ios', profile, [], history);
  assert.deepEqual(android.paletteChoiceMigrations, [nativeRule]);
  assert.deepEqual(android.choiceMigrations, []);
  assert.ok(!android.themeBackgrounds.includes('dunes') && android.themeBackgrounds.includes('halo'));
  assert.ok(android.backgrounds.includes('dunes'));
  assert.ok(history.at(-1).iphoneChoices.paletteBackgrounds.includes('dunes'));
  assert.ok(!history.at(-1).paletteBackgrounds.includes('dunes'));
  const original = generatePhone('ios', migrationProfile, [], migrationHistory);
  assert.deepEqual({...iphone, contract: {...iphone.contract, version: migrationProfile.version}}, original);
  assert.throws(() => generatePhone('android', profile, [], history), /saved-choice history is stale/);

  for (const candidate of [{...rule, scope: 'standalone'}, {...rule, id: 'quiet.mode'}])
    assert.throws(() => recordAndroidPhoneSavedChoices(profile, [candidate], migrationHistory),
      /Invalid Android phone choice migration scope/);
  assert.throws(() => recordAndroidPhoneSavedChoices(profile, [rule, {...rule, to: 'plain'}], migrationHistory),
    /Duplicate Android phone choice migration/);
  assert.throws(() => recordAndroidPhoneSavedChoices(profile, [{...rule, from: 'theme'}], migrationHistory),
    /Android palette background migration does not retire a saved scene/);
  assert.throws(() => recordAndroidPhoneSavedChoices(profile, [{...rule, to: 'unavailable'}], migrationHistory),
    /Invalid Android palette background migration destination/);
});
test('Android background migrations replay the exact standalone and palette catalog histories', () => {
  const id = 'appearance.background';
  const v19 = {...structuredClone(migrationProfile), version: 19};
  const standDunes = {version: 19, id, from: 'dunes', to: 'plain'};
  const paletteDunes = {...standDunes, to: 'halo'};
  v19.choiceGaps.push({id, values: ['dunes'], state: 'unimplemented', reason: 'Fixture standalone retirement.'});
  const rules19 = [standDunes, {...paletteDunes, scope: 'palette'}];
  const history19 = recordAndroidPhoneSavedChoices(v19, rules19, migrationHistory);
  const old = generatePhone('android', v19, rules19, history19);
  const v20 = {...structuredClone(v19), version: 20};
  const standHalo = {version: 20, id, from: 'halo', to: 'plain'};
  const paletteHalo = {...standHalo, to: 'miqat_signature'};
  v20.choiceGaps[0].values.push('halo');
  const rules20 = [...rules19, standHalo, {...paletteHalo, scope: 'palette'}];
  const history20 = recordAndroidPhoneSavedChoices(v20, rules20, history19);
  const v21 = {...v20, version: 21};
  const history21 = recordAndroidPhoneSavedChoices(v21, rules20, history20);
  const newPhone = generatePhone('android', v21, rules20, history21);
  assert.deepEqual(old.paletteChoiceMigrations, [paletteDunes]);
  assert.deepEqual(newPhone.choiceMigrations, [standDunes, standHalo]);
  assert.deepEqual(newPhone.paletteChoiceMigrations, [paletteDunes, paletteHalo]);
  const presetScenes = history => Object.fromEntries(Object.entries(history.at(-1).presetRecipes)
    .map(([id, recipe]) => [id, recipe.scene]));
  assert.deepEqual(newPhone.presetBackgroundMigrations, [
    {version: 19, recipes: presetScenes(history19)},
    {version: 20, recipes: presetScenes(history20)},
  ]);
  assert.ok(!newPhone.themeBackgrounds.includes('dunes') && !newPhone.themeBackgrounds.includes('halo'));
  assert.ok(!newPhone.backgrounds.includes('dunes') && !newPhone.backgrounds.includes('halo'));
  assert.ok(history21.at(-1).iphoneChoices.paletteBackgrounds.includes('dunes'));
  assert.doesNotThrow(() => generatePhone('ios', v21, [], history21));
  assert.equal(migrateAndroidPhoneChoice(newPhone.paletteChoiceMigrations, id, 'dunes', 18), 'miqat_signature');
  const step = migrateAndroidPhoneChoice(old.paletteChoiceMigrations, id, 'dunes', 18);
  assert.equal(step, 'halo');
  assert.equal(migrateAndroidPhoneChoice(newPhone.paletteChoiceMigrations, id, step, 19), 'miqat_signature');
  assert.equal(migrateAndroidPhoneChoice(newPhone.paletteChoiceMigrations, id, 'dunes', 21), 'dunes');

  assert.throws(() => recordAndroidPhoneSavedChoices({...migrationProfile, version: 19}, [standDunes], migrationHistory),
    /does not retire a saved scene at schema 19: dunes/);
  assert.throws(() => recordAndroidPhoneSavedChoices(v21, rules20, history19),
    /exact saved-choice snapshot for schema 20/);
  const retiredDestination = {...paletteHalo, to: 'dunes', scope: 'palette'};
  assert.throws(() => recordAndroidPhoneSavedChoices(v20, [...rules19, standHalo, retiredDestination], history19),
    /Invalid Android palette background migration destination at schema 20: dunes/);

  const withoutTheme = structuredClone(v19);
  withoutTheme.choiceGaps[0].values.push('theme');
  const themeRule = {...standDunes, from: 'theme'};
  const noTheme = generateAndroidFixture(withoutTheme, [standDunes, themeRule]);
  assert.deepEqual(noTheme.presetBackgroundMigrations, [{version: 19, recipes: {}}]);
  assert.deepEqual(noTheme.paletteChoiceMigrations, []);
});
test('both phone render contracts offer Custom only in the staged theme carousel', () => {
  const {surface} = JSON.parse(readFileSync(new URL('../shared/design/mihrab/tokens.json', import.meta.url)));
  for (const platform of ['android', 'ios']) {
    const {contract, themeGlassOpacity} = generatePhone(platform);
    const control = id => contract.controls.find(item => item.id === id);
    assert.equal(control('appearance.theme').save, 'apply');
    assert.ok(control('appearance.theme').choices.includes('custom'));
    assert.ok(!control('appearance.preset').choices.includes('custom'));
    assert.equal(themeGlassOpacity, surface.glass.opacity.$value);
  }
});
test('Android follows a preset for a retired background only when its artwork is unchanged', t => {
  const profile = {...structuredClone(migrationProfile), version: migrationProfile.version + 1};
  const rule = {version: profile.version, id: 'appearance.background', from: 'dunes', to: 'plain'};
  profile.choiceGaps.push({id: rule.id, values: [rule.from], state: 'unimplemented', reason: 'Fixture retirement.'});
  const baseline = recordAndroidPhoneSavedChoices(profile, [rule], migrationHistory);
  assert.equal(generatePhone('android', profile, [rule], baseline).presetBackgroundMigrations[0].recipes.ember, 'dunes');

  const read = fs.readFileSync;
  t.mock.method(fs, 'readFileSync', (path, ...args) => {
    const original = read(path, ...args);
    return path instanceof URL && path.pathname.endsWith('/shared/design/assets/themes/ember.json')
      ? JSON.stringify({...JSON.parse(original), lighting: 90}) : original;
  });
  syncBuiltinESMExports();
  try {
    const updated = recordAndroidPhoneSavedChoices(profile, [rule], migrationHistory);
    const before = migrationHistory[0].presetRecipes.ember;
    const after = updated.at(-1).presetRecipes.ember;
    assert.equal(after.scene, before.scene);
    assert.notEqual(after.artwork, before.artwork);
    const generated = generatePhone('android', profile, [rule], updated);
    assert.equal(generated.presetBackgroundMigrations[0].recipes.ember, undefined);
    assert.deepEqual(generated.choiceMigrations, [rule]);
  } finally {
    t.mock.restoreAll();
    syncBuiltinESMExports();
  }
});

test('phone carousels name and render every background with offline assets in each theme', () => {
  const phone = generatePhone();
  const iphone = generatePhone('ios');
  const {recipes: androidRecipes, recipeAliases: androidAliases, ...art} = phone.backgroundArt;
  const {recipes: iphoneRecipes, recipeAliases: iphoneAliases, ...iphoneArt} = iphone.backgroundArt;
  assert.deepEqual(iphoneArt, art);
  assert.equal(Object.hasOwn(iphone, 'themeBackgrounds'), false);
  const background = sharedUiControls.find(control => control.id === 'appearance.background');
  const canonical = uiChoices(background);
  const omitted = phoneProfile.choiceGaps.find(gap => gap.id === background.id)?.values ?? [];
  const aliases = phoneProfile.shared.find(binding => binding.id === background.id).choiceAliases ?? {};
  assert.deepEqual(phone.backgrounds, canonical.filter(id => !omitted.includes(id)).map(id => aliases[id] ?? id));
  const {paletteBackgrounds, iphoneChoices} = androidSavedChoices.at(-1);
  assert.deepEqual(phone.themeBackgrounds, canonical.filter(id => paletteBackgrounds.includes(androidPhoneBackgroundChoice(id))));
  assert.deepEqual(new Set(Object.keys(androidRecipes)), new Set(Object.keys(data.themes)));
  assert.deepEqual(new Set(Object.keys(iphoneRecipes)), new Set(iphoneChoices.controls['appearance.theme']));
  assert.deepEqual(androidRecipes, iphoneRecipes);
  for (const [platform, recipes, recipeAliases, palette] of [
    [phone, androidRecipes, androidAliases, phone.themeBackgrounds],
    [iphone, iphoneRecipes, iphoneAliases, iphoneChoices.paletteBackgrounds],
  ]) {
    const theme = platform.contract.controls.find(control => control.id === 'appearance.theme');
    const preset = platform.contract.controls.find(control => control.id === 'appearance.preset');
    assert.deepEqual(recipeAliases, theme.choices.includes('custom') ? {custom: preset.default} : {});
    const rendered = new Set([...platform.backgrounds, ...palette].map(androidPhoneBackgroundChoice));
    for (const id of rendered) {
      assert.ok(art.labels[id].en && art.labels[id].ar);
      if (id === 'theme' || id === 'plain' || art.scenes.includes(id)) continue;
      assert.equal(art.groundRoles[id], id === 'lattice' ? 'lapis-900' : 'lapis-950');
      for (const [themeId, scenes] of Object.entries(recipes)) {
        const layers = scenes[id];
        assert.ok(layers.length > 0, themeId + '/' + id);
        for (const layer of layers) {
          assert.ok(Number.isFinite(layer.opacity) && layer.opacity >= 0 && layer.opacity <= 1);
          const path = art.patterns.includes(layer.mask)
            ? '../platforms/android-tv/src/main/res/drawable-nodpi/bg_' + layer.mask + '.png'
            : '../shared/design/phone/masks/' + layer.mask + '.png';
          assert.equal(readFileSync(new URL(path, import.meta.url)).toString('ascii', 1, 4), 'PNG');
        }
      }
    }
  }
  assert.equal(art.daylight.length, 24 * 60);
  assert.ok(art.daylight[0] < art.daylight[540] && art.daylight[540] < art.daylight[720]);
  assert.equal(art.daylight[0], art.daylight[1439]);
});
test('native icons reuse canonical geometry, preserve filled dots and reject active SVG',()=>{
  const icons=JSON.parse(readFileSync(new URL('../shared/design/icons.json',import.meta.url)));
  for(const svg of Object.values(icons)){const vector=vectorIcon(svg);assert.match(vector,/viewportWidth="24"/);assert.match(vector,/android:pathData=/);}
  assert.match(vectorIcon(icons.back,true),/autoMirrored="true"/);
  assert.match(vectorIcon(icons.more),/fillColor="#FFFFFFFF"/);
  assert.throws(()=>vectorIcon('<script/>'));
});
test('both phones place Device health in Support while paired-TV repair stays separate', () => {
  for (const platform of ['android', 'ios']) {
    const {contract} = generatePhone(platform);
    assert.equal(contract.actions.find(({id}) => id === 'device.health')?.section, 'support');
    assert.equal(contract.actions.some(({id}) => id === 'device.repair'), false);
  }
  assert.deepEqual(data.text.phone_device_health, {en: 'Device health', ar: 'حالة الجهاز'});
});
test('remote commands reference canonical action controls only',()=>{
  const canonical=JSON.parse(readFileSync(new URL('../shared/data/ui-contract.json',import.meta.url)));
  assert.equal(data.commands.length,7);assert.equal(new Set(data.commands).size,data.commands.length);
  for(const id of data.commands)assert.ok(canonical.some(c=>c.id===id&&c.kind==='action'),id);
});
test('every canonical control has bilingual phone metadata and an explicit action route',()=>{
  const source=JSON.parse(readFileSync(new URL('../shared/data/ui-contract.json',import.meta.url)));
  for(const profile of Object.values(data.profiles)) {
    assert.equal(new Set(profile.map(x=>x.id)).size,profile.length);
    for(const {id,section} of profile) {
      assert.ok(data.sections[section]?.ar && data.sections[section]?.en, `${id} section ${section}`);
    }
    for(const c of source) {
      const bound=profile.find(x=>x.id===c.id);
      assert.ok(bound?.title.ar && bound.title.en,c.id);
      if(c.kind==='action') assert.ok(bound.route,c.id);
      if(!bound.available) assert.ok(bound.reason,c.id);
      for(const o of bound.options) assert.ok(o.ar && o.en,c.id+'='+o.value);
      if(bound.available && c.kind==='choice') assert.ok(bound.options.some(x=>x.value===bound.default),c.id);
    }
  }
});
test('profiles preserve real differences without treating missing shortcuts as missing functionality',()=>{
  assert.deepEqual(Object.keys(generate(['lg']).profiles),['lg']);
  assert.deepEqual(generate(['lg']).profiles.lg,data.profiles.lg);
  const sharedBackgrounds = generate(['lg'], {wireOnly:true}).profiles.lg.find(control => control.id === 'appearance.background');
  assert.ok(sharedBackgrounds.options.some(option => option.value === sharedBackgrounds.default));
  assert.ok(sharedBackgrounds.options.every(option => !['theme', 'lattice', 'panorama', 'daylight', 'mountains', 'dunes', 'halo', 'night_sky'].includes(option.value)));
  const item=(profile,id)=>data.profiles[profile].find(x=>x.id===id);
  assert.equal(item('lg','radio.playback').available,false);
  assert.equal(item('lg','radio.play').available,true);
  assert.equal(item('lg','radio.stop').available,true);
  const androidZone = item('android','prayer.zone');
  assert.ok(androidZone.available);
  assert.equal(androidZone.default,'system');
  assert.deepEqual(androidZone.options,item('lg','prayer.zone').options);
  assert.deepEqual(androidZone.options.map(o=>o.value),['system',...Array.from({length:105},(_,i)=>String(-720+i*15))]);
  const alerts=generate(['android'],{wireOnly:true}).profiles.android.find(c=>c.id==='reminders.enabled');
  assert.equal(alerts.kind,'toggle');
  assert.equal(alerts.available,true);
  assert.equal(alerts.default,'true');
  assert.deepEqual(item('android','display.digits').options.map(x=>x.value),['western','eastern']);
  assert.deepEqual(generate(['android'],{wireOnly:true}).profiles.android.find(c=>c.id==='display.digits').options,
    item('android','display.digits').options);
  const methods=JSON.parse(readFileSync(new URL('../shared/data/methods.json',import.meta.url))).map(method=>method.id);
  for (const profile of [data,generate(['android'],{wireOnly:true})]) {
    assert.deepEqual(profile.profiles.android.find(c=>c.id==='prayer.method').options.map(o=>o.value),methods);
  }
  const timeout = item('android','display.bar-timeout');
  assert.equal(timeout.available,true);
  assert.equal(timeout.default,'0');
  assert.deepEqual(timeout.options.map(option=>option.value),['0','10','20','30']);
  assert.equal(timeout.options[0].en,'Manual');
  assert.equal(item('lg','display.bar-timeout').default,'20');
  assert.equal(item('android','reminders.volume').available,true);
  assert.equal(item('android','reminders.volume').default,'100');
  assert.equal(item('lg','reminders.volume').available,true);
  assert.equal(item('android','device.remote').available,true);
  assert.equal(item('lg','device.remote').available,false);
  assert.equal(item('android','reminders.per-prayer').available,true);
  for (const platform of ['android', 'lg']) {
    const reset = item(platform, 'offsets.reset');
    assert.equal(reset.available, true);
    assert.equal(reset.route, 'reset-offsets');
  }
  assert.equal(item('lg','adhan.quiet-input').route,'tv-step');
  assert.equal(data.commands.includes('adhan.quiet-input'),false);
  assert.equal(item('lg','appearance.theme').options.some(x=>x.value==='custom'),false);
  assert.equal(item('lg','appearance.favourites').available,true);
  assert.equal(item('android','favourites.add').available,true);
  for (const control of data.profiles.lg.filter(control => control.section === 'favourites')) {
    assert.equal(control.available,false,control.id + ' belongs to the TV app menu');
  }
  assert.deepEqual(item('lg','display.language').options.map(x=>x.value), ['ar','en']);
  assert.deepEqual(item('lg','display.clock').options.map(x=>x.value), ['12','24']);
  assert.equal(item('android','display.language').options[0].value, 'system');
  assert.equal(item('android','display.clock').options[0].value, 'system');
  for (const profile of ['android', 'lg']) {
    for (const id of ['appearance.presets', 'appearance.advanced', 'appearance.apply']) {
      assert.equal(item(profile, id).available, false);
    }
    assert.equal(item(profile, 'appearance.theme').available, true);
    assert.equal(item(profile, 'appearance.background').available, true);
  }
});
test('generation is deterministic and never includes network addresses or audio bytes',()=>{
  assert.deepEqual(data,generate());
  assert.equal(/https?:\/\//.test(JSON.stringify(data)),false);
  assert.equal(data.profiles.android.find(x=>x.id==='favourites.order').maximum,9);
});
test('companion copy is bilingual and compact/mihrab positions remain independently editable',()=>{
  for(const [key,value] of Object.entries(data.text))assert.ok(value.ar?.trim()&&value.en?.trim(),key);
  for(const controls of Object.values(data.profiles)) {
    assert.deepEqual(controls.find(x=>x.id==='appearance.position').options.map(x=>x.value),['auto','left','right']);
    assert.deepEqual(controls.find(x=>x.id==='appearance.compact-position').options.map(x=>x.value),['top','bottom']);
  }
  const manifest=readFileSync(new URL('android/src/main/AndroidManifest.xml',import.meta.url),'utf8');
  assert.match(manifest,/<uses-permission android:name="android.permission.SCHEDULE_EXACT_ALARM" android:maxSdkVersion="32"/);
  assert.deepEqual([...manifest.matchAll(/<uses-permission android:name="([^"]+)"/g)].map(x=>x[1]),['INTERNET','ACCESS_NETWORK_STATE','REQUEST_INSTALL_PACKAGES','UPDATE_PACKAGES_WITHOUT_USER_ACTION','CAMERA','ACCESS_COARSE_LOCATION','ACCESS_FINE_LOCATION','ACCESS_BACKGROUND_LOCATION','POST_NOTIFICATIONS','SCHEDULE_EXACT_ALARM','USE_EXACT_ALARM','RECEIVE_BOOT_COMPLETED','FOREGROUND_SERVICE','FOREGROUND_SERVICE_MEDIA_PLAYBACK','WAKE_LOCK','MODIFY_AUDIO_SETTINGS','USE_FULL_SCREEN_INTENT','VIBRATE'].map(x=>'android.permission.'+x));
});

test('iPhone discovers the same declared Android TV setup services as Android', () => {
  const read = path => readFileSync(new URL(path, import.meta.url), 'utf8');
  const quotedServices = source => [...source.matchAll(/"(_adb[^"]*\._tcp)"/g)].map(match => match[1]).sort();
  const android = read('../installer/src/main/java/tv/miqat/installer/Finder.java');
  const discovery = read('ios/Sources/TVSetupDiscovery.swift');
  const declared = read('ios/Info.plist').match(/<key>NSBonjourServices<\/key>\s*<array>([\s\S]*?)<\/array>/);
  assert.ok(declared, 'iOS local network declaration');
  const allowed = [...declared[1].matchAll(/<string>([^<]+)<\/string>/g)].map(match => match[1]).sort();
  assert.equal(allowed.length, 3);
  assert.deepEqual(quotedServices(discovery), allowed);
  assert.deepEqual(quotedServices(android), allowed);
  for (const [key] of discovery.matchAll(/tv_find_[a-z]+/g)) {
    assert.ok(data.text[key]?.en && data.text[key]?.ar, key);
  }
});

test('new branding settings reach both profiles with canonical scenes and immediate opacity',()=>{
  for(const profile of Object.values(data.profiles)) {
    const opacity=profile.find(c=>c.id==='appearance.mihrab-opacity');
    assert.ok(opacity.available);assert.equal(opacity.save,'immediate');assert.equal(opacity.default,'85');
    const choices=profile.find(c=>c.id==='appearance.background').options.map(c=>c.value);
    assert.equal(choices[0],'miqat_signature');
    assert.equal(profile.find(c=>c.id==='appearance.background').options[0].en,'Miqat signature');
    assert.ok(choices.includes('miqat_quiet'));
  }
});

test('phone alert metadata keeps independent enable, weekday overrides and relative audio bounds',()=>{
 const {contract,cities}=generatePhone();
 assert.equal(contract.version,androidSavedChoices.at(-1).version);
 const close=contract.controls.find(control=>control.id==='reminders.close');
 assert.equal(close.default,'0');
 assert.deepEqual(close.choices,['0','1','5','10']);
 const weekStart = contract.controls.find(control => control.id === 'prayer.week-start');
 assert.deepEqual(weekStart.choices, ['6', '7', '1', '2']);
 assert.equal(weekStart.default, '7');
 assert.equal(cities.find(city => city.countryEn === 'United Kingdom').id, 'london');
 assert.deepEqual(contract.controls.find(c=>c.id==='reminders.alarm-mode'),{id:'reminders.alarm-mode',section:'audio',kind:'toggle',label:'phone_alarm_sound',default:'false',since:7});
 assert.equal(contract.perPrayer.find(c=>c.suffix==='enabled').default,'true');
 for(let day=0;day<7;day++) {
  const suffix = `day-${day}-sound`;
  const configured = phoneProfile.perPrayer.find(control => control.suffix === suffix);
  assert.deepEqual(contract.perPrayer.find(control => control.suffix === suffix).choices, configured.choices);
  assert.equal(contract.perPrayer.find(c=>c.suffix===`day-${day}-vibrate`).default,'false');
 }
 for(const c of [contract.controls.find(c=>c.id==='reminders.length-percent'),contract.perPrayer.find(c=>c.suffix==='length-percent')])
  assert.deepEqual([c.minimum,c.maximum,c.step,c.default],[5,100,5,'100']);
 const tone=shortTone();
 assert.equal(tone.toString('ascii',0,4),'RIFF');assert.equal(tone.toString('ascii',8,12),'WAVE');
 assert.equal(tone.readUInt32LE(4),tone.length-8);assert.equal(tone.readUInt32LE(40),tone.length-44);
 assert.ok(Math.abs((tone.length-44)/2/tone.readUInt32LE(24)-0.18)<0.0001);
 for(const prayer of JSON.parse(readFileSync(new URL('../shared/design/prayer-icons.json',import.meta.url))).prayers)
  assert.ok(vectorIcon(`<path d="${prayer.path}"/>`).includes(prayer.path));
});

test('phone alert presentation adds shared controls without enabling disabled alerts or sunrise', () => {
 for (const platform of ['android', 'ios']) {
  const {contract} = generatePhone(platform);
  const controls = Object.fromEntries(contract.controls.map(control => [control.id, control]));
  for (const [id, value] of Object.entries({
    'reminders.enabled': 'false', 'reminders.before': '0', 'reminders.spoken': 'false',
    'reminders.announce': 'false', 'reminders.adhan': 'true',
  })) assert.equal(controls[id].default, value);
  assert.deepEqual(controls['reminders.before'].choices, ['5', '10', '15', '20', '30', '0']);
  assert.deepEqual(Object.keys(controls).filter(id => id.startsWith('prayer.adhan-')),
    ['prayer.adhan-fajr', 'prayer.adhan-dhuhr', 'prayer.adhan-asr', 'prayer.adhan-maghrib', 'prayer.adhan-isha']);
  assert.ok(contract.actions.some(action => action.id === 'reminders.per-prayer'));
 }
});

test('native literal copy references resolve to bilingual canonical text',()=>{
  const directory=new URL('./android/src/main/java/tv/miqat/companion/',import.meta.url);
  for(const name of readdirSync(directory).filter(name=>name.endsWith('.java'))){
    const source=readFileSync(new URL(name,directory),'utf8');
    for(const [,key] of source.matchAll(/\bt\("([^"\n]+)"\)/g))
      assert.ok(data.text[key]?.en&&data.text[key]?.ar,`${name}: unknown text ${key}`);
  }
});

test('phone event dates and prayer verse preserve their canonical sources',()=>{
  const phone=generatePhone();
  assert.deepEqual(phone.hijriEvents,JSON.parse(readFileSync(new URL('../shared/data/hijri-events.json',import.meta.url))));
  assert.deepEqual(phone.prayerVerse,JSON.parse(readFileSync(new URL('../shared/data/sacred-text.json',import.meta.url))).prayerVerse);
  assert.equal(phone.hijriEvents.find(e=>e.month===9&&e.day===27),undefined);
});

test('phone test actions are canonical',()=>{
 for (const platform of ['android', 'ios']) {
  const {contract}=generatePhone(platform);
  const actions = contract.actions.filter(a=>a.id.startsWith('tests.'));
  assert.deepEqual(actions.map(a=>a.id).sort(), [
   'tests.adhan-full', 'tests.adhan-short', 'tests.announcement', 'tests.background', 'tests.cancel',
   'tests.open', 'tests.phone-adhan', 'tests.phone-notification', 'tests.prayer', 'tests.spoken',
  ]);
  assert.deepEqual(actions.find(a=>a.id==='tests.prayer').choices, ['0','2','3','4','5']);
 }
 });

test('phone radio uses the canonical station catalog and playback actions',()=>{
 const source=JSON.parse(readFileSync(new URL('../shared/data/stations.json',import.meta.url),'utf8'));
 for (const platform of ['android','ios']) {
  const {contract,stations}=generatePhone(platform);
  assert.deepEqual(stations,source);
  const actions=contract.actions.filter(a=>a.section==='radio');
  assert.deepEqual(actions.map(a=>a.id).sort(),['radio.pause','radio.play','radio.playback','radio.resume','radio.station','radio.stop']);
  assert.deepEqual(actions.find(a=>a.id==='radio.station').choices,source.map(s=>s.id));
  for (const id of ['radio.playback','radio.resume']) assert.equal(actions.find(a=>a.id===id).kind,'toggle');
 }
});

test('phone Home layout keeps the shared choices and legacy defaults',()=>{
 for (const platform of ['android','ios']) {
   const {contract}=generatePhone(platform);
   const get=id=>contract.controls.find(control=>control.id===id);
   assert.deepEqual(get('appearance.countdown').choices,['mihrab','compact','hidden']);
   assert.deepEqual(get('appearance.position').choices,['auto','left','right','top','bottom']);
   assert.deepEqual(get('appearance.prayers').choices,['all','current','next','both','none']);
   assert.equal(get('appearance.mihrab-opacity').default,'85');
   for (const id of ['appearance.countdown','appearance.position','appearance.prayers','appearance.mihrab-opacity'])
     assert.equal(get(id).since,17,id);
   assert.ok(contract.actions.some(action=>action.id==='appearance.reset'));
 }
});

test('phone variants keep real platform differences and the six existing offset keys',()=>{
 const android=generatePhone().contract, ios=generatePhone('ios').contract;
 const has=(contract,id)=>contract.actions.some(action=>action.id===id);
 assert.ok(has(android,'about.check-updates') && !has(ios,'about.check-updates'));
 for (const contract of [android, ios])
   assert.deepEqual(contract.actions.find(a=>a.id==='offsets.reset'),
     {id:'offsets.reset',section:'offsets',label:'resetOffsets',component:'button'});
 for (const profile of [android, ios]) {
   const motion = profile.controls.find(control => control.id === 'display.reduce-motion');
   assert.equal(motion.semanticId, 'appearance.reduce-motion');
   assert.equal(motion.section, 'appearance');
   assert.equal(motion.default, 'false');
   assert.equal(motion.component, 'toggle');
 }
 for (const platform of [android, ios])
   assert.deepEqual(platform.actions.find(action=>action.id==='prayer.online'),
     {id:'prayer.online',section:'calculation',label:'checkOnline',component:'button'});
 const offsets=android.controls.filter(c=>c.range==='prayer-offset');
 assert.deepEqual(offsets.map(c=>c.id),['call.fajr.offset','prayer.sunrise-offset','call.dhuhr.offset','call.asr.offset','call.maghrib.offset','call.isha.offset']);
 assert.deepEqual(offsets.map(c=>c.semanticId),['offsets.fajr','offsets.sunrise','offsets.dhuhr','offsets.asr','offsets.maghrib','offsets.isha']);
 assert.equal(android.controls.find(c=>c.id==='appearance.preset').semanticId,'appearance.presets');
 assert.equal(android.controls.find(c=>c.id==='reminders.enabled').semanticId,'reminders.enabled');
 assert.ok(!android.perPrayer.some(c=>c.suffix==='offset'));
});

test('Android adapters must implement new visible controls and inherit only declared gaps', () => {
  const controls = [
    {id: 'about.tools', kind: 'action', shared: true},
    {id: 'display.margin', kind: 'number', shared: true},
  ];
  const gap = {id: 'display.margin', state: 'os-unsupported', reason: 'The system owns the margin.'};
  assert.throws(() => renderAndroidBindings(controls, [{...gap, reason: ''}]), /Invalid UI gap/);
  const hidden = {...gap, state: 'product-hidden', reason: 'The Android phone omits the TV margin.'};
  assert.throws(() => renderAndroidBindings(controls, [hidden]), /Invalid UI gap/);
  const phone = Object.fromEntries(renderAndroidBindings(controls, [hidden], phoneGapStates));
  assert.ok(phone['DeclaredUiGaps.java'].includes('control.hidden("product-hidden", "The Android phone omits the TV margin.")'));
  const files = Object.fromEntries(renderAndroidBindings(controls, [gap]));
  assert.match(files['SharedUiBindings.java'], /AndroidUiBinding bindAboutTools\(Action control\);/);
  assert.match(files['SharedUiBindings.java'], /AndroidUiBinding bindDisplayMargin\(NumberControl control\);/);
  assert.doesNotMatch(files['DeclaredUiGaps.java'], /bindAboutTools/);
  assert.match(files['DeclaredUiGaps.java'], /final AndroidUiBinding bindDisplayMargin/);
  assert.ok(files['DeclaredUiGaps.java'].includes('control.hidden("os-unsupported", "The system owns the margin.")'));
});

test('iPhone renderer checks require reachable SwiftUI controls and complete groups', () => {
  const read = name => JSON.parse(readFileSync(new URL('../shared/data/' + name + '.json', import.meta.url), 'utf8'));
  const definitions = read('ui-contract'), phone = read('phone-ui-contract');
  const sources = readIOSSwiftSources(fileURLToPath(new URL('./ios/Sources', import.meta.url)));
  const settings = sources.get('PhoneSettings.swift');
  const about = settings.match(/^ {16}PhoneUi\.bindDeviceAbout\(\)\.link.*\r?\n.*\r?\n {16}\}/m)?.[0];
  assert.ok(about);
  validateIOSRenderedUi(definitions, phone, sources);
  const withoutTestActions = new Map(sources);
  const testSettings = sources.get('PhoneTestSettings.swift');
  assert.ok(testSettings.includes('            actions()'));
  withoutTestActions.set('PhoneTestSettings.swift', testSettings.replace('            actions()', '            EmptyView()'));
  assert.throws(() => validateIOSRenderedUi(definitions, phone, withoutTestActions),
    /Missing iPhone SwiftUI renderers: .*tests\.adhan-short/);
  const rejects = (replacement, missing) => {
    const edited = new Map(sources);
    edited.set('PhoneSettings.swift', replacement);
    assert.throws(() => validateIOSRenderedUi(definitions, phone, edited), missing);
  };
  for (const replacement of [
    '',
    '_ = ' + about.trim(),
    'let discarded = ' + about.trim(),
    'if (false) {\n' + about + '\n}',
    '#if false\n' + about + '\n#endif',
    'Button("Ignored") {\n _ = ' + about.trim() + '\n}',
    '/* ' + about + ' */',
    about + '.hidden()',
  ]) {
    const edited = settings.replace(about, replacement);
    assert.ok(edited.includes('PhoneUi.bindDeviceAbout().title(preferences)'));
    rejects(edited, /Missing iPhone SwiftUI renderers: .*device\.about/);
  }
  rejects(settings.replace(about, '') + '\nstruct UnusedAbout: View { var body: some View {\n' +
    about + '\n} }', /Missing iPhone SwiftUI renderers: .*device\.about/);
  rejects(settings.replace('presetRail(current: current)', 'EmptyView()'),
    /Missing iPhone SwiftUI renderers: .*appearance\.presets/);
  rejects(settings.replace('SharedPhoneAppearanceRow.allCases, id:', 'SharedPhoneAppearanceRow.allCases.dropLast(), id:'),
    /Missing iPhone SwiftUI renderers: .*appearance\.apply/);
  rejects(settings.replace('SharedPhoneCustomizeRow.allCases, id:', 'SharedPhoneCustomizeRow.allCases.dropLast(), id:'),
    /Missing iPhone SwiftUI renderers: .*appearance\.background/);
  rejects(settings.replace('ForEach(PhoneUi.offsets.indices, id:', 'ForEach(PhoneUi.offsets.indices.prefix(5), id:'),
    /Missing iPhone SwiftUI renderers: .*offsets\.isha/);
  rejects(settings.replace('presetRail(current: current)',
    'if row != .appearancePresets { presetRail(current: current) }'),
    /Missing iPhone SwiftUI renderers: .*appearance\.presets/);
  const offsetRow = settings.match(/PhoneUi\.offsets\[index\]\.control\.minute\([^\n]*\r?\n[^\n]*/)[0];
  rejects(settings.replace(offsetRow, 'if prayer != 5 {\n' + offsetRow + '\n}'),
    /Missing iPhone SwiftUI renderers: .*offsets\.isha/);
  rejects(settings.replace(offsetRow, 'switch prayer {\ncase 5: EmptyView()\ndefault:\n' + offsetRow + '\n}'),
    /Missing iPhone SwiftUI renderers: .*offsets\.isha/);
  const presets = 'presetRail(current: current)';
  rejects(settings.replace(presets, 'switch row {\ncase .appearancePresets: EmptyView()\ndefault: ' + presets + '\n}'),
    /Missing iPhone SwiftUI renderers: .*appearance\.presets/);
  rejects(settings.replace('case .appearancePresets:\n                        ' + presets,
    'case .appearancePresets: EmptyView()').replace('case .appearanceApply:', 'case .appearanceApply:\n' + presets),
    /Missing iPhone SwiftUI renderers: .*appearance\.presets/);
  const withoutSunrise = {...phone, iosGaps: [...phone.iosGaps,
    {id: 'offsets.sunrise', state: 'unimplemented', reason: 'Offset omitted in the fixture.'}]};
  const offsets = renderIOSSharedUi(definitions, withoutSunrise).match(/static var offsets[^\n]+\n([^\n]+)/)?.[1];
  assert.match(offsets, /\(0, bindOffsetsFajr\(\)\), \(2, bindOffsetsDhuhr\(\)\)/);
  assert.match(offsets, /\(5, bindOffsetsIsha\(\)\)/);
  assert.doesNotMatch(offsets, /bindOffsetsSunrise/);
});
