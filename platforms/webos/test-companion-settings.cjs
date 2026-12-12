const assert = require('node:assert/strict');

module.exports = function checkCompanionSettings(adapter, core) {
  const state = {prefs:core.prefs({volume:25,clock:'24',facing:90}), input:'HDMI_3', startup:{enabled:true, launches:3}, audioVolume:{id:'fixture'}};
  const snapshot = adapter.snapshot(state), baseline = snapshot.values;
  const editable = snapshot.controls.filter(c => c.available && c.kind !== 'action' && c.section !== 'tests');
  assert.equal(Object.keys(baseline).length, editable.length, 'every offered setting reads actual state');
  assert.equal(baseline['reminders.volume'], '25');
  assert.equal(baseline['device.startup'], 'true');
  assert.equal(baseline['appearance.background'], 'miqat_signature');
  const background = adapter.snapshot(state).controls.find(control => control.id === 'appearance.background');
  for (const id of ['theme', 'lattice', 'panorama', 'daylight', 'mountains', 'dunes', 'halo', 'night_sky']) {
    assert.ok(background.options.some(option => option.value === id));
    assert.equal(adapter.patch(state, baseline, {'appearance.background':id}).prefs.background, id);
    const updated = {...state, prefs: core.prefs({...state.prefs, background:id})};
    const projected = adapter.snapshot(updated).values;
    assert.equal(projected['appearance.background'], id);
    assert.equal(adapter.patch(updated, projected, {'reminders.volume':'30'}).prefs.background, id);
    assert.equal(adapter.patch(updated, projected, {'appearance.background':'solid'}).prefs.background, 'plain');
  }
  assert.equal(baseline['prayer.zone'], 'system');
  assert.equal(baseline['prayer.facing'], '90');
  const unset = {...state, prefs:core.prefs({volume:25})};
  const unsetBaseline = adapter.snapshot(unset).values;
  assert.equal(unsetBaseline['prayer.facing'], '-1');
  assert.equal(adapter.patch(unset, unsetBaseline, {'reminders.volume':'30'}).prefs.facing, -1);
  assert.equal(adapter.patch(unset, unsetBaseline, {'prayer.facing':'0'}).prefs.facing, 0);
  assert.equal(adapter.patch(state, baseline, {'prayer.facing':'359'}).prefs.facing, 359);
  assert.equal(baseline['appearance.mihrab-opacity'], '85');
  assert.equal(baseline['appearance.favourites'], 'two_rows');
  const classic = adapter.patch(state, baseline, {'appearance.favourites':'classic'}).prefs;
  assert.equal(classic.favouriteRows, 'classic');
  assert.deepEqual(classic.favourites, state.prefs.favourites);
  assert.equal(adapter.patch(state, baseline, {'appearance.mihrab-opacity':'70'}).prefs.mihrabOpacity,70);
  const palette = Object.fromEntries(Object.entries(require('../../shared/design/mihrab/tokens.json').color)
    .filter(([role]) => require('../../shared/design/appearance.json').colors.includes(role)).map(([role, token]) => [role, token.$value]));
  const local = {prefs:core.prefs({theme:'custom', preset:'mosaic', customPalette:palette})};
  const savedCustom = adapter.snapshot(local);
  assert.equal(savedCustom.values['appearance.theme'], 'custom');
  assert.deepEqual(Array.from(savedCustom.controls.find(c => c.id === 'appearance.theme').options, o => o.value), require('../../shared/design/themes.json'));
  assert.deepEqual(savedCustom.customPalette, local.prefs.customPalette);
  assert.equal(savedCustom.values.customPalette, undefined);
  assert.ok(!savedCustom.controls.some(c => c.id === 'appearance.custom-theme'));
  assert.equal(snapshot.customPalette, undefined);
  assert.ok(!snapshot.controls.find(c => c.id === 'appearance.theme').options.some(o => o.value === 'custom'));
  assert.throws(() => adapter.patch(local, savedCustom.values, {customPalette: JSON.stringify(palette)}), /Unknown setting/);
  assert.throws(()=>adapter.patch(state, baseline, {'appearance.theme':'custom'}), /No saved Custom palette/);
  for (const [id, text] of [['radio.resume','false'], ['appearance.background','solid']]) {
    const saved = adapter.patch(local, savedCustom.values, {[id]:text}).prefs;
    assert.equal(saved.theme, 'custom');
    assert.deepEqual(saved.customPalette, local.prefs.customPalette);
  }
  const switched = adapter.patch(local, savedCustom.values, {'appearance.theme':'aurora'}).prefs;
  assert.equal(switched.theme, 'aurora'); assert.deepEqual(switched.customPalette, local.prefs.customPalette);
  const presetSnapshot = adapter.snapshot({prefs:switched});
  assert.equal(presetSnapshot.customPalette, undefined);
  const reselected = adapter.patch({prefs:switched}, presetSnapshot.values, {'appearance.theme':'custom'}).prefs;
  assert.equal(reselected.theme, 'custom');
  assert.deepEqual(adapter.snapshot({prefs:reselected}).customPalette, local.prefs.customPalette);
  for (const invalid of [null, {}, {...palette, 'lapis-900':'#FFFFFF'}, {...palette, 'gold-200':'red'}, {...palette, url:'bad'}]) {
    assert.throws(()=>core.prefs({theme:'custom', customPalette:invalid}), /Invalid preferences/);
  }
  const stale = core.prefs(local.prefs), concurrent = core.prefs(local.prefs);
  concurrent.customPalette['lapis-950'] = '#000000'; stale.background = 'plain';
  assert.deepEqual(Array.from(core.mergePrefs(concurrent, local.prefs, stale).conflicts), ['customPalette']);
  const tv = {language:'en',clock:'24'};
  const followsTv = {...state, prefs:core.prefs({lang:'system',clock:'system'})};
  const followSnapshot = adapter.snapshot(followsTv, tv);
  assert.equal(followSnapshot.systemLanguage, 'en');
  assert.equal(followSnapshot.values['display.language'], 'system');
  assert.equal(followSnapshot.values['display.clock'], 'system');
  for (const id of ['display.language', 'display.clock']) {
    assert.ok(followSnapshot.controls.find(control => control.id === id).options.some(option => option.value === 'system'));
  }
  const otherEdit = adapter.patch(followsTv, followSnapshot.values, {'reminders.volume':'45'}, tv);
  assert.equal(otherEdit.prefs.lang, 'system');
  assert.equal(otherEdit.prefs.clock, 'system');
  const explicit = adapter.patch(followsTv, followSnapshot.values, {'display.clock':'12'}, tv);
  assert.equal(explicit.prefs.clock, '12');
  assert.equal(explicit.prefs.lang, 'system');
  assert.deepEqual(Array.from(adapter.patch(followsTv, followSnapshot.values, {'display.clock':'12'}, {language:'en',clock:'12'}).conflicts), []);
  assert.equal(baseline['appearance.lighting'], '35');
  assert.equal(baseline['appearance.cycle'], '0');
  for (const id of ['appearance.focus-lighting', 'appearance.reduce-motion']) {
    assert.equal(snapshot.controls.find(control => control.id === id).kind, 'toggle');
    assert.equal(baseline[id], 'false');
  }
  const effects = adapter.patch(state, baseline, {'appearance.focus-lighting':'true','appearance.reduce-motion':'true'}).prefs;
  assert.equal(effects.focusLighting, true);
  assert.equal(effects.reduceMotion, true);
  const ambient = adapter.patch(state, baseline, {'appearance.lighting':'0','appearance.cycle':'30'});
  assert.equal(ambient.prefs.lighting, 0);
  assert.equal(ambient.prefs.appearanceCycle, 30);
  assert.equal(adapter.patch(state, baseline, {'reminders.volume':'20'}).prefs.lighting, -1);
  const unchanged = JSON.stringify(state);
  for (const spec of editable) {
    const result = adapter.patch(state, baseline, {[spec.id]:baseline[spec.id]});
    assert.equal(result.conflicts.length,0,'every read value is valid: '+spec.id);
  }
  assert.equal(JSON.stringify(state), unchanged, 'read/patch planning never persists or mutates state');
  const offset = adapter.patch(state, baseline, {'offsets.fajr':'4','prayer.adhan-isha':'false'});
  assert.deepEqual(Array.from(offset.prefs.offsets),[4,0,0,0,0,0]); assert.equal(offset.prefs.bells[5],false);
  assert.equal(offset.prefs.volume,25);
  const newState={...state,prefs:core.prefs(state.prefs)}; newState.prefs.clock='12';
  const merged=adapter.patch(newState,baseline,{'reminders.volume':'30'});
  assert.equal(merged.prefs.clock,'12'); assert.equal(merged.prefs.volume,30);
  assert.deepEqual(Array.from(adapter.patch(newState,baseline,{'display.clock':'12'}).conflicts),['display.clock']);
  newState.prefs.homeLayout='compact';
  assert.deepEqual(Array.from(adapter.patch(newState,baseline,{'appearance.theme':'aurora'}).conflicts),['appearance.countdown']);
  const city=adapter.patch(state,baseline,{'prayer.location':'london'}).prefs;
  assert.equal(city.city,'london'); assert.equal(city.method,null); assert.equal(city.hanafi,core.city('london').hanafi);
  assert.equal(adapter.snapshot({prefs:city}).values['prayer.method'], 'city-default');
  const fixedMethod = adapter.patch(state, baseline, {'prayer.location':'london','prayer.method':'EGYPTIAN'}).prefs;
  assert.equal(fixedMethod.method, 'EGYPTIAN');
  const startup=adapter.patch(state,baseline,{'device.startup':'false'});
  assert.equal(startup.startup,false); assert.deepEqual(startup.prefs,core.prefs(state.prefs),'startup is a separately orchestrated OS operation');
  for (const bad of [{'appearance.mihrab-opacity':'49'},{'appearance.mihrab-opacity':'86'},{},{'display.size':'85'},{'reminders.volume':'101'},{'offsets.fajr':'1.5'},{'prayer.zone':'15.0'},
    {'prayer.location':'unknown'},{'reminders.voice':'../outside'}, {'device.startup':'false','display.clock':'12'},
    {'prayer.facing':'-1'},{'prayer.facing':'360'},{'prayer.facing':'1.5'},{'radio.playback':'true'},{'device.startup':false},JSON.parse('{"__proto__":"value"}')]) {
    assert.throws(()=>adapter.patch(state,baseline,bad));
  }
  assert.throws(()=>adapter.patch(state,{}, {'display.size':'110'}), /baseline/i);
  assert.throws(()=>adapter.patch(state,{}, {'appearance.theme':'aurora'}), /baseline/i);
  assert.equal(JSON.stringify(state),unchanged,'invalid patches preserve all settings and outer state');
};
