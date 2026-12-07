import { readFileSync, writeFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { indexedText, isChoiceTextList } from './strings.mjs';

const readSource = path => JSON.parse(readFileSync(new URL('../' + path, import.meta.url), 'utf8'));
const data = path => readSource('shared/' + path);
export const uiStorageSchemaPath = 'shared/data/ui-storage-schema.json';
const kotlinIntMax = 2147483647;
const kotlinInt = value => Number.isInteger(value) && value >= -kotlinIntMax - 1 && value <= kotlinIntMax;
const isRecord = value => value !== null && typeof value === 'object' && !Array.isArray(value);
const plainId = value => typeof value === 'string' && /^[a-z]+$/.test(value);

export function readUiStorageSchema(readJson = readSource) {
  const schema = readJson(uiStorageSchemaPath);
  if (!isRecord(schema) || Object.keys(schema).sort().join(',') !== 'prayerModes,prayers,ranges,steps')
    throw new Error('Invalid UI storage schema');
  const {prayers, prayerModes, ranges, steps} = schema;
  if (!Array.isArray(prayers) || prayers.length !== 6 || prayers[1] !== 'sunrise' ||
      !prayers.every(plainId) || new Set(prayers).size !== prayers.length)
    throw new Error('Invalid UI storage prayer IDs');
  if (!Array.isArray(prayerModes) || prayerModes.length !== 5 ||
      !prayerModes.every(plainId) || new Set(prayerModes).size !== prayerModes.length)
    throw new Error('Invalid UI storage prayer alert modes');
  if (!isRecord(ranges) || !['mihrab-opacity', 'prayer-offset', 'hijri-offset'].every(name => Object.hasOwn(ranges, name)) ||
      Object.entries(ranges).some(([name, pair]) => !/^[a-z]+(?:-[a-z]+)*$/.test(name) ||
        !Array.isArray(pair) || pair.length !== 2 || !pair.every(kotlinInt) ||
        pair[0] >= pair[1] || pair[1] - pair[0] > kotlinIntMax) ||
      ['prayer-offset', 'hijri-offset'].some(name => ranges[name][0] !== -ranges[name][1]))
    throw new Error('Invalid UI storage numeric ranges');
  if (!isRecord(steps) || Object.entries(steps).some(([id, step]) =>
      !/^[a-z]+(?:\.[a-z][a-z0-9-]*)+$/.test(id) || !kotlinInt(step) || step <= 0))
    throw new Error('Invalid UI storage numeric steps');
  return schema;
}

export function resolveUiNumberBounds(control, schema) {
  if (control.bounds !== undefined) return [...control.bounds];
  if (typeof control.range !== 'string' || !Object.hasOwn(schema.ranges, control.range))
    throw new Error('Unknown UI number range: ' + control.id);
  const step = Object.hasOwn(schema.steps, control.id) ? schema.steps[control.id] : 1;
  return [...schema.ranges[control.range], step];
}

export function isUiNumberBounds(bounds) {
  if (!Array.isArray(bounds) || bounds.length !== 3 || !bounds.every(kotlinInt)) return false;
  const [minimum, maximum, step] = bounds;
  return minimum <= maximum && maximum - minimum <= kotlinIntMax && step > 0 && (maximum - minimum) % step === 0;
}

export function isUiNumberDefault(value, bounds) {
  if (typeof value !== 'string' || !/^-?\d+$/.test(value) || !isUiNumberBounds(bounds)) return false;
  const [minimum, maximum, step] = bounds;
  const number = Number(value);
  return number >= minimum && number <= maximum && (number - minimum) % step === 0;
}

export function androidPrayerModeValues(suffix, schema) {
  if (suffix === 'mode') return schema.prayerModes;
  if (/^day-[0-6]-sound$/.test(suffix)) return ['inherit', ...schema.prayerModes];
}

export const phoneHighLatitudeChoices = ['middle', 'seventh', 'angle'];
export const androidQuietModeChoices = ['off', 'vibration', 'silent'];

function validateFixedPhoneChoice(control, allowed, name) {
  if (!control) return;
  const {kind, choices, default: initial} = control;
  if (kind !== 'choice' || !Array.isArray(choices)) throw new Error('Invalid ' + name + ' choices');
  const unsupported = choices.filter(value => !allowed.includes(value));
  if (unsupported.length) throw new Error('Invalid ' + name + ' choice: ' + unsupported.join(', '));
  if (!choices.includes(initial)) throw new Error('Invalid ' + name + ' default: ' + initial);
}

export function validateFixedPhoneChoices(controls = [], platform = 'android') {
  validateFixedPhoneChoice(controls.find(control => control.id === 'prayer.high-latitude'),
    phoneHighLatitudeChoices, 'phone high-latitude');
  if (platform === 'android')
    validateFixedPhoneChoice(controls.find(control => control.id === 'quiet.mode'),
      androidQuietModeChoices, 'Android quiet mode');
}

export function readUiChoiceSources(read) {
  const appearance = read('design/appearance.json'), themes = read('design/themes.json');
  return {
    cities: read('data/cities.json').map(c => c.id),
    methods: ['city-default', ...read('data/methods.json').map(c => c.id)],
    voices: read('data/voices.json').map(c => c.id),
    stations: read('data/stations.json').map(c => c.id),
    themes,
    presets: themes.filter(id => id !== 'custom'),
    backgrounds: [appearance.defaultBackground, 'theme', ...appearance.proceduralBackgrounds, ...appearance.patterns, ...appearance.scenes.filter(id => id !== appearance.defaultBackground)],
    zones: ['system', ...Array.from({length: 105}, (_, i) => String(-720 + i * 15))],
  };
}

const choiceSources = readUiChoiceSources(data);
const sections = ['prayer', 'reminders', 'radio', 'display', 'appearance', 'network', 'device', 'tests', 'offsets', 'prayer-day', 'favourites', 'apps', 'pairing', 'adhan'];
const kinds = ['choice', 'toggle', 'number', 'action'];
const components = {
  choice: ['list', 'segments', 'carousel'],
  toggle: ['toggle'],
  number: ['stepper', 'compass'],
  action: ['button', 'disclosure'],
};
const component = c => c.component ?? (c.range === 'bearing' ? 'compass' : components[c.kind][0]);
const androidRequiredPhoneActions = [
  'about.changelog', 'about.check-updates', 'about.credits', 'about.email', 'about.github',
  'appearance.advanced', 'appearance.apply', 'appearance.home', 'appearance.reset',
  'device.about', 'device.health', 'display.language', 'display.open-clock',
  'offsets.reset', 'prayer.location', 'prayer.offsets', 'prayer.online', 'prayer.today',
  'radio.pause', 'radio.play', 'radio.playback', 'radio.resume', 'radio.station', 'radio.stop',
  'reminders.fajr-voice', 'reminders.per-prayer', 'tests.adhan-full', 'tests.adhan-short',
  'tests.announcement', 'tests.background', 'tests.cancel', 'tests.open', 'tests.prayer', 'tests.spoken',
];
const iosStagedAppearanceControls = new Set(['appearance.presets', 'appearance.theme', 'appearance.background']);
export const minutePickerLabels = {
  'reminders.before': 'remindChoices',
  'reminders.close': 'callCloseChoices',
  'appearance.cycle': 'appearanceCycleChoices',
};
const fixedReminderPickerOrders = {
  'reminders.before': ['5', '10', '15', '20', '30', '0'],
  'reminders.close': ['0', '1', '5', '10'],
};
const legacyMinutePickerValues = {
  ...fixedReminderPickerOrders,
  'appearance.cycle': ['0', '15', '30'],
};

export function uiChoices(control, sources = choiceSources) {
  return (Array.isArray(control.choices) ? control.choices
    : typeof control.choices === 'string' && Object.hasOwn(sources, control.choices) ? sources[control.choices] : []).slice();
}

export function validateMinutePickerLabels(controls, strings, sources = choiceSources, legacy = false) {
  for (const control of controls) {
    const id = control.semanticId ?? control.id;
    if (!Object.hasOwn(minutePickerLabels, id)) continue;
    const choices = uiChoices(control, sources);
    const source = strings[minutePickerLabels[id]];
    const labels = isChoiceTextList(source) ? indexedText(source)
      : legacy && source?.choices === undefined && source?.values === undefined
        ? {...source, values: legacyMinutePickerValues[id]} : undefined;
    const values = labels?.values;
    if (!Array.isArray(values) || values.length !== choices.length ||
        choices.some((choice, index) => choice !== values[index]))
      throw new Error('Invalid bilingual picker labels: ' + id);
    for (const language of ['ar', 'en']) {
      const localized = labels?.[language];
      if (!Array.isArray(localized) || localized.length !== values.length ||
          localized.some(value => typeof value !== 'string' || !value.trim()))
        throw new Error('Invalid bilingual picker labels: ' + id);
    }
    const fixed = fixedReminderPickerOrders[id];
    if (fixed && (fixed.length !== choices.length || choices.some((choice, index) => choice !== fixed[index])))
      throw new Error('Unsupported fixed reminder picker choices: ' + id);
  }
}

function projectPhoneChoices(definition, binding, sources) {
  const offered = uiChoices(definition, sources);
  if (binding.native) return offered;
  const aliases = binding.choiceAliases ?? {};
  if (Object.entries(aliases).some(([value, alias]) => !offered.includes(value) || typeof alias !== 'string' || !alias))
    throw new Error('Invalid phone choice alias: ' + definition.id);
  return binding.choiceSource ?? offered.map(value => Object.hasOwn(aliases, value) ? aliases[value] : value);
}

export function savedPhoneChoices(definition, binding, sources = choiceSources) {
  if (definition?.kind !== 'choice' || !binding || (binding.default === undefined && !binding.native)) return {values: []};
  const choices = projectPhoneChoices(definition, binding, sources);
  return Array.isArray(choices) ? {values: choices}
    : {values: phoneChoiceSourceValues(choices, sources.voices), source: choices};
}

export function phoneChoiceSourceValues(source, voices) {
  if (source === 'voices') return [...voices, 'custom'];
  if (source === 'prayerVoices') return ['inherit', ...phoneChoiceSourceValues('voices', voices)];
  if (source === 'timezones') return ['system'];
  throw new Error('Unknown phone choice source: ' + source);
}

export function validateAndroidVoiceChoices(id, options, voices, perPrayer) {
  const allowed = new Set(phoneChoiceSourceValues(perPrayer ? 'prayerVoices' : 'voices', voices));
  const unsupported = options.filter(value => !allowed.has(value));
  if (unsupported.length)
    throw new Error('Android voice choice is not available: ' + id + ' (' + unsupported.join(', ') + ')');
}

export function validateAndroidAppearanceChoices(id, options, {themes = [], backgrounds = []} = {}) {
  const accepts = id === 'appearance.theme' ? value => value === 'custom' || themes.includes(value)
    : id === 'appearance.background' ? value => value === 'plain' || value !== 'solid' && backgrounds.includes(value)
    : undefined;
  if (!accepts) return;
  const unsupported = options.filter(value => !accepts(value));
  if (unsupported.length)
    throw new Error('Android appearance choice is not available: ' + id + ' (' + unsupported.join(', ') + ')');
}

export function sharedUiMethodName(id) {
  return 'bind' + id.split(/[.-]+/).map(part => part.charAt(0).toUpperCase() + part.slice(1)).join('');
}

export function validateUiContract(controls, strings, schema = readUiStorageSchema()) {
  if (!Array.isArray(controls) || !controls.length) throw new Error('Missing UI contract');
  const ids = new Set();
  const methodNames = new Map();
  for (const control of controls) {
    const {id, section, kind, label, save, range, choices, bounds, shared, component: view, screen, ...extra} = control || {};
    const [key, index] = typeof label === 'string' ? label.split(':') : [];
    const entry = strings[key];
    const text = isChoiceTextList(entry) ? indexedText(entry) : entry;
    if (typeof id !== 'string' || !/^[a-z]+(?:\.[a-z][a-z0-9-]*)+$/.test(id) || ids.has(id) ||
        !sections.includes(section) || !kinds.includes(kind) ||
        !['immediate', 'action', 'apply'].includes(save) || (kind === 'action') !== (save === 'action') ||
        (save === 'apply' && kind !== 'choice') ||
        (kind === 'number' ? bounds === undefined
          ? typeof range !== 'string' || !Object.hasOwn(schema.ranges, range)
          : (range !== undefined && !['percent', 'ui-scale'].includes(range)) || !isUiNumberBounds(bounds) || bounds[0] === bounds[1]
          : range !== undefined || bounds !== undefined) ||
        shared !== true ||
        view !== undefined && !components[kind].includes(view) ||
        kind === 'number' && (range === 'bearing') !== (component(control) === 'compass') ||
        screen !== undefined && (section !== 'appearance' || !shared || !['appearance', 'customize'].includes(screen)) ||
        (kind === 'choice' ? !uiChoices(control).length ||
          uiChoices(control).some(value => typeof value !== 'string' || !/^-?[a-zA-Z0-9_][a-zA-Z0-9_-]*$/.test(value)) ||
          new Set(uiChoices(control)).size !== uiChoices(control).length : choices !== undefined) ||
        typeof label !== 'string' || !/^[a-z][a-zA-Z0-9]*(?::[0-5])?$/.test(label) ||
        !text || !['ar', 'en'].every(lang => index === undefined
          ? typeof text[lang] === 'string' && !/[{}]/.test(text[lang])
          : /^[0-5]$/.test(index) && Array.isArray(text[lang]) && typeof text[lang][Number(index)] === 'string') ||
        Object.keys(extra).length) {
      throw new Error('Invalid UI control: ' + id);
    }
    ids.add(id);
    const methodName = sharedUiMethodName(id);
    if (methodNames.has(methodName)) {
      throw new Error('Shared UI method name collision: ' + methodNames.get(methodName) + ' and ' + id);
    }
    methodNames.set(methodName, id);
  }
  validateMinutePickerLabels(controls, strings);
}

const gapStates = ['unimplemented', 'os-unsupported'];
export const phoneGapStates = [...gapStates, 'product-hidden'];

export function effectivePhoneGaps(phone, platform) {
  const common = phone.shared.filter(binding => binding.state !== undefined);
  return [...common, ...(platform === 'ios' ? phone.iosGaps ?? [] : phone.androidGaps ?? [])];
}

export function phoneGapReport(phone) {
  const android = effectivePhoneGaps(phone, 'android'), ios = effectivePhoneGaps(phone, 'ios');
  const common = android.filter(gap => ios.some(other =>
    gap.id === other.id && gap.state === other.state && gap.reason === other.reason));
  const sharedIds = new Set(common.map(gap => gap.id));
  const platformRow = (label, whole) => [label, whole.filter(gap => !sharedIds.has(gap.id))];
  return [['Phone', common], platformRow('Android phone', android), platformRow('iPhone', ios)];
}

export function resolvePhoneUi(controls, phone, platform = 'android') {
  const shared = controls.filter(control => control.shared);
  if (!Array.isArray(phone.shared) || phone.shared.some(binding => !binding || typeof binding.id !== 'string'))
    throw new Error('Missing or invalid phone shared UI bindings');
  const gaps = phone.shared.filter(binding => binding.state !== undefined);
  validateUiGaps(gaps, shared, phoneGapStates);
  const iosGaps = phone.iosGaps ?? [];
  const androidGaps = phone.androidGaps ?? [];
  const phoneSupported = shared.filter(control => !gaps.some(gap => gap.id === control.id));
  validateUiGaps(iosGaps, phoneSupported, phoneGapStates);
  validateUiGaps(androidGaps, phoneSupported, phoneGapStates);
  for (const binding of phone.shared.filter(binding => !binding.state)) {
    const bothHidden = [iosGaps, androidGaps].every(list => list.some(gap => gap.id === binding.id));
    if (bothHidden !== (Object.keys(binding).length === 1))
      throw new Error('Both phone platforms must declare a gap for an ID-only binding: ' + binding.id);
  }
  const choiceGaps = phone.choiceGaps ?? [];
  validateUiChoiceGaps(choiceGaps, shared, [...gaps, ...iosGaps.filter(gap => androidGaps.some(other => other.id === gap.id))], phoneGapStates);
  const bindings = new Map(phone.shared.map(binding => [binding.id, binding]));
  if (bindings.size !== phone.shared.length || bindings.size !== shared.length ||
      shared.some(control => !bindings.has(control.id))) throw new Error('Shared UI requires one phone binding or disabled declaration per ID');
  if (choiceGaps.length) {
    const {id, values} = choiceGaps[0];
    const {native, choiceSource, choiceAliases = {}, default: defaultValue} = bindings.get(id);
    if (native || choiceSource !== undefined) throw new Error('Unsupported phone choice gap: ' + id);
    if (values.some(value => (Object.hasOwn(choiceAliases, value) ? choiceAliases[value] : value) === defaultValue))
      throw new Error('Phone choice gap excludes the default: ' + id);
    throw new Error('Phone choice gap would change saved-value validation: ' + id);
  }
  const {controls: localControls, actions: localActions, shared: platformBindings, choiceGaps: excludedChoices,
    iosGaps: iphoneGaps, androidGaps: androidPhoneGaps, ...settings} = phone;
  validateFixedPhoneChoices(localControls, platform);
  const platformGaps = effectivePhoneGaps(phone, platform);
  const available = control => !platformGaps.some(gap => gap.id === control.id);
  const result = {...settings, controls: [...localControls], actions: [...localActions],
    appearanceRows: shared.filter(control => control.screen && available(control))
      .map(control => ({id: control.id, screen: control.screen, label: control.label, component: component(control)}))};
  if ([...localControls, ...localActions].some(control => bindings.has(control.id)))
    throw new Error('A local phone definition shadows a shared UI control');
  for (const definition of shared) {
    const {id, kind, label, save, bounds} = definition;
    const binding = bindings.get(id);
    if (!available(definition)) continue;
    const {native, choiceSource} = binding;
    if (Object.keys(binding).some(key => !['id', 'section', 'default', 'since', 'storageId', 'choiceAliases', 'native', 'choiceSource'].includes(key)) ||
        typeof binding.section !== 'string' || !binding.section ||
        native !== undefined && (native !== true || kind === 'action') ||
        choiceSource !== undefined && (kind !== 'choice' || !['timezones', 'voices'].includes(choiceSource)) ||
        binding.storageId !== undefined && (kind === 'action' || !/^[a-z]+(?:\.[a-z][a-z0-9-]*)+$/.test(binding.storageId)) ||
        binding.choiceAliases !== undefined && (kind !== 'choice' || !binding.choiceAliases ||
          typeof binding.choiceAliases !== 'object' || Array.isArray(binding.choiceAliases)) ||
        (kind === 'action' || native ? binding.default !== undefined || binding.since !== undefined : typeof binding.default !== 'string'))
      throw new Error('Invalid phone shared UI binding: ' + id);
    const {storageId, choiceAliases = {}, native: nativeBinding, choiceSource: shellChoices, ...fields} = binding;
    const control = {...fields, id: storageId ?? id, label, component: component(definition)};
    if (kind === 'action' || native) {
      if (native) {
        control.kind = kind;
        if (kind === 'choice') control.choices = projectPhoneChoices(definition, binding);
      }
      result.actions.push(control);
      continue;
    }
    control.kind = kind;
    if (save === 'apply') control.save = save;
    if (kind === 'choice') control.choices = projectPhoneChoices(definition, binding);
    if (kind === 'number') {
      if (bounds) [control.minimum, control.maximum, control.step] = bounds;
      else if (['prayer-offset', 'hijri-offset', 'mihrab-opacity', 'percent'].includes(definition.range)) control.range = definition.range;
      else throw new Error('Shared phone stepper needs bounds: ' + id);
    }
    control.semanticId = id;
    result.controls.push(control);
  }
  if (platform === 'android') {
    const actions = new Set(result.actions.map(action => action.id));
    for (const id of androidRequiredPhoneActions)
      if (!actions.has(id)) throw new Error('Missing action required by Android phone UI: ' + id);
  } else if (platform === 'ios' && shared.some(control => iosStagedAppearanceControls.has(control.id) && available(control)) &&
      !shared.some(control => control.id === 'appearance.apply' && control.kind === 'action' && available(control))) {
    throw new Error('Missing action required by staged iPhone appearance editors: appearance.apply');
  }
  return result;
}

export function validateUiGaps(gaps, controls, states = gapStates) {
  if (!Array.isArray(gaps)) throw new Error('Missing UI gaps');
  const ids = new Set(controls.map(control => control.id)), seen = new Set();
  for (const gap of gaps) {
    if (!gap || !ids.has(gap.id) || seen.has(gap.id) ||
        !states.includes(gap.state) ||
        typeof gap.reason !== 'string' || !gap.reason.trim() || /[\r\n|]/.test(gap.reason) ||
        Object.keys(gap).sort().join(',') !== 'id,reason,state') throw new Error('Invalid UI gap: ' + gap?.id);
    seen.add(gap.id);
  }
}

export function validateUiChoiceGaps(gaps, controls, wholeGaps, states = gapStates) {
  if (!Array.isArray(gaps) || gaps.some(gap => !gap)) throw new Error('Missing UI choice gaps');
  validateUiGaps(gaps.map(({id, state, reason}) => ({id, state, reason})), controls, states);
  for (const gap of gaps) {
    const control = controls.find(c => c.id === gap.id);
    if (control.kind !== 'choice' || wholeGaps.some(g => g.id === gap.id) ||
        !Array.isArray(gap.values) || !gap.values.length || new Set(gap.values).size !== gap.values.length ||
        gap.values.some(value => !uiChoices(control).includes(value)) ||
        Object.keys(gap).sort().join(',') !== 'id,reason,state,values') throw new Error('Invalid UI choice gap: ' + gap.id);
  }
}

export function renderUiCatalog(controls, schema = readUiStorageSchema()) {
  const [mihrabMinimum, mihrabMaximum, mihrabStep] = resolveUiNumberBounds(
    {id: 'appearance.mihrab-opacity', range: 'mihrab-opacity'}, schema);
  return '// Generated from shared/data/ui-contract.json and its canonical catalogs by tools/ui-contract.mjs. Do not edit.\n' +
    'package tv.miqat.core\n\ninternal object UiCatalog {\n' +
    '    val prayerIds = arrayOf(' + schema.prayers.map(value => JSON.stringify(value)).join(', ') + ')\n' +
    '    val prayerModes = arrayOf(' + schema.prayerModes.map(value => JSON.stringify(value)).join(', ') + ')\n' +
    '    const val MIHRAB_OPACITY_MIN = ' + mihrabMinimum + '\n' +
    '    const val MIHRAB_OPACITY_MAX = ' + mihrabMaximum + '\n' +
    '    const val MIHRAB_OPACITY_STEP = ' + mihrabStep + '\n' +
    '    const val MAX_OFFSET_MINUTES = ' + schema.ranges['prayer-offset'][1] + '\n' +
    '    const val MAX_HIJRI_OFFSET_DAYS = ' + schema.ranges['hijri-offset'][1] + '\n\n' +
    '    val controls = arrayOf(\n' +
    controls.map(c => '        UiControl(' + [c.id, c.section, c.kind, c.label, c.save, c.range || '', component(c), c.screen || ''].map(value => JSON.stringify(value)).join(', ') +
      ', ' + (c.kind === 'choice' ? 'arrayOf(' + uiChoices(c).map(value => JSON.stringify(value)).join(', ') + ')' : 'emptyArray()') +
      (c.kind === 'number' ? ', intArrayOf(' + resolveUiNumberBounds(c, schema).join(', ') + ')' : '') + '),').join('\n') +
    '\n    )\n}\n';
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  if (process.argv.length > 3 || process.argv[2] && process.argv[2] !== '--write') throw new Error('Usage: node tools/ui-contract.mjs [--write]');
  const controls = data('data/ui-contract.json');
  validateUiContract(controls, data('data/strings.json'));
  const destination = new URL('../shared/core/src/commonMain/kotlin/tv/miqat/core/UiCatalog.kt', import.meta.url);
  const output = renderUiCatalog(controls);
  if (process.argv[2] === '--write') writeFileSync(destination, output);
  else if (readFileSync(destination, 'utf8') !== output) throw new Error('UiCatalog is stale; run node tools/ui-contract.mjs --write');
  console.log(process.argv[2] === '--write' ? 'Generated portable UI catalog' : 'Portable UI catalog matches canonical inputs');
}

export function renderUiGaps(profiles) {
  return '# Declared UI gaps\n\nGenerated by tools/catalogs.mjs from shell gap declarations. Do not edit.\n' +
    'The universal control catalog stays intact. Unimplemented controls are hidden;\n' +
    'an OS restriction has a separate reason. Actual rendered-binding coverage tests\n' +
    'must account for every other ID; this report alone does not prove implementation.\n\n' +
    profiles.map(([name, gaps, choices = []]) => '## ' + name + '\n\n| Control | State | Reason |\n| --- | --- | --- |\n' +
      gaps.map(gap => '| `' + gap.id + '` | ' + gap.state + ' | ' + gap.reason + ' |').join('\n') +
      (choices.length ? '\n\n### Choice values\n\n| Control | Missing values | State | Reason |\n| --- | --- | --- | --- |\n' +
        choices.map(gap => '| `' + gap.id + '` | ' + gap.values.map(v => '`' + v + '`').join(', ') + ' | ' + gap.state + ' | ' + gap.reason + ' |').join('\n') : '') +
      '\n').join('\n');
}
