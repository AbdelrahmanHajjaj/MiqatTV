(function (root, factory) {
  if (typeof module === 'object' && module.exports) { require('./compat'); module.exports = factory(require('./data.json'), require('./adhan'), require('./Miqat-core')); }
  else { root.Miqat = factory(root.MiqatData, root.adhan, root['tv.miqat:core']); }
}(this, function (data, adhan, portable) {
  'use strict';
  var rules = portable.tv.miqat.core.PrayerRules;
  var reminders = portable.tv.miqat.core.ReminderRules;
  var displayText = portable.tv.miqat.core.DisplayText;
  var uiContract = portable.tv.miqat.core.UiContract;
  var appearanceKeys = ['mode', 'preset', 'theme', 'customPalette', 'background', 'mihrabOpacity', 'lighting', 'appearanceCycle', 'skyMotion', 'counterclockwise', 'prayerGlow', 'focusLighting', 'reduceMotion',
    'homeLayout', 'archSide', 'homeBar', 'prayerMode', 'favouriteRows'];
  var favouriteRules = portable.tv.miqat.core.FavouriteRules;
  var appIds = data.apps.map(function (item) { return item.id; });
  var inputIds = ['DTV', 'ATV', 'HDMI_1', 'HDMI_2', 'HDMI_3', 'HDMI_4', 'AV_1', 'AV_2', 'COMP_1'];
  var defaults = {lang: 'ar', city: 'cairo', method: null, hanafi: false, utcOffset: null,
    automatic: false, adhan: true, remind: 15, largeCard: false, remindVoice: false, announce: true, callClose: 0,
    voice: 'almalki', fajrVoice: 'chebae_fajr', volume: 60, bells: [true, false, true, true, true, true],
    offsets: [0, 0, 0, 0, 0, 0], hijriOffset: 0, facing: -1, digits: 'auto', clock: '12', uiScale: portable.tv.miqat.core.UiScale.DEFAULT_PERCENT,
    dockPosition: 'top', dockAutoHide: 20, mode: 'dark', preset: null, theme: 'mihrab', customPalette: null, mihrabOpacity: portable.tv.miqat.core.UiContract.MIHRAB_OPACITY_DEFAULT, background: data.defaultBackground,
    lighting: -1, appearanceCycle: 0, skyMotion: true, counterclockwise: false, prayerGlow: true, focusLighting: false, reduceMotion: false,
    homeLayout: 'mihrab', archSide: 'auto', homeBar: 'top', prayerMode: 'all', favouriteRows: 'two_rows', favourites: appIds.slice(0, 6), quickLabels: false,
    station: 'cairo', radioResume: true, bootToInput: false, bootInput: 'DTV'};
  var methods = {EGYPTIAN: 'Egyptian', UMM_AL_QURA: 'UmmAlQura', MUSLIM_WORLD_LEAGUE: 'MuslimWorldLeague',
    KARACHI: 'Karachi', DUBAI: 'Dubai', KUWAIT: 'Kuwait', QATAR: 'Qatar', NORTH_AMERICA: 'NorthAmerica',
    MOON_SIGHTING_COMMITTEE: 'MoonsightingCommittee', SINGAPORE: 'Singapore', TURKEY: 'Turkey'};
  function city(id) {
    for (var i = 0; i < data.cities.length; i++) { if (data.cities[i].id === id) { return data.cities[i]; } }
    return null;
  }
  function validPalette(colors) {
    return !!colors && typeof colors === 'object' && !Array.isArray(colors) &&
      Object.keys(colors).length === data.paletteRoles.length && data.paletteRoles.every(function (role) {
        return Object.prototype.hasOwnProperty.call(colors, role) && typeof colors[role] === 'string';
      }) && portable.tv.miqat.core.ThemePalette.readablePalette(data.paletteRoles, data.paletteRoles.map(function (role) { return colors[role]; }));
  }
  function prefs(value) {
    value = value || {};
    var result = {};
    Object.keys(defaults).forEach(function (k) {
      var v = value[k] === undefined ? defaults[k] : value[k]; result[k] = Array.isArray(v) ? v.slice() : v;
    });
    if (portable.tv.miqat.core.UiContract.choices('display.language').indexOf(result.lang) < 0 || !city(result.city) ||
        (result.method !== null && data.methods.indexOf(result.method) < 0) || typeof result.hanafi !== 'boolean' ||
        (result.utcOffset !== null && (typeof result.utcOffset !== 'number' || !isFinite(result.utcOffset) ||
          result.utcOffset % 15 !== 0 || result.utcOffset < -720 || result.utcOffset > 840))) {
      throw new Error('Invalid preferences');
    }
    function invalid(test) { if (test) { throw new Error('Invalid preferences'); } }
    function integer(n, min, max) { return typeof n === 'number' && isFinite(n) && n % 1 === 0 && n >= min && n <= max; }
    ['automatic', 'adhan', 'largeCard', 'remindVoice', 'announce', 'radioResume', 'quickLabels', 'bootToInput'].forEach(function (k) { invalid(typeof result[k] !== 'boolean'); });
    invalid(typeof result.focusLighting !== 'boolean' || typeof result.skyMotion !== 'boolean' || typeof result.counterclockwise !== 'boolean' || typeof result.prayerGlow !== 'boolean' || typeof result.reduceMotion !== 'boolean');
    invalid(['dark', 'light'].indexOf(result.mode) < 0);
    invalid(typeof result.bootInput !== 'string' || !input(result.bootInput));
    invalid([0, 5, 10, 15, 20, 30].indexOf(result.remind) < 0 || [0, 1, 5, 10].indexOf(result.callClose) < 0);
    invalid(!integer(result.volume, 0, 100) || !integer(result.hijriOffset, -rules.MAX_HIJRI_OFFSET_DAYS, rules.MAX_HIJRI_OFFSET_DAYS));
    invalid(result.facing !== -1 && !integer(result.facing, uiContract.minimum('prayer.facing'), uiContract.maximum('prayer.facing')));
    invalid(typeof result.mihrabOpacity !== 'number' || portable.tv.miqat.core.UiContract.mihrabOpacity(result.mihrabOpacity) !== result.mihrabOpacity);
    invalid(result.lighting !== -1 && !integer(result.lighting, uiContract.minimum('appearance.lighting'), uiContract.maximum('appearance.lighting')));
    invalid(portable.tv.miqat.core.AppearanceRotation.minutes(result.appearanceCycle) !== result.appearanceCycle);
    invalid(typeof result.uiScale !== 'number' || portable.tv.miqat.core.UiScale.percent(result.uiScale) !== result.uiScale);
    invalid(!Array.isArray(result.bells) || result.bells.length !== 6 || result.bells.some(function (v) { return typeof v !== 'boolean'; }) || result.bells[1]);
    invalid(!Array.isArray(result.offsets) || result.offsets.length !== 6);
    for (var i = 0; i < 6; i++) { invalid(!integer(result.offsets[i], -2147483648, 2147483647)); }
    try { rules.validateOffsets(new Int32Array(result.offsets)); }
    catch (error) { throw new Error('Invalid preferences'); }
    if (result.voice === 'alafasy') { result.voice = defaults.voice; }
    if (result.fajrVoice === 'alafasy') { result.fajrVoice = defaults.fajrVoice; }
    invalid(!voice(result.voice) || !voice(result.fajrVoice) || !station(result.station));
    invalid(['auto', 'western', 'eastern'].indexOf(result.digits) < 0 || portable.tv.miqat.core.UiContract.choices('display.clock').indexOf(result.clock) < 0);
    invalid(['top', 'bottom'].indexOf(result.dockPosition) < 0 || [0, 10, 20, 30].indexOf(result.dockAutoHide) < 0);
    if (result.customPalette !== null) {
      invalid(!validPalette(result.customPalette));
      result.customPalette = data.paletteRoles.reduce(function (copy, role) { copy[role] = value.customPalette[role].toUpperCase(); return copy; }, {});
    }
    invalid((result.theme === 'custom' ? !result.customPalette : data.themes.indexOf(result.theme) < 0) ||
      data.backgrounds.indexOf(result.background) < 0);
    invalid(result.preset !== null && data.themes.indexOf(result.preset) < 0);
    invalid(['mihrab', 'compact', 'hidden'].indexOf(result.homeLayout) < 0 || ['auto', 'left', 'right'].indexOf(result.archSide) < 0 ||
      ['top', 'bottom'].indexOf(result.homeBar) < 0 || ['all', 'current', 'next', 'both', 'none'].indexOf(result.prayerMode) < 0);
    invalid(portable.tv.miqat.core.UiContract.choices('appearance.favourites').indexOf(result.favouriteRows) < 0 ||
      !Array.isArray(result.favourites) || !favouriteRules.valid(result.favourites, appIds));
    return result;
  }
  function mergePrefs(current, expected, proposed) {
    var keys = Object.keys(defaults);
    [expected, proposed].forEach(function (value) {
      if (!value || typeof value !== 'object' || Array.isArray(value) ||
          keys.some(function (key) { return !Object.prototype.hasOwnProperty.call(value, key); }) ||
          Object.keys(value).some(function (key) { return keys.indexOf(key) < 0; })) { throw new Error('Missing preference baseline'); }
    });
    current = prefs(current); expected = prefs(expected); proposed = prefs(proposed);
    var ids = [], groups = [], actual = [], baseline = [], changes = [], edits = [];
    keys.forEach(function (key) {
      var indices = Array.isArray(current[key]) && key !== 'favourites' ? current[key].map(function (_, i) { return i; }) : [null];
      indices.forEach(function (index) {
        var id = key + (index === null ? '' : '.' + index);
        var a = index === null ? current[key] : current[key][index];
        var b = index === null ? expected[key] : expected[key][index];
        var next = index === null ? proposed[key] : proposed[key][index];
        ids.push(id); actual.push(JSON.stringify(a)); baseline.push(JSON.stringify(b));
        groups.push(appearanceKeys.indexOf(key) >= 0 ? 'appearance' : ['city', 'method', 'hanafi'].indexOf(key) >= 0 ? 'location' : '');
        if (JSON.stringify(next) !== JSON.stringify(b)) { changes.push(id); edits.push({key: key, index: index, value: next}); }
      });
    });
    var conflicts = portable.tv.miqat.core.SettingChanges.conflicts(ids, groups, actual, baseline, changes);
    if (!conflicts.length) {
      edits.forEach(function (edit) {
        if (edit.index === null) { current[edit.key] = edit.value; } else { current[edit.key][edit.index] = edit.value; }
      });
    }
    return {prefs: prefs(current), conflicts: conflicts};
  }
  function voice(id) { for (var i = 0; i < data.voices.length; i++) { if (data.voices[i].id === id) { return data.voices[i]; } } return null; }
  function station(id) { for (var i = 0; i < data.stations.length; i++) { if (data.stations[i].id === id) { return data.stations[i]; } } return null; }
  // shortcut: snapshot of the LF6300's visible apps; refresh after installing/removing apps until LG permits enumeration.
  function app(id) { for (var i = 0; i < data.apps.length; i++) { if (data.apps[i].id === id) { return data.apps[i]; } } return null; }
  function input(id) {
    if (inputIds.indexOf(id) < 0) { return null; }
    if (id === 'DTV' || id === 'ATV') { return {id: id, label: 'Live TV', url: 'tv://', type: 'service/webos-broadcast', appId: 'com.webos.app.livetv'}; }
    var parts = id.split('_'), type = parts[0], port = parts[1];
    if (type === 'HDMI') { return {id: id, label: 'HDMI ' + port, url: 'ext://hdmi:' + port, type: 'service/webos-external', appId: 'com.webos.app.hdmi' + port}; }
    return {id: id, label: type + ' ' + port, url: 'ext://' + type.toLowerCase() + ':' + port,
      type: 'service/webos-external', appId: 'com.webos.app.externalinput.' + (type === 'AV' ? 'av' + port : 'component')};
  }
  function wall(time, p) { return new Date(+time + (p.utcOffset === null ? -new Date(+time).getTimezoneOffset() : p.utcOffset) * 60000); }
  function lighting(p, theme) { return portable.tv.miqat.core.AppearanceLighting.resolve(p.lighting, data.presetLighting[theme || p.theme]); }
  function pad(n) { return (n < 10 ? '0' : '') + n; }
  function clock(time, p, system) {
    var d = wall(time, p), h = d.getUTCHours();
    var hour12 = displayText.clock(p.clock, system ? system.clock : '', '') === '12';
    var language = displayText.language(p.lang, system ? system.language : '');
    return (hour12 ? (h % 12 || 12) : pad(h)) + ':' + pad(d.getUTCMinutes()) +
      (hour12 ? ' ' + (language === 'ar' ? (h < 12 ? 'ص' : 'م') : (h < 12 ? 'AM' : 'PM')) : '');
  }
  function day(now, p) {
    var c = city(p.city), name = p.method || c.method;
    var params = methods[name] ? adhan.CalculationMethod[methods[name]]() : adhan.CalculationMethod.Other();
    var extra = data.presets[name];
    if (extra) {
      params.fajrAngle = extra.fajr; params.ishaAngle = extra.isha; params.ishaInterval = extra.interval;
      if (extra.methodAdjustments) {
        var a = extra.methodAdjustments;
        params.methodAdjustments = {fajr: a[0], sunrise: a[1], dhuhr: a[2], asr: a[3], maghrib: a[4], isha: a[5]};
      }
    }
    params.madhab = p.hanafi ? adhan.Madhab.Hanafi : adhan.Madhab.Shafi;
    params.rounding = adhan.Rounding.None;
    params.adjustments = {fajr: p.offsets[0], sunrise: p.offsets[1], dhuhr: p.offsets[2], asr: p.offsets[3], maghrib: p.offsets[4], isha: p.offsets[5]};
    var date = wall(now, p), coords = new adhan.Coordinates(c.lat, c.lng);
    function calculate(delta) {
      return new adhan.PrayerTimes(coords, new Date(date.getUTCFullYear(), date.getUTCMonth(), date.getUTCDate() + delta), params);
    }
    var today = calculate(0), tomorrow = calculate(1);
    var times = ['fajr', 'sunrise', 'dhuhr', 'asr', 'maghrib', 'isha'].map(function (name) { return +today[name]; });
    if (times.some(function (time) { return !isFinite(time); }) || !isFinite(+tomorrow.fajr)) { throw new Error('Prayer times unavailable for this location and date'); }
    return {previousIsha: rules.floorToMinute(+calculate(-1).isha), times: times.map(function (time) { return rules.floorToMinute(time); }), tomorrowFajr: rules.floorToMinute(+tomorrow.fajr)};
  }
  function select(day, now) { return rules.upcoming(new Float64Array(day.times), day.tomorrowFajr, +now); }
  function next(day, now) {
    var selected = select(day, now);
    return {index: selected.next, time: selected.nextTime};
  }
  function progress(day, target, now) {
    var start = target.index === 0 && +now < day.times[0] ? day.previousIsha : day.times[rules.previousPrayer(target.index)];
    return rules.intervalProgress(start, target.time, +now);
  }
  function duration(ms) {
    var s = Math.max(0, Math.ceil(ms / 1000));
    return Math.floor(s / 3600) + ':' + pad(Math.floor(s / 60) % 60) + ':' + pad(s % 60);
  }
  function hijri(now, p) {
    var d = wall(now, p), n = Math.floor(Date.UTC(d.getUTCFullYear(), d.getUTCMonth(), d.getUTCDate()) / 86400000) + p.hijriOffset;
    var months = data.hijri, low = 0, high = months.length - 1;
    if (n < months[0][0] || n >= months[high][0]) { return null; }
    while (low + 1 < high) { var mid = Math.floor((low + high) / 2); if (months[mid][0] <= n) { low = mid; } else { high = mid; } }
    return {day: n - months[low][0] + 1, month: months[low][2] - 1, year: months[low][1]};
  }
  function qibla(p) { var c = city(p.city); return portable.tv.miqat.core.QiblaRules.bearing(c.lat, c.lng); }
  function nextEvent(now, p, handled) {
    if (!p.automatic) { return null; }
    handled = handled || [];
    if (!Array.isArray(handled)) { throw new Error('Invalid handled events'); }
    for (var h = 0; h < handled.length; h++) { if (typeof handled[h] !== 'string') { throw new Error('Invalid handled events'); } }
    var days = [], mask = 0;
    for (var i = 0; i < 6; i++) { if (p.bells[i]) { mask |= 1 << i; } }
    for (var delta = 0; delta < 3; delta++) {
      days.push(new Float64Array(day(new Date(+now + delta * 86400000), p).times));
    }
    var event = reminders.nextScheduledEvent(days, +now, p.remind, mask, p.adhan || p.announce, handled);
    return event ? {id: event.id, kind: event.kind, prayer: event.prayer, time: event.time, prayerTime: event.prayerTime} : null;
  }
  function deliveryState(time, now) {
    if (typeof time !== 'number' || typeof now !== 'number') { throw new Error('Invalid delivery window'); }
    return reminders.deliveryState(time, now, 90000);
  }
  return {defaults: defaults, maxPrayerOffset: rules.MAX_OFFSET_MINUTES, maxHijriOffset: rules.MAX_HIJRI_OFFSET_DAYS,
    validPalette: validPalette, prefs: prefs, mergePrefs: mergePrefs, appearanceKeys: appearanceKeys, city: city, input: input, inputIds: inputIds.slice(), wall: wall, clock: clock, day: day, next: next, progress: progress, select: select,
    duration: duration, voice: voice, station: station, app: app, hijri: hijri, qibla: qibla, lighting: lighting, nextEvent: nextEvent, deliveryState: deliveryState};
}));
