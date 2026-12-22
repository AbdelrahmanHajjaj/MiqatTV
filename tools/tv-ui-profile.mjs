import {defaultUiComponent, uiBounds, uiChoices, validUiComponent, validateUiChoiceGaps, validateUiGaps} from './ui-contract.mjs';

export const tvGapFiles = {
  'android-tv': {
    gapFile: 'platforms/android-tv/src/androidTest/assets/ui-gaps.json',
    choiceGapFile: 'platforms/android-tv/src/androidTest/assets/ui-choice-gaps.json',
  },
  webos: {gapFile: 'platforms/webos/ui-gaps.json', choiceGapFile: 'platforms/webos/ui-choice-gaps.json'},
  preview: {gapFile: 'site/src/screens/about-update-gaps.json'},
};

const rowFields = ['id', 'section', 'screen', 'component', 'choices', 'default', 'defaultSource', 'by', 'cases',
  'when', 'choiceSource', 'choiceCondition'];
const namedDefaults = {
  choice: ['page-language', 'language-digits', 'city-method'],
  number: ['unset-bearing', 'active-preset-lighting'],
  toggle: ['live-playback', 'registered-startup'],
};
const logicalSections = ['prayer', 'reminders', 'radio', 'display', 'appearance', 'network', 'device',
  'tests', 'adhan-screen', 'offsets', 'prayer-day', 'favourites', 'apps', 'pairing', 'adhan', 'files'];
const record = value => value !== null && typeof value === 'object' && !Array.isArray(value);
const fields = (value, keys) => record(value) && Object.keys(value).every(key => keys.includes(key));
const surfaceName = name => /^[a-z][a-z0-9-]*$/.test(name);

function check(ok, detail) {
  if (!ok) throw new Error('Invalid TV UI profile: ' + detail);
}

function checkPlacement(control, row) {
  const component = row.component === undefined ? defaultUiComponent(control) : row.component;
  check(logicalSections.includes(row.section) && validUiComponent(control, component) &&
    (row.screen === undefined || row.section === 'appearance' && ['appearance', 'customize'].includes(row.screen)),
    'placement for ' + row.id);
}

function layoutRows(controls, tv) {
  check(fields(tv, ['layout']) && fields(tv.layout, ['sections', 'platforms']), 'layout');
  const {sections, platforms} = tv.layout;
  check(record(sections) && fields(platforms, Object.keys(tvGapFiles)), 'sections/platforms');
  for (const [target, paths] of Object.entries(tvGapFiles)) {
    const platform = platforms[target];
    check(fields(platform, ['rows', 'excluded', 'surfaceOrder', ...Object.keys(paths)]) &&
      Object.entries(paths).every(([key, path]) => platform[key] === path) && Array.isArray(platform.rows) &&
      Array.isArray(platform.excluded) && record(platform.surfaceOrder), target + ' platform');
  }
  const definitions = new Map(controls.map(c => [c.id, c]));
  const rows = new Map();
  for (const [surface, entries] of Object.entries(sections)) {
    check(surfaceName(surface) && Array.isArray(entries), surface);
    for (const entry of entries) {
      check(fields(entry, rowFields) && definitions.has(entry.id) && !rows.has(entry.id), 'base row ' + entry?.id);
      const row = {section: surface, ...entry};
      checkPlacement(definitions.get(row.id), row);
      rows.set(row.id, row);
    }
  }
  for (const {id} of controls) check(rows.has(id), 'missing base row ' + id);
  return rows;
}

function choiceList(control, choices, missing) {
  const domain = uiChoices(control);
  const intended = choices === 'definition' ? domain : uiChoices({choices});
  check(intended.length && new Set(intended).size === intended.length && intended.every(value => domain.includes(value)),
    'choices for ' + control.id);
  const offered = intended.filter(value => !missing.includes(value));
  check(offered.length, 'no offered choices for ' + control.id);
  return {intended, offered};
}

function validateDefault(control, row) {
  const {id, kind} = control;
  if (kind === 'action') {
    check(row.default === undefined && row.defaultSource === undefined, 'action default for ' + id);
    return;
  }
  if (row.defaultSource !== undefined) {
    check(row.default === undefined && namedDefaults[kind]?.includes(row.defaultSource), 'default source for ' + id);
    return;
  }
  check(typeof row.default === 'string', 'missing default for ' + id);
  if (kind === 'choice') check(row.choices.includes(row.default), 'choice default for ' + id);
  if (kind === 'toggle') check(['true', 'false'].includes(row.default), 'toggle default for ' + id);
  if (kind === 'number') {
    const number = Number(row.default);
    const [low, high, step] = uiBounds(control) ?? [];
    check(Number.isSafeInteger(number) && String(number) === row.default && number >= low && number <= high &&
      (number - low) % step === 0, 'number default for ' + id);
  }
}

function effectiveRow(control, row, missing) {
  const {id} = control;
  checkPlacement(control, row);
  const intended = new Set();
  const withChoices = source => {
    const list = choiceList(control, source.choices, missing);
    for (const value of list.intended) intended.add(value);
    return {...source, choices: list.offered};
  };
  if (row.cases !== undefined || row.by !== undefined) {
    check(control.kind === 'choice' && typeof row.by === 'string' && row.by !== id && record(row.cases) &&
      Object.keys(row.cases).length && row.choices === undefined && row.default === undefined && row.defaultSource === undefined,
      'conditional choices for ' + id);
    const cases = Object.fromEntries(Object.entries(row.cases).map(([key, branch]) => {
      if (fields(branch, ['inactive']) && ['omitted', 'placeholder'].includes(branch.inactive)) return [key, branch];
      check(fields(branch, ['choices', 'default']), 'choice case for ' + id);
      const resolved = withChoices(branch);
      validateDefault(control, resolved);
      return [key, resolved];
    }));
    row = {...row, cases};
  } else {
    if (control.kind === 'choice') row = withChoices(row);
    else check(row.choices === undefined, 'choices for ' + id);
    validateDefault(control, row);
  }
  check(missing.every(value => intended.has(value)), 'choice gap outside intended choices for ' + id);
  check(row.choiceSource === undefined || control.kind === 'choice' && row.choiceSource === 'available-inputs',
    'choice source for ' + id);
  if (row.choiceCondition !== undefined) {
    check(record(row.choiceCondition) && Object.entries(row.choiceCondition).length &&
      Object.entries(row.choiceCondition).every(([value, condition]) =>
        row.choices?.includes(value) && condition === 'imported-palette'), 'choice condition for ' + id);
  }
  return row;
}

function resolveRows(controls, rows, missingChoices) {
  const resolved = new Map();
  for (const control of controls) {
    const row = rows.get(control.id);
    if (row) resolved.set(control.id, effectiveRow(control, row, missingChoices.get(control.id) ?? []));
  }
  for (const row of resolved.values()) {
    if (row.by !== undefined) {
      const choices = resolved.get(row.by)?.choices;
      check(choices?.length === Object.keys(row.cases).length && choices.every(value => Object.hasOwn(row.cases, value)),
        'case selector for ' + row.id);
    }
    if (row.when !== undefined && row.when !== 'sideloaded') {
      check(record(row.when) && Object.keys(row.when).length && Object.entries(row.when).every(([id, value]) => {
        const source = resolved.get(id);
        if (!source || id === row.id) return false;
        return source.choices?.includes(value) ||
          controls.find(control => control.id === id).kind === 'toggle' && ['true', 'false'].includes(value);
      }), 'visibility condition for ' + row.id);
    }
  }
  return resolved;
}

export function tvCatalog(controls, tv) {
  const rows = resolveRows(controls, layoutRows(controls, tv), new Map());
  return controls.map(control => {
    const {section, component, screen} = rows.get(control.id);
    return {...control, section, ...(component && {component}), ...(screen && {screen})};
  });
}

export function resolveTvUi(controls, tv, target, gaps, choiceGaps = []) {
  const rows = layoutRows(controls, tv);
  check(Object.hasOwn(tvGapFiles, target), 'target ' + target);
  const {excluded, rows: patches, surfaceOrder} = tv.layout.platforms[target];
  validateUiGaps(gaps, controls);
  validateUiChoiceGaps(choiceGaps, controls, [...gaps, ...excluded]);
  for (const {id} of gaps) rows.delete(id);
  for (const entry of excluded) {
    check(fields(entry, ['id', 'reason']) && typeof entry.reason === 'string' && entry.reason.trim() &&
      !/[\r\n|]/.test(entry.reason) && rows.delete(entry.id), target + ' exclusion ' + entry?.id);
  }
  const patched = new Set();
  for (const patch of patches) {
    check(fields(patch, rowFields) && rows.has(patch.id) && !patched.has(patch.id) &&
      !(Object.hasOwn(patch, 'default') && Object.hasOwn(patch, 'defaultSource')), target + ' override ' + patch?.id);
    const row = {...rows.get(patch.id), ...patch};
    if (Object.hasOwn(patch, 'default')) delete row.defaultSource;
    if (Object.hasOwn(patch, 'defaultSource')) delete row.default;
    rows.set(row.id, row);
    patched.add(row.id);
  }
  const effective = resolveRows(controls, rows, new Map(choiceGaps.map(gap => [gap.id, gap.values])));
  const order = Object.fromEntries(Object.entries(tv.layout.sections)
    .map(([surface, entries]) => [surface, entries.map(row => row.id).filter(id => rows.has(id))]));
  const remaining = new Set(rows.keys());
  const sections = Object.fromEntries(Object.entries({...order, ...surfaceOrder}).map(([surface, ids]) => {
    check(surfaceName(surface) && Array.isArray(ids), target + ' surface ' + surface);
    return [surface, ids.map(id => {
      check(remaining.delete(id), target + ' surface row ' + id);
      return effective.get(id);
    })];
  }));
  check(!remaining.size, target + ' missing surface rows ' + [...remaining].join(', '));
  return {sections, excluded, gaps, choiceGaps};
}
