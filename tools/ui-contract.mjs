import { readFileSync, writeFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const data = path => JSON.parse(readFileSync(new URL('../shared/' + path, import.meta.url), 'utf8'));
export function readUiChoiceSources(read = data) {
  const appearance = read('design/appearance.json');
  const themes = read('design/themes.json');
  return {
    cities: read('data/cities.json').map(c => c.id),
    methods: ['city-default', ...read('data/methods.json').map(c => c.id)],
    voices: read('data/voices.json').map(c => c.id),
    stations: read('data/stations.json').map(c => c.id),
    themes,
    presets: themes.filter(id => id !== 'custom'),
    backgrounds: [appearance.defaultBackground, 'theme', ...appearance.proceduralBackgrounds,
      ...appearance.patterns, ...appearance.scenes.filter(id => id !== appearance.defaultBackground)],
    zones: ['system', ...Array.from({length: 105}, (_, i) => String(-720 + i * 15))],
  };
}

const choiceSources = readUiChoiceSources();

export const uiNumberRangesPath = 'data/ui-number-ranges.json';
const numberRanges = data(uiNumberRangesPath);
const numberRangeNames = ['bearing', 'hijri-offset', 'mihrab-opacity', 'percent', 'prayer-offset'];

function validNumberBounds(bounds) {
  return Array.isArray(bounds) && bounds.length === 3 &&
    bounds.every(value => Number.isInteger(value) && Math.abs(value) <= 2147483647) &&
    bounds[0] < bounds[1] && bounds[1] - bounds[0] <= 2147483647 &&
    bounds[2] > 0 && bounds[2] <= bounds[1] - bounds[0];
}

export function validateUiNumberRanges(ranges) {
  if (!ranges || Object.keys(ranges).sort().join(',') !== numberRangeNames.join(',') ||
      numberRangeNames.some(name => {
        const bounds = ranges[name];
        return !validNumberBounds(bounds) || name !== 'bearing' && (bounds[1] - bounds[0]) % bounds[2] !== 0;
      }) ||
      ranges['mihrab-opacity'][0] % ranges['mihrab-opacity'][2] !== 0 ||
      ['hijri-offset', 'prayer-offset'].some(name => ranges[name][0] !== -ranges[name][1]))
    throw new Error('Invalid shared UI number ranges');
}

export function uiNumberBounds(control, ranges = numberRanges) {
  return control.bounds ?? ranges[control.range];
}
const sections = ['prayer', 'reminders', 'radio', 'display', 'appearance', 'network', 'device', 'tests', 'offsets', 'prayer-day', 'favourites', 'apps', 'pairing', 'adhan'];
const kinds = ['choice', 'toggle', 'number', 'action'];
const components = {
  choice: ['list', 'segments', 'carousel'],
  toggle: ['toggle'],
  number: ['stepper', 'compass'],
  action: ['button', 'disclosure'],
};
const component = c => c.component ?? (c.range === 'bearing' ? 'compass' : components[c.kind][0]);

export function uiChoices(control, sources = choiceSources) {
  return (Array.isArray(control.choices) ? control.choices
    : typeof control.choices === 'string' && Object.hasOwn(sources, control.choices) ? sources[control.choices] : []).slice();
}

export function phoneChoiceValues(binding, offered) {
  if (binding.native === true) return offered;
  const aliases = binding.choiceAliases ?? {};
  return binding.choiceSource ?? offered.map(value => Object.hasOwn(aliases, value) ? aliases[value] : value);
}

export function sharedUiMethodName(id) {
  return 'bind' + id.split(/[.-]+/).map(part => part.charAt(0).toUpperCase() + part.slice(1)).join('');
}

export function validateUiContract(controls, strings) {
  if (!Array.isArray(controls) || !controls.length) throw new Error('Missing UI contract');
  validateUiNumberRanges(numberRanges);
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
          ? typeof range !== 'string' || !Object.hasOwn(numberRanges, range)
          : (range !== undefined && !['percent', 'ui-scale'].includes(range)) || !validNumberBounds(bounds) ||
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
    ids.add(id);
    const methodName = sharedUiMethodName(id);
    if (methodNames.has(methodName)) {
      throw new Error('Shared UI method name collision: ' + methodNames.get(methodName) + ' and ' + id);
    }
    methodNames.set(methodName, id);
  }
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
  validateUiGaps(iosGaps, phoneSupported);
  validateUiGaps(androidGaps, phoneSupported);
  const choiceGaps = phone.choiceGaps ?? [];
  validateUiChoiceGaps(choiceGaps, shared, gaps);
  const bindings = new Map(phone.shared.map(binding => [binding.id, binding]));
  if (bindings.size !== phone.shared.length || bindings.size !== shared.length ||
      shared.some(control => !bindings.has(control.id))) throw new Error('Shared UI requires one phone binding or disabled declaration per ID');
  const {controls: localControls, actions: localActions, shared: platformBindings, choiceGaps: excludedChoices,
    iosGaps: iphoneGaps, androidGaps: androidPhoneGaps, ...settings} = phone;
  const platformGaps = platform === 'ios' ? iosGaps : androidGaps;
  const available = control => !bindings.get(control.id).state &&
    !platformGaps.some(gap => gap.id === control.id);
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
      control.choices = phoneChoiceValues(binding, offered);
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

export function validateUiGaps(gaps, controls) {
  if (!Array.isArray(gaps)) throw new Error('Missing UI gaps');
  const ids = new Set(controls.map(control => control.id)), seen = new Set();
  for (const gap of gaps) {
    if (!gap || !ids.has(gap.id) || seen.has(gap.id) ||
        !['unimplemented', 'os-unsupported'].includes(gap.state) ||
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
  validateUiNumberRanges(numberRanges);
  const [mihrabOpacityMin, mihrabOpacityMax, mihrabOpacityStep] = numberRanges['mihrab-opacity'];
  const constants = {
    MIHRAB_OPACITY_MIN: mihrabOpacityMin,
    MIHRAB_OPACITY_MAX: mihrabOpacityMax,
    MIHRAB_OPACITY_STEP: mihrabOpacityStep,
    MAX_OFFSET_MINUTES: numberRanges['prayer-offset'][1],
    MAX_HIJRI_OFFSET_DAYS: numberRanges['hijri-offset'][1],
  };
  return '// Generated from shared/data/ui-contract.json and its canonical catalogs by tools/ui-contract.mjs. Do not edit.\n' +
    'package tv.miqat.core\n\ninternal object UiCatalog {\n' +
    Object.entries(constants).map(([name, value]) => '    const val ' + name + ' = ' + value + '\n').join('') +
    '\n    val controls = arrayOf(\n' +
    controls.map(c => '        UiControl(' + [c.id, c.section, c.kind, c.label, c.save, c.range || '', component(c), c.screen || ''].map(value => JSON.stringify(value)).join(', ') +
      ', ' + (c.kind === 'choice' ? 'arrayOf(' + uiChoices(c).map(value => JSON.stringify(value)).join(', ') + ')' : 'emptyArray()') +
      (c.kind === 'number' ? ', intArrayOf(' + uiNumberBounds(c).join(', ') + ')' : '') + '),').join('\n') +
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
