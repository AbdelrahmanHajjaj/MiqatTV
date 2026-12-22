'use strict';
var core = require('./core');
var portable = require('./Miqat-core').tv.miqat.core;
var controls = require('./companion-catalog.json').filter(function (control) {
  return control.id !== 'device.startup-show-input' && control.id !== 'device.startup-input' && control.id !== 'about.changelog' && control.id !== 'about.credits';
});
var fields = {
  'prayer.location': 'city', 'prayer.hijri': 'hijriOffset', 'prayer.facing': 'facing', 'reminders.enabled': 'automatic',
  'reminders.before': 'remind', 'reminders.large-card': 'largeCard', 'reminders.spoken': 'remindVoice', 'reminders.adhan': 'adhan',
  'reminders.announce': 'announce', 'reminders.voice': 'voice', 'reminders.fajr-voice': 'fajrVoice',
  'reminders.volume': 'volume', 'reminders.close': 'callClose', 'radio.station': 'station', 'radio.resume': 'radioResume',
  'display.language': 'lang', 'display.digits': 'digits', 'display.clock': 'clock', 'display.size': 'uiScale',
  'display.quick-labels': 'quickLabels', 'display.bar-position': 'dockPosition', 'display.bar-timeout': 'dockAutoHide',
  'appearance.mode': 'mode', 'appearance.countdown': 'homeLayout', 'appearance.position': 'archSide', 'appearance.prayers': 'prayerMode',
  'appearance.favourites': 'favouriteRows',
  'appearance.lighting': 'lighting', 'appearance.cycle': 'appearanceCycle',
  'appearance.focus-lighting': 'focusLighting', 'appearance.sky-motion': 'skyMotion', 'appearance.prayer-glow': 'prayerGlow', 'appearance.reduce-motion': 'reduceMotion',
  'appearance.mihrab-opacity': 'mihrabOpacity', 'appearance.theme': 'theme', 'appearance.compact-position': 'homeBar'
};
var prayers = ['fajr', 'sunrise', 'dhuhr', 'asr', 'maghrib', 'isha'];
var specs = Object.create(null);
controls.forEach(function (control) {
  if (control.available && control.kind !== 'action' && control.section !== 'tests') { specs[control.id] = control; }
});
var legacyHidden = {
  'appearance.theme': ['custom'], 'display.language': ['system'], 'display.clock': ['system'],
  'appearance.background': ['theme', 'lattice', 'panorama', 'daylight', 'mountains', 'dunes', 'halo', 'night_sky']
};
function without(control, hidden) {
  if (!hidden) { return control; }
  var entry = {};
  Object.keys(control).forEach(function (key) { entry[key] = control[key]; });
  entry.options = control.options.filter(function (option) { return hidden.indexOf(option.value) < 0; });
  return entry;
}
var builtIn = controls.map(function (c) { return c.id === 'appearance.theme' ? without(c, ['custom']) : c; });
var legacyControls = controls.map(function (c) { return without(c, legacyHidden[c.id]); });
function value(p, state, id) {
  if (id === 'appearance.lighting') { return String(core.lighting(p)); }
  if (fields[id]) { return String(p[fields[id]]); }
  if (id === 'prayer.method') { return p.method || core.city(p.city).method; }
  if (id === 'prayer.asr') { return p.hanafi ? 'hanafi' : 'shafi'; }
  if (id === 'prayer.zone') { return p.utcOffset === null ? 'system' : String(p.utcOffset); }
  if (id === 'appearance.background') { return p.background === 'plain' ? 'solid' : p.background; }
  if (id === 'device.startup') { return String(!!(state.startup && state.startup.enabled)); }
  if (id.indexOf('offsets.') === 0) { return String(p.offsets[prayers.indexOf(id.slice(8))]); }
  if (id.indexOf('prayer.adhan-') === 0) { return String(p.bells[prayers.indexOf(id.slice(13))]); }
  throw new Error('Unbound LG setting: ' + id);
}
function snapshot(state, system, version) {
  var p = core.prefs(state.prefs), values = {};
  Object.keys(specs).forEach(function (id) { values[id] = value(p, state, id); });
  var language = system && (system.language === 'ar' || system.language === 'en') ? system.language : '';
  var clock = system && (system.clock === '12' || system.clock === '24') ? system.clock : '';
  var result = {profile: 'lg', systemLanguage: language, controls: p.customPalette ? controls : builtIn, values: values};
  if (version === portable.CompanionProtocol.LEGACY_VERSION) {
    result.controls = legacyControls;
    values['display.language'] = portable.DisplayText.language(p.lang, language);
    values['display.clock'] = portable.DisplayText.clock(p.clock, clock, '');
    if (p.theme === 'custom') { values['appearance.theme'] = p.preset || core.defaults.theme; }
    if (legacyHidden['appearance.background'].indexOf(p.background) >= 0) {
      values['appearance.background'] = specs['appearance.background'].default;
    }
  } else {
    if (clock) { result.systemClock = clock; }
    if (p.theme === 'custom') { result.customPalette = p.customPalette; }
  }
  return result;
}
function record(value) {
  if (!value || typeof value !== 'object' || Array.isArray(value)) { throw new Error('Invalid settings patch'); }
  Object.keys(value).forEach(function (id) {
    if (typeof value[id] !== 'string') { throw new Error('Invalid setting value'); }
  });
}
function validate(id, text) {
  var spec = specs[id];
  if (spec.kind === 'toggle') { if (text !== 'true' && text !== 'false') { throw new Error('Invalid toggle'); } }
  else if (spec.kind === 'number') {
    var number = Number(text), low = portable.UiContract.minimum(id);
    if (!/^-?(0|[1-9][0-9]*)$/.test(text) || number < low || number > portable.UiContract.maximum(id) ||
        (id === 'display.size' || id === 'appearance.mihrab-opacity') && (number - low) % portable.UiContract.numberStep(id) !== 0) { throw new Error('Invalid number'); }
  } else if (spec.kind === 'choice') {
    if (!spec.options.some(function (option) { return option.value === text; })) { throw new Error('Invalid choice'); }
  } else { throw new Error('Unknown editor'); }
}
var ids = Object.keys(specs), groups = ids.map(function (id) { return specs[id].section === 'appearance' ? 'appearance' : ''; });
function baseline(expected) { return ids.map(function (id) { return expected[id] === undefined ? null : expected[id]; }); }
function validatePatch(expected, changes, knownCatalog) {
  record(expected); record(changes);
  var edits = Object.keys(changes), request = Object.create(null);
  if (!edits.length) { throw new Error('Empty settings patch'); }
  if (!knownCatalog) {
    edits.forEach(function (id) { if (!Object.prototype.hasOwnProperty.call(expected, id)) { throw new Error('Missing edit baseline'); } });
    return;
  }
  Object.keys(expected).concat(edits).forEach(function (id) {
    if (!Object.prototype.hasOwnProperty.call(specs, id)) { throw new Error('Unknown setting: ' + id); }
  });
  edits.forEach(function (id) { validate(id, changes[id]); request[id] = changes[id]; });
  if (request['prayer.location'] !== undefined) {
    var city = core.city(request['prayer.location']);
    if (specs['prayer.method'] && request['prayer.method'] === undefined) { request['prayer.method'] = city.method; }
    if (specs['prayer.asr'] && request['prayer.asr'] === undefined) { request['prayer.asr'] = city.hanafi ? 'hanafi' : 'shafi'; }
  }
  edits = Object.keys(request);
  if (edits.indexOf('device.startup') >= 0 && edits.length !== 1) { throw new Error('Save startup separately'); }
  portable.SettingChanges.baselineIndices(ids, groups, baseline(expected), edits);
  return request;
}
function patch(state, expected, changes, system, version) {
  var request = validatePatch(expected, changes, true), edits = Object.keys(request);
  var next = core.prefs(state.prefs), current = snapshot(state, system, version);
  if (!next.customPalette && request['appearance.theme'] === 'custom') { throw new Error('No saved Custom palette'); }
  if (version === portable.CompanionProtocol.LEGACY_VERSION) {
    edits.forEach(function (id) {
      if (legacyHidden[id] && legacyHidden[id].indexOf(request[id]) >= 0) { throw new Error('Invalid choice'); }
    });
  }
  var conflicts = portable.SettingChanges.conflicts(ids, groups, ids.map(function (id) { return current.values[id]; }), baseline(expected), edits);
  if (conflicts.length) { return {prefs: next, conflicts: conflicts}; }
  edits.forEach(function (id) {
    var text = request[id], field = fields[id];
    if (field) { next[field] = typeof core.defaults[field] === 'boolean' ? text === 'true' : typeof core.defaults[field] === 'number' ? Number(text) : text; }
    else if (id === 'prayer.method') { next.method = text; }
    else if (id === 'prayer.asr') { next.hanafi = text === 'hanafi'; }
    else if (id === 'prayer.zone') { next.utcOffset = text === 'system' ? null : Number(text); }
    else if (id === 'appearance.background') { next.background = text === 'solid' ? 'plain' : text; }
    else if (id.indexOf('offsets.') === 0) { next.offsets[prayers.indexOf(id.slice(8))] = Number(text); }
    else if (id.indexOf('prayer.adhan-') === 0) { next.bells[prayers.indexOf(id.slice(13))] = text === 'true'; }
  });
  return {prefs: core.prefs(next), conflicts: [], startup: request['device.startup'] === undefined ? null : request['device.startup'] === 'true'};
}
module.exports = {snapshot: snapshot, patch: patch, validatePatch: validatePatch};
