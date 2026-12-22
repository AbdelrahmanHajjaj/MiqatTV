const assert = require('node:assert/strict');

module.exports = function checkPreferences(core) {
  const retired = core.prefs({voice: 'alafasy', fajrVoice: 'alafasy', volume: 25});
  assert.equal(retired.voice, 'almalki');
  assert.equal(retired.fajrVoice, 'chebae_fajr');
  assert.equal(retired.volume, 25, 'retired voice migration preserves other settings');
  const automaticDisplay = core.prefs({lang:'system',clock:'system',utcOffset:0});
  const afternoon = new Date('2026-11-10T16:30:00Z');
  assert.equal(core.clock(afternoon, automaticDisplay), '4:30 م');
  assert.equal(core.clock(afternoon, automaticDisplay, {language:'en',clock:'24'}), '16:30');
  assert.equal(core.clock(afternoon, core.prefs({lang:'en',clock:'12',utcOffset:0}), {language:'ar',clock:'24'}), '4:30 PM');
  const unrelated = core.prefs(automaticDisplay); unrelated.volume = 30;
  assert.equal(core.mergePrefs(automaticDisplay, automaticDisplay, unrelated).prefs.lang, 'system');
  assert.equal(core.mergePrefs(automaticDisplay, automaticDisplay, unrelated).prefs.clock, 'system');
  assert.equal(retired.lighting, -1);
  assert.equal(core.lighting(retired), 35);
  assert.equal(retired.appearanceCycle, 0);
  assert.equal(retired.focusLighting, false);
  assert.equal(retired.reduceMotion, false);
  assert.equal(retired.mode, 'dark', 'saved data from before light mode stays dark');
  assert.equal(core.prefs({mode: 'light'}).mode, 'light');
  assert.equal(core.lighting(core.prefs({lighting:0, theme:'aurora'})), 0);
  for (const bad of [{mode:'auto'}, {mode:null}, {lighting:-2}, {lighting:101}, {lighting:'0'}, {appearanceCycle:1},
    {appearanceCycle:'15'}, {focusLighting:1}, {reduceMotion:null}]) {
    assert.throws(() => core.prefs(bad), /Invalid/);
  }
  for (const background of ['theme', 'lattice', 'panorama', 'daylight', 'mountains', 'dunes', 'halo', 'night_sky', 'plain', 'arches', 'miqat_signature']) {
    assert.equal(core.prefs({background}).background, background);
  }
  assert.throws(() => core.prefs({background: 'outside'}), /Invalid preferences/);
  const baseline = core.prefs({clock:'24'}), current = core.prefs(baseline), edit = core.prefs(baseline);
  current.volume = 25; edit.clock = '12';
  const merged = core.mergePrefs(current, baseline, edit);
  assert.equal(merged.prefs.volume, 25, 'a full local draft preserves an unrelated later phone edit');
  assert.equal(merged.prefs.clock, '12');
  assert.equal(merged.conflicts.length, 0);
  assert.equal(current.clock, '24', 'merge does not mutate caller state');
  edit.volume = 30;
  assert.deepEqual(Array.from(core.mergePrefs(current, baseline, edit).conflicts), ['volume']);
  assert.equal(core.mergePrefs(current, baseline, edit).prefs.clock, '24', 'a conflict rejects the entire patch');
  const appearance = core.prefs(baseline), otherAppearance = core.prefs(baseline);
  appearance.theme = 'aurora'; otherAppearance.homeLayout = 'compact';
  assert.deepEqual(Array.from(core.mergePrefs(otherAppearance, baseline, appearance).conflicts), ['homeLayout']);
  otherAppearance.homeLayout = baseline.homeLayout; otherAppearance.mihrabOpacity = 70;
  assert.deepEqual(Array.from(core.mergePrefs(otherAppearance, baseline, appearance).conflicts), ['mihrabOpacity'], 'opacity shares the appearance conflict group');
  otherAppearance.mihrabOpacity = baseline.mihrabOpacity; otherAppearance.mode = 'light';
  assert.deepEqual(Array.from(core.mergePrefs(otherAppearance, baseline, appearance).conflicts), ['mode'], 'light or dark shares the appearance conflict group');
  const offsets = core.prefs(baseline), otherOffsets = core.prefs(baseline);
  offsets.offsets[0] = 4; otherOffsets.offsets[2] = -3; offsets.bells[0] = false; otherOffsets.bells[2] = false;
  const perPrayer = core.mergePrefs(otherOffsets, baseline, offsets);
  assert.equal(perPrayer.conflicts.length, 0);
  assert.deepEqual(Array.from(perPrayer.prefs.offsets), [4, 0, -3, 0, 0, 0]);
  assert.deepEqual(Array.from(perPrayer.prefs.bells), [false, false, false, true, true, true]);
  const city = core.prefs(baseline), method = core.prefs(baseline);
  city.city = 'london'; method.method = 'KARACHI';
  assert.deepEqual(Array.from(core.mergePrefs(method, baseline, city).conflicts), ['method'], 'city dependencies share a conflict group');
  assert.equal(baseline.favouriteRows, 'two_rows');
  assert.equal(baseline.favourites.length, 6, 'existing shortcuts remain the default for legacy preferences');
  const added = core.prefs(baseline), reordered = core.prefs(baseline), classic = core.prefs(baseline);
  added.favourites.push('com.webos.app.discovery');
  reordered.favourites.reverse();
  classic.favouriteRows = 'classic';
  const differentEdits = core.mergePrefs(classic, baseline, added);
  assert.equal(differentEdits.prefs.favouriteRows, 'classic');
  assert.deepEqual(Array.from(differentEdits.prefs.favourites), Array.from(added.favourites));
  assert.deepEqual(Array.from(core.mergePrefs(reordered, baseline, added).conflicts), ['favourites']);
  for (const favourites of [null, [], [...baseline.favourites, baseline.favourites[0]], [...baseline.favourites, 'unknown']]) {
    assert.throws(() => core.prefs({favourites}), /Invalid/);
  }
  for (const bad of [null, [], {}, {...baseline, extra: true}]) {
    assert.throws(() => core.mergePrefs(current, bad, edit), /baseline/);
    assert.throws(() => core.mergePrefs(current, baseline, bad), /baseline/);
  }
  assert.throws(() => core.mergePrefs(current, baseline, {...baseline, volume: 101}), /Invalid/);
  assert.deepEqual(core.mergePrefs(current, baseline, baseline).prefs, core.prefs(current), 'a no-op cannot restore cached values');
};
