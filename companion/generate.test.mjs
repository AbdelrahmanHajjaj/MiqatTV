import assert from 'node:assert/strict';
import {readFileSync,readdirSync} from 'node:fs';
import {test} from 'node:test';
import {fileURLToPath} from 'node:url';
import {generate,generatePhone,shortTone} from './generate.mjs';
import {vectorIcon} from './icons.mjs';
import {renderAndroidBindings} from '../tools/ui-enforcement-android.mjs';
import {renderIOSSharedUi} from '../tools/ui-enforcement-ios.mjs';
import {readIOSSwiftSources, validateIOSRenderedUi} from '../tools/validate-ios-rendered-ui.mjs';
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
 assert.equal(contract.version,18);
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
 for (const platform of ['android','ios']) {
  const {contract,stations}=generatePhone(platform);
  assert.deepEqual(stations,source);
  const actions=contract.actions.filter(a=>a.section==='radio');
  assert.deepEqual(actions.map(a=>a.id).sort(),['radio.pause','radio.play','radio.playback','radio.resume','radio.station','radio.stop']);
  assert.deepEqual(actions.find(a=>a.id==='radio.station').choices,source.map(s=>s.id));
  for (const id of ['radio.playback','radio.resume']) assert.equal(actions.find(a=>a.id===id).kind,'toggle');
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
