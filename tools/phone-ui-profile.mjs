import {uiBounds, uiChoices, validUiComponent, validateUiChoiceGaps, validateUiGaps} from './ui-contract.mjs';

const targets = {android: 'android-phone', ios: 'iphone'};
const sections = ['calculation', 'prayers', 'audio', 'radio', 'display', 'appearance', 'support', 'about',
  'fajr', 'offsets', 'dhuhr', 'asr', 'maghrib', 'isha', 'adhan-prayers', 'companion', 'fasting', 'files'];
const only = (entry, keys) => entry && typeof entry === 'object' && !Array.isArray(entry) &&
  Object.keys(entry).every(key => keys.includes(key));

export function phoneUnavailable(phone, platform) {
  if (!Object.hasOwn(targets, platform)) throw new Error('Unknown phone platform: ' + platform);
  const {excluded, gaps} = phone.layout.platforms[targets[platform]];
  return [...phone.layout.gaps, ...gaps, ...excluded.map(({id, reason}) => ({id, state: 'excluded', reason}))];
}

function phoneRows(definitions, layout) {
  const rows = new Map();
  for (const [section, entries] of Object.entries(layout.sections)) {
    if (!Array.isArray(entries)) throw new Error('Invalid phone section: ' + section);
    for (const row of entries) {
      const definition = definitions.get(row?.id);
      if (!definition || rows.has(row.id) ||
          !only(row, ['id', 'component', 'choices', 'choiceLabels', 'choiceSource', 'screen', 'default', 'defaultSource', 'native']))
        throw new Error('Invalid phone row: ' + row?.id);
      const {id, component, screen, choices, native, choiceSource, defaultSource} = row;
      const {kind} = definition;
      const domain = uiChoices(definition);
      if (!validUiComponent(definition, component) ||
          row.choiceLabels !== undefined && (kind !== 'choice' || !only(row.choiceLabels, domain)) ||
          screen !== undefined && (section !== 'appearance' || !['appearance', 'customize'].includes(screen)) ||
          (kind === 'choice' ? choices !== 'definition' && (!Array.isArray(choices) || !choices.length ||
            new Set(choices).size !== choices.length || choices.some(value => !domain.includes(value))) : choices !== undefined) ||
          native !== undefined && (native !== true || kind === 'action') ||
          choiceSource !== undefined && (native || choices !== 'definition' ||
            !(choiceSource === 'timezones' && definition.choices === 'zones' ||
              choiceSource === 'voices' && definition.choices === 'voices')) ||
          (row.default !== undefined ? kind !== 'choice' || native || defaultSource !== undefined || !domain.includes(row.default)
            : kind === 'action' || native ? defaultSource !== undefined : defaultSource !== 'storage'))
        throw new Error('Invalid phone row: ' + id);
      rows.set(id, {...row, section});
    }
  }
  return rows;
}

function phoneStorage(definitions, phone, rows) {
  const bindings = new Map();
  const storedIds = new Set([...phone.controls, ...phone.actions].map(control => control.id));
  if ([...storedIds].some(id => definitions.has(id))) throw new Error('A local phone definition shadows a shared UI control');
  for (const entry of phone.storage) {
    const definition = definitions.get(entry?.id);
    if (!definition || bindings.has(entry.id) || !only(entry, ['id', 'default', 'since', 'storageId', 'choices', 'choiceAliases']))
      throw new Error('Invalid phone storage binding: ' + entry?.id);
    const {id, since, storageId = id, choiceAliases} = entry;
    if (definition.kind === 'action' || rows.get(id)?.native || storedIds.has(storageId) ||
        typeof storageId !== 'string' || !/^[a-z]+(?:\.[a-z][a-z0-9-]*)+$/.test(storageId) ||
        storageId !== id && definitions.has(storageId) || typeof entry.default !== 'string' ||
        since !== undefined && (!Number.isInteger(since) || since < 1 || since > phone.version))
      throw new Error('Invalid phone storage binding: ' + id);
    if (choiceAliases !== undefined && (definition.kind !== 'choice' || !only(choiceAliases, uiChoices(definition)) ||
        Object.values(choiceAliases).some(alias => typeof alias !== 'string' || !alias)))
      throw new Error('Invalid phone choice alias: ' + id);
    if (definition.kind === 'toggle' && !['true', 'false'].includes(entry.default))
      throw new Error('Invalid phone toggle default: ' + id);
    if (definition.kind === 'number') {
      const [minimum, maximum, step] = uiBounds(definition);
      const number = Number(entry.default);
      if (!/^-?\d+$/.test(entry.default) || number < minimum || number > maximum || (number - minimum) % step)
        throw new Error('Invalid phone numeric default: ' + id);
    }
    storedIds.add(storageId);
    bindings.set(id, entry);
  }
  for (const row of rows.values()) {
    if (!row.native && definitions.get(row.id).kind !== 'action' && !bindings.has(row.id)) throw new Error('Missing phone storage binding: ' + row.id);
  }
  return bindings;
}

function storedControl(definition, binding) {
  const {id, kind, bounds, range} = definition;
  const stored = {id: binding.storageId ?? id, semanticId: id, kind, default: binding.default};
  if (binding.since !== undefined) stored.since = binding.since;
  if (binding.choices !== undefined && (kind !== 'choice' || !Array.isArray(binding.choices) || !binding.choices.length ||
      binding.choices.some(value => !uiChoices(definition).includes(value)))) throw new Error('Invalid phone storage choices: ' + id);
  if (kind === 'choice') {
    const source = {'prayer.zone': 'timezones', 'reminders.voice': 'voices'}[id];
    stored.choices = source && !binding.choices ? source
      : (binding.choices ?? uiChoices(definition)).map(value => binding.choiceAliases?.[value] ?? value);
    if (Array.isArray(stored.choices) && (new Set(stored.choices).size !== stored.choices.length || !stored.choices.includes(stored.default)))
      throw new Error('Invalid phone storage choices: ' + id);
  }
  if (bounds) [stored.minimum, stored.maximum, stored.step] = bounds;
  else if (range) stored.range = range;
  return stored;
}

function validateDecisions(controls, phone, rows) {
  const {layout} = phone;
  validateUiGaps(layout.gaps, controls);
  const common = new Set(layout.gaps.map(gap => gap.id));
  if ([...common].some(id => rows.has(id))) throw new Error('Common phone gap conflicts with a layout row');
  const unoffered = new Set(controls.map(control => control.id));
  for (const [platform, target] of Object.entries(targets)) {
    const decisions = layout.platforms[target];
    if (!only(decisions, ['excluded', 'gaps']) || !Array.isArray(decisions.excluded))
      throw new Error('Invalid phone decisions: ' + target);
    validateUiGaps(decisions.gaps, controls);
    const unavailable = phoneUnavailable(phone, platform);
    const ids = new Set(unavailable.map(entry => entry.id));
    if (ids.size !== unavailable.length) throw new Error('Conflicting phone decisions: ' + target);
    for (const entry of decisions.excluded) {
      if (!only(entry, ['id', 'reason']) || !controls.some(control => control.id === entry.id) ||
          typeof entry.reason !== 'string' || !entry.reason.trim() || /[\r\n|]/.test(entry.reason))
        throw new Error('Invalid phone exclusion: ' + entry?.id);
    }
    for (const {id} of controls) {
      if (ids.has(id)) continue;
      if (!rows.has(id)) throw new Error('Missing ' + target + ' presentation decision: ' + id);
      unoffered.delete(id);
    }
  }
  validateUiChoiceGaps(layout.choiceGaps, controls, [...unoffered].map(id => ({id})));
  for (const gap of layout.choiceGaps) {
    const choices = rows.get(gap.id).choices;
    if (choices !== 'definition' && gap.values.some(value => !choices.includes(value)))
      throw new Error('Invalid phone choice gap: ' + gap.id);
  }
}

export function resolvePhoneUi(controls, phone, platform = 'android') {
  const {layout, storage, controls: localControls, actions: localActions, ...settings} = phone;
  if (!only(phone, ['version', 'defaultCity', 'defaultFajrVoice', 'layout', 'storage', 'actions', 'controls', 'perPrayer']) ||
      !only(layout, ['sections', 'platforms', 'gaps', 'choiceGaps']) || !only(layout.platforms, Object.values(targets)) ||
      !only(layout.sections, sections) || !Array.isArray(storage)) throw new Error('Invalid phone layout or storage');
  const definitions = new Map(controls.map(control => [control.id, control]));
  const rows = phoneRows(definitions, layout);
  const bindings = phoneStorage(definitions, phone, rows);
  validateDecisions(controls, phone, rows);
  const hidden = new Set(phoneUnavailable(phone, platform).map(entry => entry.id));
  const stored = new Map([...bindings].map(([id, binding]) => [id, storedControl(definitions.get(id), binding)]));
  const localStorage = localControls.map(({section, label, editor, ...setting}) => setting);
  const result = {...settings, controls: [...localControls], actions: [...localActions], appearanceRows: [],
    storage: [...localStorage, ...stored.values()], presentedIds: []};
  // Schema 18 interleaves sections in definition order; each section supplies its own row order.
  const rowsBySection = new Map(Object.entries(layout.sections).map(([section, entries]) => [section, entries.values()]));
  for (const control of controls) {
    const section = rows.get(control.id)?.section;
    if (!section) continue;
    const {id, component, screen, native, choices, choiceSource} = rowsBySection.get(section).next().value;
    if (hidden.has(id)) continue;
    result.presentedIds.push(id);
    const {kind, label, save, bounds, range} = definitions.get(id);
    const binding = bindings.get(id);
    const rowDefault = rows.get(id).default;
    const displayDefault = rowDefault === undefined ? binding?.default : binding?.choiceAliases?.[rowDefault] ?? rowDefault;
    const projected = {id: binding?.storageId ?? id, section, label, component};
    if (screen) result.appearanceRows.push({id, screen, label, component});
    if (kind !== 'action') projected.kind = kind;
    if (kind === 'choice') {
      const missing = layout.choiceGaps.find(gap => gap.id === id)?.values ?? [];
      const offered = (choices === 'definition' ? uiChoices(definitions.get(id)) : choices).filter(value => !missing.includes(value));
      if (!offered.length || choiceSource && missing.length) throw new Error('Invalid phone choice gap: ' + id);
      const aliases = binding?.choiceAliases ?? {};
      const labels = rows.get(id).choiceLabels;
      if (labels) projected.choiceLabels = Object.fromEntries(offered.filter(value => Object.hasOwn(labels, value))
        .map(value => [aliases[value] ?? value, labels[value]]));
      projected.choices = choiceSource ?? offered.map(value => aliases[value] ?? value);
      if (Array.isArray(projected.choices) && (new Set(projected.choices).size !== projected.choices.length ||
          binding && !projected.choices.includes(displayDefault))) throw new Error('Invalid phone choices: ' + id);
    }
    if (kind === 'action' || native) {
      result.actions.push(projected);
      continue;
    }
    projected.default = displayDefault;
    if (binding.since !== undefined) projected.since = binding.since;
    if (save === 'apply') projected.save = save;
    if (kind === 'number') {
      if (bounds) [projected.minimum, projected.maximum, projected.step] = bounds;
      else if (['prayer-offset', 'hijri-offset', 'mihrab-opacity', 'percent'].includes(range)) projected.range = range;
      else throw new Error('Shared phone stepper needs bounds: ' + id);
    }
    projected.semanticId = id;
    result.controls.push(projected);
  }
  return result;
}
