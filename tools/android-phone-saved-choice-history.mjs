import { execFileSync } from 'node:child_process';
import { existsSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { isDeepStrictEqual } from 'node:util';

export const androidPhoneSavedChoiceHistoryPath = 'shared/data/android-phone-saved-choice-history.json';
export const androidPhoneChoiceMigrationsPath = 'shared/data/android-phone-choice-migrations.json';
export const firstAndroidPhoneSavedChoiceVersion = 18;

const phoneProfilePath = 'shared/data/phone-ui-contract.json';
const isRecord = value => value !== null && typeof value === 'object' && !Array.isArray(value);
const isStringList = value => Array.isArray(value) && value.length > 0 && new Set(value).size === value.length &&
  value.every(choice => typeof choice === 'string' && choice.length > 0);
const historyFields = 'cityIds,controlIntroductions,controlKinds,controls,defaults,iphoneChoices,nativeFieldIntroductions,paletteBackgrounds,perPrayer,perPrayerIntroductions,perPrayerKinds,presetRecipes,version';
const persistedKinds = new Set(['choice', 'number', 'toggle']);

function isChoiceGroup(group) {
  return isRecord(group) && Object.values(group).every(choices => choices === 'timezones' || isStringList(choices));
}

function hasDefaults(defaults, choices, additional = []) {
  if (!isRecord(defaults) || Object.keys(defaults).length !== Object.keys(choices).length + additional.length)
    return false;
  return Object.entries(choices).every(([id, offered]) => Object.hasOwn(defaults, id) &&
    (offered === 'timezones' ? defaults[id] === 'system' : offered.includes(defaults[id]))) &&
    additional.every(id => Object.hasOwn(defaults, id) && typeof defaults[id] === 'string' &&
      /^\d+$/.test(defaults[id]) && Number(defaults[id]) <= 127);
}

export function validateAndroidNativeFieldIntroductions(fields, version) {
  if (!isRecord(fields) || Object.keys(fields).length === 0 ||
      Object.entries(fields).some(([id, since]) => !/^[a-z]+(?:\.[a-z][a-z0-9-]*)+$/.test(id) ||
        !Number.isInteger(since) || since < 1 || since > version))
    throw new Error('Invalid Android saved-choice history native field introductions at schema ' + version);
  return fields;
}

export function preserveAndroidNativeFields(previous, current) {
  const prior = previous.nativeFieldIntroductions;
  const latest = current.nativeFieldIntroductions;
  const changed = Object.keys(prior).find(id => prior[id] !== latest[id]) ??
    Object.keys(latest).find(id => !Object.hasOwn(prior, id));
  if (changed !== undefined)
    throw new Error('Android native saved field registry changed: ' + changed + ' at schema ' + previous.version);
}

export function preserveAndroidSavedChoiceKinds(previous, current) {
  for (const group of ['controlKinds', 'perPrayerKinds']) {
    for (const [id, kind] of Object.entries(previous[group])) {
      const proposed = current[group][id];
      if (Object.hasOwn(current[group], id) && proposed !== kind)
        throw new Error('Android saved field kind changed: ' + id + ' (' + kind + ' to ' + proposed + ') at schema ' + previous.version);
    }
  }
}

function isPresetRecipe(value) {
  return isRecord(value) && Object.keys(value).length === 2 &&
    typeof value.scene === 'string' && /^[a-z][a-z0-9_]*$/.test(value.scene) && !['solid', 'theme'].includes(value.scene) &&
    typeof value.artwork === 'string' && /^[a-f0-9]{64}$/.test(value.artwork);
}

export function validateAndroidPhoneSavedChoiceHistory(history) {
  if (!Array.isArray(history) || history[0]?.version !== firstAndroidPhoneSavedChoiceVersion)
    throw new Error('Invalid Android saved-choice history: expected schema ' + firstAndroidPhoneSavedChoiceVersion + ' first');
  let previous;
  for (const row of history) {
    if (!isRecord(row) || Object.keys(row).sort().join(',') !== historyFields ||
        !Number.isInteger(row.version) || row.version <= (previous?.version ?? firstAndroidPhoneSavedChoiceVersion - 1) ||
        row.version > 0x7fffffff ||
        !isStringList(row.paletteBackgrounds) || !isStringList(row.cityIds))
      throw new Error('Invalid Android saved-choice history row');
    const iphone = row.iphoneChoices;
    if (!isRecord(iphone) || Object.keys(iphone).sort().join(',') !== 'controls,paletteBackgrounds' ||
        !isRecord(iphone.controls) || !Object.values(iphone.controls).every(isStringList) ||
        !isStringList(iphone.paletteBackgrounds))
      throw new Error('Invalid iPhone saved-choice history at schema ' + row.version);
    validateAndroidNativeFieldIntroductions(row.nativeFieldIntroductions, row.version);
    for (const [settings, introductions, kinds] of [
      [row.controls, row.controlIntroductions, row.controlKinds],
      [row.perPrayer, row.perPrayerIntroductions, row.perPrayerKinds],
    ]) {
      if (!isRecord(introductions) ||
          Object.values(introductions).some(since => !Number.isInteger(since) || since < 1 || since > row.version))
        throw new Error('Invalid Android saved-choice history field introductions at schema ' + row.version);
      if (!isRecord(kinds) || Object.keys(kinds).length !== Object.keys(introductions).length ||
          Object.keys(introductions).some(id => !Object.hasOwn(kinds, id) || !persistedKinds.has(kinds[id])))
        throw new Error('Invalid Android saved-choice history field kinds at schema ' + row.version);
      const choiceIds = Object.keys(kinds).filter(id => kinds[id] === 'choice');
      if (!isChoiceGroup(settings) || Object.keys(settings).length !== choiceIds.length ||
          choiceIds.some(id => !Object.hasOwn(settings, id)))
        throw new Error('Invalid Android saved-choice history choices at schema ' + row.version);
    }
    const defaults = row.defaults;
    const weekdays = row.perPrayerKinds.weekdays === 'number' ? ['weekdays'] : [];
    if (!isRecord(defaults) || Object.keys(defaults).sort().join(',') !== 'controls,fajrVoice,perPrayer' ||
        !hasDefaults(defaults.controls, row.controls) || !hasDefaults(defaults.perPrayer, row.perPrayer, weekdays) ||
        (Array.isArray(row.perPrayer.voice) ? !row.perPrayer.voice.includes(defaults.fajrVoice) : defaults.fajrVoice !== null))
      throw new Error('Invalid Android saved-choice history defaults at schema ' + row.version);
    const themes = row.controls['appearance.theme'];
    const builtIn = Array.isArray(themes) ? themes.filter(id => id !== 'custom') : [];
    if (!isRecord(row.presetRecipes) || Object.keys(row.presetRecipes).length !== builtIn.length ||
        builtIn.some(id => !Object.hasOwn(row.presetRecipes, id) || !isPresetRecipe(row.presetRecipes[id])))
      throw new Error('Invalid Android saved-choice history preset recipes at schema ' + row.version);
    if (previous !== undefined) {
      preserveAndroidNativeFields(previous, row);
      preserveAndroidSavedChoiceKinds(previous, row);
    }
    previous = row;
  }
  return history;
}

function containsChoices(current, previous) {
  return previous === 'timezones' ? current === previous :
    Array.isArray(current) && previous.every(choice => current.includes(choice));
}

function preservesChoiceGroup(previous, current) {
  return Object.entries(previous).every(([id, choices]) =>
    Object.hasOwn(current, id) && containsChoices(current[id], choices));
}

export function validateIphoneChoiceHistory(history, current, currentVersion, requireRecorded = true) {
  const recorded = validateAndroidPhoneSavedChoiceHistory(history);
  for (const {version, iphoneChoices} of recorded) {
    if (version > currentVersion)
      throw new Error('iPhone settings version precedes its saved-choice history at schema ' + version);
    function preserve(id, previous, available) {
      const offered = Array.isArray(available) ? available : [];
      const missing = previous.find(value => !offered.includes(value));
      if (missing !== undefined)
        throw new Error('iPhone saved choice must remain available: ' + id + ' (' + missing + ') from schema ' + version);
    }
    for (const [id, values] of Object.entries(iphoneChoices.controls)) preserve(id, values, current.controls[id]);
    preserve('appearance.custom-palette', iphoneChoices.paletteBackgrounds, current.paletteBackgrounds);
  }
  const latest = recorded.at(-1);
  if (requireRecorded && (latest.version !== currentVersion || !isDeepStrictEqual(latest.iphoneChoices, current)))
    throw new Error('iPhone saved-choice history is stale; run node companion/generate.mjs --record-android-saved-choices');
}

function permitsAdditions(previous, current) {
  return isDeepStrictEqual(previous.controlIntroductions, current.controlIntroductions) &&
    isDeepStrictEqual(previous.perPrayerIntroductions, current.perPrayerIntroductions) &&
    isDeepStrictEqual(previous.controlKinds, current.controlKinds) &&
    isDeepStrictEqual(previous.perPrayerKinds, current.perPrayerKinds) &&
    isDeepStrictEqual(previous.nativeFieldIntroductions, current.nativeFieldIntroductions) &&
    preservesChoiceGroup(previous.controls, current.controls) &&
    preservesChoiceGroup(previous.perPrayer, current.perPrayer) &&
    containsChoices(current.paletteBackgrounds, previous.paletteBackgrounds) &&
    preservesChoiceGroup(previous.iphoneChoices.controls, current.iphoneChoices.controls) &&
    containsChoices(current.iphoneChoices.paletteBackgrounds, previous.iphoneChoices.paletteBackgrounds) &&
    Object.entries(previous.presetRecipes).every(([id, recipe]) => isDeepStrictEqual(current.presetRecipes[id], recipe)) &&
    containsChoices(current.cityIds, previous.cityIds);
}

function preservesPublishedBackgroundProjection(preceding, previous, current, migrations) {
  if (preceding === undefined) return true;
  const id = 'appearance.background';
  const older = preceding.controls[id];
  const saved = previous.controls[id];
  const existing = current.controls[id];
  return migrations.every(rule => {
    if (rule.id !== id || rule.version !== previous.version) return true;
    if (rule.scope === 'palette')
      return previous.paletteBackgrounds.includes(rule.from) === current.paletteBackgrounds.includes(rule.from);
    const settingsRetired = Array.isArray(older) && older.includes(rule.from) &&
      Array.isArray(saved) && !saved.includes(rule.from);
    return !settingsRetired || !existing.includes(rule.from) && saved.includes('theme') === existing.includes('theme');
  });
}

function preservesFirstDefaults(earlier, previous, current) {
  return ['controls', 'perPrayer'].every(group => Object.entries(previous.defaults[group]).every(([id, value]) =>
    current.defaults[group][id] === value || earlier.some(row => Object.hasOwn(row.defaults[group], id)))) &&
    (previous.defaults.fajrVoice === current.defaults.fajrVoice ||
      earlier.some(row => Object.hasOwn(row.perPrayer, 'voice')));
}

function preserveHistory(before, after, migrations) {
  if (before === undefined) return;
  if (after === undefined) throw new Error('Missing Android saved-choice history');
  const version = after.at(-1).version;
  for (const [index, previous] of before.entries()) {
    const current = after[index];
    const kept = current?.version === previous.version &&
      (previous.version === version
        ? permitsAdditions(previous, current) &&
          preservesFirstDefaults(before.slice(0, index), previous, current) &&
          preservesPublishedBackgroundProjection(before[index - 1], previous, current, migrations)
        : isDeepStrictEqual(previous, current));
    if (!kept) throw new Error('Android saved-choice history changed at schema ' + previous.version);
  }
}

function preserveMigrations(before, after) {
  if (after.migrations === undefined) {
    if (before.migrations !== undefined) throw new Error('Missing Android choice migration rules');
    return;
  }
  const published = before.migrations ?? [];
  if (!isDeepStrictEqual(published, after.migrations.slice(0, published.length)))
    throw new Error('Android choice migration rule history changed');
  for (const rule of after.migrations.slice(published.length)) {
    if (!Number.isInteger(rule?.version) || rule.version <= before.version)
      throw new Error('New Android choice migration rules require a version newer than schema ' + before.version);
  }
}

function snapshot(read, required = false) {
  const history = read(androidPhoneSavedChoiceHistoryPath);
  if (history !== undefined) validateAndroidPhoneSavedChoiceHistory(history);
  else if (required) throw new Error('Missing Android saved-choice history');

  const migrations = read(androidPhoneChoiceMigrationsPath);
  if (migrations === undefined) {
    if (required) throw new Error('Missing Android choice migration rules');
  } else if (!Array.isArray(migrations)) throw new Error('Invalid Android choice migration rules');

  const profile = read(phoneProfilePath);
  const profileVersion = profile === undefined ? firstAndroidPhoneSavedChoiceVersion : profile?.version;
  if (!Number.isInteger(profileVersion) || profileVersion < 1 || profileVersion > 0x7fffffff)
    throw new Error('Invalid Android phone settings version for migration history');
  const version = Math.max(firstAndroidPhoneSavedChoiceVersion, history?.at(-1).version ?? 0, profileVersion);
  return {history, migrations, version};
}

export function preserveSnapshot(before, after) {
  preserveHistory(before.history, after.history, before.migrations ?? []);
  preserveMigrations(before, after);
}

export function checkAndroidPhoneSavedChoiceHistory(root, environment = process.env) {
  const local = snapshot(path => {
    const file = join(root, path);
    return existsSync(file) ? JSON.parse(readFileSync(file, 'utf8')) : undefined;
  }, true);
  if (environment.GITHUB_EVENT_NAME !== 'pull_request' || environment.GITHUB_JOB !== 'changes') return;

  const {pull_request: pull} = JSON.parse(readFileSync(environment.GITHUB_EVENT_PATH, 'utf8'));
  const base = pull?.base?.sha;
  const head = pull?.head?.sha;
  if (![base, head].every(sha => typeof sha === 'string' && /^[a-f0-9]{40}$/.test(sha)))
    throw new Error('Expected full base and head SHAs for Android saved-choice history check');
  const git = (...args) => execFileSync('git', args, {cwd: root, encoding: 'utf8', windowsHide: true}).trim();
  const [merge, ...parents] = git('rev-list', '--parents', '-n', '1', 'HEAD').split(' ');
  if (!isDeepStrictEqual(parents, [base, head]))
    throw new Error('Android saved-choice history check requires the exact pull request merge checkout');

  function at(revision, required = false) {
    return snapshot(path => git('ls-tree', '--full-tree', revision, '--', path)
      ? JSON.parse(git('show', revision + ':' + path)) : undefined, required);
  }
  const merged = at(merge, true);
  if (!isDeepStrictEqual(local.history, merged.history))
    throw new Error('Android saved-choice history differs from the pull request merge checkout');
  if (!isDeepStrictEqual(local.migrations, merged.migrations))
    throw new Error('Android choice migration rules differ from the pull request merge checkout');
  const ancestor = git('merge-base', base, head);
  const original = at(ancestor);
  preserveSnapshot(original, at(head));
  preserveSnapshot(base === ancestor ? original : at(base), merged);
}
