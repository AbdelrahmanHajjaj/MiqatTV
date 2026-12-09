import { execFileSync } from 'node:child_process';
import { existsSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { isDeepStrictEqual } from 'node:util';
import { phoneChoiceValues, readUiChoiceSources, uiChoices, uiNumberBounds, uiNumberRangesPath,
  validateUiNumberRanges } from './ui-contract.mjs';

const approvalsPath = 'shared/data/ui-gap-approvals.json';
const protectionPath = '.agents/owner-approval';
const phonePlatforms = ['android-phone', 'iphone'];
const platforms = ['android-tv', 'webos', ...phonePlatforms];
const owner = 'AbdelrahmanHajjaj';
const prayers = ['fajr', 'dhuhr', 'asr', 'maghrib', 'isha'];
const preCatalogRanges = {
  'prayer-offset': [-30, 30, 1],
  'hijri-offset': [-2, 2, 1],
  percent: [0, 100, 1],
  bearing: [0, 359, 5],
  'mihrab-opacity': [50, 100, 5],
};
const available = decision => decision === 'bound' || (decision && typeof decision === 'object');

function gapSnapshot(read, optional, readRanges) {
  const json = path => JSON.parse(read(path));
  const controls = json('shared/data/ui-contract.json');
  const phone = json('shared/data/phone-ui-contract.json');
  const decisions = new Map();
  function add(platform, whole, choices) {
    const hidden = new Map(whole.map(gap => [gap.id, gap.state]));
    const partial = new Map(choices.map(gap => [gap.id, {state: gap.state, values: [...gap.values].sort()}]));
    for (const {id} of controls) decisions.set(platform + '/' + id, hidden.get(id) ?? partial.get(id) ?? 'bound');
  }
  const tvGaps = (platform, directory) =>
    add(platform, json(directory + '/ui-gaps.json'), json(directory + '/ui-choice-gaps.json'));
  tvGaps('android-tv', 'platforms/android-tv/src/androidTest/assets');
  tvGaps('webos', 'platforms/webos');
  const common = phone.shared.filter(binding => binding.state !== undefined);
  add('android-phone', [...common, ...(phone.androidGaps ?? [])], phone.choiceGaps ?? []);
  add('iphone', [...common, ...(phone.iosGaps ?? [])], phone.choiceGaps ?? []);
  const sources = readUiChoiceSources(path => json('shared/' + path));
  const ranges = readRanges('shared/' + uiNumberRangesPath);
  const numberRanges = ranges === undefined ? preCatalogRanges : JSON.parse(ranges);
  validateUiNumberRanges(numberRanges);
  return {controls, phone, sources, numberRanges, decisions, approvals: approvedDecisions(decisions, optional)};
}

function approvedDecisions(decisions, optional) {
  const records = optional(approvalsPath);
  if (records === undefined) return new Map();
  if (!optional(protectionPath)?.split(/\r?\n/).some(line => line.trim() === approvalsPath))
    throw new Error(protectionPath + ' must list ' + approvalsPath);
  const entries = JSON.parse(records);
  if (!Array.isArray(entries)) throw new Error('UI gap approvals must be a list');
  const approved = new Map();
  for (const item of entries) {
    if (!item || Object.keys(item).sort().join(',') !== 'approver,date,decision,id,platform')
      throw new Error('Invalid UI gap approval fields');
    const {platform, id, decision, date, approver} = item;
    const key = platform + '/' + id;
    if (!platforms.includes(platform) || typeof id !== 'string' || !/^[a-z]+(?:\.[a-z][a-z0-9-]*)+$/.test(id) ||
        approver !== owner || typeof date !== 'string' || !/^\d{4}-\d\d-\d\d$/.test(date) ||
        !Number.isFinite(Date.parse(date)) || new Date(date).toISOString().slice(0, 10) !== date || approved.has(key))
      throw new Error('Invalid or duplicate owner decision: ' + key);
    const normalized = Array.isArray(decision?.values) ? {...decision, values: [...decision.values].sort()} : decision;
    if (!isDeepStrictEqual(decisions.get(key) ?? 'removed', normalized))
      throw new Error('Owner decision does not match effective gap: ' + key);
    approved.set(key, normalized);
  }
  return approved;
}

function storedChoices(snapshot, definition, binding, decision) {
  const included = uiChoices(definition, snapshot.sources).filter(value => !(decision?.values ?? []).includes(value));
  return phoneStoredChoices(snapshot, phoneChoiceValues(binding, included));
}

function phoneStoredChoices(snapshot, definition) {
  if (Array.isArray(definition) || definition === 'timezones') return definition;
  const {sources} = snapshot;
  if (definition === 'voices') return [...sources.voices, 'custom'];
  if (definition === 'prayerVoices') return ['inherit', ...sources.voices, 'custom'];
  if (definition === 'methods') return sources.methods.filter(id => id !== 'city-default');
  if (definition === 'themes') return sources.presets;
  if (definition === 'backgrounds') {
    const id = 'appearance.background';
    return storedChoices(snapshot, snapshot.controls.find(control => control.id === id),
      snapshot.phone.shared.find(binding => binding.id === id), snapshot.decisions.get('android-phone/' + id));
  }
  throw new Error('Unknown phone stored choice source: ' + definition);
}

function preserveChoices(key, previous, current) {
  if (previous === 'timezones') {
    if (current !== 'timezones') throw new Error('Phone saved choice source would change: ' + key);
    return;
  }
  const values = current === 'timezones' ? ['system'] : current;
  const missing = previous.find(value => !values.includes(value));
  if (missing !== undefined) throw new Error('Missing stored phone choice: ' + key + ' (' + missing + ')');
}

function preservesNumericGrid([minimum, maximum, step], [nextMinimum, nextMaximum, nextStep]) {
  const last = maximum - (maximum - minimum) % step;
  return nextMinimum <= minimum && nextMaximum >= last &&
    (minimum - nextMinimum) % nextStep === 0 && (last === minimum || step % nextStep === 0);
}

function androidLocalSettings(phone) {
  const settings = new Map((phone.controls ?? []).map(setting => [setting.id, setting]));
  for (const setting of phone.perPrayer ?? [])
    for (const prayer of prayers) settings.set('call.' + prayer + '.' + setting.suffix, setting);
  return settings;
}

function androidStorageIntroductions(snapshot) {
  const {phone, decisions} = snapshot;
  const introductions = new Map([
    ...['location', 'latitude', 'longitude', 'location-ready'].map(key => ['prayer.' + key, 1]),
    ...['default', ...prayers].map(prayer => ['audio.custom.' + prayer, 2]),
    ['appearance.custom-palette', 18],
  ]);
  for (const [id, setting] of androidLocalSettings(phone)) introductions.set(id, setting.since ?? 1);
  for (const {id, storageId, since, default: value} of phone.shared)
    if (value !== undefined && available(decisions.get('android-phone/' + id)))
      introductions.set(storageId ?? id, since ?? 1);
  return introductions;
}

function preserveAndroidStorageHistory(before, after) {
  const version = before.phone.version;
  if (after.phone.version < version) throw new Error('Android phone settings version would decrease');
  const previous = androidStorageIntroductions(before);
  const current = androidStorageIntroductions(after);
  for (const [id, since] of previous)
    if (current.get(id) !== since)
      throw new Error('Android phone saved key would change its schema history: ' + id);
  for (const [id, since] of current)
    if (since <= version && !previous.has(id))
      throw new Error('Android phone saved schema would acquire a key: ' + id);
}

function preserveAndroidLocalValues(before, after) {
  const retained = androidLocalSettings(after.phone);
  for (const [id, setting] of androidLocalSettings(before.phone)) {
    const next = retained.get(id);
    const key = 'android-phone/' + id;
    if (setting.kind !== next?.kind)
      throw new Error('Phone saved setting would change kind: ' + key);
    if (setting.kind === 'choice')
      preserveChoices(key, phoneStoredChoices(before, setting.choices), phoneStoredChoices(after, next.choices));
    if (setting.kind === 'number') {
      const bounds = setting => [setting.minimum, setting.maximum, setting.step ?? 1];
      if (!preservesNumericGrid(bounds(setting), bounds(next)))
        throw new Error('Phone saved numeric values would change: ' + key);
    }
  }
}

function validateIphoneNumericEditors(snapshot) {
  for (const definition of snapshot.controls) {
    const {id, kind} = definition;
    const key = 'iphone/' + id;
    if (kind !== 'number' || !available(snapshot.decisions.get(key))) continue;
    const editor = uiNumberBounds(definition, snapshot.numberRanges);
    const reader = id.startsWith('offsets.') ? preCatalogRanges['prayer-offset']
      : id === 'prayer.hijri' ? preCatalogRanges['hijri-offset']
      : id === 'reminders.volume' ? preCatalogRanges.percent
      : id === 'appearance.mihrab-opacity' ? snapshot.numberRanges['mihrab-opacity']
      : undefined;
    if ((reader && !preservesNumericGrid(editor, reader)) ||
        (id === 'appearance.lighting' && editor[0] < preCatalogRanges.percent[0]))
      throw new Error('Phone numeric editor exceeds its saved settings reader: ' + key);
  }
}

function preservePhoneSettings(before, after) {
  const retained = new Map(after.phone.shared.map(binding => [binding.id, binding]));
  for (const binding of before.phone.shared) {
    const {id, native, storageId} = binding;
    if (binding.default === undefined && (native !== true || id === 'radio.playback')) continue;
    const next = retained.get(id);
    const oldDefinition = before.controls.find(control => control.id === id);
    const newDefinition = after.controls.find(control => control.id === id);
    for (const platform of phonePlatforms) {
      const key = platform + '/' + id;
      const previous = before.decisions.get(key), current = after.decisions.get(key);
      if (!available(previous)) continue;
      if (!available(current))
        throw new Error('Phone UI gap would remove a saved setting: ' + key);
      if ((storageId ?? id) !== (next?.storageId ?? id) || native !== next?.native ||
          (binding.default !== undefined) !== (next?.default !== undefined))
        throw new Error('Phone saved setting would change storage ownership or key: ' + key);
      if (oldDefinition.kind !== newDefinition.kind)
        throw new Error('Phone saved setting would change kind: ' + key);
      if (platform === 'android-phone' && binding.default !== undefined) {
        if ((binding.since ?? 1) !== (next.since ?? 1))
          throw new Error('Phone saved setting would change its introduction version: ' + key);
        if (oldDefinition.kind === 'number' &&
            !preservesNumericGrid(uiNumberBounds(oldDefinition, before.numberRanges),
              uiNumberBounds(newDefinition, after.numberRanges)))
          throw new Error('Phone saved numeric values would change: ' + key);
      }
      if (oldDefinition.kind === 'choice')
        preserveChoices(key, storedChoices(before, oldDefinition, binding, previous),
          storedChoices(after, newDefinition, next, current));
    }
  }
}

function validateTransition(before, after) {
  validateIphoneNumericEditors(after);
  preservePhoneSettings(before, after);
  preserveAndroidStorageHistory(before, after);
  preserveAndroidLocalValues(before, after);
  for (const key of new Set([...before.decisions.keys(), ...after.decisions.keys()])) {
    const previous = before.decisions.get(key), current = after.decisions.get(key);
    if (previous === undefined) continue;
    const wasGap = previous !== 'bound';
    const isGap = current !== undefined && current !== 'bound';
    if ((wasGap || isGap) && !isDeepStrictEqual(previous, current) && !after.approvals.has(key))
      throw new Error('Missing owner decision: ' + key);
  }
  for (const [key, decision] of after.approvals) {
    if (decision !== 'removed' || before.approvals.get(key) === 'removed') continue;
    const previous = before.decisions.get(key);
    if (previous === undefined || previous === 'bound') throw new Error('Unknown removed UI control: ' + key);
  }
}

export function checkGapApprovals(root, environment = process.env) {
  const read = path => readFileSync(join(root, path), 'utf8');
  const local = gapSnapshot(read, path => existsSync(join(root, path)) ? read(path) : undefined, read);
  validateIphoneNumericEditors(local);
  for (const [key, decision] of local.decisions) {
    if ((decision.state ?? decision) === 'product-hidden' && !local.approvals.has(key))
      throw new Error('Missing owner decision: ' + key);
  }
  if (environment.GITHUB_EVENT_NAME !== 'pull_request' || environment.GITHUB_JOB !== 'changes') return;
  const {pull_request: pull} = JSON.parse(readFileSync(environment.GITHUB_EVENT_PATH, 'utf8'));
  const base = pull?.base?.sha, head = pull?.head?.sha;
  if (![base, head].every(sha => typeof sha === 'string' && /^[a-f0-9]{40}$/.test(sha)))
    throw new Error('Expected full base and head SHAs for UI gap approval check');
  const git = (...args) => execFileSync('git', args, {cwd: root, encoding: 'utf8', windowsHide: true}).trim();
  const [merge, ...parents] = git('rev-list', '--parents', '-n', '1', 'HEAD').split(' ');
  if (!isDeepStrictEqual(parents, [base, head]))
    throw new Error('UI gap approval check requires the exact pull request merge checkout');
  function at(revision) {
    const show = path => git('show', revision + ':' + path);
    const optional = path => git('ls-tree', revision, '--', path) ? show(path) : undefined;
    return gapSnapshot(show, optional, optional);
  }
  const merged = at(merge);
  if (!isDeepStrictEqual(local, merged))
    throw new Error('UI gap policy data differs from the pull request merge checkout');
  const ancestor = git('merge-base', base, head);
  const original = at(ancestor);
  validateTransition(original, at(head));
  validateTransition(ancestor === base ? original : at(base), merged);
}
