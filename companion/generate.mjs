import {createHash} from 'node:crypto';
import {existsSync, readFileSync, writeFileSync, mkdirSync, rmSync} from 'node:fs';
import {resolve} from 'node:path';
import {spawnSync} from 'node:child_process';
import {fileURLToPath} from 'node:url';
import {indexedStrings} from '../tools/strings.mjs';
import {minutePickerLabels, uiChoices, validateUiContract} from '../tools/ui-contract.mjs';
import {resolvePhoneUi} from '../tools/phone-ui-profile.mjs';
import {resolveTvUi, tvCatalog, tvGapFiles} from '../tools/tv-ui-profile.mjs';
import {androidPhoneChoiceMigrationsPath, androidPhoneSavedChoiceHistoryPath,
  validateIphoneChoiceHistory, validateAndroidNativeFieldIntroductions} from '../tools/android-phone-saved-choice-history.mjs';
import {androidPhoneBackgroundChoice, androidPhonePrayerSlots, isPhoneSettingsVersion,
  projectAndroidPhoneChoiceMigrations, recordAndroidPhoneChoiceHistory,
  validateAndroidPhoneChoiceHistory, validateAndroidPhoneChoiceMigrations} from '../tools/android-phone-choice-migrations.mjs';
import {renderAndroidBindings} from '../tools/ui-enforcement-android.mjs';
import {backgroundLayers, daylightAt} from '../shared/design/background-art.mjs';
import {vectorIcon} from './icons.mjs';
import {validateStations} from '../tools/catalogs.mjs';

const root = new URL('../', import.meta.url);
const read = path => JSON.parse(readFileSync(new URL(path, root), 'utf8'));
const cityAsr = city => city.hanafi ? 'hanafi' : 'shafi';
// A short local alert tone; no recording, network or extra media dependency.
export function shortTone() {
  const rate=22050, samples=Math.round(rate*0.18), buffer=Buffer.alloc(44+samples*2);
  buffer.write('RIFF');buffer.writeUInt32LE(buffer.length-8,4);buffer.write('WAVEfmt ',8);
  buffer.writeUInt32LE(16,16);buffer.writeUInt16LE(1,20);buffer.writeUInt16LE(1,22);
  buffer.writeUInt32LE(rate,24);buffer.writeUInt32LE(rate*2,28);buffer.writeUInt16LE(2,32);buffer.writeUInt16LE(16,34);
  buffer.write('data',36);buffer.writeUInt32LE(samples*2,40);
  for(let i=0;i<samples;i++) {
    const envelope=Math.min(1,i/(rate*0.01),(samples-1-i)/(rate*0.03));
    buffer.writeInt16LE(Math.round(Math.sin(2*Math.PI*880*i/rate)*6500*envelope),44+i*2);
  }
  return buffer;
}
const phoneProfilePath = 'shared/data/phone-ui-contract.json';
const androidNativeFieldsPath = 'shared/data/android-phone-native-fields.json';

function mihrabColors(tokens) {
  const entries = Object.entries(tokens.color).filter(([, token]) =>
    token.$type === 'color' && /^#[0-9a-f]{6}$/i.test(token.$value));
  return Object.fromEntries(entries.map(([role, token]) => [role, token.$value]));
}

const patternMaskPath = id => 'platforms/android-tv/src/main/res/drawable-nodpi/bg_' + id + '.png';

function androidThemeRecipes(ids, themes, backgroundArt, tokens) {
  const baseColors = mihrabColors(tokens);
  const sha256 = input => createHash('sha256').update(input).digest('hex');
  const assets = new Map();
  function asset(path) {
    if (!assets.has(path)) assets.set(path, sha256(readFileSync(new URL(path, root))));
    return assets.get(path);
  }
  return Object.fromEntries([...ids].sort().map(id => {
    const theme = themes[id];
    const scene = androidPhoneBackgroundChoice(theme.background ?? backgroundArt.defaultScene);
    const colors = theme.colors ?? baseColors;
    const layers = backgroundArt.recipes[id][scene];
    let artwork;
    if (layers) {
      artwork = {
        ground: colors[backgroundArt.groundRoles[scene]],
        layers: layers.map(({mask, role, opacity}) => ({
          bitmap: asset(backgroundArt.patterns.includes(mask) ? patternMaskPath(mask) : 'shared/design/phone/masks/' + mask + '.png'),
          color: colors[role], opacity,
        })),
        daylight: scene === 'daylight' ? backgroundArt.daylight : undefined,
      };
    } else if (scene === 'plain') {
      artwork = {ground: colors['lapis-900']};
    } else {
      artwork = {
        landscape: asset('shared/design/assets/backgrounds/' + scene + '.jpg'),
        portrait: scene === 'miqat_signature' ? asset('shared/design/phone/portrait/miqat_signature.png') : undefined,
      };
    }
    return [id, {scene, artwork: sha256(JSON.stringify(artwork))}];
  }));
}

function phoneCatalog(platform, profile) {
  const controls=read('shared/data/ui-contract.json');
  const contract=resolvePhoneUi(controls,profile,platform);
  if (!isPhoneSettingsVersion(contract.version)) throw new Error('Unsupported phone settings version: ' + contract.version);
  if (platform === 'android') {
    contract.settingsRows = {};
    // Shared settings come first, so a page opens with its main choices before phone-only ones.
    for (const control of [...contract.controls].sort((a, b) => !!b.semanticId - !!a.semanticId)) {
      if ((control.id.startsWith('appearance.') && !['appearance.sky-motion', 'appearance.prayer-glow'].includes(control.id)) || ['prayer.travel-refresh', 'prayer.zone', 'prayer.background-location'].includes(control.id)) continue;
      (contract.settingsRows[control.section] ??= []).push(control.id);
    }
  }
  const cities=read('shared/data/cities.json'),voices=read('shared/data/voices.json');
  const design = read('shared/design/appearance.json');
  const backgrounds = contract.storage.find(control => control.id === 'appearance.background').choices;
  if (platform === 'android') {
    if (!Array.isArray(backgrounds)) throw new Error('Invalid Android standalone background choices');
    const packagedPhotos = design.scenes.filter(scene => existsSync(new URL('shared/design/assets/backgrounds/' + scene + '.jpg', root)));
    const drawableScenes = new Set(['theme', 'plain', ...design.proceduralBackgrounds, ...design.patterns, ...packagedPhotos]
      .map(androidPhoneBackgroundChoice));
    for (const scene of backgrounds) {
      if (scene !== androidPhoneBackgroundChoice(scene))
        throw new Error('Android standalone background must use a canonical ID: ' + scene);
      if (!drawableScenes.has(scene))
        throw new Error('Android standalone background has no packaged artwork or recipe: ' + scene);
    }
  }
  const tokens = read('shared/design/mihrab/tokens.json');
  const names = read('shared/data/strings.json').backgroundNames;
  const patternOpacity = tokens.background['pattern-opacity'].$value;
  const latticeOpacity = Number(tokens.color['pattern-line'].$value.match(/,([\d.]+)\)$/)[1]);
  const backgroundArt = {scenes: design.scenes, patterns: design.patterns, defaultScene: design.defaultBackground,
    labels: Object.fromEntries(['theme', ...design.proceduralBackgrounds, ...design.patterns, ...design.scenes].map((id, index) => [androidPhoneBackgroundChoice(id), {en: names.en[index], ar: names.ar[index]}]))};
  backgroundArt.daylight = Array.from({length: 24 * 60}, (_, minute) => Number(daylightAt(minute / 60).toFixed(5)));
  const presetControl = contract.storage.find(control => control.id === 'appearance.preset');
  const themeControl = contract.storage.find(control => control.id === 'appearance.theme');
  const themes = themeControl.choices;
  const themeOrder = read('shared/design/themes.json').filter(id => id !== 'custom');
  const unknownTheme = [...presetControl.choices, ...themes.filter(id => id !== 'custom')]
    .find(id => !themeOrder.includes(id));
  if (unknownTheme !== undefined) throw new Error('Phone theme has no packaged artwork: ' + unknownTheme);
  if (platform === 'android') {
    if (!themes.includes('custom')) throw new Error('Android theme import requires the Custom choice');
    if (themeControl.default === 'custom') throw new Error('Android default theme requires a built-in palette');
    const incompatible = presetControl.choices.find(id => !themes.includes(id));
    if (incompatible !== undefined) throw new Error('Android preset requires a matching theme choice: ' + incompatible);
  }
  const presetThemes = Object.fromEntries(themeOrder.map(id =>
    [id, id === 'mihrab' ? {} : read('shared/design/assets/themes/' + id + '.json')]));
  const recipeScenes = [...design.proceduralBackgrounds.filter(mode => mode !== 'solid'), ...design.patterns];
  backgroundArt.recipeAliases = Object.fromEntries(themes.filter(theme => !themeOrder.includes(theme))
    .map(theme => [theme, presetControl.default]));
  backgroundArt.groundRoles = Object.fromEntries(recipeScenes.map(mode => [mode, mode === 'lattice' ? 'lapis-900' : 'lapis-950']));
  backgroundArt.recipes = Object.fromEntries(themeOrder.map(id => {
    const lighting = presetThemes[id].lighting ?? 35;
    const recipes = Object.fromEntries(recipeScenes.map(mode => {
      const opacity = design.patterns.includes(mode) ? (Math.round(255 * patternOpacity) + Math.floor(lighting / 6)) / 255 : null;
      const layers = backgroundLayers(mode, lighting, opacity, latticeOpacity);
      if (mode !== 'lattice') layers.unshift({mask: 'base', role: 'lapis-900', opacity: 1});
      return [mode, layers];
    }));
    return [id, recipes];
  }));
  const text=phoneText(read('shared/data/strings.json'), controls);
  const choices={methods:read('shared/data/methods.json').map(x=>x.id),voices:[...voices.map(x=>x.id),'custom'],
    prayerVoices:['inherit',...voices.map(x=>x.id),'custom'],timezones:['system'],themes:themeOrder,backgrounds};
  const optionsFor = control => Array.isArray(control.choices) ? control.choices : choices[control.choices];
  if(!cities.some(c=>c.id===contract.defaultCity)||!voices.some(v=>v.id===contract.defaultFajrVoice))throw Error('Invalid phone catalog location or voice');
  const ids=new Set();
  for (const item of [...contract.controls, ...contract.perPrayer]) {
    if (!text[item.label]?.en || !text[item.label]?.ar) throw Error('Invalid phone control: ' + (item.id ?? item.suffix));
    if (item.save !== undefined && (item.save !== 'apply' || item.section !== 'appearance' || item.kind !== 'choice'))
      throw Error('Invalid phone save rule: ' + item.id);
    if (item.semanticId && item.kind === 'choice') {
      for (const key of Object.values(item.choiceLabels ?? {}))
        if (!text[key]?.en || !text[key]?.ar) throw Error('Invalid phone choice label: ' + item.id);
      const saved = optionsFor(contract.storage.find(setting => setting.id === item.id));
      if (!optionsFor(item).includes(item.default) || optionsFor(item).some(value => !saved.includes(value)))
        throw Error('Invalid phone choices: ' + item.id);
    }
  }
  for(const control of [...contract.storage,...contract.perPrayer]) {
    const id=control.id??control.suffix;
    if(typeof id!=='string'||ids.has(id)||typeof control.default!=='string')throw Error('Invalid phone control: '+id);
    ids.add(id);
    if(!Number.isInteger(control.since??1)||(control.since??1)<1||(control.since??1)>contract.version)throw Error('Invalid phone control version: '+id);
    if(control.kind==='number') {
      if(!/^-?\d+$/.test(control.default)||(!control.range&&(![control.minimum,control.maximum,control.step].every(Number.isInteger)||control.step<1||control.minimum>control.maximum||
         +control.default<control.minimum||+control.default>control.maximum||(+control.default-control.minimum)%control.step)))throw Error('Invalid phone numeric control: '+id);
    } else if(control.kind==='choice') {
      const options=optionsFor(control);
      if(!options||!options.includes(control.default)||new Set(options).size!==options.length)throw Error('Invalid phone choices: '+id);
      if (platform === 'android' && (id === 'reminders.voice' || control.suffix === 'voice')) {
        const playable = control.suffix === 'voice' ? choices.prayerVoices : choices.voices;
        if (!options.includes('custom')) throw new Error('Android audio import requires the Custom choice: ' + id);
        if (control.default === 'custom' || options.some(voice => !playable.includes(voice)))
          throw new Error('Invalid Android voice choices: ' + id);
        if (control.suffix === 'voice' && !options.includes(contract.defaultFajrVoice))
          throw new Error('Android Fajr default voice must be available');
      }
      if (platform === 'android' && isWeekdaySound(control.suffix) &&
          (!options.includes('inherit') || !options.some(mode => ['silent', 'vibration', 'off'].includes(mode)) ||
            options.some(mode => mode !== 'inherit' && !androidPrayerModes.includes(mode))))
        throw new Error('Invalid Android weekday sound choices: ' + id);
      if (platform === 'android' && control.suffix === 'mode') {
        if (options.some(mode => !androidPrayerModes.includes(mode)))
          throw new Error('Invalid Android prayer mode choices: ' + id);
        if (!['adhan', 'notification', 'silent'].every(mode => options.includes(mode)))
          throw new Error('Missing Android prayer mode editor choice: ' + id);
      }
    } else if(control.kind!=='toggle'||!['true','false'].includes(control.default))throw Error('Invalid phone control kind: '+id);
  }
  for(const action of contract.actions??[]) {
    if(typeof action.id!=='string'||ids.has(action.id)||!['about','audio','radio','appearance','calculation','offsets','display','prayers','companion','support','files'].includes(action.section)||!text[action.label]?.en||!text[action.label]?.ar)throw Error('Invalid phone action: '+action.id);
    ids.add(action.id);
  }
  const hijriEvents=read('shared/data/hijri-events.json'),eventIds=new Set();
  if(!Array.isArray(hijriEvents)||hijriEvents.length>64)throw Error('Invalid Hijri event catalog');
  for(const event of hijriEvents) {
    const end=event.lastDay??event.day;
    if(!/^[a-z][a-z0-9-]*$/.test(event.id)||eventIds.has(event.id)||
      !Number.isInteger(event.month)||event.month<1||event.month>12||!Number.isInteger(event.day)||event.day<1||event.day>30||
      !Number.isInteger(end)||end<event.day||end>30||
      typeof event.en!=='string'||!event.en.trim()||typeof event.ar!=='string'||!event.ar.trim()||
      ![event.en,event.ar].every(label=>/^[^%]*(?:%d[^%]*)?$/.test(label))||
      event.en.includes('%d')!==event.ar.includes('%d')||
      event.en.includes('%d')&&end===event.day)throw Error('Invalid Hijri event: '+event.id);
    eventIds.add(event.id);
  }
  const stations=read('shared/data/stations.json');
  validateStations(stations);
  const themeGlassOpacity=tokens.surface.glass.opacity.$value;
  const phone = {contract,cities,voices,stations,backgrounds,backgroundArt,themeGlassOpacity,hijriEvents,
    lightColors:{mihrab:read('shared/design/miqat-light.json')},
    adhanCall:read('shared/data/sacred-text.json').adhanCall,
    prayerVerse:read('shared/data/sacred-text.json').prayerVerse};
  if (platform === 'ios') phone.themeOrder = choices.themes;
  const themeBackgrounds = uiChoices(controls.find(control => control.id === 'appearance.background'))
    .filter(value => value !== 'theme');
  if (platform === 'android') {
    for (const [id, cityValue] of [['prayer.method', city => city.method], ['prayer.asr', cityAsr]]) {
      const setting = contract.storage.find(control => control.id === id);
      if (setting?.kind !== 'choice') throw new Error('Android city selection requires a choice control: ' + id);
      const offered = optionsFor(setting);
      const missing = cities.find(city => !offered.includes(cityValue(city)));
      if (missing) throw new Error('Android city ' + missing.id + ' requires ' + id + ' (' + cityValue(missing) + ')');
    }
    const nativeFieldIntroductions = validateAndroidNativeFieldIntroductions(read(androidNativeFieldsPath), contract.version);
    const perPrayerIds = androidPhonePrayerSlots.flatMap(prayer => contract.perPrayer.map(setting => 'call.' + prayer + '.' + setting.suffix));
    const savedIds = new Set();
    for (const id of [...contract.storage.map(item => item.id), ...perPrayerIds]) {
      if (Object.hasOwn(nativeFieldIntroductions, id)) throw new Error('Android contract shadows a native saved field: ' + id);
      if (savedIds.has(id)) throw new Error('Duplicate Android saved setting ID: ' + id);
      savedIds.add(id);
    }
    phone.themeBackgrounds = themeBackgrounds;
    phone.nativeFieldIntroductions = nativeFieldIntroductions;
  }
  const presetRecipes = platform === 'android' ? androidThemeRecipes(
    themes.filter(id => id !== 'custom'), presetThemes, backgroundArt, tokens) : undefined;
  return {phone, controls, choices, optionsFor, presetRecipes, themeBackgrounds};
}

function savedChoices(settings, key, optionsFor) {
  return Object.fromEntries(settings.filter(item => item.kind === 'choice').map(item => [
    item[key], item.choices === 'timezones' ? 'timezones' : [...optionsFor(item)].sort(),
  ]).sort(([left], [right]) => left.localeCompare(right)));
}

const iphoneGeneratedSavedChoices = new Set([
  'appearance.countdown', 'appearance.cycle', 'appearance.position', 'appearance.prayers', 'reminders.before', 'reminders.close',
]);

function iphoneSavedChoiceDomains({phone, choices, themeBackgrounds}) {
  const validated = phone.contract.storage.filter(item => iphoneGeneratedSavedChoices.has(item.id) && Array.isArray(item.choices));
  return {
    controls: {
      'appearance.theme': [...choices.themes].sort(),
      ...savedChoices(validated, 'id', item => item.choices),
      'reminders.voice': phone.voices.map(voice => voice.id).sort(),
    },
    paletteBackgrounds: [...themeBackgrounds].sort(),
  };
}

function androidSavedChoiceSnapshot(catalog, profile) {
  const {phone, optionsFor, presetRecipes} = catalog;
  const {contract} = phone;
  const introductions = (settings, key) => Object.fromEntries(settings
    .map(item => [item[key], item.since ?? 1]).sort(([left], [right]) => left.localeCompare(right)));
  const kinds = (settings, key) => Object.fromEntries(settings
    .map(item => [item[key], item.kind]).sort(([left], [right]) => left.localeCompare(right)));
  const defaults = (settings, key) => Object.fromEntries(settings
    .filter(item => item.kind === 'choice' || item.kind === 'number' && item.suffix === 'weekdays')
    .map(item => [item[key], item.default]).sort(([left], [right]) => left.localeCompare(right)));
  return {
    version: contract.version,
    controls: savedChoices(contract.storage, 'id', optionsFor),
    perPrayer: savedChoices(contract.perPrayer, 'suffix', optionsFor),
    paletteBackgrounds: phone.themeBackgrounds.map(androidPhoneBackgroundChoice).sort(),
    nativeFieldIntroductions: phone.nativeFieldIntroductions,
    iphoneChoices: iphoneSavedChoiceDomains(phoneCatalog('ios', profile)),
    presetRecipes,
    controlIntroductions: introductions(contract.storage, 'id'),
    perPrayerIntroductions: introductions(contract.perPrayer, 'suffix'),
    controlKinds: kinds(contract.storage, 'id'),
    perPrayerKinds: kinds(contract.perPrayer, 'suffix'),
    defaults: {
      controls: defaults(contract.storage, 'id'),
      perPrayer: defaults(contract.perPrayer, 'suffix'),
      fajrVoice: contract.perPrayer.some(item => item.suffix === 'voice') ? contract.defaultFajrVoice : null,
    },
    cityIds: phone.cities.map(city => city.id).sort(),
  };
}

export function captureAndroidPhoneSavedChoices(profile) {
  return androidSavedChoiceSnapshot(phoneCatalog('android', profile), profile);
}

function androidValidatedMigrations({phone, controls, choices, optionsFor}, migrations) {
  const {contract} = phone;
  const cycle = controls.find(control => control.id === 'appearance.cycle');
  const rotationMinutes = uiChoices(cycle).map(Number);
  return validateAndroidPhoneChoiceMigrations(migrations, contract.version, (id, version) => {
    const setting = androidChoiceSetting(contract, id);
    if (setting?.kind !== 'choice' || (setting.since ?? 1) >= version) return undefined;
    return nativeAndroidChoices(setting, optionsFor(setting), choices, rotationMinutes);
  });
}

function androidMigrationPlan(catalog, profile, history, proposedMigrations) {
  const migrations = androidValidatedMigrations(catalog, proposedMigrations);
  const retiredBackgrounds = new Set(migrations.filter(rule => rule.scope === 'palette').map(rule => rule.from));
  catalog.phone.themeBackgrounds = catalog.themeBackgrounds.filter(scene => !retiredBackgrounds.has(androidPhoneBackgroundChoice(scene)));
  const current = androidSavedChoiceSnapshot(catalog, profile);
  return {current, projected: projectAndroidPhoneChoiceMigrations(history, current, migrations)};
}

export function recordAndroidPhoneSavedChoices(profile, migrations, history) {
  const {current, projected} = androidMigrationPlan(phoneCatalog('android', profile), profile, history, migrations);
  validateIphoneChoiceHistory(history, current.iphoneChoices, current.version, false);
  return recordAndroidPhoneChoiceHistory(history, current, projected.choiceMigrations, projected.paletteChoiceMigrations);
}

export function generatePhone(platform = 'android', profile = read(phoneProfilePath), androidMigrations,
                              savedChoiceHistory) {
  const catalog = phoneCatalog(platform, profile);
  const history = savedChoiceHistory === undefined ? read(androidPhoneSavedChoiceHistoryPath) : savedChoiceHistory;
  if (platform === 'android') {
    const {current, projected} = androidMigrationPlan(catalog, profile, history,
      androidMigrations === undefined ? read(androidPhoneChoiceMigrationsPath) : androidMigrations);
    validateAndroidPhoneChoiceHistory(history, current, projected.choiceMigrations, projected.paletteChoiceMigrations);
    Object.assign(catalog.phone, projected);
  } else if (platform === 'ios') {
    validateIphoneChoiceHistory(history, iphoneSavedChoiceDomains(catalog), catalog.phone.contract.version);
  }
  return catalog.phone;
}
const androidPrayerModes = ['off', 'notification', 'adhan', 'vibration', 'silent'];
const isWeekdaySound = suffix => /^day-[0-6]-sound$/.test(suffix);
const androidFixedChoices = {
  'prayer.high-latitude': ['middle', 'seventh', 'angle'],
  'prayer.asr': ['shafi', 'hanafi'],
  'prayer.zone': ['system'],
  'quiet.mode': ['off', 'vibration', 'silent'],
  'display.digits': ['auto', 'western', 'eastern'],
  'display.clock': ['system', '12', '24'],
  'appearance.countdown': ['mihrab', 'compact', 'hidden'],
  'appearance.position': ['auto', 'left', 'right', 'top', 'bottom'],
  'appearance.prayers': ['all', 'current', 'next', 'both', 'none']
};
const androidIntMax = 0x7fffffff;
const androidChoiceRanges = {
  'prayer.week-start': [1, 7],
  'reminders.before': [0, 60],
  'reminders.close': [-androidIntMax - 1, androidIntMax]
};
const androidIntegerChoice = /^[+-]?\d+$/;

function nativeAndroidChoices(setting, options, sources, rotationMinutes) {
  const {id, suffix} = setting;
  const supported = {
    ...androidFixedChoices,
    'appearance.theme': sources.themes,
    'appearance.preset': sources.themes,
    'prayer.method': ['city-default', ...sources.methods],
    'reminders.voice': sources.voices.filter(value => value !== 'custom')
  };
  let valid = supported[id];
  if (suffix === 'mode') valid = androidPrayerModes;
  if (isWeekdaySound(suffix)) valid = ['inherit', ...androidPrayerModes];
  if (suffix === 'voice') valid = sources.prayerVoices.filter(value => value !== 'custom');
  if (valid) return options.filter(value => valid.includes(value));
  if (id === 'appearance.cycle')
    return options.filter(value => androidIntegerChoice.test(value) && rotationMinutes.includes(Number(value)));
  const range = androidChoiceRanges[id];
  if (!range) return [];
  const [minimum, maximum] = range;
  return options.filter(value => androidIntegerChoice.test(value) && Number(value) >= minimum && Number(value) <= maximum);
}

function androidChoiceSetting(contract, id) {
  const control = contract.storage.find(setting => setting.id === id);
  if (control) return control;
  const prayer = /^call\.([a-z]+)\.([a-z0-9-]+)$/.exec(id);
  if (!prayer || !androidPhonePrayerSlots.includes(prayer[1])) return undefined;
  return contract.perPrayer.find(setting => setting.suffix === prayer[2]);
}
function phoneText(strings, controls) {
  const sharedLabels = new Set(controls.map(control => control.label));
  const text = {...read('companion/strings.json'), ...Object.fromEntries(Object.entries(strings).filter(([key]) =>
    sharedLabels.has(key) || key.startsWith('about') || key.startsWith('online') || key.startsWith('palette') ||
    ['jumuah', 'appearancePresets', 'homeLayout', 'cityDefaultMethod'].includes(key)))};
  for (const key of ['accentNames', 'pageNames'])
    strings[key].en.forEach((en, i) => { text[key + ':' + i] = {en, ar: strings[key].ar[i]}; });
  for (const label of sharedLabels) {
    const [key, index] = label.split(':');
    if (index !== undefined) text[label] = {ar: strings[key].ar[index], en: strings[key].en[index]};
  }
  return text;
}

export function generate(platforms = ['android','lg'], {wireOnly = false} = {}) {
  const definitions = read('shared/data/ui-contract.json'), stringCatalog = read('shared/data/strings.json');
  const contract = read('companion/contract.json');
  validateUiContract(definitions, stringCatalog);
  const tvProfile = read('shared/data/tv-ui-contract.json');
  const controls = tvCatalog(definitions, tvProfile);
  const strings = indexedStrings(stringCatalog);
  const pair = (ar, en) => ({ar, en});
  const label = key => {
    const [name, index] = key.split(':');
    const source = strings[name];
    if (!source) throw new Error('Unknown label: ' + key);
    return pair(index === undefined ? source.ar : source.ar[Number(index)], index === undefined ? source.en : source.en[Number(index)]);
  };
  const indexed = (key, index) => pair(strings[key].ar[index], strings[key].en[index]);
  const cities = read('shared/data/cities.json'), methods = read('shared/data/methods.json');
  const voices = read('shared/data/voices.json'), stations = read('shared/data/stations.json');
  const themes = read('shared/design/themes.json');
  const choiceArrays = {...minutePickerLabels, 'prayer.asr':'asrSchools',
    'radio.screen-off':'radioDarkChoices','display.clock':'clocks','display.bar-mode':'dockModes','display.bar-position':'dockPositions',
    'appearance.countdown':'homeCountdowns','appearance.prayers':'homePrayerModes','appearance.favourites':'homeLayouts',
    'appearance.mode':'lookModes'};
  function option(c, value, index) {
    let item;
    if (c.choices === 'cities') { item = cities.find(x => x.id === value); return pair(item.ar + ' · ' + item.countryAr, item.en + ' · ' + item.countryEn); }
    if (['methods','voices','stations'].includes(c.choices)) {
      if (value === 'city-default') return label('cityDefaultMethod');
      item = ({methods,voices,stations})[c.choices].find(x => x.id === value);
      return pair(item.ar + (item.whereAr ? ' · ' + item.whereAr : ''), item.en + (item.whereEn ? ' · ' + item.whereEn : ''));
    }
    if (c.choices === 'themes' || c.choices === 'presets') return indexed('themeNames', themes.indexOf(value));
    if (c.choices === 'backgrounds') {
      const a=read('shared/design/appearance.json');
      return indexed('backgroundNames', ['theme',...a.proceduralBackgrounds,...a.patterns,...a.scenes].indexOf(value));
    }
    if (choiceArrays[c.id]) return indexed(choiceArrays[c.id], index);
    if (c.id === 'appearance.position') return index < 3 ? indexed('homeSides', index) : indexed('homeBars', index - 3);
    if (c.id === 'display.language') return [pair('لغة التلفاز','TV language'),pair('العربية','Arabic'),pair('الإنجليزية','English')][index];
    if (c.id === 'display.digits') return [label('automatic'),pair('0123','0123'),pair('٠١٢٣','٠١٢٣')][index];
    if (c.id === 'display.bar-timeout') return value === '0' ? pair('دائماً','Always') : pair(value + ' ثانية', value + ' seconds');
    if (c.id === 'tests.prayer') return indexed('prayerNames', Number(value));
    if (c.id === 'device.startup-input') {
      if (value === 'DTV' || value === 'ATV') return pair('البث التلفزيوني', 'Live TV');
      return pair(value.replace('_', ' '), value.replace('_', ' '));
    }
    if (c.choices === 'zones') {
      if (value === 'system') return pair('توقيت التلفاز','TV timezone');
      const n = Number(value), text = 'UTC' + (n < 0 ? '−' : '+') + String(Math.floor(Math.abs(n)/60)).padStart(2,'0') + ':' + String(Math.abs(n)%60).padStart(2,'0');
      return pair(text,text);
    }
    throw new Error('Unlabelled option: ' + c.id);
  }
  const all = controls.filter(c => c.section !== 'files').map(c => ({...c, shared:true, title:label(c.label), options:uiChoices(c).map((value,i) => ({value,...option(c,value,i)})), route:contract.actionRoutes[c.id] || ''}));
  const defaults = {'prayer.location':'cairo','prayer.method':'EGYPTIAN','prayer.asr':'shafi','prayer.zone':'system',
    'reminders.before':'15','reminders.close':'0','reminders.voice':'almalki','reminders.fajr-voice':'chebae_fajr','reminders.volume':'60',
    'radio.station':'cairo','radio.screen-off':'0','display.language':'system','display.digits':'western','display.clock':'12',
    'display.size':'100','display.bar-mode':'hidden','display.bar-position':'top','display.bar-timeout':'20',
    'appearance.mode':'dark','appearance.countdown':'mihrab','appearance.position':'auto','appearance.prayers':'all','appearance.favourites':'two_rows',
    'appearance.mihrab-opacity':'85','appearance.theme':'mihrab','appearance.background':'miqat_signature','appearance.lighting':'35','appearance.cycle':'0','tests.prayer':'0'};
  const trueIds = ['reminders.adhan','reminders.announce','radio.resume',...controls.filter(c=>c.section==='prayer-day').map(c=>c.id)];
  const appOptions = [pair('القرآن','Quran'),pair('الفيديو','Video'),pair('الموسيقى','Music'),pair('المتصفح','Browser')].map((x,i)=>({value:['quran','video','music','browser'][i],...x}));
  const extras = contract.extraSettings.map(c=>({...c, title:pair(c.ar,c.en), save:'immediate',
    options:c.choiceSource ? all.find(x=>x.id===c.choiceSource).options.filter(x=>c.values.includes(x.value)) : c.kind === 'list' ? appOptions:[], route:''}));
  const buttons = contract.remoteButtons.map(c=>({id:'remote.'+c.id,section:'remote',kind:'choice',save:'immediate',title:pair(c.ar,c.en),default:'@default',route:'',
    options:['@default','@home','@apps','@inputs','@settings','@dock'].map((value,i)=>({value,...indexed('buttonActions',i)})).concat(appOptions)}));
  const profiles = {};
  for (const platform of platforms) {
    const target = platform === 'android' ? 'android-tv' : 'webos';
    const paths = tvGapFiles[target];
    const gaps = read(paths.gapFile), choiceGaps = read(paths.choiceGapFile);
    const unsupported = new Map([...gaps, ...tvProfile.layout.platforms[target].excluded].map(x=>[x.id, x.reason]));
    const localAppearance = id => ['appearance.advanced', 'appearance.apply', 'appearance.presets'].includes(id);
    // Older version-1 clients reject unknown IDs even when a control is unavailable.
    const tvOnlySettings = ['appearance.counterclockwise', 'reminders.pause-media', 'reminders.screen', 'reminders.adhan-circle', 'reminders.adhan-background', 'about.auto-updates'];
    const entries = all.filter(c => !wireOnly || !tvOnlySettings.includes(c.id)).map(c=>{
      const onDevice = tvOnlySettings.includes(c.id) || platform === 'lg' && c.section === 'favourites' && c.kind === 'action';
      const localPlayback = platform === 'lg' && c.id === 'radio.playback';
      const missing = choiceGaps.find(x=>x.id===c.id)?.values || [];
      let options = c.options.filter(x=>!missing.includes(x.value));
      // The phone exposes the two independently persisted positions as separate editors.
      if(c.id==='appearance.position')options=options.filter(x=>!['top','bottom'].includes(x.value));
      let def = defaults[c.id];
      if (platform === 'android' && c.id === 'reminders.enabled') def = 'true';
      if (platform === 'lg' && c.id === 'appearance.background') def = read('shared/design/appearance.json').defaultBackground;
      if (platform === 'lg' && c.id === 'display.language') def = 'ar';
      if (platform === 'android' && c.id === 'reminders.volume') def = String(c.bounds[1]);
      if (platform === 'android' && c.id === 'display.bar-timeout') {
        options = options.map((option, i) => ({...option, ...indexed('dockAutoHideChoices', i)}));
        def = '0';
      }
      const save = c.id === 'appearance.theme' || c.id === 'appearance.background' ? 'immediate' : c.save;
      // Only auto-close is editable remotely. Preserve its existing section for v1 editors.
      const section = c.section === 'adhan-screen' ? 'reminders' : c.section;
      return {...c, section, save, options, default:def ?? (c.kind==='toggle' ? String(trueIds.includes(c.id)) : c.kind==='number' ? '0' : options[0]?.value || ''),
        available:!unsupported.has(c.id) && !localAppearance(c.id) && !onDevice && !localPlayback,
        reason:unsupported.get(c.id) || (localAppearance(c.id) ? 'This action belongs to the Appearance preview on the TV.' :
          localPlayback ? 'Use the Play and Stop actions for this TV.' : onDevice ? 'Change this setting on the TV.' : '')};
    });
    entries.push(...extras.filter(x=>x.profiles?.includes(platform)||!x.profiles&&platform==='android')
      .map(x=>unsupported.has(x.choiceSource) ? {...x,available:false,reason:unsupported.get(x.choiceSource)} : {...x,available:true}));
    if (platform === 'android') entries.push(...buttons.map(x=>({...x,available:true})));
    profiles[platform] = entries;
  }
  const tokens=read('shared/design/mihrab/tokens.json');
  const colors=mihrabColors(tokens);
  const themeData={mihrab:{version:1,colors}};
  for(const id of themes.filter(x=>!['mihrab','custom'].includes(x))) themeData[id]=read('shared/design/assets/themes/'+id+'.json');
  const sections={prayer:label('sectionPrayer'),reminders:label('sectionReminders'),adhan:label('adhanRow'),radio:label('sectionRadio'),display:label('sectionDisplay'),appearance:label('sectionAppearance'),
    network:pair('الشبكة','Network'),device:label('sectionDevice'),tests:pair('اختبارات التلفاز','TV tests'),offsets:label('prayerOffsets'),'prayer-day':pair('الأذان لكل صلاة','Adhan per prayer'),
    favourites:pair('التطبيقات المفضلة','Favourite apps'),apps:pair('التطبيقات','Apps'),remote:pair('أزرار الريموت','Remote buttons'),pairing:label('companionPhones')};
  const commands=read('companion/protocol/lan.json').commands;
  for(const id of commands)if(!all.some(c=>c.id===id&&c.kind==='action'))throw Error('Unknown canonical command: '+id);
  return {version:1,setupPlatforms:read('shared/data/tv-platforms.json'),commands,profiles,demoSystemLanguage:'ar',sections,colors,themeKeys:read('shared/design/appearance.json').colors,themeSurfaces:read('shared/design/appearance.json').surfaces,themes:themeData,appOptions,prayerNames:strings.prayerNames,text:phoneText(strings,controls), cities:cities.map(c=>({id:c.id,method:c.method,asr:cityAsr(c)}))};
}

function androidTvLayout(controls) {
  const {gapFile, choiceGapFile} = tvGapFiles['android-tv'];
  return resolveTvUi(controls, read('shared/data/tv-ui-contract.json'), 'android-tv', read(gapFile), read(choiceGapFile));
}

function writeAndroidBindings(project, controls, unavailable) {
  const directory = new URL(project + '/build/generated/shared-ui/tv/miqat/ui/', root);
  mkdirSync(directory, {recursive: true});
  if (!unavailable) rmSync(new URL('DeclaredUiGaps.java', directory), {force: true});
  for (const [name, source] of renderAndroidBindings(controls, unavailable))
    writeFileSync(new URL(name, directory), source);
}

export function androidPhoneRendererRows() {
  const {controls, presentedIds, settingsRows} = generatePhone().contract;
  return presentedIds.map(id => {
    const control = controls.find(row => row.semanticId === id);
    const section = control && settingsRows[control.section]?.includes(control.id) ? control.section : '';
    return [id, control?.id ?? id, section].join('|');
  });
}

const invoked = process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url);
if (invoked && process.argv[2] === '--record-android-saved-choices') {
  if (process.argv.length !== 3) throw new Error('Usage: node companion/generate.mjs --record-android-saved-choices');
  const history = recordAndroidPhoneSavedChoices(read(phoneProfilePath), read(androidPhoneChoiceMigrationsPath),
    read(androidPhoneSavedChoiceHistoryPath));
  writeFileSync(new URL(androidPhoneSavedChoiceHistoryPath, root), JSON.stringify(history, null, 2) + '\n');
  console.log('Recorded Android phone saved-choice history');
} else if (invoked) {
  if (process.argv[2] === '--check-android-rows') {
    const tv = process.argv[3] === 'tv';
    if (!tv && process.argv[3] !== 'phone') throw new Error('Expected tv or phone');
    const controls = read('shared/data/ui-contract.json');
    const rows = tv ? Object.values(androidTvLayout(controls).sections).flat().map(({id}) => [id, id, ''].join('|')) : androidPhoneRendererRows();
    const source = tv ? 'platforms/android-tv/src/main/java/tv/miqat/home' : 'companion/android/src/main/java/tv/miqat/companion';
    const check = spawnSync('java', [fileURLToPath(new URL('tools/AndroidUiRenderers.java', root)), tv ? 'tv' : 'phone',
      fileURLToPath(new URL(source, root)), ...rows], {stdio: 'inherit'});
    if (check.error) throw check.error;
    process.exit(check.status ?? 1);
  }
  if(process.argv[2]==='--android-tv') {
    const controls = read('shared/data/ui-contract.json');
    const {sections, gaps, excluded} = androidTvLayout(controls);
    writeAndroidBindings('platforms/android-tv', controls, [...gaps, ...excluded.map(row => ({...row, state:'excluded'}))]);
    const testAssets = new URL('platforms/android-tv/build/generated/tv-ui-test/', root);
    mkdirSync(testAssets, {recursive:true});
    const rows = Object.fromEntries(Object.entries(sections).flatMap(([surface, entries]) =>
      entries.map((row, index) => [row.id, {...row, surface, index}])));
    writeFileSync(new URL('tv-layout.json', testAssets), JSON.stringify(rows));
    const output=new URL('platforms/android-tv/build/generated/companion/',root);mkdirSync(output,{recursive:true});
    writeFileSync(new URL('catalog.json',output),JSON.stringify(generate(['android'], {wireOnly:true})));process.exit(0);
  }
  if(process.argv[2]==='--lg-tv') {
    const output=new URL('platforms/webos/build/service/',root);mkdirSync(output,{recursive:true});
    writeFileSync(new URL('companion-catalog.json',output),JSON.stringify(generate(['lg'], {wireOnly:true}).profiles.lg));process.exit(0);
  }
  const output = new URL('android/build/generated/companion/',import.meta.url);
  mkdirSync(output,{recursive:true});
  writeFileSync(new URL('catalog.json',output),JSON.stringify(generate()));
  const phone=generatePhone();
  writeAndroidBindings('companion/android', read('shared/data/ui-contract.json').filter(c => phone.contract.presentedIds.includes(c.id)));
  writeFileSync(new URL('phone.json',output),JSON.stringify(phone));
  const masks = new URL('masks/', output);
  mkdirSync(masks, {recursive: true});
  for (const id of phone.backgroundArt.patterns) {
    writeFileSync(new URL(id + '.png', masks), readFileSync(new URL(patternMaskPath(id), root)));
  }
  const res = new URL('android/build/generated/companion-res/',import.meta.url);
  mkdirSync(new URL('drawable/',res),{recursive:true});
  mkdirSync(new URL('values/',res),{recursive:true});
  mkdirSync(new URL('drawable-nodpi/',res),{recursive:true});
  writeFileSync(new URL('drawable-nodpi/miqat_icon.png',res),readFileSync(new URL('shared/design/artwork/icon.png',root)));
  writeFileSync(new URL('drawable-nodpi/miqat_mark.png',res),readFileSync(new URL('shared/design/assets/qr-mark.png',root)));
  mkdirSync(new URL('raw/',res),{recursive:true});
  writeFileSync(new URL('raw/miqat_short_tone.wav',res),shortTone());
  const icons=Object.entries({...read('shared/design/icons.json'),...Object.fromEntries(read('shared/design/prayer-icons.json').prayers.map(p=>[p.id,`<path d="${p.path}"/>`]))});
  for(const [id,svg] of icons)writeFileSync(new URL('drawable/companion_icon_'+id+'.xml',res),vectorIcon(svg,id==='back'));
  writeFileSync(new URL('values/companion_icons.xml',res),'<resources><string-array name="companion_icon_names" translatable="false">'+icons.map(([id])=>'<item>'+id+'</item>').join('')+'</string-array><array name="companion_icons">'+icons.map(([id])=>'<item>@drawable/companion_icon_'+id+'</item>').join('')+'</array></resources>');
  const catalog=generate(), colors=catalog.colors;
  writeFileSync(new URL('values/companion_colors.xml',res),'<resources>'+['lapis-900','lapis-800','gold-400','plaster-100','mist-400'].map(id=>'<color name="companion_'+id.replaceAll('-','_')+'">'+colors[id]+'</color>').join('')+
    Object.entries(read('shared/design/miqat-light.json')).filter(([id])=>['lapis-900','gold-400'].includes(id))
      .map(([id,color])=>'<color name="companion_light_'+id.replaceAll('-','_')+'">'+color+'</color>').join('')+'</resources>');
  const sampleTimes=['05:10','06:30','12:00','15:15','17:30','19:00'];
  for(const language of ['en','ar']) {
    const directory=new URL(language==='ar'?'values-ar/':'values/',res);
    mkdirSync(directory,{recursive:true});
    const entries=catalog.prayerNames[language].map((name,i)=>['widget_preview_prayer_'+i,name]);
    const sampleDate=new Intl.DateTimeFormat(language+'-u-ca-islamic-umalqura',{day:'numeric',month:'long',year:'numeric',timeZone:'UTC'}).format(new Date('2026-11-21T12:00:00Z'));
    const circleDate=language==='ar'?sampleDate.replace(/[0-9]/g,digit=>'٠١٢٣٤٥٦٧٨٩'[Number(digit)]):sampleDate;
    const cairo=read('shared/data/cities.json').find(city=>city.id==='cairo');
    const countdown=language==='ar'?'٢٤:٣٠':'24:30';
    entries.push(['widget_preview_metadata',sampleDate+' · '+cairo[language]],['widget_preview_hijri',circleDate],['widget_preview_countdown',countdown],['widget_preview_remaining',catalog.text.phone_remaining[language].replace('%s',countdown)]);
    const clock=new Intl.DateTimeFormat(language,{hour:'numeric',minute:'2-digit',hour12:phone.contract.storage.find(c=>c.id==='display.clock').default==='12',numberingSystem:language==='ar'?'arab':'latn',timeZone:'UTC'});
    entries.push(...sampleTimes.map((time,i)=>['widget_preview_time_'+i,clock.format(new Date('2026-11-21T'+time+':00Z'))]));
    const xml=entries.map(([name,value])=>'<string name="'+name+'">'+value.replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll("'","\\'")+'</string>').join('');
    writeFileSync(new URL('companion_widget_preview.xml',directory),'<resources>'+xml+'</resources>');
  }
  console.log('Generated companion catalog from canonical product sources');
}
