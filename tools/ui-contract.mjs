import { readFileSync, writeFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

import {indexedStrings, isChoiceTextList} from './strings.mjs';

const data = path => JSON.parse(readFileSync(new URL('../shared/' + path, import.meta.url), 'utf8'));
const appearance = data('design/appearance.json');
const themeIds = data('design/themes.json');
const choiceSources = {
  cities: data('data/cities.json').map(c => c.id),
  methods: ['city-default', ...data('data/methods.json').map(c => c.id)],
  voices: data('data/voices.json').map(c => c.id),
  stations: data('data/stations.json').map(c => c.id),
  themes: themeIds,
  presets: themeIds.filter(id => id !== 'custom'),
  backgrounds: [appearance.defaultBackground, 'theme', ...appearance.proceduralBackgrounds, ...appearance.patterns, ...appearance.scenes.filter(id => id !== appearance.defaultBackground)],
  zones: ['system', ...Array.from({length: 105}, (_, i) => String(-720 + i * 15))],
};
const sections = ['prayer', 'reminders', 'radio', 'display', 'appearance', 'network', 'device', 'tests', 'offsets', 'prayer-day', 'favourites', 'apps', 'pairing', 'adhan'];
const kinds = ['choice', 'toggle', 'number', 'action'];
const components = {
  choice: ['list', 'segments', 'carousel'],
  toggle: ['toggle'],
  number: ['stepper', 'compass'],
  action: ['button', 'disclosure'],
};
const component = c => c.component ?? (c.range === 'bearing' ? 'compass' : components[c.kind][0]);

export function uiChoices(control) {
  return (Array.isArray(control.choices) ? control.choices
    : typeof control.choices === 'string' && Object.hasOwn(choiceSources, control.choices) ? choiceSources[control.choices] : []).slice();
}

const minutePickers = {
  'reminders.before': {label: 'remindChoices', order: ['5', '10', '15', '20', '30', '0']},
  'reminders.close': {label: 'callCloseChoices', order: ['0', '1', '5', '10']},
  'appearance.cycle': {label: 'appearanceCycleChoices', order: ['0', '15', '30']},
};
export const minutePickerLabels = Object.fromEntries(Object.entries(minutePickers).map(([id, picker]) => [id, picker.label]));

export function indexedPhoneStrings(strings, phoneControls) {
  const pickerValues = Object.fromEntries(phoneControls.filter(control => Object.hasOwn(minutePickerLabels, control.semanticId))
    .map(control => [minutePickerLabels[control.semanticId], control.choices]));
  return indexedStrings(strings, pickerValues);
}

function validateMinutePicker(control, strings) {
  if (!Object.hasOwn(minutePickers, control.id)) return;
  const {label, order} = minutePickers[control.id];
  const rows = strings[label];
  const choices = uiChoices(control);
  if (!isChoiceTextList(rows) || choices.length !== rows.choices.length ||
      choices.some((value, index) => value !== rows.choices[index].value))
    throw new Error('Minute picker labels must match saved choices: ' + control.id);
  if (choices.length !== order.length || choices.some((value, index) => value !== order[index]))
    throw new Error('Fixed minute picker order changed: ' + control.id);
}

export function sharedUiMethodName(id) {
  return 'bind' + id.split(/[.-]+/).map(part => part.charAt(0).toUpperCase() + part.slice(1)).join('');
}

export function validateUiContract(controls, strings) {
  if (!Array.isArray(controls) || !controls.length) throw new Error('Missing UI contract');
  const ids = new Set();
  const methodNames = new Map();
  for (const control of controls) {
    const {id, section, kind, label, save, range, choices, bounds, shared, component: view, screen, ...extra} = control || {};
    const [key, index] = typeof label === 'string' ? label.split(':') : [];
    const text = strings[key];
    if (typeof id !== 'string' || !/^[a-z]+(?:\.[a-z][a-z0-9-]*)+$/.test(id) || ids.has(id) ||
        !sections.includes(section) || !kinds.includes(kind) ||
        !['immediate', 'action', 'apply'].includes(save) || (kind === 'action') !== (save === 'action') ||
        (save === 'apply' && kind !== 'choice') ||
        (kind === 'number' ? bounds === undefined
          ? !['prayer-offset', 'hijri-offset', 'percent', 'bearing', 'ui-scale', 'mihrab-opacity'].includes(range)
          : (range !== undefined && !['percent', 'ui-scale'].includes(range)) || !Array.isArray(bounds) || bounds.length !== 3 ||
            !bounds.every(value => Number.isInteger(value) && Math.abs(value) <= 2147483647) ||
            bounds[0] >= bounds[1] || bounds[1] - bounds[0] > 2147483647 || bounds[2] <= 0 ||
            (bounds[1] - bounds[0]) % bounds[2] !== 0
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
    validateMinutePicker(control, strings);
    ids.add(id);
    const methodName = sharedUiMethodName(id);
    if (methodNames.has(methodName)) {
      throw new Error('Shared UI method name collision: ' + methodNames.get(methodName) + ' and ' + id);
    }
    methodNames.set(methodName, id);
  }
}

const gapStates = ['unimplemented', 'os-unsupported'];
export const phoneGapStates = [...gapStates, 'product-hidden'];

export function effectivePhoneGaps(phone, platform) {
  const specific = platform === 'ios' ? phone.iosGaps : phone.androidGaps;
  const byId = new Map((specific ?? []).map(gap => [gap.id, gap]));
  return phone.shared.map(binding => binding.state ? binding : byId.get(binding.id)).filter(Boolean);
}

export function resolvePhoneUi(controls, phone, platform = 'android') {
  const shared = controls.filter(control => control.shared);
  if (!Array.isArray(phone.shared) || phone.shared.some(binding => !binding || typeof binding.id !== 'string'))
    throw new Error('Missing or invalid phone shared UI bindings');
  const gaps = phone.shared.filter(binding => binding.state !== undefined);
  validateUiGaps(gaps, shared);
  const iosGaps = phone.iosGaps ?? [];
  const androidGaps = phone.androidGaps ?? [];
  const phoneSupported = shared.filter(control => !gaps.some(gap => gap.id === control.id));
  validateUiGaps(iosGaps, phoneSupported, phoneGapStates);
  validateUiGaps(androidGaps, phoneSupported, phoneGapStates);
  const androidGapIds = new Set(androidGaps.map(gap => gap.id));
  const hiddenOnBoth = iosGaps.filter(gap => androidGapIds.has(gap.id));
  const wholeGaps = [...gaps, ...hiddenOnBoth];
  const wholeGapIds = new Set(wholeGaps.map(gap => gap.id));
  for (const binding of phone.shared) {
    if (Object.keys(binding).length === 1 && !wholeGapIds.has(binding.id))
      throw new Error('ID-only phone binding needs a gap on both platforms: ' + binding.id);
  }
  const choiceGaps = phone.choiceGaps ?? [];
  validateUiChoiceGaps(choiceGaps, shared, wholeGaps);
  const bindings = new Map(phone.shared.map(binding => [binding.id, binding]));
  if (bindings.size !== phone.shared.length || bindings.size !== shared.length ||
      shared.some(control => !bindings.has(control.id))) throw new Error('Shared UI requires one phone binding or disabled declaration per ID');
  const {controls: localControls, actions: localActions, shared: platformBindings, choiceGaps: excludedChoices,
    iosGaps: iphoneGaps, androidGaps: androidPhoneGaps, ...settings} = phone;
  const hidden = new Set(effectivePhoneGaps(phone, platform).map(gap => gap.id));
  const available = control => !hidden.has(control.id);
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
        if (kind === 'choice') control.choices = uiChoices(definition);
      }
      result.actions.push(control);
      continue;
    }
    control.kind = kind;
    if (save === 'apply') control.save = save;
    if (kind === 'choice') {
      const excluded = choiceGaps.find(gap => gap.id === id)?.values ?? [];
      const offered = uiChoices(definition).filter(value => !excluded.includes(value));
      if (Object.entries(choiceAliases).some(([value, alias]) => !offered.includes(value) || typeof alias !== 'string' || !alias))
        throw new Error('Invalid phone choice alias: ' + id);
      control.choices = choiceSource ?? offered.map(value => Object.hasOwn(choiceAliases, value) ? choiceAliases[value] : value);
    }
    if (kind === 'number') {
      if (bounds) [control.minimum, control.maximum, control.step] = bounds;
      else if (['prayer-offset', 'hijri-offset', 'mihrab-opacity', 'percent'].includes(definition.range)) control.range = definition.range;
      else throw new Error('Shared phone stepper needs bounds: ' + id);
    }
    control.semanticId = id;
    result.controls.push(control);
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

export function validateUiChoiceGaps(gaps, controls, wholeGaps) {
  if (!Array.isArray(gaps) || gaps.some(gap => !gap)) throw new Error('Missing UI choice gaps');
  validateUiGaps(gaps.map(({id, state, reason}) => ({id, state, reason})), controls);
  for (const gap of gaps) {
    const control = controls.find(c => c.id === gap.id);
    if (control.kind !== 'choice' || wholeGaps.some(g => g.id === gap.id) ||
        !Array.isArray(gap.values) || !gap.values.length || new Set(gap.values).size !== gap.values.length ||
        gap.values.some(value => !uiChoices(control).includes(value)) ||
        Object.keys(gap).sort().join(',') !== 'id,reason,state,values') throw new Error('Invalid UI choice gap: ' + gap.id);
  }
}

export function renderUiCatalog(controls) {
  return '// Generated from shared/data/ui-contract.json and its canonical catalogs by tools/ui-contract.mjs. Do not edit.\n' +
    'package tv.miqat.core\n\ninternal object UiCatalog {\n' +
    '    val builtInThemeIds = arrayOf(' + choiceSources.presets.map(id => JSON.stringify(id)).join(', ') + ')\n' +
    '    val controls = arrayOf(\n' +
    controls.map(c => '        UiControl(' + [c.id, c.section, c.kind, c.label, c.save, c.range || '', component(c), c.screen || ''].map(value => JSON.stringify(value)).join(', ') +
      ', ' + (c.kind === 'choice' ? 'arrayOf(' + uiChoices(c).map(value => JSON.stringify(value)).join(', ') + ')' : 'emptyArray()') +
      (c.bounds ? ', intArrayOf(' + c.bounds.join(', ') + ')' : '') + '),').join('\n') +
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
