import assert from 'node:assert/strict';
import {readFileSync,readdirSync} from 'node:fs';
import {test} from 'node:test';
import {fileURLToPath} from 'node:url';
import {generate,generatePhone,shortTone} from './generate.mjs';
import {vectorIcon} from './icons.mjs';
import {renderAndroidBindings} from '../tools/ui-enforcement-android.mjs';
import {renderIOSSharedUi} from '../tools/ui-enforcement-ios.mjs';
import {effectivePhoneGaps, resolvePhoneUi} from '../tools/ui-contract.mjs';
import {readIOSSwiftSources, validateIOSRenderedUi} from '../tools/validate-ios-rendered-ui.mjs';
import {androidPhoneChoiceMigrationsPath, migrateAndroidPhoneChoice, validateAndroidPhoneChoiceMigrations} from '../tools/android-phone-choice-migrations.mjs';
import {checkGapApprovals, readGapCatalog} from '../tools/ui-gap-approvals.mjs';
const data=generate();
test('phone controls retain independent defaults, real canonical locations/voices and bilingual metadata',()=>{
  const phone=generatePhone();
  assert.equal(phone.contract.controls.find(c=>c.id==='reminders.enabled').default,'false');
  assert.equal(phone.contract.controls.find(c=>c.id==='display.clock').default,'12');
  assert.ok(phone.cities.some(c=>c.id===phone.contract.defaultCity&&Number.isFinite(c.lat)&&Number.isFinite(c.lng)));
  assert.deepEqual(phone.voices,JSON.parse(readFileSync(new URL('../shared/data/voices.json',import.meta.url))));
  const method=phone.contract.controls.find(c=>c.id==='prayer.method');
  assert.equal(method.default,'EGYPTIAN');
  assert.deepEqual(method.choices,['city-default',...JSON.parse(readFileSync(new URL('../shared/data/methods.json',import.meta.url))).map(m=>m.id)]);
  assert.deepEqual(data.text.cityDefaultMethod,{ar:'حسب المدينة',en:'City default'});
  assert.ok(phone.contract.perPrayer.some(c=>c.suffix==='before'));
  assert.ok(phone.contract.perPrayer.some(c=>c.suffix==='after'));
  assert.ok(phone.backgrounds.includes(phone.contract.controls.find(c=>c.id==='appearance.background').default));
});
test('both phones validate defaults against the effective named numeric bounds and steps', () => {
  const read = path => JSON.parse(readFileSync(new URL('../' + path, import.meta.url)));
  const profilePath = 'shared/data/phone-ui-contract.json';
  const profile = read(profilePath);
  const withDefault = (id, value) => ({...profile,
    shared: profile.shared.map(binding => binding.id === id ? {...binding, default: value} : binding)});
  for (const platform of ['android', 'ios']) {
    for (const value of ['87', '45', '105'])
      assert.throws(() => generatePhone(platform, withDefault('appearance.mihrab-opacity', value)),
        {message: 'Invalid phone numeric control: appearance.mihrab-opacity'});
    assert.throws(() => generatePhone(platform, withDefault('prayer.hijri', '3')),
      {message: 'Invalid phone numeric control: prayer.hijri-offset'});
    const {contract} = generatePhone(platform, withDefault('appearance.mihrab-opacity', '90'));
    assert.equal(contract.controls.find(control => control.id === 'appearance.mihrab-opacity').default, '90');
  }
  const catalog = value => readGapCatalog(path => path === profilePath ? withDefault('appearance.mihrab-opacity', value) : read(path));
  const root = fileURLToPath(new URL('../', import.meta.url));
  checkGapApprovals(root, catalog('90'), {});
  assert.throws(() => checkGapApprovals(root, catalog('87'), {}),
    {message: 'Invalid shared phone numeric default: appearance.mihrab-opacity'});
});
test('phone generation validates local numeric storage bounds before serialization', () => {
  const profile = JSON.parse(readFileSync(new URL('../shared/data/phone-ui-contract.json', import.meta.url), 'utf8'));
  const label = profile.controls.find(control => control.kind === 'number').label;
  const version = profile.version + 1;
  const withNumber = ([minimum, maximum, step, initial]) => ({...profile, version,
    controls: [...profile.controls, {id: 'fixture.number', kind: 'number', section: 'display', label,
      default: String(initial), since: version, minimum, maximum, step}]});
  for (const platform of ['android', 'ios']) {
    for (const bounds of [[0, 2147483648, 1, 0], [-2147483649, -2147483648, 1, -2147483648],
      [0, 50, 2147483648, 0], [-1073741824, 1073741824, 1, 0], [0, 11, 5, 0]]) {
      assert.throws(() => generatePhone(platform, withNumber(bounds)),
        {message: 'Invalid phone numeric control: fixture.number'});
    }
    for (const bounds of [[-2147483648, -2147483647, 1, -2147483648], [2147483646, 2147483647, 1, 2147483647]])
      assert.equal(generatePhone(platform, withNumber(bounds)).contract.controls.find(control => control.id === 'fixture.number').default,
        String(bounds[3]));
  }
});
test('Android per-prayer choices cannot save unrecognized modes', () => {
  const profile = JSON.parse(readFileSync(new URL('../shared/data/phone-ui-contract.json', import.meta.url), 'utf8'));
  for (const [suffix, unknown, defaultChanges] of [
    ['mode', 'tone', true],
    ['mode', 'inherit', false],
    ['day-3-sound', 'tone', false],
  ]) {
    const perPrayer = profile.perPrayer.map(control => control.suffix === suffix ? {...control,
      choices: [...control.choices, unknown], default: defaultChanges ? unknown : control.default} : control);
    assert.throws(() => generatePhone('android', {...profile, perPrayer}),
      {message: 'Invalid Android prayer mode: ' + suffix + ' (' + unknown + ')'});
  }
});
test('phone generation accepts only high-latitude values supported by settings', () => {
  const profile = JSON.parse(readFileSync(new URL('../shared/data/phone-ui-contract.json', import.meta.url), 'utf8'));
  const settingId = 'prayer.high-latitude';
  const replaceHighLatitude = change => ({...profile, controls: profile.controls.map(control => control.id === settingId
    ? {...control, ...change} : control)});
  const highLatitude = profile.controls.find(control => control.id === settingId);
  for (const platform of ['android', 'ios']) {
    for (const initial of ['middle', 'seventh', 'angle'])
      assert.doesNotThrow(() => generatePhone(platform, replaceHighLatitude({default: initial})));
    assert.throws(() => generatePhone(platform, replaceHighLatitude({choices: [...highLatitude.choices, 'one_seventh'], default: 'one_seventh'})),
      {message: 'Invalid phone high-latitude choice: one_seventh'});
    assert.throws(() => generatePhone(platform, replaceHighLatitude({default: 'one_seventh'})),
      {message: 'Invalid phone high-latitude default: one_seventh'});
  }
});
test('Android phone generation accepts only Quiet modes supported by the settings reader', () => {
  const profile = JSON.parse(readFileSync(new URL('../shared/data/phone-ui-contract.json', import.meta.url), 'utf8'));
  const settingId = 'quiet.mode';
  const replaceQuietMode = change => ({...profile, controls: profile.controls.map(control => control.id === settingId
    ? {...control, ...change} : control)});
  const quiet = profile.controls.find(control => control.id === settingId);
  for (const initial of quiet.choices)
    assert.doesNotThrow(() => generatePhone('android', replaceQuietMode({default: initial})));
  const choices = [...quiet.choices, 'notification'];
  for (const initial of [quiet.default, 'notification'])
    assert.throws(() => generatePhone('android', replaceQuietMode({choices, default: initial})),
      {message: 'Invalid Android quiet mode choice: notification'});
  assert.throws(() => generatePhone('android', replaceQuietMode({default: 'notification'})),
    {message: 'Invalid Android quiet mode default: notification'});
});
test('Android phone generation rejects unbundled voice picker choices', () => {
  const profile = JSON.parse(readFileSync(new URL('../shared/data/phone-ui-contract.json', import.meta.url), 'utf8'));
  const {voices} = generatePhone('android', profile);
  const perPrayer = choices => profile.perPrayer.map(control => control.suffix === 'voice'
    ? {...control, choices} : control);
  const allowed = ['inherit', ...voices.map(({id}) => id), 'custom'];
  assert.doesNotThrow(() => generatePhone('android', {...profile, perPrayer: perPrayer(allowed)}));
  assert.throws(() => generatePhone('android', {...profile, perPrayer: perPrayer([...allowed, 'unbundled'])}),
    {message: 'Android voice choice is not available: voice (unbundled)'});
  const shared = profile.shared.map(binding => binding.id === 'reminders.voice'
    ? {...binding, choiceSource: undefined, choiceAliases: {alarkani: 'unbundled'}} : binding);
  assert.throws(() => generatePhone('android', {...profile, shared}),
    {message: 'Android voice choice is not available: reminders.voice (unbundled)'});
});
test('Android phone generation rejects unbundled appearance picker choices', () => {
  const profile = JSON.parse(readFileSync(new URL('../shared/data/phone-ui-contract.json', import.meta.url), 'utf8'));
  const baseline = generatePhone('android', profile);
  for (const [id, from, supported] of [
    ['appearance.theme', 'forest', ['custom']],
    ['appearance.background', 'daylight', ['plain', 'theme']],
  ]) {
    const control = baseline.contract.controls.find(control => control.id === id);
    assert.ok(supported.every(value => control.choices.includes(value)));
    const shared = profile.shared.map(binding => binding.id === id
      ? {...binding, choiceAliases: {...binding.choiceAliases, [from]: 'missing_art'}} : binding);
    assert.throws(() => generatePhone('android', {...profile, shared}),
      {message: 'Android appearance choice is not available: ' + id + ' (missing_art)'});
  }
});
test('Android phone projection keeps actions required by directly rendered routes', () => {
  const profile = JSON.parse(readFileSync(new URL('../shared/data/phone-ui-contract.json', import.meta.url), 'utf8'));
  const ids = ['radio.play', 'tests.prayer', 'appearance.advanced', 'appearance.apply'];
  const iosGaps = profile.iosGaps.filter(gap => !ids.includes(gap.id));
  for (const id of ids) {
    const androidGaps = [...profile.androidGaps, {id, state: 'product-hidden', reason: 'Fixture approved to stay hidden.'}];
    const hidden = {...profile, iosGaps, androidGaps};
    assert.throws(() => generatePhone('android', hidden),
      {message: 'Missing action required by Android phone UI: ' + id});
    assert.ok(generatePhone('ios', hidden).contract.actions.some(action => action.id === id));
  }
});
test('iPhone phone projection requires Apply while the staged appearance editors remain', () => {
  const read = name => JSON.parse(readFileSync(new URL('../shared/data/' + name + '.json', import.meta.url), 'utf8'));
  const definitions = read('ui-contract'), profile = read('phone-ui-contract');
  const withGaps = (...ids) => ({...profile, iosGaps: [...profile.iosGaps, ...ids.map(id =>
    ({id, state: 'product-hidden', reason: 'Fixture approved to stay hidden.'}))]});
  const staged = ['appearance.presets', 'appearance.theme', 'appearance.background'];
  assert.throws(() => generatePhone('ios', withGaps('appearance.apply')),
    {message: 'Missing action required by staged iPhone appearance editors: appearance.apply'});
  for (const remaining of staged) {
    const hidden = withGaps('appearance.apply', ...staged.filter(id => id !== remaining));
    assert.throws(() => resolvePhoneUi(definitions, hidden, 'ios'),
      {message: 'Missing action required by staged iPhone appearance editors: appearance.apply'});
  }

  const contract = resolvePhoneUi(definitions, withGaps('appearance.apply', ...staged), 'ios');
  assert.ok(contract.controls.every(control => control.save !== 'apply'));
  assert.ok(contract.actions.every(action => action.id !== 'appearance.apply'));
});
test('only Android phone generation includes the validated saved choice migration history', () => {
  const read = path => JSON.parse(readFileSync(new URL('../' + path, import.meta.url), 'utf8'));
  const profile = read('shared/data/phone-ui-contract.json');
  const migrations = [{version: profile.version + 1, id: 'reminders.before', from: '5', to: '10'}];
  assert.deepEqual(generatePhone().choiceMigrations, read(androidPhoneChoiceMigrationsPath));
  assert.equal(Object.hasOwn(generatePhone('ios'), 'choiceMigrations'), false);
  assert.deepEqual(generatePhone('android', {...profile, version: profile.version + 1}, migrations).choiceMigrations, migrations);
  assert.throws(() => generatePhone('android', profile, migrations), /migration version/);
});

test('saved choice migration verification applies one substitution per version and rejects ambiguous history', () => {
  const rule = (version, from, to) => ({version, id: 'call.fajr.mode', from, to});
  const migrations = [rule(17, 'old', 'middle'), rule(17, 'middle', 'early'), rule(18, 'middle', 'adhan')];
  assert.deepEqual(validateAndroidPhoneChoiceMigrations(migrations, 18), migrations);
  const resolve = (value, savedVersion) => migrateAndroidPhoneChoice(migrations, 'call.fajr.mode', value, savedVersion, 18);
  assert.equal(resolve('old', 16), 'adhan');
  assert.equal(resolve('middle', 16), 'early');
  assert.equal(resolve('middle', 17), 'adhan');
  assert.equal(resolve('middle', 18), 'middle');
  assert.equal(resolve('old', 17), 'old');
  assert.equal(migrateAndroidPhoneChoice(migrations, 'call.dhuhr.mode', 'old', 16, 18), 'old');
  assert.throws(() => validateAndroidPhoneChoiceMigrations([rule(17, 'old', 'middle'), rule(17, 'old', 'adhan')], 18), /duplicate/i);
  assert.throws(() => validateAndroidPhoneChoiceMigrations([migrations[2], migrations[0]], 18), /migration version/);
  assert.throws(() => validateAndroidPhoneChoiceMigrations([rule(1, 'old', 'adhan')], 18), /migration version/);
  for (const invalid of [null, {...migrations[0], extra: true}, {...migrations[0], id: 'invalid'}, rule(17, 5, 'adhan'), rule(17, 'old', 'old')]) {
    assert.throws(() => validateAndroidPhoneChoiceMigrations([invalid], 18), /invalid/i);
  }
});
test('both phone render contracts offer Custom only in the staged theme carousel', () => {
  const {surface} = JSON.parse(readFileSync(new URL('../shared/design/mihrab/tokens.json', import.meta.url)));
  for (const platform of ['android', 'ios']) {
    const {contract, themeGlassOpacity} = generatePhone(platform);
    const control = id => contract.controls.find(item => item.id === id);
    assert.equal(control('appearance.theme').save, 'apply');
    assert.ok(control('appearance.theme').choices.includes('custom'));
    assert.ok(!control('appearance.preset').choices.includes('custom'));
    assert.equal(themeGlassOpacity, surface.glass.opacity.$value);
  }
});
test('phone generation rejects gaps in the shared saved choice list', () => {
  const profile = JSON.parse(readFileSync(new URL('../shared/data/phone-ui-contract.json', import.meta.url)));
  for (const platform of ['android', 'ios']) {
    for (const [id, value, message] of [
      ['display.digits', 'auto', 'Phone choice gap excludes the default'],
      ['reminders.before', '5', 'Phone choice gap would change saved-value validation'],
    ]) {
      const gap = {id, state: 'product-hidden', reason: 'Fixture choice gap.', values: [value]};
      assert.throws(() => generatePhone(platform, {...profile, choiceGaps: [gap]}),
        {message: message + ': ' + id});
    }
  }
});
test('phone carousels name and render every background with offline assets in each theme', () => {
  const phone = generatePhone();
  const art = phone.backgroundArt;
  assert.deepEqual(generatePhone('ios').backgroundArt, art);
  assert.deepEqual(art.recipeAliases, {custom: 'mihrab'});
  assert.equal(phone.backgrounds.length, 25);
  for (const id of phone.backgrounds) {
    assert.ok(art.labels[id].en && art.labels[id].ar);
    if (id === 'theme' || id === 'plain' || art.scenes.includes(id)) continue;
    assert.equal(art.groundRoles[id], id === 'lattice' ? 'lapis-900' : 'lapis-950');
    for (const theme of Object.keys(art.recipes)) {
      const layers = art.recipes[theme][id];
      assert.ok(layers.length > 0, theme + '/' + id);
      for (const layer of layers) {
        assert.ok(Number.isFinite(layer.opacity) && layer.opacity >= 0 && layer.opacity <= 1);
        const path = art.patterns.includes(layer.mask)
          ? '../platforms/android-tv/src/main/res/drawable-nodpi/bg_' + layer.mask + '.png'
          : '../shared/design/phone/masks/' + layer.mask + '.png';
        assert.equal(readFileSync(new URL(path, import.meta.url)).toString('ascii', 1, 4), 'PNG');
      }
    }
  }
  assert.equal(art.daylight.length, 24 * 60);
  assert.ok(art.daylight[0] < art.daylight[540] && art.daylight[540] < art.daylight[720]);
  assert.equal(art.daylight[0], art.daylight[1439]);
});
test('native icons reuse canonical geometry, preserve filled dots and reject active SVG',()=>{
  const icons=JSON.parse(readFileSync(new URL('../shared/design/icons.json',import.meta.url)));
  for(const svg of Object.values(icons)){const vector=vectorIcon(svg);assert.match(vector,/viewportWidth="24"/);assert.match(vector,/android:pathData=/);}
  assert.match(vectorIcon(icons.back,true),/autoMirrored="true"/);
  assert.match(vectorIcon(icons.more),/fillColor="#FFFFFFFF"/);
  assert.throws(()=>vectorIcon('<script/>'));
});
test('both phones place Device health in Support while paired-TV repair stays separate', () => {
  for (const platform of ['android', 'ios']) {
    const {contract} = generatePhone(platform);
    assert.equal(contract.actions.find(({id}) => id === 'device.health')?.section, 'support');
    assert.equal(contract.actions.some(({id}) => id === 'device.repair'), false);
  }
  assert.deepEqual(data.text.phone_device_health, {en: 'Device health', ar: 'حالة الجهاز'});
});
test('remote commands reference canonical action controls only',()=>{
  const canonical=JSON.parse(readFileSync(new URL('../shared/data/ui-contract.json',import.meta.url)));
  assert.equal(data.commands.length,7);assert.equal(new Set(data.commands).size,data.commands.length);
  for(const id of data.commands)assert.ok(canonical.some(c=>c.id===id&&c.kind==='action'),id);
});
test('every canonical control has bilingual phone metadata and an explicit action route',()=>{
  const source=JSON.parse(readFileSync(new URL('../shared/data/ui-contract.json',import.meta.url)));
  for(const profile of Object.values(data.profiles)) {
    assert.equal(new Set(profile.map(x=>x.id)).size,profile.length);
    for(const {id,section} of profile) {
      assert.ok(data.sections[section]?.ar && data.sections[section]?.en, `${id} section ${section}`);
    }
    for(const c of source) {
      const bound=profile.find(x=>x.id===c.id);
      assert.ok(bound?.title.ar && bound.title.en,c.id);
      if(c.kind==='action') assert.ok(bound.route,c.id);
      if(!bound.available) assert.ok(bound.reason,c.id);
      for(const o of bound.options) assert.ok(o.ar && o.en,c.id+'='+o.value);
      if(bound.available && c.kind==='choice') assert.ok(bound.options.some(x=>x.value===bound.default),c.id);
    }
  }
});
test('profiles preserve real differences without treating missing shortcuts as missing functionality',()=>{
  assert.deepEqual(Object.keys(generate(['lg']).profiles),['lg']);
  assert.deepEqual(generate(['lg']).profiles.lg,data.profiles.lg);
  const sharedBackgrounds = generate(['lg'], {wireOnly:true}).profiles.lg.find(control => control.id === 'appearance.background');
  assert.ok(sharedBackgrounds.options.some(option => option.value === sharedBackgrounds.default));
  assert.ok(sharedBackgrounds.options.every(option => !['theme', 'lattice', 'panorama', 'daylight', 'mountains', 'dunes', 'halo', 'night_sky'].includes(option.value)));
  const item=(profile,id)=>data.profiles[profile].find(x=>x.id===id);
  assert.equal(item('lg','radio.playback').available,false);
  assert.equal(item('lg','radio.play').available,true);
  assert.equal(item('lg','radio.stop').available,true);
  const androidZone = item('android','prayer.zone');
  assert.ok(androidZone.available);
  assert.equal(androidZone.default,'system');
  assert.deepEqual(androidZone.options,item('lg','prayer.zone').options);
  assert.deepEqual(androidZone.options.map(o=>o.value),['system',...Array.from({length:105},(_,i)=>String(-720+i*15))]);
  const alerts=generate(['android'],{wireOnly:true}).profiles.android.find(c=>c.id==='reminders.enabled');
  assert.equal(alerts.kind,'toggle');
  assert.equal(alerts.available,true);
  assert.equal(alerts.default,'true');
  assert.deepEqual(item('android','display.digits').options.map(x=>x.value),['western','eastern']);
  assert.deepEqual(generate(['android'],{wireOnly:true}).profiles.android.find(c=>c.id==='display.digits').options,
    item('android','display.digits').options);
  const methods=JSON.parse(readFileSync(new URL('../shared/data/methods.json',import.meta.url))).map(method=>method.id);
  for (const profile of [data,generate(['android'],{wireOnly:true})]) {
    assert.deepEqual(profile.profiles.android.find(c=>c.id==='prayer.method').options.map(o=>o.value),methods);
  }
  const timeout = item('android','display.bar-timeout');
  assert.equal(timeout.available,true);
  assert.equal(timeout.default,'0');
  assert.deepEqual(timeout.options.map(option=>option.value),['0','10','20','30']);
  assert.equal(timeout.options[0].en,'Manual');
  assert.equal(item('lg','display.bar-timeout').default,'20');
  assert.equal(item('android','reminders.volume').available,true);
  assert.equal(item('android','reminders.volume').default,'100');
  assert.equal(item('lg','reminders.volume').available,true);
  assert.equal(item('android','device.remote').available,true);
  assert.equal(item('lg','device.remote').available,false);
  assert.equal(item('android','reminders.per-prayer').available,true);
  for (const platform of ['android', 'lg']) {
    const reset = item(platform, 'offsets.reset');
    assert.equal(reset.available, true);
    assert.equal(reset.route, 'reset-offsets');
  }
  assert.equal(item('lg','adhan.quiet-input').route,'tv-step');
  assert.equal(data.commands.includes('adhan.quiet-input'),false);
  assert.equal(item('lg','appearance.theme').options.some(x=>x.value==='custom'),false);
  assert.equal(item('lg','appearance.favourites').available,true);
  assert.equal(item('android','favourites.add').available,true);
  for (const control of data.profiles.lg.filter(control => control.section === 'favourites')) {
    assert.equal(control.available,false,control.id + ' belongs to the TV app menu');
  }
  assert.deepEqual(item('lg','display.language').options.map(x=>x.value), ['ar','en']);
  assert.deepEqual(item('lg','display.clock').options.map(x=>x.value), ['12','24']);
  assert.equal(item('android','display.language').options[0].value, 'system');
  assert.equal(item('android','display.clock').options[0].value, 'system');
  for (const profile of ['android', 'lg']) {
    for (const id of ['appearance.presets', 'appearance.advanced', 'appearance.apply']) {
      assert.equal(item(profile, id).available, false);
    }
    assert.equal(item(profile, 'appearance.theme').available, true);
    assert.equal(item(profile, 'appearance.background').available, true);
  }
});
test('generation is deterministic and never includes network addresses or audio bytes',()=>{
  assert.deepEqual(data,generate());
  assert.equal(/https?:\/\//.test(JSON.stringify(data)),false);
  assert.equal(data.profiles.android.find(x=>x.id==='favourites.order').maximum,9);
});
test('companion copy is bilingual and compact/mihrab positions remain independently editable',()=>{
  for(const [key,value] of Object.entries(data.text))assert.ok(value.ar?.trim()&&value.en?.trim(),key);
  for(const controls of Object.values(data.profiles)) {
    assert.deepEqual(controls.find(x=>x.id==='appearance.position').options.map(x=>x.value),['auto','left','right']);
    assert.deepEqual(controls.find(x=>x.id==='appearance.compact-position').options.map(x=>x.value),['top','bottom']);
  }
  const manifest=readFileSync(new URL('android/src/main/AndroidManifest.xml',import.meta.url),'utf8');
  assert.match(manifest,/<uses-permission android:name="android.permission.SCHEDULE_EXACT_ALARM" android:maxSdkVersion="32"/);
  assert.deepEqual([...manifest.matchAll(/<uses-permission android:name="([^"]+)"/g)].map(x=>x[1]),['INTERNET','REQUEST_INSTALL_PACKAGES','UPDATE_PACKAGES_WITHOUT_USER_ACTION','CAMERA','ACCESS_COARSE_LOCATION','ACCESS_FINE_LOCATION','ACCESS_BACKGROUND_LOCATION','POST_NOTIFICATIONS','SCHEDULE_EXACT_ALARM','USE_EXACT_ALARM','RECEIVE_BOOT_COMPLETED','FOREGROUND_SERVICE','FOREGROUND_SERVICE_MEDIA_PLAYBACK','WAKE_LOCK','MODIFY_AUDIO_SETTINGS','USE_FULL_SCREEN_INTENT','VIBRATE'].map(x=>'android.permission.'+x));
});

test('iPhone discovers the same declared Android TV setup services as Android', () => {
  const read = path => readFileSync(new URL(path, import.meta.url), 'utf8');
  const quotedServices = source => [...source.matchAll(/"(_adb[^"]*\._tcp)"/g)].map(match => match[1]).sort();
  const android = read('../installer/src/main/java/tv/miqat/installer/Finder.java');
  const discovery = read('ios/Sources/TVSetupDiscovery.swift');
  const declared = read('ios/Info.plist').match(/<key>NSBonjourServices<\/key>\s*<array>([\s\S]*?)<\/array>/);
  assert.ok(declared, 'iOS local network declaration');
  const allowed = [...declared[1].matchAll(/<string>([^<]+)<\/string>/g)].map(match => match[1]).sort();
  assert.equal(allowed.length, 3);
  assert.deepEqual(quotedServices(discovery), allowed);
  assert.deepEqual(quotedServices(android), allowed);
  for (const [key] of discovery.matchAll(/tv_find_[a-z]+/g)) {
    assert.ok(data.text[key]?.en && data.text[key]?.ar, key);
  }
});

test('new branding settings reach both profiles with canonical scenes and immediate opacity',()=>{
  for(const profile of Object.values(data.profiles)) {
    const opacity=profile.find(c=>c.id==='appearance.mihrab-opacity');
    assert.ok(opacity.available);assert.equal(opacity.save,'immediate');assert.equal(opacity.default,'85');
    const choices=profile.find(c=>c.id==='appearance.background').options.map(c=>c.value);
    assert.equal(choices[0],'miqat_signature');
    assert.equal(profile.find(c=>c.id==='appearance.background').options[0].en,'Miqat signature');
    assert.ok(choices.includes('miqat_quiet'));
  }
});

test('phone alert metadata keeps independent enable, weekday overrides and relative audio bounds',()=>{
 const {contract,cities}=generatePhone();
 const {version} = JSON.parse(readFileSync(new URL('../shared/data/phone-ui-contract.json', import.meta.url), 'utf8'));
 assert.equal(contract.version, version);
 const close=contract.controls.find(control=>control.id==='reminders.close');
 assert.equal(close.default,'0');
 assert.deepEqual(close.choices,['0','1','5','10']);
 const weekStart = contract.controls.find(control => control.id === 'prayer.week-start');
 assert.deepEqual(weekStart.choices, ['6', '7', '1', '2']);
 assert.equal(weekStart.default, '7');
 assert.equal(cities.find(city => city.countryEn === 'United Kingdom').id, 'london');
 assert.deepEqual(contract.controls.find(c=>c.id==='reminders.alarm-mode'),{id:'reminders.alarm-mode',section:'audio',kind:'toggle',label:'phone_alarm_sound',default:'false',since:7});
 assert.equal(contract.perPrayer.find(c=>c.suffix==='enabled').default,'true');
 for(let day=0;day<7;day++) {
  assert.deepEqual(contract.perPrayer.find(c=>c.suffix===`day-${day}-sound`).choices,['inherit','adhan','notification','silent']);
  assert.equal(contract.perPrayer.find(c=>c.suffix===`day-${day}-vibrate`).default,'false');
 }
 for(const c of [contract.controls.find(c=>c.id==='reminders.length-percent'),contract.perPrayer.find(c=>c.suffix==='length-percent')])
  assert.deepEqual([c.minimum,c.maximum,c.step,c.default],[5,100,5,'100']);
 const tone=shortTone();
 assert.equal(tone.toString('ascii',0,4),'RIFF');assert.equal(tone.toString('ascii',8,12),'WAVE');
 assert.equal(tone.readUInt32LE(4),tone.length-8);assert.equal(tone.readUInt32LE(40),tone.length-44);
 assert.ok(Math.abs((tone.length-44)/2/tone.readUInt32LE(24)-0.18)<0.0001);
 for(const prayer of JSON.parse(readFileSync(new URL('../shared/design/prayer-icons.json',import.meta.url))).prayers)
  assert.ok(vectorIcon(`<path d="${prayer.path}"/>`).includes(prayer.path));
});

test('phone alert presentation adds shared controls without enabling disabled alerts or sunrise', () => {
 for (const platform of ['android', 'ios']) {
  const {contract} = generatePhone(platform);
  const controls = Object.fromEntries(contract.controls.map(control => [control.id, control]));
  for (const [id, value] of Object.entries({
    'reminders.enabled': 'false', 'reminders.before': '0', 'reminders.spoken': 'false',
    'reminders.announce': 'false', 'reminders.adhan': 'true',
  })) assert.equal(controls[id].default, value);
  assert.deepEqual(controls['reminders.before'].choices, ['5', '10', '15', '20', '30', '0']);
  assert.deepEqual(Object.keys(controls).filter(id => id.startsWith('prayer.adhan-')),
    ['prayer.adhan-fajr', 'prayer.adhan-dhuhr', 'prayer.adhan-asr', 'prayer.adhan-maghrib', 'prayer.adhan-isha']);
  assert.ok(contract.actions.some(action => action.id === 'reminders.per-prayer'));
 }
});

test('native literal copy references resolve to bilingual canonical text',()=>{
  const directory=new URL('./android/src/main/java/tv/miqat/companion/',import.meta.url);
  for(const name of readdirSync(directory).filter(name=>name.endsWith('.java'))){
    const source=readFileSync(new URL(name,directory),'utf8');
    for(const [,key] of source.matchAll(/\bt\("([^"\n]+)"\)/g))
      assert.ok(data.text[key]?.en&&data.text[key]?.ar,`${name}: unknown text ${key}`);
  }
});

test('phone event dates and prayer verse preserve their canonical sources',()=>{
  const phone=generatePhone();
  assert.deepEqual(phone.hijriEvents,JSON.parse(readFileSync(new URL('../shared/data/hijri-events.json',import.meta.url))));
  assert.deepEqual(phone.prayerVerse,JSON.parse(readFileSync(new URL('../shared/data/sacred-text.json',import.meta.url))).prayerVerse);
  assert.equal(phone.hijriEvents.find(e=>e.month===9&&e.day===27),undefined);
});

test('phone test actions are canonical',()=>{
 for (const platform of ['android', 'ios']) {
  const {contract}=generatePhone(platform);
  const actions = contract.actions.filter(a=>a.id.startsWith('tests.'));
  assert.deepEqual(actions.map(a=>a.id).sort(), [
   'tests.adhan-full', 'tests.adhan-short', 'tests.announcement', 'tests.background', 'tests.cancel',
   'tests.open', 'tests.phone-adhan', 'tests.phone-notification', 'tests.prayer', 'tests.spoken',
  ]);
  assert.deepEqual(actions.find(a=>a.id==='tests.prayer').choices, ['0','2','3','4','5']);
 }
 });

test('phone radio uses the canonical station catalog and playback actions',()=>{
 const source=JSON.parse(readFileSync(new URL('../shared/data/stations.json',import.meta.url),'utf8'));
 const profile=JSON.parse(readFileSync(new URL('../shared/data/phone-ui-contract.json',import.meta.url),'utf8'));
 const definitions=JSON.parse(readFileSync(new URL('../shared/data/ui-contract.json',import.meta.url),'utf8'));
 const sharedActions=new Set(definitions.filter(control=>control.shared&&control.kind==='action').map(control=>control.id));
 const radioActions=[...profile.actions,...profile.shared.filter(binding=>binding.native||sharedActions.has(binding.id))]
  .filter(binding=>binding.section==='radio');
 for (const platform of ['android','ios']) {
  const {contract,stations}=generatePhone(platform);
  assert.deepEqual(stations,source);
  const actions=contract.actions.filter(a=>a.section==='radio');
  const hidden=new Set(effectivePhoneGaps(profile,platform).map(gap=>gap.id));
  assert.deepEqual(actions.map(a=>a.id).sort(),radioActions.map(a=>a.id).filter(id=>!hidden.has(id)).sort());
  if (!hidden.has('radio.station')) assert.deepEqual(actions.find(a=>a.id==='radio.station').choices,source.map(s=>s.id));
  for (const id of ['radio.playback','radio.resume']) {
   if (!hidden.has(id)) assert.equal(actions.find(a=>a.id===id).kind,'toggle');
  }
 }
});

test('phone Home layout keeps the shared choices and legacy defaults',()=>{
 for (const platform of ['android','ios']) {
   const {contract}=generatePhone(platform);
   const get=id=>contract.controls.find(control=>control.id===id);
   assert.deepEqual(get('appearance.countdown').choices,['mihrab','compact','hidden']);
   assert.deepEqual(get('appearance.position').choices,['auto','left','right','top','bottom']);
   assert.deepEqual(get('appearance.prayers').choices,['all','current','next','both','none']);
   assert.equal(get('appearance.mihrab-opacity').default,'85');
   for (const id of ['appearance.countdown','appearance.position','appearance.prayers','appearance.mihrab-opacity'])
     assert.equal(get(id).since,17,id);
   assert.ok(contract.actions.some(action=>action.id==='appearance.reset'));
 }
});

test('phone variants keep real platform differences and the six existing offset keys',()=>{
 const android=generatePhone().contract, ios=generatePhone('ios').contract;
 const has=(contract,id)=>contract.actions.some(action=>action.id===id);
 assert.ok(has(android,'about.check-updates') && !has(ios,'about.check-updates'));
 for (const contract of [android, ios])
   assert.deepEqual(contract.actions.find(a=>a.id==='offsets.reset'),
     {id:'offsets.reset',section:'offsets',label:'resetOffsets',component:'button'});
 for (const profile of [android, ios]) {
   const motion = profile.controls.find(control => control.id === 'display.reduce-motion');
   assert.equal(motion.semanticId, 'appearance.reduce-motion');
   assert.equal(motion.section, 'appearance');
   assert.equal(motion.default, 'false');
   assert.equal(motion.component, 'toggle');
 }
 for (const platform of [android, ios])
   assert.deepEqual(platform.actions.find(action=>action.id==='prayer.online'),
     {id:'prayer.online',section:'calculation',label:'checkOnline',component:'button'});
 const offsets=android.controls.filter(c=>c.range==='prayer-offset');
 assert.deepEqual(offsets.map(c=>c.id),['call.fajr.offset','prayer.sunrise-offset','call.dhuhr.offset','call.asr.offset','call.maghrib.offset','call.isha.offset']);
 assert.deepEqual(offsets.map(c=>c.semanticId),['offsets.fajr','offsets.sunrise','offsets.dhuhr','offsets.asr','offsets.maghrib','offsets.isha']);
 assert.equal(android.controls.find(c=>c.id==='appearance.preset').semanticId,'appearance.presets');
 assert.equal(android.controls.find(c=>c.id==='reminders.enabled').semanticId,'reminders.enabled');
 assert.ok(!android.perPrayer.some(c=>c.suffix==='offset'));
});

test('Android adapters must implement new visible controls and inherit only declared gaps', () => {
  const controls = [
    {id: 'about.tools', kind: 'action', shared: true},
    {id: 'display.margin', kind: 'number', shared: true},
  ];
  const gap = {id: 'display.margin', state: 'os-unsupported', reason: 'The system owns the margin.'};
  assert.throws(() => renderAndroidBindings(controls, [{...gap, reason: ''}]), /Invalid UI gap/);
  const files = Object.fromEntries(renderAndroidBindings(controls, [gap]));
  assert.match(files['SharedUiBindings.java'], /AndroidUiBinding bindAboutTools\(Action control\);/);
  assert.match(files['SharedUiBindings.java'], /AndroidUiBinding bindDisplayMargin\(NumberControl control\);/);
  assert.doesNotMatch(files['DeclaredUiGaps.java'], /bindAboutTools/);
  assert.match(files['DeclaredUiGaps.java'], /final AndroidUiBinding bindDisplayMargin/);
  assert.ok(files['DeclaredUiGaps.java'].includes('control.hidden("os-unsupported", "The system owns the margin.")'));
});

test('iPhone renderer checks require reachable SwiftUI controls and complete groups', () => {
  const read = name => JSON.parse(readFileSync(new URL('../shared/data/' + name + '.json', import.meta.url), 'utf8'));
  const definitions = read('ui-contract'), phone = read('phone-ui-contract');
  const sources = readIOSSwiftSources(fileURLToPath(new URL('./ios/Sources', import.meta.url)));
  const settings = sources.get('PhoneSettings.swift');
  const about = settings.match(/^ {16}PhoneUi\.bindDeviceAbout\(\)\.link.*\r?\n.*\r?\n {16}\}/m)?.[0];
  assert.ok(about);
  validateIOSRenderedUi(definitions, phone, sources);
  const hiddenRadio = {...phone, iosGaps: [...phone.iosGaps,
    {id: 'radio.play', state: 'product-hidden', reason: 'Fixture approved to stay hidden.'}]};
  assert.throws(() => validateIOSRenderedUi(definitions, hiddenRadio, sources),
    /Hidden iPhone UI definition radio\.play is used in PhoneUi\.swift/);
  const withoutTestActions = new Map(sources);
  const testSettings = sources.get('PhoneTestSettings.swift');
  assert.ok(testSettings.includes('            actions()'));
  withoutTestActions.set('PhoneTestSettings.swift', testSettings.replace('            actions()', '            EmptyView()'));
  assert.throws(() => validateIOSRenderedUi(definitions, phone, withoutTestActions),
    /Missing iPhone SwiftUI renderers: .*tests\.adhan-short/);
  const rejects = (replacement, missing) => {
    const edited = new Map(sources);
    edited.set('PhoneSettings.swift', replacement);
    assert.throws(() => validateIOSRenderedUi(definitions, phone, edited), missing);
  };
  for (const replacement of [
    '',
    '_ = ' + about.trim(),
    'let discarded = ' + about.trim(),
    'if (false) {\n' + about + '\n}',
    '#if false\n' + about + '\n#endif',
    'Button("Ignored") {\n _ = ' + about.trim() + '\n}',
    '/* ' + about + ' */',
    about + '.hidden()',
  ]) {
    const edited = settings.replace(about, replacement);
    assert.ok(edited.includes('PhoneUi.bindDeviceAbout().title(preferences)'));
    rejects(edited, /Missing iPhone SwiftUI renderers: .*device\.about/);
  }
  rejects(settings.replace(about, '') + '\nstruct UnusedAbout: View { var body: some View {\n' +
    about + '\n} }', /Missing iPhone SwiftUI renderers: .*device\.about/);
  rejects(settings.replace('presetRail(current: current)', 'EmptyView()'),
    /Missing iPhone SwiftUI renderers: .*appearance\.presets/);
  rejects(settings.replace('SharedPhoneAppearanceRow.allCases, id:', 'SharedPhoneAppearanceRow.allCases.dropLast(), id:'),
    /Missing iPhone SwiftUI renderers: .*appearance\.apply/);
  rejects(settings.replace('SharedPhoneCustomizeRow.allCases, id:', 'SharedPhoneCustomizeRow.allCases.dropLast(), id:'),
    /Missing iPhone SwiftUI renderers: .*appearance\.background/);
  rejects(settings.replace('ForEach(PhoneUi.offsets.indices, id:', 'ForEach(PhoneUi.offsets.indices.prefix(5), id:'),
    /Missing iPhone SwiftUI renderers: .*offsets\.isha/);
  rejects(settings.replace('presetRail(current: current)',
    'if row != .appearancePresets { presetRail(current: current) }'),
    /Missing iPhone SwiftUI renderers: .*appearance\.presets/);
  const offsetRow = settings.match(/PhoneUi\.offsets\[index\]\.control\.minute\([^\n]*\r?\n[^\n]*/)[0];
  rejects(settings.replace(offsetRow, 'if prayer != 5 {\n' + offsetRow + '\n}'),
    /Missing iPhone SwiftUI renderers: .*offsets\.isha/);
  rejects(settings.replace(offsetRow, 'switch prayer {\ncase 5: EmptyView()\ndefault:\n' + offsetRow + '\n}'),
    /Missing iPhone SwiftUI renderers: .*offsets\.isha/);
  const presets = 'presetRail(current: current)';
  rejects(settings.replace(presets, 'switch row {\ncase .appearancePresets: EmptyView()\ndefault: ' + presets + '\n}'),
    /Missing iPhone SwiftUI renderers: .*appearance\.presets/);
  rejects(settings.replace('case .appearancePresets:\n                        ' + presets,
    'case .appearancePresets: EmptyView()').replace('case .appearanceApply:', 'case .appearanceApply:\n' + presets),
    /Missing iPhone SwiftUI renderers: .*appearance\.presets/);
  const withoutSunrise = {...phone, iosGaps: [...phone.iosGaps,
    {id: 'offsets.sunrise', state: 'unimplemented', reason: 'Offset omitted in the fixture.'}]};
  const offsets = renderIOSSharedUi(definitions, withoutSunrise).match(/static var offsets[^\n]+\n([^\n]+)/)?.[1];
  assert.match(offsets, /\(0, bindOffsetsFajr\(\)\), \(2, bindOffsetsDhuhr\(\)\)/);
  assert.match(offsets, /\(5, bindOffsetsIsha\(\)\)/);
  assert.doesNotMatch(offsets, /bindOffsetsSunrise/);
});

test('iPhone renderer checks reject a hidden binding still referenced in Swift', () => {
  const definitions = [
    {id: 'radio.play', kind: 'action', label: 'radioPlay', shared: true},
    {id: 'radio.stop', kind: 'action', label: 'radioStop', shared: true},
  ];
  const phone = {controls: [], actions: [], shared: definitions.map(({id}) => ({id, section: 'radio'})),
    iosGaps: [{id: 'radio.stop', state: 'product-hidden', reason: 'Fixture approved to stay hidden.'}]};
  const play = 'PhoneUi.bindRadioPlay().button(preferences) {}';
  const app = (radio, helper = '') => `@main struct FixtureApp: App {
    let preferences = PhonePreferences()
    var body: some Scene {
        WindowGroup { VStack {
            ${radio}
        } }
    }
    ${helper}
}`;
  const phoneUi = `enum PhoneUi: SharedPhoneUiContract {
    static func bindRadioPlay() -> PhoneActionBinding { PhoneActionBinding(SharedPhoneUiDefinition.radioPlay) }
`;
  const generated = renderIOSSharedUi(definitions, phone);
  assert.match(generated, /static func bindRadioStop\(\) -> HiddenPhoneUiBinding<PhoneActionBinding>/);
  const sources = new Map([['SharedPhoneUiContract.swift', generated], ['PhoneUi.swift', phoneUi + '}']]);
  const validate = () => validateIOSRenderedUi(definitions, phone, sources);

  const stop = 'PhoneUi.bindRadioStop().button(preferences) {}';
  sources.set('FixtureApp.swift', app(play + '\n' + stop));
  assert.throws(validate, /Hidden iPhone UI binding radio\.stop is used in FixtureApp\.swift:\d+/);
  sources.set('FixtureApp.swift', app(play + '\n// ' + stop));
  validate();

  const stale = '    static func staleStop() -> PhoneActionBinding { bindRadioStop() }';
  const staleFactory = '    static var stopFactory: () -> PhoneActionBinding { bindRadioStop }';
  const staleArgument = '    static func staleArgument() { useFactory(bindRadioStop) }';
  const factoryHelpers = `
    static func useFactory(_ make: () -> PhoneActionBinding) { _ = make }
    static func useFactory(label: String, make: () -> PhoneActionBinding) { _ = make }
    static func identity(_ make: @escaping () -> PhoneActionBinding) -> () -> PhoneActionBinding { make }`;
  for (const reference of [
    stale.replace('bindRadioStop()', 'Self.bindRadioStop()'),
    stale,
    '    static func qualifiedStop() -> PhoneActionBinding { func bindRadioStop() -> PhoneActionBinding { bindRadioPlay() }; return Self.bindRadioStop() }',
    staleFactory,
    staleFactory.replace('{ bindRadioStop }', '{ get { return bindRadioStop } }'),
    staleFactory.replace('bindRadioStop', 'Self.bindRadioStop'),
    staleFactory.replace('bindRadioStop', 'PhoneUi.bindRadioStop'),
    '    static func makeStop() -> () -> PhoneActionBinding { return bindRadioStop }',
    staleArgument,
    staleArgument.replace('useFactory(bindRadioStop)', 'useFactory(label: "Stop", make: bindRadioStop)'),
    staleArgument.replace('useFactory(bindRadioStop)', 'useFactory(identity((bindRadioStop)))'),
  ]) {
    sources.set('RadioStopExtension.swift', 'extension PhoneUi {\n' + reference + factoryHelpers + '\n}');
    assert.throws(validate, /Hidden iPhone UI binding radio\.stop is used in RadioStopExtension\.swift:2/);
  }

  sources.set('RadioStopExtension.swift', `extension PhoneUi {
    // ${stale}
    // ${staleFactory}
    // ${staleArgument}
    ${factoryHelpers}
    static func visiblePlay() -> PhoneActionBinding { bindRadioPlay() }
    static var visibleFactory: () -> PhoneActionBinding { bindRadioPlay }
    static func bindRadioStop(label: String) -> String { label }
    static func stopLabel() -> String { bindRadioStop(label: "Stop") }
    static func useLabelFactory(_ make: (String) -> String) { _ = make }
    static func visibleArguments() {
        useFactory(bindRadioPlay)
        useLabelFactory(bindRadioStop(label:))
    }
    static func argumentFactory(_ bindRadioStop: @escaping () -> PhoneActionBinding) -> () -> PhoneActionBinding {
        useFactory(label: "Stop", make: identity(bindRadioStop))
        return bindRadioStop
    }
    static var localFactory: () -> PhoneActionBinding {
        let bindRadioStop = bindRadioPlay
        useFactory(bindRadioStop)
        return bindRadioStop
    }
    static func helperFactory() -> () -> PhoneActionBinding {
        func bindRadioStop() -> PhoneActionBinding { bindRadioPlay() }
        _ = bindRadioStop()
        return bindRadioStop
    }
    struct Other {
        static func bindRadioStop() {}
        static func usableStop() { Self.bindRadioStop(); bindRadioStop() }
        static var factory: () -> Void { bindRadioStop }
        static func useFactory(_ make: () -> Void) { _ = make }
        static func usableArgument() { useFactory(bindRadioStop) }
    }
    static func otherStop() { Other.bindRadioStop() }
}`);
  sources.set('FixtureApp.swift', app('playRadio()', 'func playRadio() -> some View { ' + play + ' }'));
  validate();

  sources.set('RadioStopDefinitionExtension.swift', `extension SharedPhoneUiDefinition {
    static var oldStop: PhoneUiDefinition { radioStop }
}`);
  assert.throws(validate, /Hidden iPhone UI definition radio\.stop is used in RadioStopDefinitionExtension\.swift:2/);
  sources.set('RadioStopDefinitionExtension.swift', `extension SharedPhoneUiDefinition {
    static var playDefinition: PhoneUiDefinition { radioPlay }
    static func localDefinition() -> PhoneUiDefinition {
        let radioStop = radioPlay
        return radioStop
    }
    enum Other {
        static let radioStop = 1
        static var stop: Int { radioStop }
    }
}`);
  validate();

  sources.set('PhoneUi.swift', phoneUi + stale + '\n}');
  assert.throws(validate, /Hidden iPhone UI binding radio\.stop is used in PhoneUi\.swift:\d+/);
});

test('iPhone renderer checks resolve cross-file and qualified aliases for an omitted Radio Stop', () => {
  const read = name => JSON.parse(readFileSync(new URL('../shared/data/' + name + '.json', import.meta.url), 'utf8'));
  const definitions = read('ui-contract'), phone = read('phone-ui-contract');
  const sources = readIOSSwiftSources(fileURLToPath(new URL('./ios/Sources', import.meta.url)));
  const omitted = {...phone, iosGaps: [...phone.iosGaps.filter(gap => gap.id !== 'radio.stop'),
    {id: 'radio.stop', state: 'product-hidden', reason: 'Fixture approved to stay hidden.'}]};
  const bindings = sources.get('PhoneUi.swift');
  const radio = sources.get('QuranRadio.swift');
  const binder = /^ +static func bindRadioStop\(\).*\r?\n/m;
  const stop = /^ +if radio.hasSession \{ PhoneUi\.bindRadioStop\(\)\.button\(preferences\) \{ radio.stop\(\) \} \}\r?\n/m;
  if (!phone.iosGaps.some(gap => gap.id === 'radio.stop')) {
    assert.match(bindings, binder);
    assert.match(radio, stop);
  }
  const cleanRadio = radio.replace(stop, '');
  sources.set('PhoneUi.swift', bindings.replace(binder, ''));
  sources.set('QuranRadio.swift', cleanRadio);
  sources.set('SharedPhoneUiContract.swift', renderIOSSharedUi(definitions, omitted));
  const validate = () => validateIOSRenderedUi(definitions, omitted, sources);
  validate();

  sources.set('RadioMetatype.swift', `private func staleID() -> String {
    let definitions = SharedPhoneUiDefinition.self
    return definitions.radioStop.id
}`);
  assert.throws(validate, /Hidden iPhone UI definition radio\.stop is used in RadioMetatype\.swift:3/);
  sources.set('RadioMetatype.swift', `private let definitions = SharedPhoneUiDefinition.self
private let staleID = definitions.radioStop.id`);
  assert.throws(validate, /Hidden iPhone UI definition radio\.stop is used in RadioMetatype\.swift:2/);
  sources.set('RadioMetatype.swift', `private enum UnrelatedDefinition { static let radioStop = "Continue" }
private let definitions = SharedPhoneUiDefinition.self
private let visibleID = definitions.radioPlay.id
private func parameter(_ definitions: UnrelatedDefinition.Type) -> String { definitions.radioStop }
private func local() -> String {
    let definitions = UnrelatedDefinition.self
    return definitions.radioStop
}
private func shadowedReceiver() -> String {
    let SharedPhoneUiDefinition = UnrelatedDefinition.self
    let definitions = SharedPhoneUiDefinition.self
    return definitions.radioStop
}`);
  validate();

  sources.set('RadioProtocol.swift', `import SwiftUI
extension SharedPhoneUiContract {
    static func staleStop(_ preferences: PhonePreferences) -> some View {
        Self.bindRadioStop().button(preferences) {}
    }
}`);
  assert.throws(validate, /Hidden iPhone UI binding radio\.stop is used in RadioProtocol\.swift:4/);
  sources.set('RadioProtocol.swift', `extension SharedPhoneUiContract {
    static func bindRadioTitle() -> String { "Continue" }
    static var title: String { Self.bindRadioTitle() }
    static var play: PhoneActionBinding { Self.bindRadioPlay() }
}`);
  const callableShadows = `extension PhoneUi {
    static func title(bindRadioStop: () -> String) -> String { bindRadioStop() }
    static func localTitle() -> String {
        let bindRadioStop = { "Continue" }
        return bindRadioStop()
    }
}`;
  sources.set('RadioLocal.swift', callableShadows);
  validate();
  for (const stale of [
    'static func stale() -> PhoneActionBinding { bindRadioStop() }',
    'static func stale(bindRadioStop: () -> String) -> PhoneActionBinding { Self.bindRadioStop() }',
    'static func stale(bindRadioStop: () -> String) -> PhoneActionBinding { PhoneUi.bindRadioStop() }',
    'static func stale() { let bindRadioStop = bindRadioStop(); _ = bindRadioStop }',
  ]) {
    sources.set('RadioLocal.swift', callableShadows + '\nextension PhoneUi { ' + stale + ' }');
    assert.throws(validate, /Hidden iPhone UI binding radio\.stop is used in RadioLocal\.swift:8/);
  }
  sources.set('RadioLocal.swift', callableShadows);

  const beforeStop = /^ {16}\.disabled\(audio\.prayer != nil\)\r?$/m;
  assert.match(cleanRadio, beforeStop);
  const staleRadio = cleanRadio.replace(beforeStop, line => line +
    '\n                if radio.hasSession { RadioUI.bindRadioStop().button(preferences) { radio.stop() } }');
  sources.set('QuranRadio.swift', staleRadio);
  sources.set('RadioAliases.swift', 'typealias RadioUI = PhoneUi');
  const hidden = /Hidden iPhone UI binding radio\.stop is used in QuranRadio\.swift:\d+/;
  assert.throws(validate, hidden);
  sources.set('RadioAliases.swift', 'typealias RadioUI = RadioBindings');
  sources.set('RadioBindings.swift', 'typealias RadioBindings = PhoneUi');
  assert.throws(validate, hidden);

  sources.set('QuranRadio.swift', cleanRadio);
  sources.set('RadioPreview.swift', `private let playBinding = RadioUI.bindRadioPlay()
private enum Preview {
    enum RadioUI { static func bindRadioStop() -> Bool { false } }
    static let hasStop = RadioUI.bindRadioStop()
}`);
  validate();

  for (const modifier of ['private ', 'fileprivate ', 'private\n', 'fileprivate\n']) {
    sources.set('RadioAliases.swift', modifier + 'typealias RadioUI = PhoneUi');
    sources.set('RadioPreview.swift', `private enum RadioUI { static func bindRadioStop() -> Bool { false } }
private let hasStop = RadioUI.bindRadioStop()`);
    validate();
    sources.set('RadioAliases.swift', sources.get('RadioAliases.swift') + '\nprivate let stale = RadioUI.bindRadioStop()');
    assert.throws(validate, /Hidden iPhone UI binding radio\.stop is used in RadioAliases\.swift:[23]$/);
  }

  sources.set('QuranRadio.swift', staleRadio.replace('RadioUI.bindRadioStop', 'RadioNamespace.UI.bindRadioStop'));
  sources.set('RadioAliases.swift', 'enum RadioNamespace { typealias UI = PhoneUi }');
  assert.throws(validate, hidden);
  sources.set('QuranRadio.swift', staleRadio);
  sources.set('RadioPaths.swift', 'typealias RadioUI = RadioNamespace.UI');
  assert.throws(validate, hidden);
  sources.set('RadioPaths.swift', 'typealias RadioUI = RadioBindings');
  sources.set('RadioBindings.swift', 'typealias RadioBindings = RadioNamespace.UI');
  assert.throws(validate, hidden);
  sources.delete('RadioPaths.swift');
  sources.delete('RadioBindings.swift');

  sources.set('QuranRadio.swift', cleanRadio);
  sources.set('RadioAliases.swift', `enum RadioNamespace {
    typealias UI = PhoneUi
    static let stale = Self.UI.bindRadioStop()
}`);
  assert.throws(validate, /Hidden iPhone UI binding radio\.stop is used in RadioAliases\.swift:3/);

  sources.set('RadioAliases.swift', 'enum RadioNamespace { typealias UI = PhoneUi }');
  sources.set('RadioPreview.swift', `private typealias VisibleUI = RadioNamespace.UI
private let visible = VisibleUI.bindRadioPlay()
private enum Preview {
    enum RadioNamespace {
        enum UI { static func bindRadioStop() -> Bool { false } }
    }
    typealias LocalUI = RadioNamespace.UI
    static let shadowed = LocalUI.bindRadioStop()
}
private typealias UnrelatedUI = Preview.RadioNamespace.UI
private let unrelated = UnrelatedUI.bindRadioStop()`);
  validate();

  sources.set('RadioAliases.swift', 'private enum RadioNamespace { typealias UI = PhoneUi }');
  sources.set('RadioPreview.swift', `private enum RadioNamespace {
    enum UI { static func bindRadioStop() -> Bool { false } }
}
private typealias LocalUI = RadioNamespace.UI
private let local = LocalUI.bindRadioStop()`);
  validate();
  sources.set('RadioAliases.swift', sources.get('RadioAliases.swift') + '\nprivate let stale = RadioNamespace.UI.bindRadioStop()');
  assert.throws(validate, /Hidden iPhone UI binding radio\.stop is used in RadioAliases\.swift:2/);
  sources.set('RadioAliases.swift', `private enum RadioNamespace { typealias UI = PhoneUi }
private typealias LocalUI = RadioNamespace.UI
private let stale = LocalUI.bindRadioStop()`);
  assert.throws(validate, /Hidden iPhone UI binding radio\.stop is used in RadioAliases\.swift:3/);

  const qualifiedStop = staleRadio.replace('RadioUI.bindRadioStop', 'RadioNamespace.UI.bindRadioStop');
  sources.set('RadioAliases.swift', 'enum RadioNamespace {}');
  sources.set('RadioExtension.swift', 'extension RadioNamespace { typealias UI = PhoneUi }');
  sources.set('QuranRadio.swift', qualifiedStop);
  assert.throws(validate, hidden);
  sources.set('QuranRadio.swift', cleanRadio);
  sources.set('RadioAliases.swift', 'enum RadioNamespace {}\nprivate let stale = RadioNamespace.UI.bindRadioStop()');
  assert.throws(validate, /Hidden iPhone UI binding radio\.stop is used in RadioAliases\.swift:2/);

  sources.set('RadioAliases.swift', 'enum RadioNamespace {}\nprivate let visible = RadioNamespace.UI.bindRadioPlay()');
  validate();
  sources.set('RadioAliases.swift', 'enum RadioNamespace {}');
  sources.set('RadioExtension.swift', 'fileprivate extension RadioNamespace { typealias UI = PhoneUi }\n' +
    'private let stale = RadioNamespace.UI.bindRadioStop()');
  assert.throws(validate, /Hidden iPhone UI binding radio\.stop is used in RadioExtension\.swift:2/);

  sources.set('RadioAliases.swift', `enum RadioNamespace {
    enum PhoneUi { static func bindRadioStop() -> Bool { false } }
}`);
  sources.set('RadioExtension.swift', 'extension RadioNamespace { typealias UI = PhoneUi }');
  sources.set('RadioPreview.swift', 'private let unrelated = RadioNamespace.UI.bindRadioStop()');
  validate();
});

test('iPhone Apply renderer requires an explicit write to the preferences binding', async t => {
  const read = name => JSON.parse(readFileSync(new URL('../shared/data/' + name + '.json', import.meta.url), 'utf8'));
  const definitions = read('ui-contract'), phone = read('phone-ui-contract');
  const sources = readIOSSwiftSources(fileURLToPath(new URL('./ios/Sources', import.meta.url)));
  const settings = sources.get('PhoneSettings.swift');
  const commit = /^ {28}self\.preferences = preview$/m;
  assert.match(settings, commit);
  for (const assignment of [
    '_ = preview',
    'preferences = preview',
    'var preferences = self.preferences\n                            preferences = preview',
    'var (preferences, _) = (self.preferences, false)\n                            preferences = preview',
  ]) {
    sources.set('PhoneSettings.swift', settings.replace(commit, '                            ' + assignment));
    assert.throws(() => validateIOSRenderedUi(definitions, phone, sources),
      /Missing iPhone SwiftUI renderers: .*appearance\.apply/, assignment);
  }
  const apply = /^ {20}case \.appearanceApply:\r?$/m;
  assert.match(settings, apply);
  const captured = settings.replace(apply, '                    case .appearanceApply:\n' +
    '                        var preferences = self.preferences');
  sources.set('PhoneSettings.swift', captured.replace(commit, '                            preferences = preview'));
  assert.throws(() => validateIOSRenderedUi(definitions, phone, sources),
    /Missing iPhone SwiftUI renderers: .*appearance\.apply/);

  for (const assignment of [
    'self.preferences = preview',
    'let original = self.preferences\n                            self.preferences = preview\n' +
    '                            do { var preferences = self.preferences; preferences = original; _ = preferences }',
    '[preview].forEach { _ in return }\n                            self.preferences = preview',
    'var preferences = self.preferences\n                            preferences = preview\n' +
    '                            self.preferences = preview',
    'var (preferences, _) = (self.preferences, false)\n                            preferences = preview\n' +
    '                            self.preferences = preview',
  ]) {
    sources.set('PhoneSettings.swift', settings.replace(commit, '                            ' + assignment));
    validateIOSRenderedUi(definitions, phone, sources);
  }
  for (const [label, assignment] of [
    ['restores the original preferences', 'let original = self.preferences\n' +
      '                            self.preferences = preview\n                            self.preferences = original'],
    ['restores through the implicit receiver', 'let original = self.preferences\n' +
      '                            self.preferences = preview\n                            preferences = original'],
    ['restores a field conditionally', 'let original = self.preferences\n' +
      '                            self.preferences = preview\n' +
      '                            if preview != original { self.preferences.theme = original.theme }'],
    ['restores despite a local preferences shadow', 'let original = self.preferences\n' +
      '                            self.preferences = preview\n' +
      '                            do { let preferences = preview; _ = preferences; self.preferences = original }'],
    ['defers restoring the original preferences', 'let original = self.preferences\n' +
      '                            defer { self.preferences = original }\n                            self.preferences = preview'],
    ['enabled-tap early exit', 'guard draft == nil else { return }\n                            self.preferences = preview'],
    ['conditional early exit', 'if draft != nil { return }\n                            self.preferences = preview'],
    ['release path', '#if DEBUG\n                            self.preferences = preview\n                            #endif'],
    ['captured preview', 'let preview = self.preferences\n                            self.preferences = preview'],
    ['tuple-bound preview', 'let (preview, _) = (self.preferences, false)\n                            self.preferences = preview'],
  ]) {
    await t.test(label, () => {
      sources.set('PhoneSettings.swift', settings.replace(commit, '                            ' + assignment));
      assert.throws(() => validateIOSRenderedUi(definitions, phone, sources),
        /Missing iPhone SwiftUI renderers: .*appearance\.apply/, assignment);
    });
  }
  const action = 'PhoneUi.bindAppearanceApply().button(preferences) {';
  assert.ok(settings.includes(action));
  const form = /^( {8}let ink = PhoneAppearance\..*\r?\n) {8}Form \{/m;
  const declaration = /^ {8}let current = selection\r?\n {8}let preview = appearance\(current\)$/m;
  assert.match(settings, form);
  assert.match(settings, declaration);
  await t.test('shadowed staged preview in the Apply row', () => {
    for (const binding of [
      'let preview = self.preferences',
      'let (preview, _) = (self.preferences, false)',
      'let (_, preview) = (false, self.preferences)',
    ]) {
      sources.set('PhoneSettings.swift', settings.replace(apply, '                    case .appearanceApply:\n' +
        '                        ' + binding));
      assert.throws(() => validateIOSRenderedUi(definitions, phone, sources),
        /Missing iPhone SwiftUI renderers: .*appearance\.apply/, binding);
    }
    sources.set('PhoneSettings.swift', settings.replace(form,
      '$1        guard let preview = Optional(self.preferences) else { fatalError() }\n        return Form {'));
    assert.throws(() => validateIOSRenderedUi(definitions, phone, sources),
      /Missing iPhone SwiftUI renderers: .*appearance\.apply/);
  });
  await t.test('staged preview keeps its definition-time current selection', () => {
    const localCurrent = settings.replace(apply, '                    case .appearanceApply:\n' +
      '                        let current = self.preferences');
    sources.set('PhoneSettings.swift', localCurrent.replace(action, action.replace('preferences', 'current')));
    validateIOSRenderedUi(definitions, phone, sources);

    sources.set('PhoneSettings.swift', settings.replace(declaration,
      '        let current = self.selection\n        let preview = self.appearance(current)'));
    validateIOSRenderedUi(definitions, phone, sources);
  });
  await t.test('staged preview calls the editor method', () => {
    const shadowed = settings.replace(declaration,
      '        func appearance(_ current: AppearanceDraft) -> PhonePreferences { self.preferences }\n$&')
      .replace(form, '$1        return Form {');
    sources.set('PhoneSettings.swift', shadowed);
    assert.throws(() => validateIOSRenderedUi(definitions, phone, sources),
      /Missing iPhone SwiftUI renderers: .*appearance\.apply/);
    sources.set('PhoneSettings.swift', shadowed.replace('let preview = appearance(current)',
      'let preview = self.appearance(current)'));
    validateIOSRenderedUi(definitions, phone, sources);
  });
  sources.set('PhoneSettings.swift', settings.replace(action, action + ' [preview = self.preferences] in'));
  assert.throws(() => validateIOSRenderedUi(definitions, phone, sources),
    /Missing iPhone SwiftUI renderers: .*appearance\.apply/);
  for (const capture of [
    '[preview] in',
    '[alreadyApplied = preview == self.preferences] in\n                            _ = alreadyApplied',
  ]) {
    sources.set('PhoneSettings.swift', settings.replace(action, action + ' ' + capture));
    validateIOSRenderedUi(definitions, phone, sources);
  }

  const gate = /^ {24}\}\.disabled\(draft == nil\)$/m;
  assert.match(settings, gate);
  const section = /^ {12}\}(\r?\n {12}Section\(preferences.text\("homeLayout"\)\) \{)$/m;
  const formEnd = /^ {8}\}(\r?\n {8}\.scrollContentBackground\(\.hidden\)\r?\n {8}\.background \{\r?\n {12}PhoneBackdrop)/m;
  for (const [label, target, replacement] of [
    ['always disabled', gate, '                        }.disabled(true)'],
    ['disabled with a draft', gate, '                        }.disabled(draft != nil)'],
    ['missing draft gate', gate, '                        }'],
    ['added permanent disable', gate, '$&.disabled(true)'],
    ['button ignores taps', gate, '$&.allowsHitTesting(false)'],
    ['button ignores taps with a draft', gate, '$&.allowsHitTesting(draft == nil)'],
    ['button hit testing alone does not supply the disabled draft gate', gate,
      '                        }.allowsHitTesting(draft != nil)'],
    ['section disabled', section, '            }.disabled(true)$1'],
    ['section disabled with a draft', section, '            }.disabled(draft != nil)$1'],
    ['section disablement is unproven', section, '            }.disabled(importingPalette)$1'],
    ['section ignores taps with a draft', section, '            }.allowsHitTesting(draft == nil)$1'],
    ['section hit testing is unproven', section, '            }.allowsHitTesting(importingPalette)$1'],
    ['form disabled', formEnd, '        }.disabled(true)$1'],
    ['form disabled with a draft', formEnd, '        }.disabled(draft != nil)$1'],
  ]) {
    await t.test(label, () => {
      assert.match(settings, target);
      sources.set('PhoneSettings.swift', settings.replace(target, replacement));
      assert.throws(() => validateIOSRenderedUi(definitions, phone, sources),
        /Missing iPhone SwiftUI renderers: .*appearance\.apply/, label);
    });
  }
  sources.set('PhoneSettings.swift', settings.replace(apply, '                    case .appearanceApply:\n' +
    '                        var draft: AppearanceDraft? = nil'));
  assert.throws(() => validateIOSRenderedUi(definitions, phone, sources),
    /Missing iPhone SwiftUI renderers: .*appearance\.apply/);

  sources.set('PhoneSettings.swift', settings.replace(gate,
    '                        }.disabled((nil == self.draft)).padding(.horizontal)'));
  validateIOSRenderedUi(definitions, phone, sources);

  await t.test('inherits an equivalent gate on the actual Apply path', () => {
    const fromSection = settings.replace(section, '            }.disabled(draft == nil)$1');
    const fromForm = settings.replace(formEnd, '        }.disabled(nil == self.draft)$1');
    for (const source of [fromSection, fromSection.replace(gate, '                        }'),
      fromForm.replace(gate, '                        }')]) {
      sources.set('PhoneSettings.swift', source);
      validateIOSRenderedUi(definitions, phone, sources);
    }
  });
  await t.test('allows staged taps through the button and its ancestors', () => {
    const hitTesting = [
      settings.replace(gate, '$&.allowsHitTesting(true)'),
      settings.replace(gate, '$&.allowsHitTesting(draft != nil)'),
      settings.replace(section, '            }.allowsHitTesting((nil != self.draft))$1'),
      settings.replace(formEnd, '        }.allowsHitTesting(draft != nil)$1'),
    ];
    for (const source of hitTesting) {
      assert.notEqual(source, settings);
      sources.set('PhoneSettings.swift', source);
      validateIOSRenderedUi(definitions, phone, sources);
    }
  });
  await t.test('does not apply disablement from the sibling section', () => {
    const sibling = /^ {12}\}(\r?\n {12}if let finish \{ Button\(preferences.text\("setup_finish"\), action: finish\) \})$/m;
    assert.match(settings, sibling);
    sources.set('PhoneSettings.swift', settings.replace(sibling,
      '            }.disabled(importingPalette).allowsHitTesting(draft == nil)$1'));
    validateIOSRenderedUi(definitions, phone, sources);
  });
});

test('iPhone renderer checks reject references to removed generated Appearance enum cases', () => {
  const read = name => JSON.parse(readFileSync(new URL('../shared/data/' + name + '.json', import.meta.url), 'utf8'));
  const definitions = read('ui-contract'), phone = read('phone-ui-contract');
  const hiddenPresets = {...phone, iosGaps: [...phone.iosGaps,
    {id: 'appearance.presets', state: 'product-hidden', reason: 'Fixture approved to stay hidden.'}]};
  const sources = readIOSSwiftSources(fileURLToPath(new URL('./ios/Sources', import.meta.url)));
  const bindings = sources.get('PhoneUi.swift');
  const binder = /^ +static func bindAppearancePresets\(\).*\r?\n/m;
  assert.match(bindings, binder);
  sources.set('PhoneUi.swift', bindings.replace(binder, ''));

  const settings = sources.get('PhoneSettings.swift');
  const presetsRail = /^ {4}private func presetRail\(current: AppearanceDraft\)[\s\S]*?^ {4}\}\r?\n/m;
  const presetsCase = /^ {20}case \.appearancePresets:\r?\n {24}presetRail\(current: current\)\r?\n/m;
  assert.match(settings, presetsRail);
  assert.match(settings, presetsCase);
  const withoutRail = settings.replace(presetsRail, '');
  sources.set('PhoneSettings.swift', withoutRail.replace(presetsCase,
    '                    case .appearancePresets:\n                        EmptyView()\n'));
  const unknown = /Unknown iPhone UI case SharedPhoneAppearanceRow\.appearancePresets in PhoneSettings\.swift:\d+/;
  assert.throws(() => validateIOSRenderedUi(definitions, hiddenPresets, sources), unknown);
  sources.set('PhoneSettings.swift', withoutRail.replace(presetsCase,
    '                    case .appearanceApply, SharedPhoneAppearanceRow.appearancePresets:\n' +
    '                        EmptyView()\n'));
  assert.throws(() => validateIOSRenderedUi(definitions, hiddenPresets, sources), unknown);

  const withoutPresets = withoutRail.replace(presetsCase, '                    // case .appearancePresets:\n');
  const removedReference = 'private let removedPresets: SharedPhoneAppearanceRow = .appearancePresets';
  for (const reference of [
    'private let removedPresets = SharedPhoneAppearanceRow.appearancePresets',
    removedReference,
    'private let removedPresets: SharedPhoneAppearanceRow?\n    = .appearancePresets',
    'extension SharedPhoneAppearanceRow { static var removedPresets: Self { Self.appearancePresets } }',
  ]) {
    sources.set('PhoneSettings.swift', withoutPresets + '\n' + reference + '\n');
    assert.throws(() => validateIOSRenderedUi(definitions, hiddenPresets, sources), unknown);
  }

  sources.set('PhoneSettings.swift', withoutPresets + '\n// ' + removedReference + '\n' +
    'private let appearanceRowType = SharedPhoneAppearanceRow.self\n' +
    'private let customizeRow: SharedPhoneCustomizeRow = .appearanceTheme\n' +
    'extension SharedPhoneAppearanceRow { static var firstRow: Self { .appearanceApply } }\n' +
    'private let firstAppearanceRow = SharedPhoneAppearanceRow.firstRow\n');
  validateIOSRenderedUi(definitions, hiddenPresets, sources);

  const hiddenBackground = {...phone, iosGaps: [...phone.iosGaps,
    {id: 'appearance.background', state: 'product-hidden', reason: 'Fixture approved to stay hidden.'}]};
  const customizeSources = new Map([['Appearance.swift',
    'private let removedBackground = SharedPhoneCustomizeRow.appearanceBackground\n']]);
  assert.throws(() => validateIOSRenderedUi(definitions, hiddenBackground, customizeSources),
    /Unknown iPhone UI case SharedPhoneCustomizeRow\.appearanceBackground in Appearance\.swift:1/);
});

function hiddenAdvancedFixture() {
  const read = name => JSON.parse(readFileSync(new URL('../shared/data/' + name + '.json', import.meta.url), 'utf8'));
  const definitions = read('ui-contract'), phone = read('phone-ui-contract');
  const id = 'appearance.advanced';
  const hiddenAdvanced = {...phone, iosGaps: [...phone.iosGaps.filter(gap => gap.id !== id),
    {id, state: 'product-hidden', reason: 'Fixture approved to stay hidden.'}]};
  const sources = readIOSSwiftSources(fileURLToPath(new URL('./ios/Sources', import.meta.url)));
  const bindings = sources.get('PhoneUi.swift');
  const settings = sources.get('PhoneSettings.swift');
  const binder = /^ {4}static func bindAppearanceAdvanced\(\)[\s\S]*?^ {4}\}\r?\n/m;
  const advancedCase = /^ {20}case \.appearanceAdvanced:\r?\n[\s\S]*?^ {24}\}\r?\n/m;
  let inlineCustomize = settings;
  if (effectivePhoneGaps(phone, 'ios').some(gap => gap.id === id)) {
    assert.doesNotMatch(bindings, binder);
    assert.doesNotMatch(settings, advancedCase);
  } else {
    const appearanceLoop = '                ForEach(SharedPhoneAppearanceRow.allCases';
    assert.match(bindings, binder);
    assert.match(settings, advancedCase);
    assert.ok(settings.includes(appearanceLoop));
    sources.set('PhoneUi.swift', bindings.replace(binder, ''));
    inlineCustomize = settings.replace(advancedCase, '').replace(appearanceLoop,
      '                ForEach(SharedPhoneCustomizeRow.allCases, id: \\.self) { item in\n' +
      '                    customizeRail(item, current: current, ground: previewGround)\n' +
      '                }\n' + appearanceLoop);
  }
  sources.set('PhoneSettings.swift', inlineCustomize);
  validateIOSRenderedUi(definitions, hiddenAdvanced, sources);
  return {definitions, hiddenAdvanced, sources, inlineCustomize};
}

test('iPhone renderer checks resolve same-file typealiases for hidden Appearance rows', () => {
  const {definitions, hiddenAdvanced, sources} = hiddenAdvancedFixture();
  const generated = renderIOSSharedUi(definitions, hiddenAdvanced);
  assert.doesNotMatch(generated, /case appearanceAdvanced\b/);
  sources.set('SharedPhoneUiContract.swift', generated);
  const validate = () => validateIOSRenderedUi(definitions, hiddenAdvanced, sources);
  validate();
  const alias = 'private typealias Row = SharedPhoneAppearanceRow';
  for (const declaration of [
    'private let row: Row = .appearanceAdvanced',
    'private let row = Row.appearanceAdvanced',
    'private func choose(_ row: Row) {}; private func stale() { choose(.appearanceAdvanced) }',
    'private typealias Alias = Row; private let row: Alias? = .some(.appearanceAdvanced)',
  ]) {
    sources.set('AppearanceAlias.swift', alias + '\n' + declaration);
    assert.throws(validate, /Unknown iPhone UI case SharedPhoneAppearanceRow\.appearanceAdvanced in AppearanceAlias\.swift:2/);
  }
  sources.set('AppearanceAlias.swift', alias + '\n' + `private let visible: Row = .appearancePresets
private enum Other {
    enum OtherRow { case appearanceAdvanced }
    typealias Row = OtherRow
    static let alternate: Row = .appearanceAdvanced
}
private enum Nested {
    enum Row { case appearanceAdvanced }
    static let alternate: Row = .appearanceAdvanced
}`);
  validate();
});

test('iPhone renderer checks preserve optional and nested enum scope for hidden Appearance rows', async t => {
  const {definitions, hiddenAdvanced, sources} = hiddenAdvancedFixture();
  const generated = renderIOSSharedUi(definitions, hiddenAdvanced);
  assert.doesNotMatch(generated, /case appearanceAdvanced\b/);
  sources.set('SharedPhoneUiContract.swift', generated);
  const validate = () => validateIOSRenderedUi(definitions, hiddenAdvanced, sources);
  validate();

  await t.test('hidden enum value wrapped in some', () => {
    for (const source of [
      'private let wrapped: SharedPhoneAppearanceRow? = .some(.appearanceAdvanced)',
      'private let wrapped: Optional<SharedPhoneAppearanceRow> = Optional.some(.appearanceAdvanced)',
      'private let wrapped: SharedPhoneAppearanceRow? = Optional<SharedPhoneAppearanceRow>.some(.appearanceAdvanced)',
      'private let wrapped: Swift.Optional<SharedPhoneAppearanceRow> = Swift.Optional(.appearanceAdvanced)',
      'private let wrapped: SharedPhoneAppearanceRow?? = .some(.some(.appearanceAdvanced))',
      'private let wrapped: [SharedPhoneAppearanceRow]? = .some([.appearanceAdvanced])',
    ]) {
      sources.set('AdvancedReferences.swift', source);
      assert.throws(validate, /Unknown iPhone UI case SharedPhoneAppearanceRow\.appearanceAdvanced in AdvancedReferences\.swift:1/, source);
    }
  });
  await t.test('unrelated nested enum with the same name', () => {
    sources.set('AdvancedReferences.swift', `private enum Other {
    enum SharedPhoneAppearanceRow { case appearanceAdvanced }
}
private let unrelated = Other.SharedPhoneAppearanceRow.appearanceAdvanced
private let unrelatedWrapped: Other.SharedPhoneAppearanceRow? = .some(.appearanceAdvanced)
private let visible: SharedPhoneAppearanceRow? = .some(.appearancePresets)
private let explicit = Optional<Other.SharedPhoneAppearanceRow>.some(.appearanceAdvanced)
private let visibleExplicit: SharedPhoneAppearanceRow? = Optional<SharedPhoneAppearanceRow>.some(.appearancePresets)
private let missing: Optional<SharedPhoneAppearanceRow> = .none
private let nested: SharedPhoneAppearanceRow?? = .some(.none)
private enum OtherRow { case appearanceAdvanced }
private func map(_ row: OtherRow) -> SharedPhoneAppearanceRow? { .some(.appearancePresets) }
private let mapped: SharedPhoneAppearanceRow? = map(.appearanceAdvanced)`);
    assert.doesNotThrow(validate);
  });
});

test('iPhone renderer checks scope same-file calls and nested enum names', async t => {
  const {definitions, hiddenAdvanced, sources} = hiddenAdvancedFixture();
  sources.set('SharedPhoneUiContract.swift', renderIOSSharedUi(definitions, hiddenAdvanced));
  const validate = () => validateIOSRenderedUi(definitions, hiddenAdvanced, sources);
  validate();
  await t.test('typed argument to a same-file function', () => {
    sources.set('AppearanceScope.swift', `private func takeRow(_ row: SharedPhoneAppearanceRow) { _ = row }
private func stale() { takeRow(.appearanceAdvanced) }`);
    assert.throws(validate, /Unknown iPhone UI case SharedPhoneAppearanceRow\.appearanceAdvanced in AppearanceScope\.swift:2/);
    sources.set('AppearanceScope.swift', `private func takeRow(item row: SharedPhoneAppearanceRow?) { _ = row }
private func stale() { takeRow(item: .some(.appearanceAdvanced)) }`);
    assert.throws(validate, /Unknown iPhone UI case SharedPhoneAppearanceRow\.appearanceAdvanced in AppearanceScope\.swift:2/);
  });
  await t.test('nested enum visible within its enclosing type', () => {
    const other = `private enum Other {
    enum SharedPhoneAppearanceRow { case local, appearanceAdvanced }
    static let row = SharedPhoneAppearanceRow.local
    static let advanced = SharedPhoneAppearanceRow.appearanceAdvanced
    static let typed: SharedPhoneAppearanceRow = .appearanceAdvanced
}`;
    sources.set('AppearanceScope.swift', other);
    assert.doesNotThrow(validate);
    sources.set('AppearanceScope.swift', other + '\nprivate let stale = SharedPhoneAppearanceRow.appearanceAdvanced');
    assert.throws(validate, /Unknown iPhone UI case SharedPhoneAppearanceRow\.appearanceAdvanced in AppearanceScope\.swift:7/);
  });
  await t.test('visible cases and unresolved overloads', () => {
    sources.set('AppearanceScope.swift', `private enum OtherRow { case appearanceAdvanced }
private func takeRow(_ row: SharedPhoneAppearanceRow) { _ = row }
private func overloaded(_ row: SharedPhoneAppearanceRow) { _ = row }
private func overloaded(_ row: OtherRow) { _ = row }
private func visible() { takeRow(.appearancePresets); overloaded(.appearanceAdvanced) }
private func shadowed(_ takeRow: (OtherRow) -> Void) { takeRow(.appearanceAdvanced) }
private func shadowedLocal() {
    let takeRow: (OtherRow) -> Void = { _ in }
    takeRow(.appearanceAdvanced)
}
private func shadowedClosure() {
    let closures: [(OtherRow) -> Void] = [{ _ in }]
    closures.forEach { takeRow in takeRow(.appearanceAdvanced) }
}`);
    assert.doesNotThrow(validate);
    sources.set('AppearanceScope.swift', `enum AlternateRow { case appearanceAdvanced }
func choose(_ row: SharedPhoneAppearanceRow) { _ = row }
private func selected() { choose(.appearanceAdvanced) }`);
    sources.set('OtherAppearance.swift', 'func choose(_ row: AlternateRow) { _ = row }');
    assert.doesNotThrow(validate);
  });
});

test('iPhone renderer checks reject references to deleted shared controls', async t => {
  const {definitions, hiddenAdvanced, sources} = hiddenAdvancedFixture();
  const id = 'appearance.advanced';
  const retained = definitions.filter(control => control.id !== id);
  const phone = {...hiddenAdvanced,
    shared: hiddenAdvanced.shared.filter(binding => binding.id !== id),
    iosGaps: hiddenAdvanced.iosGaps.filter(gap => gap.id !== id),
  };
  const generated = renderIOSSharedUi(retained, phone);
  assert.doesNotMatch(generated, /appearanceAdvanced|bindAppearanceAdvanced/);
  sources.set('SharedPhoneUiContract.swift', generated);
  const validate = () => validateIOSRenderedUi(retained, phone, sources);
  validate();

  const stale = 'private let stale = SharedPhoneUiDefinition.appearanceAdvanced';
  sources.set('RetiredDefinition.swift', stale);
  assert.throws(validate, /Unknown iPhone UI definition SharedPhoneUiDefinition\.appearanceAdvanced in RetiredDefinition\.swift:1/);
  await t.test('appearance row', () => {
    sources.set('RetiredDefinition.swift', 'private let stale = SharedPhoneAppearanceRow.appearanceAdvanced');
    assert.throws(validate, /Unknown iPhone UI case SharedPhoneAppearanceRow\.appearanceAdvanced in RetiredDefinition\.swift:1/);
  });
  await t.test('appearance row qualified through Self', () => {
    sources.set('RetiredDefinition.swift',
      'extension SharedPhoneAppearanceRow { static var obsolete: Self { Self.appearanceAdvanced } }');
    assert.throws(validate, /Unknown iPhone UI case SharedPhoneAppearanceRow\.appearanceAdvanced in RetiredDefinition\.swift:1/);
  });
  await t.test('customize row', () => {
    sources.set('RetiredDefinition.swift', 'private let stale = SharedPhoneCustomizeRow.appearanceAdvanced');
    assert.throws(validate, /Unknown iPhone UI case SharedPhoneCustomizeRow\.appearanceAdvanced in RetiredDefinition\.swift:1/);
  });
  await t.test('phone binder', () => {
    sources.set('RetiredDefinition.swift', 'private let stale = PhoneUi.bindAppearanceAdvanced()');
    assert.throws(validate, /Unknown iPhone UI binding PhoneUi\.bindAppearanceAdvanced in RetiredDefinition\.swift:1/);
  });
  await t.test('protocol binder', () => {
    sources.set('RetiredDefinition.swift',
      'extension SharedPhoneUiContract { static func stale() -> PhoneActionBinding { Self.bindAppearanceAdvanced() } }');
    assert.throws(validate,
      /Unknown iPhone UI binding SharedPhoneUiContract\.bindAppearanceAdvanced in RetiredDefinition\.swift:1/);
  });
  await t.test('shorthand initializer', () => {
    sources.set('RetiredDefinition.swift', 'private let row: SharedPhoneAppearanceRow = .appearanceAdvanced');
    assert.throws(validate, /Unknown iPhone UI case SharedPhoneAppearanceRow\.appearanceAdvanced in RetiredDefinition\.swift:1/);
  });
  await t.test('other typed shorthand', () => {
    for (const source of [
      'private let rows: [SharedPhoneAppearanceRow] = [.appearanceAdvanced]',
      'private func fallback() -> SharedPhoneAppearanceRow? { .appearanceAdvanced }',
      'extension SharedPhoneAppearanceRow { static var obsolete: Self { .appearanceAdvanced } }',
      'private func matches(_ row: SharedPhoneAppearanceRow) -> Bool { row == .appearanceAdvanced }',
      'private func matches(_ row: SharedPhoneAppearanceRow) -> Bool { if case .appearanceAdvanced = row { return true }; return false }',
      'private func matches(_ row: SharedPhoneAppearanceRow) -> Bool { switch row { case .appearanceAdvanced: true; default: false } }',
      'private func edited() -> SharedPhoneAppearanceRow { var row: SharedPhoneAppearanceRow = .appearancePresets; row = .appearanceAdvanced; return row }',
    ]) {
      sources.set('RetiredDefinition.swift', source);
      assert.throws(validate, /Unknown iPhone UI case SharedPhoneAppearanceRow\.appearanceAdvanced in RetiredDefinition\.swift:1/, source);
    }
  });

  sources.set('RetiredDefinition.swift', `// ${stale}
private let presets = SharedPhoneUiDefinition.appearancePresets
private let helper = SharedPhoneUiDefinition.presetsForPreview()
private let previewPage = SharedPhoneUiDefinition.Preview.appearanceAdvanced
private let unrelated = Other.SharedPhoneUiDefinition.appearanceAdvanced
private let definitionType: SharedPhoneUiDefinition.Type = SharedPhoneUiDefinition.self
private let appearanceRows: SharedPhoneAppearanceRow.AllCases = SharedPhoneAppearanceRow.allCases
private let customizeRows = SharedPhoneCustomizeRow.allCases
private let appearanceType: SharedPhoneAppearanceRow.Type = SharedPhoneAppearanceRow.self
private let customizeType: SharedPhoneCustomizeRow.Type = SharedPhoneCustomizeRow.self
private let appearanceHelper = SharedPhoneAppearanceRow.firstRow
private let customizeHelper = SharedPhoneCustomizeRow.initialRow
private let inferredAppearance: SharedPhoneAppearanceRow = .appearancePresets
private let inferredCustomize: SharedPhoneCustomizeRow = .appearanceTheme
private let inferredHelper: SharedPhoneAppearanceRow = .firstRow
private let optionalRow: SharedPhoneAppearanceRow? = .none
private func hasRow(_ row: SharedPhoneAppearanceRow?) -> Bool {
    switch row {
    case .some: true
    case .none: false
    }
}
private let nativeHelper = PhoneUi.bindPreview()
private let nativeExtension = PhoneUi.bindPreviewFromExtension()
private let generatedBinder = PhoneUi.bindAppearancePresets()
private enum Other {
    enum SharedPhoneUiDefinition { static let appearanceAdvanced = 1 }
    enum SharedPhoneAppearanceRow {
        case appearanceAdvanced
        static var inferredRow: Self { Self.appearanceAdvanced }
    }
    enum SharedPhoneCustomizeRow { case appearanceAdvanced }
    enum PhoneUi { static func bindAppearanceAdvanced() -> Int { 1 } }
}
private let otherAppearance = Other.SharedPhoneAppearanceRow.appearanceAdvanced
private let otherShorthand: Other.SharedPhoneAppearanceRow = .appearanceAdvanced
private let otherCustomize = Other.SharedPhoneCustomizeRow.appearanceAdvanced
private let otherBinder = Other.PhoneUi.bindAppearanceAdvanced()`);
  sources.set('DefinitionHelpers.swift', `extension SharedPhoneUiDefinition {
    static func presetsForPreview() -> PhoneUiDefinition { appearancePresets }
    enum Preview { static let appearanceAdvanced = 1 }
}
extension SharedPhoneAppearanceRow { static var firstRow: Self { Self.appearancePresets } }
extension SharedPhoneCustomizeRow { static var initialRow: Self { .appearanceTheme } }
extension PhoneUi { static func bindPreviewFromExtension() -> PhoneChoiceBinding { bindAppearancePresets() } }`);
  sources.set('PhoneUi.swift', sources.get('PhoneUi.swift').replace(
    'enum PhoneUi: SharedPhoneUiContract {',
    'enum PhoneUi: SharedPhoneUiContract {\n' +
    '    static func bindPreview() -> PhoneChoiceBinding { bindAppearancePresets() }'));
  validate();
});

test('iPhone renderer checks reject removed Appearance cases in typed array literals', () => {
  const {definitions, hiddenAdvanced, sources, inlineCustomize} = hiddenAdvancedFixture();
  const stale = 'private let stale: [SharedPhoneAppearanceRow] = [.appearanceAdvanced]';
  for (const initializer of [
    stale,
    'private let stale: Array<SharedPhoneAppearanceRow> = [.appearanceAdvanced]',
    'private let stale: [[SharedPhoneAppearanceRow]] = [[],\n    [.appearancePresets, .appearanceAdvanced],\n]',
    'private let stale: [Array<SharedPhoneAppearanceRow>] = [[.appearanceAdvanced]]',
    'private let stale: Array<[SharedPhoneAppearanceRow]> = [[.appearanceAdvanced]]',
    'private let stale: Swift.Array<Array<SharedPhoneAppearanceRow>>? = [[.appearanceAdvanced]]',
  ]) {
    sources.set('PhoneSettings.swift', inlineCustomize + '\n' + initializer + '\n');
    assert.throws(() => validateIOSRenderedUi(definitions, hiddenAdvanced, sources),
      /Unknown iPhone UI case SharedPhoneAppearanceRow\.appearanceAdvanced in PhoneSettings\.swift:\d+/);
  }

  sources.set('PhoneSettings.swift', inlineCustomize + '\n' + [
    '// ' + stale,
    'private enum OtherRow { case appearanceAdvanced }',
    'private func appearanceRow(_ other: OtherRow) -> SharedPhoneAppearanceRow { .appearancePresets }',
    'private let visibleRows: [SharedPhoneAppearanceRow] = [.appearancePresets, .appearanceApply]',
    'private let visibleGeneric: Array<SharedPhoneAppearanceRow> = [.appearanceApply]',
    'private let otherRows: [[OtherRow]] = [[.appearanceAdvanced]]',
    'private let otherGeneric: Array<[OtherRow]> = [[.appearanceAdvanced]]',
    'private let adapted: [SharedPhoneAppearanceRow] = [appearanceRow(.appearanceAdvanced)]',
    'private let mapped: [SharedPhoneAppearanceRow] = [.appearanceAdvanced].map(appearanceRow)',
    'private let mappedGeneric: Array<SharedPhoneAppearanceRow> = [.appearanceAdvanced].map(appearanceRow)',
    'private struct OtherCollection<Element>: ExpressibleByArrayLiteral { init(arrayLiteral: OtherRow...) {} }',
    'private let wrapped: OtherCollection<SharedPhoneAppearanceRow> = [.appearanceAdvanced]',
  ].join('\n') + '\n');
  validateIOSRenderedUi(definitions, hiddenAdvanced, sources);
});

test('iPhone renderer checks reject removed Appearance cases in typed result bodies', () => {
  const {definitions, hiddenAdvanced, sources, inlineCustomize} = hiddenAdvancedFixture();
  const stale = 'extension SharedPhoneAppearanceRow { static var firstRow: Self { .appearanceAdvanced } }';
  for (const result of [
    stale,
    'private var firstRow: SharedPhoneAppearanceRow { get { return (.appearanceAdvanced) } }',
    'private func firstRow() -> SharedPhoneAppearanceRow { return .appearanceAdvanced }',
    'extension SharedPhoneAppearanceRow { static func firstRow() throws -> Self { .appearanceAdvanced } }',
    'private func firstRows() -> Array<SharedPhoneAppearanceRow> { [.appearanceAdvanced] }',
    'private func firstRow(_ advanced: Bool) -> SharedPhoneAppearanceRow {\n' +
      '    if advanced { return .appearanceAdvanced }\n' +
      '    return .appearancePresets\n}',
    'private func firstRow(_ advanced: Bool) -> SharedPhoneAppearanceRow {\n' +
      '    if advanced { return .appearancePresets } else { return .appearanceAdvanced }\n}',
    'private func firstRow(_ advanced: Bool, _ ready: Bool) -> SharedPhoneAppearanceRow {\n' +
      '    guard advanced,\n        ready else { return .appearanceAdvanced }\n' +
      '    return .appearancePresets\n}',
    'private func firstRow(_ advanced: Bool) -> SharedPhoneAppearanceRow {\n' +
      '    switch advanced {\n' +
      '    case true: return .appearanceAdvanced\n' +
      '    case false: return .appearancePresets\n' +
      '    }\n}',
    'private func firstRow(_ advanced: Bool) -> SharedPhoneAppearanceRow {\n' +
      '    search: for selected in [advanced] { if selected { return .appearanceAdvanced } }\n' +
      '    return .appearancePresets\n}',
    'private func firstRow(_ advanced: Bool) -> SharedPhoneAppearanceRow {\n' +
      '    repeat { if advanced { return .appearanceAdvanced } }\n    while false\n' +
      '    return .appearancePresets\n}',
    'private enum SelectionError: Error { case rejected }\n' +
      'private func firstRow(_ advanced: Bool) -> SharedPhoneAppearanceRow {\n' +
      '    do { if advanced { throw SelectionError.rejected } } catch { return .appearanceAdvanced }\n' +
      '    return .appearancePresets\n}',
  ]) {
    sources.set('PhoneSettings.swift', inlineCustomize + '\n' + result + '\n');
    assert.throws(() => validateIOSRenderedUi(definitions, hiddenAdvanced, sources),
      /Unknown iPhone UI case SharedPhoneAppearanceRow\.appearanceAdvanced in PhoneSettings\.swift:\d+/);
  }

  sources.set('PhoneSettings.swift', inlineCustomize + '\n' + [
    '// ' + stale,
    'private enum OtherRow { case appearanceAdvanced; static var firstRow: Self { .appearanceAdvanced } }',
    'private func choose(_ other: () -> OtherRow) -> SharedPhoneAppearanceRow { .appearanceApply }',
    'private var firstRow: SharedPhoneAppearanceRow { choose { return .appearanceAdvanced } }',
    'private func firstRows() -> [SharedPhoneAppearanceRow] { [.appearanceAdvanced].map { (_: OtherRow) in .appearanceApply } }',
    'extension SharedPhoneAppearanceRow { static func visibleRow() -> Self { return .appearancePresets } }',
    'private func matches(_ choice: () -> OtherRow) -> Bool { _ = choice(); return false }',
    'private func branchWithOtherReturns(_ advanced: Bool) -> SharedPhoneAppearanceRow {',
    '    if advanced && matches({ return .appearanceAdvanced }) {',
    '        func other() -> OtherRow { return .appearanceAdvanced }',
    '        _ = other()',
    '        return choose { return .appearanceAdvanced }',
    '    }',
    '    return .appearancePresets',
    '}',
  ].join('\n') + '\n');
  validateIOSRenderedUi(definitions, hiddenAdvanced, sources);

  const generated = renderIOSSharedUi(definitions, hiddenAdvanced);
  const declaration = 'enum SharedPhoneAppearanceRow: CaseIterable, Hashable {';
  assert.ok(generated.includes(declaration));
  sources.set('SharedPhoneUiContract.swift', generated.replace(declaration,
    declaration + '\n    static var firstRow: Self { .appearanceAdvanced }'));
  assert.throws(() => validateIOSRenderedUi(definitions, hiddenAdvanced, sources),
    /Unknown iPhone UI case SharedPhoneAppearanceRow\.appearanceAdvanced in SharedPhoneUiContract\.swift:\d+/);
});

test('iPhone renderer checks reject removed Appearance cases in typed conditional results', () => {
  const {definitions, hiddenAdvanced, sources, inlineCustomize} = hiddenAdvancedFixture();
  const stale = 'private func firstRow(_ advanced: Bool) -> SharedPhoneAppearanceRow {\n' +
    '    advanced ? .appearanceAdvanced : .appearancePresets\n}';
  for (const result of [
    stale,
    'private func firstRow(_ advanced: Bool) -> SharedPhoneAppearanceRow {\n' +
      '    return advanced ? .appearancePresets : .appearanceAdvanced\n}',
    'private func firstRow(_ advanced: Bool, _ ready: Bool) -> SharedPhoneAppearanceRow {\n' +
      '    advanced ? ready ? .appearanceAdvanced : .appearanceApply : .appearancePresets\n}',
    'private func firstRow(_ advanced: Bool, _ ready: Bool) -> SharedPhoneAppearanceRow {\n' +
      '    return advanced ? .appearancePresets :\n' +
      '        (ready ? .appearanceApply : .appearanceAdvanced)\n}',
    'private func firstRow(_ advanced: [Bool]?) -> SharedPhoneAppearanceRow {\n' +
      '    advanced?.first == true /* condition */?/* branch */ .appearanceAdvanced : .appearancePresets\n}',
    'private func firstRow(_ advanced: Bool) -> SharedPhoneAppearanceRow {\n' +
      '    if advanced { .appearancePresets } else { .appearanceAdvanced }\n}',
    'private func firstRows(_ advanced: Bool) -> [SharedPhoneAppearanceRow] {\n' +
      '    [advanced ? .appearancePresets : .appearanceAdvanced]\n}',
  ]) {
    sources.set('PhoneSettings.swift', inlineCustomize + '\n' + result + '\n');
    assert.throws(() => validateIOSRenderedUi(definitions, hiddenAdvanced, sources),
      /Unknown iPhone UI case SharedPhoneAppearanceRow\.appearanceAdvanced in PhoneSettings\.swift:\d+/);
  }

  sources.set('PhoneSettings.swift', inlineCustomize + '\n' + [
    '// ' + stale.replaceAll('\n', ' '),
    'private enum OtherRow { case appearanceAdvanced, standard }',
    'private func matches(_ other: () -> OtherRow) -> Bool { _ = other(); return false }',
    'private func choose(_ other: () -> OtherRow) -> SharedPhoneAppearanceRow { _ = other(); return .appearanceApply }',
    'private func defaultRow(_ advanced: Bool?) -> SharedPhoneAppearanceRow {',
    '    matches({ (advanced ?? false) ? .appearanceAdvanced : .standard })',
    '      ? choose { return .appearanceAdvanced } : .appearancePresets',
    '}',
    'private func visibleRow(_ advanced: Bool) -> SharedPhoneAppearanceRow {',
    '    if advanced { choose { .appearanceAdvanced } } else { .appearanceApply }',
    '}',
  ].join('\n') + '\n');
  validateIOSRenderedUi(definitions, hiddenAdvanced, sources);
});

test('iPhone renderer checks reject removed Appearance cases in typed conditional initializers', () => {
  const {definitions, hiddenAdvanced, sources, inlineCustomize} = hiddenAdvancedFixture();
  const stale = 'private let row: SharedPhoneAppearanceRow = useAdvanced ? .appearanceAdvanced : .appearancePresets';
  const settings = inlineCustomize + '\nprivate let useAdvanced = false\n';
  for (const initializer of [
    stale + '\nprivate let neighbor = true',
    'private let row: SharedPhoneAppearanceRow = useAdvanced ? .appearanceApply :\n' +
      '    .appearanceAdvanced, neighbor: Bool = false',
    'private let row: SharedPhoneAppearanceRow =\n' +
      '    if useAdvanced { .appearancePresets } else { .appearanceAdvanced }',
    'private var row: SharedPhoneAppearanceRow = useAdvanced ? .appearanceApply : .appearanceAdvanced { didSet {} }',
    'private let rows: [SharedPhoneAppearanceRow] = [useAdvanced ? .appearanceApply : .appearanceAdvanced]',
  ]) {
    sources.set('PhoneSettings.swift', settings + initializer + '\n');
    assert.throws(() => validateIOSRenderedUi(definitions, hiddenAdvanced, sources),
      /Unknown iPhone UI case SharedPhoneAppearanceRow\.appearanceAdvanced in PhoneSettings\.swift:\d+/);
  }

  sources.set('PhoneSettings.swift', settings + [
    '// ' + stale,
    'private enum OtherRow { case appearanceAdvanced, standard }',
    'private func choose(_ other: () -> OtherRow) -> SharedPhoneAppearanceRow { _ = other(); return .appearanceApply }',
    'private let row: SharedPhoneAppearanceRow = useAdvanced ? choose { .appearanceAdvanced } : .appearancePresets,',
    '    neighbor: OtherRow = useAdvanced ? .appearanceAdvanced : .standard',
    'private var observed: SharedPhoneAppearanceRow = useAdvanced ? .appearanceApply : .appearancePresets {',
    '    didSet {',
    '        let other: OtherRow = useAdvanced ? .appearanceAdvanced : .standard',
    '        _ = other',
    '    }',
    '}',
  ].join('\n') + '\n');
  validateIOSRenderedUi(definitions, hiddenAdvanced, sources);
});

test('iPhone renderer checks reject removed Appearance cases in typed switches', () => {
  const {definitions, hiddenAdvanced, sources, inlineCustomize} = hiddenAdvancedFixture();
  const stale = [
    'private func rowTitle(_ row: SharedPhoneAppearanceRow) -> String {',
    '    switch row {',
    '    case .appearanceAdvanced: return "Advanced"',
    '    default: return "Appearance"',
    '    }',
    '}',
  ].join('\n');
  for (const helper of [
    stale,
    stale.replace('switch row', 'let selected: SharedPhoneAppearanceRow = row\n    switch (selected)'),
    stale.replace('switch row', 'let selected = row\n    switch selected')
      .replace('case .appearanceAdvanced:', 'case .appearancePresets, .appearanceAdvanced:'),
  ]) {
    sources.set('PhoneSettings.swift', inlineCustomize + '\n' + helper + '\n');
    assert.throws(() => validateIOSRenderedUi(definitions, hiddenAdvanced, sources),
      /Unknown iPhone UI case SharedPhoneAppearanceRow\.appearanceAdvanced in PhoneSettings\.swift:\d+/);
  }

  sources.set('PhoneSettings.swift', inlineCustomize + '\n' + [
    'private enum OtherRow { case appearanceAdvanced, standard }',
    stale.replace('SharedPhoneAppearanceRow', 'OtherRow'),
    'private func shadowedTitle(_ row: SharedPhoneAppearanceRow, _ other: OtherRow) -> String {',
    '    let row = other',
    '    switch row { case .appearanceAdvanced: return "Advanced"; default: return "Appearance" }',
    '}',
    'private func nestedTitle(_ row: SharedPhoneAppearanceRow, _ other: OtherRow?) -> String {',
    '    if let row = other {',
    '        switch row { case .appearanceAdvanced: return "Advanced"; default: return "Appearance" }',
    '    }',
    '    switch row {',
    '    case .appearancePresets:',
    '        if case .appearanceAdvanced? = other { return "Advanced" }',
    '        return "Presets"',
    '    default: return "Appearance"',
    '    }',
    '}',
  ].join('\n') + '\n');
  validateIOSRenderedUi(definitions, hiddenAdvanced, sources);
});

test('iPhone renderer checks reject removed Appearance cases in typed local reassignment', () => {
  const {definitions, hiddenAdvanced, sources, inlineCustomize} = hiddenAdvancedFixture();
  const validate = () => validateIOSRenderedUi(definitions, hiddenAdvanced, sources);
  const stale = [
    'private func appearanceRow() -> SharedPhoneAppearanceRow {',
    '    var row: SharedPhoneAppearanceRow = .appearancePresets',
    '    row = .appearanceAdvanced',
    '    return row',
    '}',
  ].join('\n');
  sources.set('PhoneSettings.swift', inlineCustomize + '\n' + stale + '\n');
  const removed = /Unknown iPhone UI case SharedPhoneAppearanceRow\.appearanceAdvanced in PhoneSettings\.swift:\d+/;
  assert.throws(validate, removed);
  for (const [type, initial, unavailable] of [
    ['[SharedPhoneAppearanceRow]', '[.appearancePresets]', '[.appearanceAdvanced]'],
    ['Array<SharedPhoneAppearanceRow>', '[.appearancePresets]', '[.appearanceAdvanced]'],
    ['[[SharedPhoneAppearanceRow]]', '[[.appearancePresets]]', '[[.appearanceAdvanced]]'],
  ]) {
    const rowArray = [
      'private func appearanceRows() -> ' + type + ' {',
      '    var rows: ' + type + ' = ' + initial,
      '    rows = ' + unavailable,
      '    return rows',
      '}',
    ].join('\n');
    sources.set('PhoneSettings.swift', inlineCustomize + '\n' + rowArray + '\n');
    assert.throws(validate, removed);
  }
  for (const [type, initial, indices, result] of [
    ['[SharedPhoneAppearanceRow]', '[.appearancePresets]', '[0]', '.appearanceAdvanced'],
    ['[[SharedPhoneAppearanceRow]]', '[[.appearancePresets]]', '[0]', '[.appearanceAdvanced]'],
    ['[[SharedPhoneAppearanceRow]]', '[[.appearancePresets]]', '[0][0]', '.appearanceAdvanced'],
  ]) {
    const subscript = [
      'private func appearanceRows() -> ' + type + ' {',
      '    var rows: ' + type + ' = ' + initial,
      '    rows' + indices + ' = ' + result,
      '    return rows',
      '}',
    ].join('\n');
    sources.set('PhoneSettings.swift', inlineCustomize + '\n' + subscript + '\n');
    assert.throws(validate, removed);
    sources.set('PhoneSettings.swift', inlineCustomize + '\n' + subscript.replace('.appearanceAdvanced', '.appearanceApply') + '\n');
    validate();
  }

  const shadowed = [
    'private enum OtherRow { case appearanceAdvanced, standard }',
    'private func appearanceRow(_ alternate: Bool) -> SharedPhoneAppearanceRow {',
    '    var row: SharedPhoneAppearanceRow = .appearancePresets',
    '    if alternate {',
    '        var row: OtherRow = .standard',
    '        row = .appearanceAdvanced',
    '        _ = row',
    '    }',
    '    row = .appearanceApply',
    '    return row',
    '}',
  ].join('\n');
  sources.set('PhoneSettings.swift', inlineCustomize + '\n' + shadowed + '\n');
  validate();
  sources.set('PhoneSettings.swift', inlineCustomize + '\n' + shadowed.replace('row = .appearanceApply', 'row = .appearanceAdvanced') + '\n');
  assert.throws(validate, removed);
});

test('iPhone renderer checks reject removed Appearance cases in typed switch expressions', () => {
  const {definitions, hiddenAdvanced, sources, inlineCustomize} = hiddenAdvancedFixture();
  const validate = () => validateIOSRenderedUi(definitions, hiddenAdvanced, sources);
  const stale = [
    'private func appearanceRow(_ advanced: Bool) -> SharedPhoneAppearanceRow {',
    '    return switch advanced {',
    '    case true: .appearanceAdvanced',
    '    default: .appearancePresets',
    '    }',
    '}',
  ].join('\n');
  for (const expression of [stale,
    stale.replace('case true: .appearanceAdvanced', 'case true: .appearanceApply')
      .replace('default: .appearancePresets', 'default: .appearanceAdvanced'),
  ]) {
    sources.set('PhoneSettings.swift', inlineCustomize + '\n' + expression + '\n');
    assert.throws(validate, /Unknown iPhone UI case SharedPhoneAppearanceRow\.appearanceAdvanced in PhoneSettings\.swift:\d+/);
  }

  sources.set('PhoneSettings.swift', inlineCustomize + '\n' + [
    'private enum OtherRow { case appearanceAdvanced, standard }',
    'private func choose(_ other: () -> OtherRow) -> SharedPhoneAppearanceRow { _ = other(); return .appearanceApply }',
    'private func appearanceRow(_ other: OtherRow) -> SharedPhoneAppearanceRow {',
    '    return switch other {',
    '    case .appearanceAdvanced: .appearancePresets',
    '    default: choose { .appearanceAdvanced }',
    '    }',
    '}',
  ].join('\n') + '\n');
  validate();
});

test('iPhone renderer checks reject removed Appearance cases in typed comparisons', () => {
  const {definitions, hiddenAdvanced, sources, inlineCustomize} = hiddenAdvancedFixture();
  for (const body of [
    'row == .appearanceAdvanced',
    'return row != .appearanceAdvanced',
    'return ((.appearanceAdvanced) == (row))',
    '.appearanceAdvanced != row',
    'if row == .appearanceAdvanced { return true }\n    return false',
    'let matches: Bool = row == .appearanceAdvanced\n    return matches',
    'row == .appearanceAdvanced && enabled',
    'return enabled || (enabled && .appearanceAdvanced != row)',
    'if enabled && row == .appearanceAdvanced { return true }\n    return false',
    'enabled ? (row == .appearanceAdvanced && enabled) : false',
  ]) {
    sources.set('PhoneSettings.swift', inlineCustomize + '\n' +
      'private func usesAdvanced(_ row: SharedPhoneAppearanceRow, _ enabled: Bool) -> Bool {\n    ' + body + '\n}\n');
    assert.throws(() => validateIOSRenderedUi(definitions, hiddenAdvanced, sources),
      /Unknown iPhone UI case SharedPhoneAppearanceRow\.appearanceAdvanced in PhoneSettings\.swift:\d+/);
  }

  sources.set('PhoneSettings.swift', inlineCustomize + '\n' + [
    'private enum OtherRow: Equatable { case appearanceAdvanced, standard }',
    'private func unrelated(_ row: OtherRow) -> Bool { row == .appearanceAdvanced }',
    'private func shadowed(_ row: SharedPhoneAppearanceRow, _ other: OtherRow) -> Bool {',
    '    if row == .appearancePresets {',
    '        let row = other',
    '        return .appearanceAdvanced != row && row == .standard',
    '    }',
    '    return row != .appearanceApply',
    '}',
    'private func choose(_ row: SharedPhoneAppearanceRow) -> OtherRow {',
    '    row == .appearanceApply ? .standard : .appearanceAdvanced',
    '}',
  ].join('\n') + '\n');
  validateIOSRenderedUi(definitions, hiddenAdvanced, sources);
});

for (const [kind, condition, optional] of [
  ['if', 'if case .appearanceAdvanced = row { return true }\n    return false'],
  ['guard', 'guard case .appearanceAdvanced = row else { return false }\n    return true'],
  ['while', 'while case .appearanceAdvanced? = (row) { return true }\n    return false', '?'],
]) {
  test('iPhone renderer checks reject removed Appearance cases in typed ' + kind + ' case patterns', () => {
    const {definitions, hiddenAdvanced, sources, inlineCustomize} = hiddenAdvancedFixture();
    sources.set('PhoneSettings.swift', inlineCustomize + '\n' +
      'private func usesAdvanced(_ row: SharedPhoneAppearanceRow' + (optional ?? '') + ') -> Bool {\n    ' + condition + '\n}\n');
    assert.throws(() => validateIOSRenderedUi(definitions, hiddenAdvanced, sources),
      /Unknown iPhone UI case SharedPhoneAppearanceRow\.appearanceAdvanced in PhoneSettings\.swift:\d+/);
  });
}

test('iPhone renderer checks keep conditional cases scoped to their apparent selector', () => {
  const {definitions, hiddenAdvanced, sources, inlineCustomize} = hiddenAdvancedFixture();
  sources.set('PhoneSettings.swift', inlineCustomize + '\n' + [
    'private enum OtherRow { case appearanceAdvanced, standard }',
    'private extension SharedPhoneAppearanceRow { var otherRow: OtherRow { .standard } }',
    'private func transform(_ row: SharedPhoneAppearanceRow, _ choose: () -> OtherRow) -> OtherRow {',
    '    _ = row',
    '    return choose()',
    '}',
    'private func usesOtherAdvanced(_ row: OtherRow) -> Bool {',
    '    if case .appearanceAdvanced = row { return true }',
    '    return false',
    '}',
    'private func shadowed(_ row: SharedPhoneAppearanceRow, _ other: OtherRow?) -> Bool {',
    '    if case .appearancePresets = row, let row = other, case .appearanceAdvanced = row { return true }',
    '    if case .appearanceAdvanced = row.otherRow { return true }',
    '    if case .appearanceAdvanced = transform(row, { .appearanceAdvanced }) { return true }',
    '    if let row = other {',
    '        guard case .appearanceAdvanced = row else { return false }',
    '        return true',
    '    }',
    '    return false',
    '}',
  ].join('\n') + '\n');
  validateIOSRenderedUi(definitions, hiddenAdvanced, sources);
});
