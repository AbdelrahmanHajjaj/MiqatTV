const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');
const original = require('adhan');
const legacy = vm.createContext({});
vm.runInContext(`
  delete this.Map; delete this.Set; delete this.WeakMap; delete this.WeakSet; delete this.Symbol;
  delete this.Promise; delete Object.assign; delete Array.from; delete Math.trunc; delete Math.sign;
  delete Number.isNaN; delete this.Intl;
  const NativeRegExp = RegExp;
  RegExp = function (pattern, flags) {
    if (flags && /[^gim]/.test(flags)) throw new SyntaxError('Unsupported ES5 RegExp flags: ' + flags);
    return new NativeRegExp(pattern, flags);
  };
  RegExp.prototype = NativeRegExp.prototype;
`, legacy);
for (const name of ['compat.js', 'adhan.js', 'data.js', 'kotlin-kotlin-stdlib.js', 'Miqat-core.js', 'core.js']) {
  vm.runInContext(fs.readFileSync(path.join(__dirname, 'build/app', name), 'utf8'), legacy);
}
const A = legacy.Miqat, data = legacy.MiqatData;
const companionCatalog = JSON.parse(fs.readFileSync(path.join(__dirname,'build/service/companion-catalog.json')));
function companionSettings(catalog) {
  const companionModule = {exports:{}};
  vm.runInNewContext(fs.readFileSync(path.join(__dirname,'service/companion-settings.js'),'utf8'), {
    module:companionModule, require(name) {
      return name === './core' ? A : name === './Miqat-core' ? legacy['tv.miqat:core'] : catalog;
    }
  });
  return companionModule.exports;
}
require('./test-companion-settings.cjs')(companionSettings(companionCatalog),A);
const cityOnly = companionSettings(companionCatalog.map(c =>
  ['prayer.method','prayer.asr'].includes(c.id) ? {...c, available:false} : c));
const cityState = {prefs:A.prefs({city:'cairo', method:A.city('cairo').method, hanafi:true})};
const changedCity = cityOnly.patch(cityState, cityOnly.snapshot(cityState).values, {'prayer.location':'london'}).prefs;
assert.equal(changedCity.city, 'london');
assert.equal(changedCity.method, cityState.prefs.method);
assert.equal(changedCity.hanafi, cityState.prefs.hanafi);
const preset = legacy['tv.miqat:core'].tv.miqat.core.parseThemePreset('{"version":1,"lighting":35}', [], [], [], []);
assert.equal(preset.lighting, 35);
require('./test-companion-settings.cjs')(require('./build/service/companion-settings'),require('./build/service/core'));
assert.equal(A.prefs().clock,'12','new installations match the phone clock default');
const prefs = A.prefs({utcOffset: 120, clock:'24'});
const now = new Date('2026-11-10T10:00:00Z');
const day = A.day(now, prefs);
const expectedParams = original.CalculationMethod.Egyptian();
expectedParams.rounding = original.Rounding.None;
const expected = new original.PrayerTimes(new original.Coordinates(30.0444, 31.2357), new Date(2026, 10, 10), expectedParams);
assert.equal(day.times[0], Math.floor(+expected.fajr / 60000) * 60000);
assert.equal(A.clock(new Date('2026-11-10T10:30:00Z'), prefs), '12:30');
assert.equal(A.wall(new Date('2026-11-10T23:30:00Z'), prefs).getUTCDate(), 11);
assert.equal(A.next(day, day.times[0]).index, 1, 'the countdown stops at sunrise');
assert.equal(A.next(day, day.times[1]).index, 2);
assert.equal(A.next(day, day.times[5]).time, day.tomorrowFajr);
assert.equal(day.times[0], Math.floor(+expected.fajr / 60000) * 60000, 'after Isha, keep today’s Fajr in today’s row');
const floorCairo = A.day(new Date('2026-11-12T10:00:00Z'), prefs);
assert.deepEqual(Array.from(floorCairo.times, time => { const wall = A.wall(new Date(time), prefs); return wall.getUTCHours() * 60 + wall.getUTCMinutes(); }),
  [288,377,700,879,1020,1100], 'Cairo rounds seconds down; existing method corrections remain');
for (const city of data.cities) {
  const result = A.day(now, A.prefs({city: city.id, hanafi: city.hanafi, utcOffset: 120}));
  assert.ok(result.times.every(Number.isFinite), city.id);
}
for (const method of data.methods) assert.ok(A.day(now, A.prefs({method})).times.every(Number.isFinite), method);
assert.throws(() => A.prefs({utcOffset: 9999}), /Invalid/);
assert.throws(() => A.prefs({city: '<script>'}), /Invalid/);
assert.throws(() => A.prefs({hanafi: 'false'}), /Invalid/);
assert.equal(A.input('HDMI_2').url, 'ext://hdmi:2');
assert.equal(A.input('DTV').appId, 'com.webos.app.livetv');
assert.equal(A.input('com.webos.app.settings'), null);
assert.equal(A.prefs().automatic, false, 'an upgrade does not silently enable scheduled interruptions');
assert.throws(() => A.prefs({volume: -1}), /Invalid/);
assert.throws(() => A.prefs({offsets: [0, 0, 31, 0, 0, 0]}), /Invalid/);
assert.throws(() => A.prefs({bells: [true, true, true, true, true, true]}), /Invalid/);
assert.throws(() => A.prefs({voice: '../settings.json'}), /Invalid/);
assert.throws(() => A.prefs({station: 'https://untrusted.example'}), /Invalid/);
assert.equal(A.prefs({theme: 'aurora'}).homeBar, 'top', 'old preferences gain safe layout defaults');
assert.equal(A.prefs().quickLabels, false);
assert.equal(A.prefs({volume: 30}).uiScale, 100, 'old preferences keep the original UI size');
for (const uiScale of [80, 90, 100, 110, 120, 130, 140, 150]) {
  assert.equal(A.prefs({uiScale, volume: 30}).uiScale, uiScale);
  assert.equal(A.prefs({uiScale, volume: 30}).volume, 30, 'size changes preserve audio preferences');
}
for (const uiScale of [null, '90', 0, 85, 111, NaN, Infinity]) assert.throws(() => A.prefs({uiScale}), /Invalid/);
for (const mode of ['all', 'current', 'next', 'both', 'none']) assert.equal(A.prefs({prayerMode: mode}).prayerMode, mode);
for (const pattern of data.patterns) assert.equal(A.prefs({background: pattern}).background, pattern);
assert.equal(data.patterns.length, 8);
assert.equal(A.prefs().background, data.defaultBackground, 'fresh install uses the Miqat flagship');
assert.equal(A.prefs({background:'plain'}).background, 'plain', 'saved manual background remains unchanged');
for (const scene of data.scenes) assert.equal(A.prefs({background: scene}).background, scene);
assert.throws(() => A.prefs({background: '../moon_lake'}), /Invalid/);
assert.throws(() => A.prefs({quickLabels: 'yes'}), /Invalid/);
assert.throws(() => A.prefs({homeBar: 'left'}), /Invalid/);
assert.throws(() => A.prefs({background: '../outside'}), /Invalid/);
const changed = A.prefs(); changed.bells[0] = false;
assert.equal(A.prefs().bells[0], true, 'editing a preference cannot mutate defaults');
const shifted = A.day(now, A.prefs({utcOffset: 120, offsets: [4, 0, -3, 0, 0, 0]}));
assert.equal(shifted.times[0], day.times[0] + 4 * 60000);
assert.equal(shifted.times[2], day.times[2] - 3 * 60000);
assert.equal(shifted.tomorrowFajr, day.tomorrowFajr + 4 * 60000);
assert.equal(A.clock(new Date('2026-11-10T22:30:00Z'), A.prefs({utcOffset: 120, clock: '12', lang: 'en'})), '12:30 AM');
for (const date of ['2026-02-18T12:00:00Z', '2026-11-10T23:30:00Z', '2030-12-31T12:00:00Z']) {
  for (const offset of [-2, 0, 2]) {
    const p = A.prefs({utcOffset: 120, hijriOffset: offset}), h = A.hijri(new Date(date), p);
    const expectedDate = new Date(+A.wall(new Date(date), p) + offset * 86400000);
    const parts = Object.fromEntries(new Intl.DateTimeFormat('en-u-ca-islamic-umalqura-nu-latn', {timeZone: 'UTC', year: 'numeric', month: 'numeric', day: 'numeric'}).formatToParts(expectedDate).map(p => [p.type, p.value]));
    assert.equal(h.day, +parts.day); assert.equal(h.month, +parts.month - 1); assert.equal(h.year, +parts.year);
  }
}
assert.equal(A.hijri(new Date('2200-01-01'), prefs), null, 'out-of-table dates are explicit');
assert.ok(A.qibla(prefs) > 130 && A.qibla(prefs) < 140, 'Cairo bearing is southeast');
assert.equal(A.prefs({volume: 30}).facing, -1, 'legacy settings have no room bearing');
for (const facing of [0, 95, 359]) {
  const calibrated = A.prefs({facing});
  assert.equal(calibrated.facing, facing);
  assert.equal(A.qibla(calibrated), A.qibla(prefs), 'room calibration leaves the true-north bearing unchanged');
}
for (const facing of [-2, 360, 1.5, '90', null]) assert.throws(() => A.prefs({facing}), /Invalid/);
const enabled = A.prefs({automatic: true, utcOffset: 120});
let event = A.nextEvent(new Date(day.times[0] - 16 * 60000), enabled);
assert.equal(event.kind, 'before'); assert.equal(event.time, day.times[0] - 15 * 60000);
event = A.nextEvent(new Date(day.times[0] - 1), enabled);
assert.equal(event.kind, 'call'); assert.equal(event.time, day.times[0]);
assert.notEqual(A.nextEvent(new Date(day.times[0]), enabled).prayer, 1, 'sunrise never schedules an alert');
assert.notEqual(A.nextEvent(new Date(day.times[0] - 1), enabled, [event.id]).id, event.id, 'clock rollback cannot repeat a handled event');
assert.equal(A.nextEvent(now, A.prefs({automatic: true, bells: [false, false, false, false, false, false]})), null);
assert.equal(A.nextEvent(now, prefs), null);
const serviceCore = require('./build/service/core');
const checkReminders = require('./test-reminders.cjs');
checkReminders(A);
checkReminders(serviceCore);
const checkCalendar = require('./test-calendar.cjs');
checkCalendar(A, data);
checkCalendar(serviceCore, data);
assert.equal(serviceCore.day(now, serviceCore.prefs({utcOffset: 120})).times[0], day.times[0], 'Node service and TV UI use the same calculation');
for (const core of [A, serviceCore]) {
  require('./test-preferences.cjs')(core);
  for (const value of [NaN, Infinity, '1', null]) assert.throws(() => core.deliveryState(value, +now), /Invalid/);
  for (const [delta, state] of [[-1, 'early'], [0, 'due'], [90000, 'due'], [90001, 'expired']]) {
    assert.equal(core.deliveryState(+now, +now + delta), state);
  }
  for (const handled of ['bad', [null], Array(2)]) {
    assert.throws(() => core.nextEvent(now, enabled, handled), /Invalid handled events/);
  }
  assert.equal(core.maxPrayerOffset, 30);
  assert.equal(core.maxHijriOffset, 2);
  for (const value of [-3, 3, 0.5, Infinity, '1']) assert.throws(() => core.prefs({hijriOffset: value}), /Invalid/);
  for (const value of [-2, 0, 2]) assert.equal(core.prefs({hijriOffset: value}).hijriOffset, value);
  for (const value of [31, -31, 0.5, 4294967297, -4294967297, NaN, Infinity, null, true, '1', undefined]) {
    assert.throws(() => core.prefs({offsets: [0, 0, value, 0, 0, 0]}), /Invalid/, 'reject before integer conversion: ' + value);
  }
  for (const offsets of [[], Array(6), Array(7).fill(0), '000000']) {
    assert.throws(() => core.prefs({offsets}), /Invalid/, 'reject malformed offset arrays');
  }
  assert.deepEqual(Array.from(core.prefs({offsets: [-30, 30, 0, -1, 1, 0]}).offsets), [-30, 30, 0, -1, 1, 0]);
  const raw = {times: [10, 20, 30, 40, 50, 60], tomorrowFajr: 100};
  for (const [time, current, next, nextTime] of [[9, -1, 0, 10], [10, 0, 1, 20], [20, -1, 2, 30],
    [30, 2, 3, 40], [40, 3, 4, 50], [50, 4, 5, 60], [60, 5, 0, 100], [99, 5, 0, 100]]) {
    const selected = core.select(raw, time);
    assert.deepEqual([selected.current, selected.next, selected.nextTime], [current, next, nextTime]);
    assert.deepEqual({...core.next(raw, time)}, {index: next, time: nextTime});
  }
  assert.deepEqual(raw.times, [10, 20, 30, 40, 50, 60], 'selection preserves the raw today row');
}

const handlers = {}, calls = [], files = {}, completions = [];
let currentBoot = 'boot-a', currentInput = 'HDMI_2', failLaunch = false, failCreate = false, failWrite = false;
let deferActivities = false;
const activityReplies = [];
let clockNow = +now;
let advanceOnWrite = 0;
class TestDate extends Date { constructor(...args) { super(...(args.length ? args : [clockNow])); } static now() { return clockNow; } }
function Service() {}
Service.prototype.register = (name, fn) => { handlers[name] = fn; };
Service.prototype.activityManager = {complete(activity, options, callback) { completions.push(options); callback({returnValue: true}); }};
Service.prototype.call = (uri, params, callback) => {
  calls.push({uri, params});
  let payload = {returnValue: true};
  if (uri.endsWith('/getCurrentInput')) payload.mainInputSourceId = currentInput;
  if (uri.endsWith('/getAllInputStatus')) payload.devices = [{id: 'HDMI_1'}, {id: 'HDMI_2'}, {id: 'untrusted'}];
  if (uri.endsWith('/launch') && failLaunch) payload = {returnValue: false, errorText: 'Message status unknown.'};
  if (uri.endsWith('/create') && failCreate) payload = {returnValue: false, errorText: 'Unavailable'};
  if (deferActivities && /activitymanager\/(create|cancel)$/.test(uri)) { activityReplies.push(() => callback({payload})); return; }
  callback({payload});
};
const fakeFs = {
  mkdirSync() {}, lstatSync() { return {uid: 5901, isDirectory() { return true; }}; },
  readFileSync(p) {
    if (p === '/proc/sys/kernel/random/boot_id') return currentBoot;
    if (!(p in files)) throw Object.assign(new Error('missing'), {code: 'ENOENT'});
    return files[p];
  },
  writeFileSync(p, value) { if (failWrite) throw new Error('EACCES'); files[p] = value; clockNow += advanceOnWrite; advanceOnWrite = 0; },
  renameSync(from, to) { files[to] = files[from]; delete files[from]; }
};
let companionIo;
vm.runInNewContext(fs.readFileSync(path.join(__dirname, 'service/service.js'), 'utf8'), {
  require(name) { return name === 'fs' ? fakeFs : name === 'webos-service' ? Service : name === './companion-session' ? (service,io)=>{companionIo=io;return require('./build/service/companion-session')(service,io);} : name === './companion-settings' ? require('./build/service/companion-settings') : A; },
  process: {getuid() { return 5901; }}, setTimeout, clearTimeout, Date: TestDate
});
function invoke(name, payload = {}, activity = ['startupTick', 'firePrayer', 'fireTest'].includes(name) ? {} : undefined) {
  let result;
  handlers[name]({payload, activity, respond(value) { assert.equal(result, undefined, 'respond once'); result = value; }});
  assert.ok(result, name + ' responds'); return result;
}
function prefsRequest(changes) {
  const expected = A.prefs(invoke('status').state.prefs), next = A.prefs(expected);
  Object.assign(next, changes);
  return {expected, prefs: next};
}
assert.equal(invoke('inputs').current.id, 'HDMI_2');
assert.equal(invoke('inputs').inputs.length, 3, 'ignore untrusted source IDs');
assert.equal(invoke('selectInput', {id: 'HDMI_3'}).returnValue, true);
currentInput = null;
assert.equal(invoke('inputs').current.id, 'HDMI_3', 'saved input survives missing native input');
assert.equal(invoke('selectInput', {id: 'random-app'}).returnValue, false);
assert.equal(invoke('exitToInput', {id: 'HDMI_3'}).returnValue, true);
assert.equal(calls.at(-1).params.id, 'com.webos.app.hdmi3');
const before = files['/media/internal/tv.miqat.webos/settings.json'];
assert.equal(invoke('savePrefs', prefsRequest({city: 'invalid'})).returnValue, false);
assert.equal(files['/media/internal/tv.miqat.webos/settings.json'], before, 'invalid write preserves saved state');
failWrite = true;
assert.equal(invoke('savePrefs', prefsRequest({lang: 'en'})).returnValue, false);
assert.equal(files['/media/internal/tv.miqat.webos/settings.json'], before, 'failed write preserves saved state');
failWrite = false;
assert.equal(invoke('setStartup', {enabled: true}).returnValue, true);
assert.equal(calls.at(-1).params.activity.type.persist, true);
assert.equal(calls.at(-1).params.activity.schedule.end, undefined, 'production startup does not expire after a probe');
const launches = () => calls.filter(c => c.uri.endsWith('/launch')).length;
const beforeBoot = launches();
invoke('startupTick'); assert.equal(launches(), beforeBoot);
currentBoot = 'boot-b'; invoke('startupTick'); invoke('startupTick');
assert.equal(launches(), beforeBoot + 1, 'one launch per new boot');
failLaunch = true; currentBoot = 'boot-c'; invoke('startupTick'); invoke('startupTick');
assert.equal(launches(), beforeBoot + 2, 'ambiguous responses cannot repeatedly steal focus');
assert.equal(invoke('status').state.startup.launchResult.returnValue, false);
invoke('setStartup', {enabled: false}); currentBoot = 'boot-d'; invoke('startupTick');
assert.equal(launches(), beforeBoot + 2); assert.equal(completions.at(-1).restart, false);
assert.equal(calls.at(-1).params.activityName, 'tv.miqat.webos.startup');
failCreate = true;
assert.equal(invoke('setStartup', {enabled: true}).returnValue, false);
assert.equal(invoke('status').state.startup.enabled, false);
assert.equal(invoke('report', {view: 'home', instance: '123', input: 'HDMI_3'}).returnValue, true);
assert.equal(invoke('report', {view: 'bad', instance: '123', input: null}).returnValue, false);
failCreate = false; failLaunch = false;
assert.equal(invoke('savePrefs', prefsRequest({automatic: true, utcOffset: 120})).scheduleResult.returnValue, true);
let alarmState = invoke('status').state;
const earlyId = alarmState.alarm.id;
invoke('firePrayer', {id: earlyId, generation: alarmState.alarmGeneration});
assert.equal(invoke('status').state.alarm.id, earlyId, 'early callback keeps the future prayer scheduled');
assert.equal((invoke('status').state.handled || []).includes(earlyId), false, 'clock rollback does not consume a future alarm');
alarmState = invoke('status').state;
const alarmParams = {id: alarmState.alarm.id, generation: alarmState.alarmGeneration};
clockNow = alarmState.alarm.time + 2000;
let count = launches();
assert.equal(invoke('firePrayer', alarmParams).returnValue, true);
assert.equal(launches(), count + 1);
invoke('firePrayer', alarmParams); assert.equal(launches(), count + 1, 'duplicate callback cannot replay adhan');
const pending = invoke('status').state.pendingAlert;
assert.equal(pending.input, 'HDMI_3', 'capture last usable input');
assert.equal(pending.returnToPrevious, false, 'an alert over our visible Home stays inside the launcher');
assert.equal(invoke('takeAlert', {id: pending.id}).returnValue, true);
assert.equal(invoke('takeAlert', {id: pending.id}).returnValue, false, 'relaunch cannot display an alert twice');
alarmState = invoke('status').state; clockNow = alarmState.alarm.time + 91000; count = launches();
invoke('firePrayer', {id: alarmState.alarm.id, generation: alarmState.alarmGeneration});
assert.equal(launches(), count, 'missed standby alerts expire without sound');
assert.ok(invoke('status').state.alarm.time > clockNow, 'expired callback schedules the next future event');
alarmState = invoke('status').state;
invoke('savePrefs', prefsRequest({automatic: false})); clockNow = alarmState.alarm.time;
invoke('firePrayer', {id: alarmState.alarm.id, generation: alarmState.alarmGeneration}); assert.equal(launches(), count, 'off cancels delivery');
assert.equal(invoke('testAlert', {mode: 'adhan', prayer: 1}).returnValue, false);
invoke('report', {view: 'hidden', instance: '123', input: 'HDMI_3'});
assert.equal(invoke('testAlert', {mode: 'adhan', prayer: 0}).returnValue, true);
let test = invoke('status').state.test; clockNow = test.time + 1000;
invoke('fireTest', {id: test.id}); invoke('fireTest', {id: test.id});
assert.equal(launches(), count + 1, 'background test is one-shot');
assert.equal(invoke('status').state.pendingAlert.returnToPrevious, true, 'capture external return before launch changes visibility');
invoke('testAlert', {mode: 'banner', prayer: 2}); test = invoke('status').state.test;
invoke('cancelTest'); clockNow = test.time + 1000; invoke('fireTest', {id: test.id});
assert.equal(launches(), count + 1, 'cancelled test stays cancelled');
assert.equal(invoke('launchApp', {id: 'com.palm.app.firstuse'}).returnValue, false);
assert.equal(invoke('launchApp', {id: 'com.webos.app.adapp'}).returnValue, false, 'hidden LG utilities stay outside the catalog');
assert.equal(invoke('launchApp', {id: '../netflix'}).returnValue, false);
assert.equal(invoke('launchApp', {id: null}).returnValue, false);
for (const app of data.apps) {
  assert.equal(invoke('launchApp', {id: app.id}).returnValue, true);
  assert.equal(calls.at(-1).params.id, app.id, 'shortcut passes only its allowlisted app ID');
}
failLaunch = true;
assert.equal(invoke('launchApp', {id: 'com.webos.app.browser'}).returnValue, false, 'unavailable apps report launch failure');
failLaunch = false;
assert.equal(invoke('media', {kind: 'adhan', event: 'playing', time: 1}).returnValue, true);
assert.equal(invoke('media', {kind: 'adhan', event: 'playing', time: Infinity}).returnValue, false);
// Real Luna replies are asynchronous; overlapping changes must finish in order.
invoke('savePrefs', prefsRequest({automatic: true}));
deferActivities = true;
function begin(name, payload = {}) {
  const replies = [];
  handlers[name]({payload, respond(reply) { replies.push(reply); assert.equal(replies.length, 1, 'one asynchronous response'); }});
  return replies;
}
const refreshA = begin('syncAlerts'), refreshB = begin('syncAlerts');
const disabled = begin('savePrefs', prefsRequest({automatic: false}));
assert.equal(activityReplies.length, 1, 'only one Activity Manager request may be in flight');
for (let i = 0; i < 3; i++) {
  assert.equal(activityReplies.length, 1);
  activityReplies.shift()();
}
assert.equal(activityReplies.length, 0, 'overlapping requests settle without rescheduling each other');
for (const reply of [refreshA, refreshB, disabled]) { assert.equal(reply.length, 1); assert.equal(reply[0].returnValue, true); }
assert.equal(invoke('status').state.alarm, null, 'a queued disable wins over in-flight creates');
assert.equal(calls.at(-1).uri, 'luna://com.palm.activitymanager/cancel');
const queuedEnable = begin('savePrefs', prefsRequest({automatic: true}));
const recovery = begin('syncAlerts');
failWrite = true; activityReplies.shift()(); failWrite = false;
assert.equal(queuedEnable[0].scheduleResult.returnValue, false, 'asynchronous disk errors are reported');
assert.equal(recovery[0].returnValue, false, 'a failed queued read/write does not leave a pending request');
const afterFailure = begin('syncAlerts'); activityReplies.shift()();
assert.equal(afterFailure[0].returnValue, true, 'queue remains usable after failures');
assert.equal(activityReplies.length, 0);
deferActivities = false;
for (const lateness of [-1, 0, 90000, 90001]) {
  invoke('savePrefs', prefsRequest({automatic: true, utcOffset: 120}));
  const state = invoke('status').state, alarm = state.alarm;
  const params = {id: alarm.id, generation: state.alarmGeneration};
  const before = launches();
  clockNow = alarm.time + lateness;
  invoke('firePrayer', params);
  const delivered = lateness >= 0 && lateness <= 90000;
  assert.equal(launches(), before + Number(delivered), 'production delivery boundary: ' + lateness);
  assert.equal((invoke('status').state.handled || []).includes(alarm.id), lateness >= 0,
    'early remains pending; due/expired events are claimed before delivery');
  invoke('firePrayer', params);
  assert.equal(launches(), before + Number(delivered), 'stale generation/duplicate does not replay');
  if (delivered) {
    const pending = invoke('status').state.pendingAlert;
    clockNow = pending.createdAt - 1;
    assert.equal(invoke('takeAlert', {id: pending.id}).returnValue, false, 'clock rollback cannot display a future alert');
    clockNow = pending.createdAt + 90000;
    assert.equal(invoke('takeAlert', {id: pending.id}).returnValue, true, 'pending alert allows exactly 90 seconds');
    assert.equal(invoke('takeAlert', {id: pending.id}).returnValue, false, 'display claim survives a repeated request');
  }
}
invoke('testAlert', {mode: 'banner', prayer: 0});
test = invoke('status').state.test;
clockNow = test.time + 90000; count = launches();
invoke('fireTest', {id: test.id});
assert.equal(launches(), count + 1, 'manual test allows exactly 90 seconds');
const latePending = invoke('status').state.pendingAlert;
clockNow = latePending.createdAt + 90001;
assert.equal(invoke('takeAlert', {id: latePending.id}).returnValue, false, 'pending display expires after 90 seconds');
invoke('testAlert', {mode: 'banner', prayer: 0});
test = invoke('status').state.test; clockNow = test.time + 90001; count = launches();
invoke('fireTest', {id: test.id});
assert.equal(launches(), count, 'expired manual test stays silent');
invoke('savePrefs', prefsRequest({automatic: true, utcOffset: 120}));
const slowState = invoke('status').state;
clockNow = slowState.alarm.time + 89999; count = launches(); advanceOnWrite = 2;
invoke('firePrayer', {id: slowState.alarm.id, generation: slowState.alarmGeneration});
assert.equal(launches(), count, 'delivery must expire if the persisted claim crosses its deadline');
const localClock = prefsRequest({clock: '12'});
assert.equal(invoke('savePrefs', prefsRequest({volume: 25})).returnValue, true);
const outer = invoke('status').state;
assert.equal(invoke('savePrefs', localClock).returnValue, true);
const afterMerge = invoke('status').state;
assert.equal(afterMerge.prefs.volume, 25, 'stale full-object save preserves a later unrelated edit');
assert.equal(afterMerge.prefs.clock, '12');
for (const key of ['input', 'startup', 'audioVolume', 'handled', 'test', 'app']) {
  assert.deepEqual(afterMerge[key], outer[key], 'preference merging preserves outer state: ' + key);
}
const conflictingVolume = prefsRequest({volume: 35});
assert.equal(invoke('savePrefs', prefsRequest({volume: 30})).returnValue, true);
const beforeConflict = files['/media/internal/tv.miqat.webos/settings.json'], callsBeforeConflict = calls.length;
const conflict = invoke('savePrefs', conflictingVolume);
assert.equal(conflict.returnValue, false); assert.deepEqual(Array.from(conflict.conflicts), ['volume']);
assert.equal(conflict.prefs.volume, 30);
assert.equal(files['/media/internal/tv.miqat.webos/settings.json'], beforeConflict, 'conflict does not persist or reschedule');
assert.equal(calls.length, callsBeforeConflict);
assert.equal(invoke('savePrefs', {prefs: A.prefs()}).returnValue, false, 'missing baseline cannot replace settings');
assert.equal(files['/media/internal/tv.miqat.webos/settings.json'], beforeConflict);
const lanBefore=companionIo.snapshot();let lanResult;
companionIo.apply(lanBefore.values,{'display.clock':lanBefore.values['display.clock']==='12'?'24':'12'},(error,result)=>{assert.ifError(error);lanResult=result;});
assert.equal(lanResult.status,'saved');assert.notEqual(lanResult.values['display.clock'],lanBefore.values['display.clock']);assert.equal(lanResult.values['reminders.volume'],'30');
const lanFile=files['/media/internal/tv.miqat.webos/settings.json'];
companionIo.apply(lanBefore.values,{'display.clock':'12'},(error,result)=>{assert.ifError(error);lanResult=result;});assert.equal(lanResult.status,'conflict');assert.equal(files['/media/internal/tv.miqat.webos/settings.json'],lanFile);
failWrite=true;companionIo.apply(companionIo.snapshot().values,{'reminders.volume':'35'},(error,result)=>{assert.ifError(error);lanResult=result;});failWrite=false;
assert.equal(lanResult.status,'uncertain');assert.equal(lanResult.values['reminders.volume'],'30');
const startupPrefs=JSON.stringify(invoke('status').state.prefs);
companionIo.apply(companionIo.snapshot().values,{'device.startup':'false'},(error,result)=>{assert.ifError(error);lanResult=result;});assert.equal(lanResult.status,'saved');assert.equal(lanResult.values['device.startup'],'false');
assert.equal(JSON.stringify(invoke('status').state.prefs),startupPrefs,'startup uses existing OS workflow and preserves all preferences');
assert.equal(invoke('savePrefs', prefsRequest({lang:'system',clock:'system'})).returnValue, true);
const systemReport = {view:'home', instance:'123-2', input:null, systemFormats:{language:'en',clock:'24'}};
assert.equal(invoke('report', systemReport).returnValue, true);
assert.equal(companionIo.info().systemLanguage, 'en');
assert.equal(companionIo.snapshot().values['display.language'], 'system');
assert.equal(companionIo.snapshot().values['display.clock'], 'system');
assert.equal(companionIo.snapshot().systemClock, '24');
assert.equal(invoke('status').state.prefs.lang, 'system');
assert.equal(invoke('status').state.prefs.clock, 'system');
assert.equal(invoke('status').state.ui.systemFormats, undefined, 'reported OS formats are session metadata');
assert.equal(invoke('report', {...systemReport, systemFormats:{language:'unknown',clock:'24'}}).returnValue, false);
assert.equal(companionIo.snapshot().systemLanguage, 'en');
for (const view of ['about', 'about-text']) {
  assert.equal(invoke('report', {...systemReport, view:'hidden', systemFormats:{language:'en',clock:'12'}}).returnValue, true);
  assert.equal(companionIo.snapshot().systemClock, '12');
  assert.equal(invoke('report', {...systemReport, view}).returnValue, true, view + ' reports its foreground status');
  assert.equal(invoke('status').state.ui.view, view);
  assert.equal(companionIo.snapshot().systemClock, '24');
  assert.equal(invoke('testAlert', {mode:'banner', prayer:0}).returnValue, true);
  const scheduled = invoke('status').state.test;
  clockNow = scheduled.time;
  assert.equal(invoke('fireTest', {id:scheduled.id}).returnValue, true);
  const delivery = invoke('takeAlert', {id:scheduled.id});
  assert.equal(delivery.returnValue, true);
  assert.equal(delivery.alert.returnToPrevious, false, 'dismissal restores ' + view + ' inside Miqat');
}
console.log('PASS: legacy calculations, preferences, atomic state, startup, exact prayer scheduling, asynchronous overlap/failure recovery, expired/duplicate/cancelled alerts and media diagnostics.');

assert.equal(A.prefs().mihrabOpacity,85);
for (const value of [50,55,85,90,100]) assert.equal(A.prefs({mihrabOpacity:value}).mihrabOpacity,value);
for (const value of [49,101,82,NaN,'85',null]) assert.throws(()=>A.prefs({mihrabOpacity:value}),/Invalid/);
