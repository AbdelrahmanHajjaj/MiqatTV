import {isDeepStrictEqual} from 'node:util';
import {firstAndroidPhoneSavedChoiceVersion, preserveAndroidNativeFields, preserveAndroidSavedChoiceKinds,
  validateAndroidPhoneSavedChoiceHistory} from './android-phone-saved-choice-history.mjs';

export function isPhoneSettingsVersion(version) {
  return Number.isInteger(version) && version >= firstAndroidPhoneSavedChoiceVersion && version <= 0x7fffffff;
}

export const androidPhoneBackgroundChoice = value => value === 'solid' ? 'plain' : value;
const backgroundId = 'appearance.background';
export const androidPhonePrayerSlots = ['fajr', 'dhuhr', 'asr', 'maghrib', 'isha'];

function isAndroidLegacyVoiceAlias(id, value) {
  return value === 'alafasy' && id.endsWith('.voice');
}

export function migrateAndroidPhoneChoice(migrations, id, value, savedVersion) {
  for (const migration of migrations) {
    if (migration.version <= savedVersion || migration.id !== id || migration.from !== value) continue;
    value = migration.to;
    savedVersion = migration.version;
  }
  return value;
}

function preserveAndroidFieldPresence(savedChoices, currentChoices, field) {
  const prior = savedChoices[field];
  const retained = currentChoices[field];
  for (const [id, since] of Object.entries(prior)) {
    if (retained[id] !== since)
      throw new Error('Android saved field introduction changed: ' + id + ' at schema ' + savedChoices.version);
  }
  for (const [id, since] of Object.entries(retained)) {
    if (since <= savedChoices.version && !Object.hasOwn(prior, id))
      throw new Error('Android saved schema would acquire a field: ' + id + ' at schema ' + savedChoices.version);
  }
}

function preserveAndroidPhoneChoices(savedChoices, currentChoices, migrations, paletteMigrations) {
  const {version, controls, perPrayer, paletteBackgrounds, cityIds} = savedChoices;
  preserveAndroidNativeFields(savedChoices, currentChoices);
  preserveAndroidFieldPresence(savedChoices, currentChoices, 'controlIntroductions');
  preserveAndroidFieldPresence(savedChoices, currentChoices, 'perPrayerIntroductions');
  preserveAndroidSavedChoiceKinds(savedChoices, currentChoices);
  const missingCity = cityIds.find(id => !currentChoices.cityIds.includes(id));
  if (missingCity !== undefined)
    throw new Error('Android saved city must remain available: ' + missingCity + ' from schema ' + version);
  function preserve(id, saved, offered, rules = migrations) {
    if (saved === 'timezones') {
      if (offered !== saved) throw new Error('Android saved time-zone source has changed: ' + id);
      return;
    }
    const available = offered === 'timezones' ? ['system'] : offered ?? [];
    for (const value of saved) {
      if (!available.includes(migrateAndroidPhoneChoice(rules, id, value, version)))
        throw new Error('Saved Android choice requires a migration: ' + id + ' (' + value + ') from schema ' + version);
    }
  }
  for (const [id, possibilities] of Object.entries(controls)) preserve(id, possibilities, currentChoices.controls[id]);
  for (const prayer of androidPhonePrayerSlots) {
    for (const [suffix, possibilities] of Object.entries(perPrayer)) {
      const id = 'call.' + prayer + '.' + suffix;
      preserve(id, possibilities, currentChoices.perPrayer[suffix]);
    }
  }
  preserve(backgroundId, paletteBackgrounds, currentChoices.paletteBackgrounds, paletteMigrations);
}

export function recordAndroidPhoneChoiceHistory(history, current, migrations, paletteMigrations = []) {
  for (const [index, versioned] of validateAndroidPhoneSavedChoiceHistory(history).entries()) {
    if (versioned.version > current.version)
      throw new Error('Android phone settings version precedes its history at schema ' + versioned.version);
    const next = history[index + 1];
    if (next && next.version < current.version)
      preserveAndroidPhoneChoices(versioned, next, migrations.filter(rule => rule.version <= next.version),
        paletteMigrations.filter(rule => rule.version <= next.version));
    preserveAndroidPhoneChoices(versioned, current, migrations, paletteMigrations);
  }
  return validateAndroidPhoneSavedChoiceHistory([...history.filter(snapshot => snapshot.version < current.version), current]);
}

export function validateAndroidPhoneChoiceHistory(history, current, migrations, paletteMigrations) {
  const updated = recordAndroidPhoneChoiceHistory(history, current, migrations, paletteMigrations);
  if (!isDeepStrictEqual(updated, history))
    throw new Error('Android phone saved-choice history is stale; run node companion/generate.mjs --record-android-saved-choices');
}

export function validateAndroidPhoneChoiceMigrations(migrations, currentVersion, choicesAt) {
  if (!isPhoneSettingsVersion(currentVersion)) throw new Error('Invalid phone settings version');
  if (!Array.isArray(migrations)) throw new Error('Invalid Android phone choice migrations');
  let previousVersion = 2;
  const seen = new Set();
  for (const migration of migrations) {
    if (!migration || typeof migration !== 'object' ||
        !['version', 'id', 'from', 'to'].every(key => Object.hasOwn(migration, key)))
      throw new Error('Invalid Android phone choice migration fields');
    const {version, id, from, to, scope} = migration;
    const scoped = Object.hasOwn(migration, 'scope');
    if (Object.keys(migration).length !== (scoped ? 5 : 4))
      throw new Error('Invalid Android phone choice migration fields');
    if (scoped && (scope !== 'palette' || id !== backgroundId))
      throw new Error('Invalid Android phone choice migration scope: ' + id);
    if (!Number.isInteger(version) || version < previousVersion || version > currentVersion)
      throw new Error('Invalid Android phone choice migration version: ' + version);
    if (typeof id !== 'string' || !/^[a-z][a-z0-9-]*(?:\.[a-z][a-z0-9-]*)+$/.test(id) ||
        typeof from !== 'string' || !from || typeof to !== 'string' || !to || from === to)
      throw new Error('Invalid Android phone choice migration');
    if (isAndroidLegacyVoiceAlias(id, from) || isAndroidLegacyVoiceAlias(id, to))
      throw new Error('Android phone choice migration must use normalized voice IDs: ' + id);
    if (id === backgroundId && (androidPhoneBackgroundChoice(from) !== from || androidPhoneBackgroundChoice(to) !== to))
      throw new Error('Android phone choice migration must use normalized background IDs: ' + id);
    if (id === 'quiet.mode' && from === 'off')
      throw new Error('Android quiet hours Off must continue to suppress alerts');
    if (id === backgroundId && to === 'theme')
      throw new Error('Invalid Android phone choice migration destination: ' + id + ' (' + to + ')');
    const key = JSON.stringify([version, id, from, scope]);
    if (seen.has(key)) throw new Error('Duplicate Android phone choice migration: ' + id + ' at ' + version);
    seen.add(key);
    previousVersion = version;
  }
  for (const {version, id, to} of migrations) {
    if (id === backgroundId) continue;
    const choices = choicesAt(id, version);
    if (!choices) throw new Error('Invalid Android phone choice migration control: ' + id);
    const continues = migrations.some(next => next.id === id && next.version > version && next.from === to);
    if (!choices.includes(to) && !continues)
      throw new Error('Invalid Android phone choice migration destination: ' + id + ' (' + to + ')');
  }
  return migrations;
}

function migrationDefaults(schemas) {
  const seeds = new Map();
  function add(since, id, value) {
    if (since > 1 && !seeds.has(id)) seeds.set(id, {since, id, value});
  }
  for (const row of schemas) {
    for (const [id, value] of Object.entries(row.defaults.controls))
      add(row.controlIntroductions[id], id, value);
    for (const [suffix, value] of Object.entries(row.defaults.perPrayer)) {
      for (const prayer of androidPhonePrayerSlots) {
        add(row.perPrayerIntroductions[suffix], 'call.' + prayer + '.' + suffix,
          prayer === 'fajr' && suffix === 'voice' ? row.defaults.fajrVoice : value);
      }
    }
  }
  return [...seeds.values()].sort((left, right) => left.id.localeCompare(right.id));
}

function historicalChoices(snapshot, id) {
  if (Object.hasOwn(snapshot.controls, id)) return snapshot.controls[id];
  const [group, prayer, suffix, extra] = id.split('.');
  if (group === 'call' && androidPhonePrayerSlots.includes(prayer) && suffix !== undefined && extra === undefined)
    return snapshot.perPrayer[suffix];
  return undefined;
}

export function projectAndroidPhoneChoiceMigrations(history, current, migrations) {
  const schemas = [...validateAndroidPhoneSavedChoiceHistory(history).filter(row => row.version < current.version), current];
  const targetSchemas = new Map(schemas.map((row, index) => [row.version, {row, previous: schemas[index - 1]}]));
  const choiceMigrations = [];
  const paletteChoiceMigrations = [];
  const presetFrames = new Map();
  for (const {scope, ...rule} of migrations) {
    const {version, id, from, to} = rule;
    const frame = targetSchemas.get(version);
    if (frame === undefined || frame.previous === undefined) {
      const kind = id === backgroundId ? 'background' : 'choice';
      throw new Error('Android ' + kind + ' migration requires an exact saved-choice snapshot for schema ' + version);
    }
    const {row: target, previous} = frame;
    if (id !== backgroundId) {
      const saved = historicalChoices(previous, id);
      const offered = historicalChoices(target, id);
      if (!Array.isArray(saved) || !saved.includes(from) || Array.isArray(offered) && offered.includes(from))
        throw new Error('Android choice migration does not retire a saved choice at schema ' + version + ': ' + id + ' (' + from + ')');
      if (!Array.isArray(offered) || !offered.includes(to))
        throw new Error('Invalid Android phone choice migration destination: ' + id + ' (' + to + ') at schema ' + version);
      choiceMigrations.push(rule);
      continue;
    }
    if (scope === 'palette') {
      if (!previous.paletteBackgrounds.includes(from) || target.paletteBackgrounds.includes(from))
        throw new Error('Android palette background migration does not retire a saved scene at schema ' + version + ': ' + from);
      if (!target.paletteBackgrounds.includes(to))
        throw new Error('Invalid Android palette background migration destination at schema ' + version + ': ' + to);
      paletteChoiceMigrations.push(rule);
      continue;
    }
    const previousStandalone = previous.controls[backgroundId];
    const standalone = target.controls[backgroundId];
    const standaloneRetired = Array.isArray(previousStandalone) && previousStandalone.includes(from) &&
      (!Array.isArray(standalone) || !standalone.includes(from));
    if (!standaloneRetired)
      throw new Error('Android background migration does not retire a saved scene at schema ' + version + ': ' + from);
    if (!Array.isArray(standalone) || !standalone.includes(to))
      throw new Error('Invalid Android standalone background migration destination at schema ' + version + ': ' + to);
    choiceMigrations.push(rule);
    const matchingRecipes = standalone.includes('theme')
      ? Object.entries(target.presetRecipes)
        .filter(([theme, recipe]) => isDeepStrictEqual(previous.presetRecipes[theme], recipe))
        .map(([theme, recipe]) => [theme, recipe.scene])
      : [];
    presetFrames.set(version, Object.fromEntries(matchingRecipes));
  }
  const presetBackgroundMigrations = [...presetFrames].map(([version, recipes]) => ({version, recipes}));
  const choiceMigrationDefaults = migrationDefaults(schemas);
  return {choiceMigrations, paletteChoiceMigrations, presetBackgroundMigrations, choiceMigrationDefaults};
}
