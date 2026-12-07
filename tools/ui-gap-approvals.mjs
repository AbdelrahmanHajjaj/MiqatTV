import { execFileSync } from 'node:child_process';
import { existsSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { isDeepStrictEqual } from 'node:util';
import { androidPhoneChoiceMigrationsPath, isAndroidLegacyVoiceAlias, migrateAndroidPhoneChoice,
  validateAndroidPhoneChoiceMigrations } from './android-phone-choice-migrations.mjs';
import { androidPrayerModeValues, androidQuietModeChoices, effectivePhoneGaps, isUiNumberBounds, isUiNumberDefault, minutePickerLabels,
  phoneChoiceSourceValues, phoneHighLatitudeChoices,
  readUiChoiceSources, readUiStorageSchema, resolveUiNumberBounds, savedPhoneChoices, uiChoices, uiStorageSchemaPath,
  validateAndroidAppearanceChoices, validateAndroidVoiceChoices, validateFixedPhoneChoices, validateMinutePickerLabels } from './ui-contract.mjs';

const approvalsPath = 'shared/data/ui-gap-approvals.json';
const protectionPath = '.agents/owner-approval';
const owner = 'AbdelrahmanHajjaj';

// These reviewed Git snapshots predate the manifests and use the same v18 storage schema.
const legacyStorageSources = [
  'shared/core/src/commonMain/kotlin/tv/miqat/core/UiContract.kt',
  'shared/core/src/commonMain/kotlin/tv/miqat/core/PrayerRules.kt',
  'companion/android/src/main/java/tv/miqat/companion/PhoneStore.java',
  'companion/android/src/main/java/tv/miqat/companion/PhoneData.java',
  'companion/android/src/main/java/tv/miqat/companion/PhoneTheme.java',
];
const legacyStorageFingerprints = new Set([
  ['9b8ace5a56cea5a51bfda664bfce8a5f71336542', 'f02ed4796d0e7e0ac77f9a8122703d700cf8840a',
    'e60da74164e11b32d3c7ac46917213389e2f034e', '3a523e9a18f2ac57d1ba3d2dd9747a85e1e7d7d0',
    '21743401d2f701b5d9616553ea06334bccc5311a'].join(' '),
  ['9b8ace5a56cea5a51bfda664bfce8a5f71336542', 'f02ed4796d0e7e0ac77f9a8122703d700cf8840a',
    'e8f38bfd94619c584c6f5e4913b2503f8277e65e', '6f0af30b5ac29af788c08d991769fdb5d53d715b',
    'aa9f9a6f234de230a59c5214670d44f58810a908'].join(' '),
  ['9b8ace5a56cea5a51bfda664bfce8a5f71336542', 'f02ed4796d0e7e0ac77f9a8122703d700cf8840a',
    '6f98eefa21fe54bb2c7bf10fcd2da0280abaf47c', '3b9ce83e58ac0dff0fd2c02e09d8e23b7dceb304',
    'aa9f9a6f234de230a59c5214670d44f58810a908'].join(' '),
  ['9b8ace5a56cea5a51bfda664bfce8a5f71336542', 'f02ed4796d0e7e0ac77f9a8122703d700cf8840a',
    'be6bf33f9fb05889cd9580a3b00d2c0b3114ab12', '10d9e125e6cc63d2491efb64516ed6fcfa344cd4',
    'aa9f9a6f234de230a59c5214670d44f58810a908'].join(' '),
]);
const legacyStorageSchema = {
  prayers: ['fajr', 'sunrise', 'dhuhr', 'asr', 'maghrib', 'isha'],
  prayerModes: ['off', 'notification', 'adhan', 'vibration', 'silent'],
  ranges: {'prayer-offset': [-30, 30], 'hijri-offset': [-2, 2], percent: [0, 100], bearing: [0, 359], 'mihrab-opacity': [50, 100]},
  steps: {'appearance.mihrab-opacity': 5, 'prayer.facing': 5},
};

export function readGapCatalog(read, {legacyStorage = false} = {}) {
  const tv = directory => [read(directory + '/ui-gaps.json'), read(directory + '/ui-choice-gaps.json')];
  const phone = read('shared/data/phone-ui-contract.json');
  const choiceSources = readUiChoiceSources(path => read('shared/' + path));
  const appearance = read('shared/design/appearance.json');
  const controls = read('shared/data/ui-contract.json');
  validateMinutePickerLabels(controls, read('shared/data/strings.json'), choiceSources, legacyStorage);
  return {
    controls,
    phone,
    androidMigrations: validateAndroidPhoneChoiceMigrations(read(androidPhoneChoiceMigrationsPath), phone.version),
    storageSchema: readUiStorageSchema(read),
    choiceSources,
    paletteChoices: {colorRoles: appearance.colors, surfaces: appearance.surfaces},
    androidCityMethods: [...new Set(read('shared/data/cities.json').map(city => city.method))],
    androidPresetBackground(preset) {
      if (!choiceSources.presets.includes(preset)) throw new Error('Unknown Android preset recipe: ' + preset);
      const scene = preset === 'mihrab' ? appearance.defaultBackground
        : read('shared/design/assets/themes/' + preset + '.json').background ?? appearance.defaultBackground;
      return scene === 'solid' ? 'plain' : scene;
    },
    androidTv: tv('platforms/android-tv/src/androidTest/assets'),
    webos: tv('platforms/webos'),
  };
}

function gapDecisions({controls, phone, androidTv, webos}) {
  const ids = new Set(controls.map(control => control.id));
  const decisions = new Map(), required = new Set();
  function add(platform, whole, choices) {
    const hidden = new Map(whole.map(gap => [gap.id, gap.state]));
    for (const id of ids) decisions.set(platform + '/' + id, hidden.get(id) ?? 'bound');
    for (const gap of choices) {
      if (!hidden.has(gap.id))
        decisions.set(platform + '/' + gap.id, {state: gap.state, values: [...gap.values].sort()});
    }
  }
  add('android-tv', ...androidTv);
  add('webos', ...webos);
  add('android-phone', effectivePhoneGaps(phone, 'android'), phone.choiceGaps ?? []);
  add('iphone', effectivePhoneGaps(phone, 'ios'), phone.choiceGaps ?? []);
  for (const [key, decision] of decisions) {
    if ((decision.state ?? decision) === 'product-hidden') required.add(key);
  }
  for (const binding of phone.shared) {
    if (Object.keys(binding).length === 1) {
      required.add('android-phone/' + binding.id);
      required.add('iphone/' + binding.id);
    }
  }
  return {decisions, required};
}

function approvalsByKey(records, decisions) {
  if (!Array.isArray(records)) throw new Error('UI gap approvals must be a list');
  const approved = new Map();
  for (const record of records) {
    if (!record || Object.keys(record).sort().join(',') !== 'approver,date,decision,id,platform')
      throw new Error('Invalid UI gap approval fields');
    const {platform, id, decision, date, approver} = record;
    const key = platform + '/' + id;
    if (!['android-tv', 'webos', 'android-phone', 'iphone'].includes(platform) ||
        typeof id !== 'string' || !/^[a-z]+(?:\.[a-z][a-z0-9-]*)+$/.test(id) ||
        approver !== owner || typeof date !== 'string' || !/^\d{4}-\d\d-\d\d$/.test(date) ||
        !Number.isFinite(Date.parse(date)) || new Date(date).toISOString().slice(0, 10) !== date || approved.has(key))
      throw new Error('Invalid or duplicate owner decision: ' + key);
    const expected = decisions.get(key) ?? 'removed';
    const normalized = Array.isArray(decision?.values) ? {...decision, values: [...decision.values].sort()} : decision;
    if (!isDeepStrictEqual(expected, normalized))
      throw new Error('Owner decision does not match effective gap: ' + key);
    approved.set(key, normalized);
  }
  return approved;
}

function androidLocalSetting(control, choiceSources, catalogChoices) {
  const {kind, choices} = control;
  const bounds = kind === 'number' ? [control.minimum, control.maximum, control.step] : undefined;
  if (Array.isArray(choices)) return {kind, since: control.since ?? 1, bounds, values: choices};
  if (choices === 'prayerVoices' || choices === 'voices')
    return {kind, since: control.since ?? 1, bounds, values: phoneChoiceSourceValues(choices, choiceSources.voices)};
  return {kind, since: control.since ?? 1, bounds, values: catalogChoices.get(choices) ?? [], source: choices};
}

const androidNativeSettingVersions = {
  'prayer.location': 1, 'prayer.latitude': 1, 'prayer.longitude': 1, 'prayer.location-ready': 1,
  'audio.custom.default': 2, 'audio.custom.fajr': 2, 'audio.custom.dhuhr': 2, 'audio.custom.asr': 2,
  'audio.custom.maghrib': 2, 'audio.custom.isha': 2, 'appearance.custom-palette': 18,
};
const prayerEditorModes = ['adhan', 'notification', 'silent'];
const weekdayEditorModes = ['inherit', ...prayerEditorModes];
const androidAsrSchools = ['shafi', 'hanafi'];

function androidPrayerField(id, storageSchema) {
  const [, prayer, field] = /^call\.([a-z]+)\.([a-z][a-z0-9-]*)$/.exec(id) ?? [];
  if (prayer !== 'sunrise' && storageSchema.prayers.includes(prayer)) return field;
}

const reminderMinutes = [0, 60, 1];
const audioVolume = [0, 100, 1];
const audioLengthPercent = [5, 100, 5];
const minutesOfDay = [0, 1439, 1];
const androidNumberReaders = {
  'reminders.volume': audioVolume,
  'reminders.duration': [0, 600, 30],
  'reminders.length-percent': audioLengthPercent,
  'quiet.start': minutesOfDay,
  'quiet.end': minutesOfDay,
  'fasting.eve-time': minutesOfDay,
  'fasting.suhoor-minutes': [0, 120, 1],
};
const androidPrayerNumberReaders = {
  before: reminderMinutes, after: reminderMinutes, volume: audioVolume, duration: [0, 600, 1],
  'length-percent': audioLengthPercent, weekdays: [0, 127, 1],
};

function androidNumberReader(id, prayerField, storageSchema) {
  if (id === 'prayer.sunrise-offset' || prayerField === 'offset') return [...storageSchema.ranges['prayer-offset'], 1];
  if (Object.hasOwn(androidNumberReaders, id)) return androidNumberReaders[id];
  if (Object.hasOwn(androidPrayerNumberReaders, prayerField)) return androidPrayerNumberReaders[prayerField];
}

function requireAndroidEditorChoices(id, setting, editor, required) {
  const missing = setting?.kind === 'choice' ? required.filter(value => !setting.values.includes(value)) : required;
  if (missing.length)
    throw new Error('Android ' + editor + ' requires saved choices: ' + id + ' (' + missing.join(', ') + ')');
}

function androidSettings({phone, controls, choiceSources, storageSchema, androidCityMethods, androidPresetBackground}, decisions) {
  const settings = new Map(Object.entries(androidNativeSettingVersions).map(([id, since]) => [id, {kind: 'native', since, values: []}]));
  const definitions = new Map(controls.map(control => [control.id, control]));
  const background = phone.shared.find(binding => binding.id === 'appearance.background');
  const catalogChoices = new Map([
    ['methods', (choiceSources?.methods ?? []).filter(id => id !== 'city-default')],
    ['themes', (choiceSources?.themes ?? []).filter(id => id !== 'custom')],
    ['backgrounds', savedPhoneChoices(definitions.get('appearance.background'), background, choiceSources).values],
  ]);
  function add(id, setting) {
    if (Object.hasOwn(androidNativeSettingVersions, id))
      throw new Error('Android phone setting collides with native storage since version ' + androidNativeSettingVersions[id] + ': ' + id);
    if (id.startsWith('audio.custom.')) throw new Error('Android phone setting is reserved for native storage: ' + id);
    if (settings.has(id)) throw new Error('Duplicate generated Android phone setting: ' + id);
    const prayerField = androidPrayerField(id, storageSchema);
    if (setting.kind === 'number') {
      if (!isUiNumberBounds(setting.bounds)) throw new Error('Invalid Android phone numeric bounds: ' + id);
      const reader = androidNumberReader(id, prayerField, storageSchema);
      if (reader && !acceptsEditorNumbers(setting.bounds, reader))
        throw new Error('Android numeric editor can save values the settings reader rejects: ' + id);
    }
    const allowedModes = androidPrayerModeValues(prayerField, storageSchema);
    if (allowedModes) {
      const weekdaySound = prayerField !== 'mode';
      requireAndroidEditorChoices(id, setting, weekdaySound ? 'weekday override editor' : 'prayer mode editor',
        weekdaySound ? weekdayEditorModes : prayerEditorModes);
      const unsupported = setting.values.filter(value => !allowedModes.includes(value));
      if (unsupported.length)
        throw new Error('Android prayer mode rejected by its settings reader: ' + id + ' (' + unsupported.join(', ') + ')');
    } else if (prayerField === 'voice' || id === 'reminders.voice') {
      const required = ['custom'];
      if (id === 'call.fajr.voice' && phone.defaultFajrVoice !== undefined) required.push(phone.defaultFajrVoice);
      requireAndroidEditorChoices(id, setting, 'recording editor', required);
      const aliases = setting.values.filter(value => isAndroidLegacyVoiceAlias(id, value));
      if (aliases.length) throw new Error('Android legacy voice alias cannot be saved: ' + id + ' (' + aliases.join(', ') + ')');
    } else if (id === 'prayer.asr') requireAndroidEditorChoices(id, setting, 'city selection', androidAsrSchools);
    else if (id === 'prayer.method' && androidCityMethods) {
      const cityDefaultOnly = setting.kind === 'choice' && setting.values.length === 1 && setting.values[0] === 'city-default';
      if (!cityDefaultOnly) requireAndroidEditorChoices(id, setting, 'city selection', androidCityMethods);
    }
    settings.set(id, setting);
  }
  for (const control of phone.controls ?? []) add(control.id, androidLocalSetting(control, choiceSources, catalogChoices));
  for (const prayer of storageSchema.prayers) {
    if (prayer === 'sunrise') continue;
    for (const control of phone.perPrayer ?? [])
      add('call.' + prayer + '.' + control.suffix, androidLocalSetting(control, choiceSources, catalogChoices));
  }
  for (const binding of phone.shared) {
    const id = binding.id;
    if (binding.default === undefined || decisions.get('android-phone/' + id) !== 'bound') continue;
    const definition = definitions.get(id);
    const {kind} = definition;
    add(binding.storageId ?? id, {
      kind, since: binding.since ?? 1, contractId: id,
      bounds: kind === 'number' ? resolveUiNumberBounds(definition, storageSchema) : undefined,
      ...savedPhoneChoices(definition, binding, choiceSources),
    });
  }
  const presets = settings.get('appearance.preset')?.values ?? [];
  const theme = settings.get('appearance.theme');
  if (theme) requireAndroidEditorChoices('appearance.theme', theme, 'appearance editor', ['custom', ...presets]);
  if (androidPresetBackground && presets.length) {
    const backgrounds = [...new Set(presets.map(androidPresetBackground))];
    requireAndroidEditorChoices('appearance.background', settings.get('appearance.background'), 'preset editor', backgrounds);
  }
  return settings;
}

function preservesNumbers(before, after) {
  if (!before || !after) return false;
  const [minimum, maximum, step] = before;
  const [nextMinimum, nextMaximum, nextStep] = after;
  const last = minimum + Math.floor((maximum - minimum) / step) * step;
  return nextMinimum <= minimum && nextMaximum >= last &&
    (minimum - nextMinimum) % nextStep === 0 && (last === minimum || step % nextStep === 0);
}

function acceptsEditorNumbers(editor, reader) {
  return preservesNumbers(editor, reader) && editor[1] <= reader[1] && (editor[1] - reader[0]) % reader[2] === 0;
}

function validateSharedPhoneNumberDefaults({controls, phone, storageSchema}, decisions) {
  const definitions = new Map(controls.map(control => [control.id, control]));
  for (const {id, default: defaultValue} of phone.shared) {
    const definition = definitions.get(id);
    if (definition?.kind !== 'number' || defaultValue === undefined ||
        !['android-phone', 'iphone'].some(platform => decisions.get(platform + '/' + id) === 'bound')) continue;
    const bounds = resolveUiNumberBounds(definition, storageSchema);
    if (!isUiNumberDefault(defaultValue, bounds))
      throw new Error('Invalid shared phone numeric default: ' + id);
  }
}

function preserveChoices(before, after, key, migrate = value => value) {
  if (key.startsWith('android-phone/') && before.source === 'timezones' && after.source !== 'timezones')
    throw new Error('Phone time zone source requires a settings migration: ' + key);
  const oldSourceRemoved = before.source && !before.values.length && before.source !== after.source;
  const values = new Set(after.values);
  const removed = before.values.filter(value => !values.has(value) && !values.has(migrate(value)));
  if (oldSourceRemoved || removed.length)
    throw new Error('Phone saved choices require a settings migration: ' + key + (removed.length ? ' (' + removed.join(', ') + ')' : ''));
}

function preserveAndroidSettings(before, after, previous, current) {
  const saved = androidSettings(before, previous);
  if (after.phone.version < before.phone.version)
    throw new Error('Android phone settings version cannot decrease');
  const cities = new Set(after.choiceSources?.cities);
  const missingCities = (before.choiceSources?.cities ?? []).filter(id => !cities.has(id));
  if (missingCities.length)
    throw new Error('Android phone saved city IDs require a settings migration: ' + missingCities.join(', '));
  for (const indexes of ['prayers', 'prayerModes'])
    if (!isDeepStrictEqual(before.storageSchema[indexes], after.storageSchema[indexes]))
      throw new Error('Android phone settings must preserve runtime indices: ' + indexes);
  const history = before.androidMigrations;
  if (!isDeepStrictEqual(history, after.androidMigrations.slice(0, history.length)))
    throw new Error('Android phone choice migration history cannot change');
  for (const {version, id, from} of after.androidMigrations.slice(history.length)) {
    if (version <= before.phone.version || !saved.get(id)?.values.includes(from) ||
        current.get(id)?.values.includes(from))
      throw new Error('Android phone choice migration must replace a retired saved value in a newer version: ' + id);
  }
  for (const [id, previousSetting] of saved) {
    const key = 'android-phone/' + id;
    const setting = current.get(id);
    if (!setting || previousSetting.kind !== setting.kind)
      throw new Error('Phone generated setting requires a settings migration: ' + key);
    if (previousSetting.since !== setting.since)
      throw new Error('Phone setting history requires a settings migration: ' + key);
    if (previousSetting.kind === 'number' && !preservesNumbers(previousSetting.bounds, setting.bounds))
      throw new Error('Phone saved numbers require a settings migration: ' + key);
    preserveChoices(previousSetting, setting, key, value =>
      migrateAndroidPhoneChoice(after.androidMigrations, id, value, before.phone.version, after.phone.version));
  }
  for (const [id, {since}] of current) {
    if (saved.has(id)) continue;
    if (!Number.isInteger(since) || !(since > before.phone.version && since <= after.phone.version))
      throw new Error('New Android phone setting requires a settings migration: android-phone/' + id);
  }
}

function hasGeneratedFajrVoice({phone, storageSchema}) {
  return storageSchema.prayers.includes('fajr') &&
    phone.perPrayer?.some(control => control.suffix === 'voice' && control.kind === 'choice');
}

const iphoneOffsets = new Set(['fajr', 'sunrise', 'dhuhr', 'asr', 'maghrib', 'isha'].map(prayer => 'offsets.' + prayer));
const iphoneFixedNumberReaders = {
  'prayer.hijri': [-2, 2, 1],
  'reminders.volume': [0, 100, 1],
};
const iphoneMihrab = 'appearance.mihrab-opacity';
const iphoneLighting = 'appearance.lighting';

function iphoneNumberEditors(catalog, decisions) {
  const editors = new Map();
  const definitions = new Map(catalog.controls.map(control => [control.id, control]));
  for (const {id} of catalog.phone.shared) {
    const definition = definitions.get(id);
    if (definition?.kind !== 'number' || decisions.get('iphone/' + id) !== 'bound') continue;
    if (Object.hasOwn(iphoneFixedNumberReaders, id) || iphoneOffsets.has(id) || id === iphoneMihrab || id === iphoneLighting) {
      const bounds = resolveUiNumberBounds(definition, catalog.storageSchema);
      if (iphoneOffsets.has(id)) bounds[2] = 1;
      editors.set(id, bounds);
    }
  }
  return editors;
}

function iphoneNumberReader(id, editor, schema) {
  if (iphoneOffsets.has(id)) return [-30, 30, 1];
  if (id === iphoneLighting) return [Math.max(0, editor[0]), editor[1], 1];
  if (id === iphoneMihrab) {
    const [minimum, maximum] = schema.ranges['mihrab-opacity'];
    const step = schema.steps[iphoneMihrab] ?? 1;
    return [Math.ceil(minimum / step) * step, Math.floor(maximum / step) * step, step];
  }
  return iphoneFixedNumberReaders[id];
}

function validateIphoneNumbers(catalog, decisions, saved = new Map()) {
  const editors = iphoneNumberEditors(catalog, decisions);
  for (const [id, editor] of editors) {
    const reader = iphoneNumberReader(id, editor, catalog.storageSchema);
    if (editor[1] > reader[1] || !preservesNumbers(editor, reader))
      throw new Error('iPhone numeric editor can save values the settings reader rejects: ' + id);
    if (saved.has(id) && !preservesNumbers(saved.get(id), reader))
      throw new Error('Phone saved numbers require a settings migration: iphone/' + id);
  }
  for (const id of saved.keys())
    if (!editors.has(id)) throw new Error('Phone saved numbers require a settings migration: iphone/' + id);
  for (const id of Object.keys(minutePickerLabels)) {
    if (decisions.get('iphone/' + id) !== 'bound') continue;
    const binding = catalog.phone.shared.find(binding => binding.id === id);
    const definition = catalog.controls.find(control => control.id === id);
    const {values} = savedPhoneChoices(definition, binding, catalog.choiceSources);
    for (const value of values)
      if (String(Number(value)) !== value || !acceptsPhoneIntegralChoice(catalog, id, value))
        throw new Error('iPhone numeric choice cannot round-trip through settings: ' + id + ' (' + value + ')');
  }
}

function preservePhonePaletteChoices(before, after) {
  const backgrounds = catalog => runtimeSharedChoices(catalog, 'appearance.background').filter(value => value !== 'theme');
  for (const [field, saved, current] of [
    ['backgrounds', backgrounds(before), backgrounds(after)],
    ['color roles', before.paletteChoices?.colorRoles, after.paletteChoices?.colorRoles],
    ['surfaces', before.paletteChoices?.surfaces, after.paletteChoices?.surfaces],
  ]) {
    const retained = new Set(current);
    const removed = (saved ?? []).filter(value => !retained.has(value));
    if (removed.length)
      throw new Error('Phone saved Custom palette ' + field + ' require a settings migration: ' + removed.join(', '));
  }
}

function preservePhoneSettings(before, after, previous, decisions, currentAndroid = androidSettings(after, decisions)) {
  preservePhonePaletteChoices(before, after);
  const previousDefinitions = new Map(before.controls.map(control => [control.id, control]));
  const definitions = new Map(after.controls.map(control => [control.id, control]));
  const bindings = new Map(after.phone.shared.map(binding => [binding.id, binding]));
  const generatedFajrVoice = hasGeneratedFajrVoice(before) && hasGeneratedFajrVoice(after);
  const nativeChoices = [];
  for (const binding of before.phone.shared) {
    const storesPreference = binding.default !== undefined || binding.native === true && binding.id !== 'radio.playback';
    if (!storesPreference) continue;
    const id = binding.id, current = bindings.get(id);
    const previousChoices = savedPhoneChoices(previousDefinitions.get(id), binding, before.choiceSources);
    const storageKeyMatches = (current?.storageId ?? id) === (binding.storageId ?? id);
    const currentChoices = savedPhoneChoices(definitions.get(id), current, after.choiceSources);
    for (const platform of ['android-phone', 'iphone']) {
      const key = platform + '/' + id;
      if (previous.get(key) !== 'bound') continue;
      if (decisions.get(key) !== 'bound')
        throw new Error('Phone UI gap would remove a saved setting: ' + key);
      if ((binding.default !== undefined) !== (current?.default !== undefined))
        throw new Error('Phone generated setting requires a settings migration: ' + key);
      if (!storageKeyMatches)
        throw new Error('Phone saved setting key requires a settings migration: ' + key);
      if (platform === 'android-phone' && id === 'reminders.fajr-voice' && generatedFajrVoice &&
          binding.native === true && current?.native === true) continue;
      if (platform === 'iphone' || binding.default === undefined)
        nativeChoices.push([previousChoices, currentChoices, key]);
    }
  }
  preserveAndroidSettings(before, after, previous, currentAndroid);
  for (const [previousChoices, currentChoices, key] of nativeChoices)
    preserveChoices(previousChoices, currentChoices, key);
  validateIphoneNumbers(after, decisions, iphoneNumberEditors(before, previous));
}

const androidIntMax = 0x7fffffff;
const androidInteger = /^[+-]?\d+$/;
const androidNumericChoices = {
  'prayer.week-start': [1, 7],
  'reminders.before': reminderMinutes.slice(0, 2),
  'reminders.close': [-0x80000000, androidIntMax],
  'appearance.cycle': [0, Math.floor(androidIntMax / 60_000)],
};
const androidChoiceValues = {
  'prayer.high-latitude': phoneHighLatitudeChoices,
  'prayer.asr': androidAsrSchools,
  'prayer.zone': ['system'],
  'quiet.mode': androidQuietModeChoices,
  'display.digits': ['auto', 'western', 'eastern'],
  'display.clock': ['system', '12', '24'],
  'appearance.countdown': ['mihrab', 'compact', 'hidden'],
  'appearance.position': ['auto', 'left', 'right', 'top', 'bottom'],
  'appearance.prayers': ['all', 'current', 'next', 'both', 'none'],
};

function runtimeSharedChoices(catalog, id) {
  const control = catalog.controls.find(control => control.id === id);
  return control === undefined ? [] : uiChoices(control, catalog.choiceSources);
}

function acceptsPhoneIntegralChoice(catalog, id, value) {
  const [minimum, maximum] = androidNumericChoices[id];
  const number = Number(value);
  if (!androidInteger.test(value) || number < minimum || number > maximum) return false;
  return id !== 'appearance.cycle' || runtimeSharedChoices(catalog, id)
    .some(option => androidInteger.test(option) && Number(option) === number);
}

function acceptsPhonePrayerMethod(catalog, value) {
  return catalog.choiceSources?.methods?.includes(value) && runtimeSharedChoices(catalog, 'prayer.method').includes(value);
}

function validateSharedPhoneRuntimeChoices(catalog, decisions) {
  const {controls, phone, choiceSources} = catalog;
  const presets = new Set(runtimeSharedChoices(catalog, 'appearance.presets'));
  for (const [id, label, accepts] of [
    ['prayer.method', 'prayer method', value => acceptsPhonePrayerMethod(catalog, value)],
    ['appearance.presets', 'appearance preset', value => presets.has(value) && choiceSources?.presets?.includes(value)],
  ]) {
    if (!['android-phone', 'iphone'].some(platform => decisions.get(platform + '/' + id) === 'bound')) continue;
    const definition = controls.find(control => control.id === id);
    const binding = phone.shared.find(control => control.id === id);
    const {values} = savedPhoneChoices(definition, binding, choiceSources);
    const invalid = values.find(value => !accepts(value));
    if (invalid !== undefined) throw new Error('Phone saved ' + label + ' cannot resolve at runtime: ' + invalid);
  }
}

function androidChoiceReaderAccepts(catalog, id, value) {
  if (Object.hasOwn(androidNumericChoices, id)) return acceptsPhoneIntegralChoice(catalog, id, value);
  if (Object.hasOwn(androidChoiceValues, id)) return androidChoiceValues[id].includes(value);
  const {choiceSources = {}, storageSchema} = catalog;
  if (id === 'prayer.method') return Boolean(acceptsPhonePrayerMethod(catalog, value));
  if (id === 'appearance.theme') return value !== 'custom' && (choiceSources.themes ?? []).includes(value);
  if (id === 'appearance.preset') return (choiceSources.presets ?? []).includes(value);
  if (id === 'appearance.background')
    return value === 'plain' || value !== 'solid' && (choiceSources.backgrounds ?? []).includes(value);
  const field = androidPrayerField(id, storageSchema);
  const perPrayerVoice = field === 'voice';
  if (id === 'reminders.voice' || perPrayerVoice)
    return perPrayerVoice && value === 'inherit' || value !== 'custom' && (choiceSources.voices ?? []).includes(value);
  return androidPrayerModeValues(field, storageSchema)?.includes(value);
}

function acceptsAndroidChoiceDestination(catalog, id, value, contractId) {
  const readerId = contractId === 'appearance.presets' ? 'appearance.preset' : contractId;
  if (readerId && readerId !== id && androidChoiceReaderAccepts(catalog, readerId, value) !== undefined)
    return false;
  return androidChoiceReaderAccepts(catalog, id, value) ?? true;
}

export function validateGapApprovals(catalog, records, base) {
  const {decisions, required} = gapDecisions(catalog);
  const approved = approvalsByKey(records, decisions);
  const settings = androidSettings(catalog, decisions);
  if (catalog.androidMigrations.length) {
    for (const {version, id, from} of catalog.androidMigrations) {
      const setting = settings.get(id);
      const result = migrateAndroidPhoneChoice(catalog.androidMigrations, id, from, version - 1, catalog.phone.version);
      if (setting?.kind !== 'choice' || !setting.values.includes(result) ||
          !acceptsAndroidChoiceDestination(catalog, id, result, setting.contractId))
        throw new Error('Android phone choice migration must resolve to an accepted saved value: ' + id + ' (' + from + ')');
    }
  }
  if (base) {
    const previous = gapDecisions(base.catalog).decisions;
    const oldRecords = approvalsByKey(base.records, previous);
    preservePhoneSettings(base.catalog, catalog, previous, decisions, settings);
    for (const key of new Set([...previous.keys(), ...decisions.keys()])) {
      const was = previous.get(key), now = decisions.get(key);
      if (!isDeepStrictEqual(was, now) && (was !== undefined && was !== 'bound' || now !== undefined && now !== 'bound'))
        required.add(key);
    }
    for (const [key, decision] of approved) {
      const was = previous.get(key);
      if (decision === 'removed' && (was === undefined || was === 'bound') && oldRecords.get(key) !== 'removed')
        throw new Error('Unknown removed UI control: ' + key);
    }
  } else validateIphoneNumbers(catalog, decisions);
  for (const [id, setting] of settings) {
    if (setting.kind !== 'choice') continue;
    const perPrayerVoice = androidPrayerField(id, catalog.storageSchema) === 'voice';
    if (id === 'reminders.voice' || perPrayerVoice)
      validateAndroidVoiceChoices(id, setting.values, catalog.choiceSources?.voices ?? [], perPrayerVoice);
    validateAndroidAppearanceChoices(setting.contractId ?? id, setting.values, catalog.choiceSources);
    if (Object.hasOwn(androidNumericChoices, id))
      for (const value of setting.values)
        if (!acceptsPhoneIntegralChoice(catalog, id, value))
          throw new Error('Android numeric editor choice rejected by its settings reader: ' + id + ' (' + value + ')');
  }
  for (const key of required) {
    if (!approved.has(key)) throw new Error('Missing owner decision: ' + key);
  }
  validateFixedPhoneChoices(catalog.phone.controls);
  validateSharedPhoneNumberDefaults(catalog, decisions);
  validateSharedPhoneRuntimeChoices(catalog, decisions);
}

function readProtectedApprovals(read, baseline = false) {
  const records = read(approvalsPath);
  if (records === undefined) return [];
  if (!read(protectionPath)?.split('\n').some(line => line.trim() === approvalsPath)) {
    if (baseline) return [];
    throw new Error(protectionPath + ' must list ' + approvalsPath);
  }
  return JSON.parse(records);
}

export function checkGapApprovals(root, catalog, environment = process.env) {
  const records = readProtectedApprovals(name => {
    const path = join(root, name);
    return existsSync(path) ? readFileSync(path, 'utf8') : undefined;
  });
  validateGapApprovals(catalog, records);
  if (environment.GITHUB_EVENT_NAME !== 'pull_request' || environment.GITHUB_JOB !== 'changes') return;
  const {pull_request: pull} = JSON.parse(readFileSync(environment.GITHUB_EVENT_PATH, 'utf8'));
  const base = pull?.base?.sha, head = pull?.head?.sha;
  if (![base, head].every(sha => typeof sha === 'string' && /^[a-f0-9]{40}$/.test(sha)))
    throw new Error('Expected full base and head SHAs for UI gap approval check');
  const git = (...args) => execFileSync('git', args, {cwd: root, encoding: 'utf8', windowsHide: true});
  function at(revision, {baseline = false, allowLegacyStorage = false, legacySince} = {}) {
    const show = name => git('show', revision + ':' + name);
    const entry = name => git('ls-tree', revision, '--', name).trim().split(/\s+/)[2];
    const records = readProtectedApprovals(name =>
      entry(name) ? show(name) : undefined, baseline);
    const manifests = [uiStorageSchemaPath, androidPhoneChoiceMigrationsPath];
    const missing = manifests.filter(name => !entry(name));
    const legacyStorage = allowLegacyStorage && missing.length === manifests.length &&
      !git('log', '--full-history', '--root', '-m', '--diff-filter=A', '--max-count=1', '--format=%H',
        legacySince ? legacySince + '..' + revision : revision, '--', ...manifests).trim();
    if (missing.length && !legacyStorage)
      throw new Error('Missing Android phone storage manifests: ' + revision + ' (' + missing.join(', ') + ')');
    const legacyFingerprint = legacyStorage ? legacyStorageSources.map(entry).join(' ') : undefined;
    if (legacyStorage && !legacyStorageFingerprints.has(legacyFingerprint))
      throw new Error('Unrecognized Android phone storage baseline: ' + revision);
    const read = name => {
      if (legacyStorage && name === uiStorageSchemaPath) return legacyStorageSchema;
      if (legacyStorage && name === androidPhoneChoiceMigrationsPath) return [];
      return JSON.parse(show(name));
    };
    return {catalog: readGapCatalog(read, {legacyStorage}), records, legacyFingerprint};
  }
  const mergeBase = git('merge-base', base, head).trim();
  const before = at(mergeBase, {baseline: true, allowLegacyStorage: true});
  const legacyOptions = {allowLegacyStorage: before.legacyFingerprint !== undefined, legacySince: mergeBase};
  const after = at(head, legacyOptions);
  if (after.legacyFingerprint !== undefined && after.legacyFingerprint !== before.legacyFingerprint)
    throw new Error('Android phone storage sources changed on a pre-schema topic: ' + head);
  validateGapApprovals(after.catalog, after.records, before);
  const target = base === mergeBase ? before : at(base, {...legacyOptions, baseline: true});
  validateGapApprovals(catalog, records, target);
}
