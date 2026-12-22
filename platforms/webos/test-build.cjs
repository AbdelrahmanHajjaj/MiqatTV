const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const {execFileSync} = require('node:child_process');
const {readUiBindings, validateBindings} = require('./check-ui.cjs');

const readJson = file => JSON.parse(fs.readFileSync(path.join(__dirname, file), 'utf8'));
const version = readJson('package.json').version;
for (const file of ['package-lock.json', 'app/appinfo.json', 'service/package.json']) {
  assert.equal(readJson(file).version, version, file + ' must match the app version');
}
assert.equal(readJson('package-lock.json').packages[''].version, version);
assert.equal(readJson('app/appinfo.json').bgImage, readJson('app/appinfo.json').splashBackground,
  'webOS 1.x/2.x activation background must use the same loading artwork');

const out = path.join(__dirname, 'build');
const sentinels = ['app', 'service'].map(part => path.join(out, part, 'stale-test-output.txt'));
if (fs.existsSync(out)) assert.equal(fs.realpathSync(out), out, 'test output must stay inside the project');
for (const file of sentinels) {
  fs.mkdirSync(path.dirname(file), {recursive: true});
  assert.equal(fs.realpathSync(path.dirname(file)), path.dirname(file));
  fs.writeFileSync(file, 'An earlier build left this file behind.');
}
execFileSync(process.execPath, [path.join(__dirname, 'build.cjs')], {stdio: 'inherit'});
for (const file of sentinels) assert.ok(!fs.existsSync(file), 'stale generated output must not be packaged');
const appDir = path.join(out, 'app');
const appSource = fs.readFileSync(path.join(appDir, 'app.js'), 'utf8');
const {contract, screens, defaults} = readUiBindings(appDir);
const mapBindings = change => screens.map(screen => ({...screen, bindings: screen.bindings.map(change)}));
assert.throws(() => validateBindings(contract, mapBindings(binding => binding.id === 'about.credits' ? {...binding, kind: 'number'} : binding)),
  /Wrong UI control kind: about\.credits/);
assert.throws(() => validateBindings(contract, mapBindings(binding => binding.id === 'appearance.position' ?
  {...binding, values: binding.values.slice().reverse()} : binding)),
  /Wrong LG UI menu: appearance\.position/);
assert.throws(() => validateBindings(contract, mapBindings(binding => binding.id === 'appearance.position' && binding.values.includes('auto') ?
  {...binding, values: binding.values.concat('top')} : binding)), /Wrong LG UI menu: appearance\.position/);
assert.throws(() => validateBindings(contract, screens, {...defaults, 'appearance.position': {...defaults['appearance.position'], compact: 'bottom'}}),
  /Wrong LG default: appearance\.position/);
assert.throws(() => validateBindings(contract, [...screens, {name: 'undeclared', bindings: [{id: 'apps.uninstall', kind: 'action'}]}]),
  /Unexpected LG UI control: apps\.uninstall/);
function validateApp(source, language = 'ar') {
  assert.notEqual(source, appSource);
  const app = readUiBindings(appDir, source, language);
  validateBindings(app.contract, app.screens);
}
assert.throws(() => validateApp(appSource.replace('html = aboutMarkup();', "html = '';")),
  /Missing UI control: about\./);
assert.throws(() => validateApp(appSource.replace("(binding ? ' data-ui=", "(binding && binding.id !== 'about.credits' ? ' data-ui=")),
  /Missing UI control: about\.credits/);
assert.throws(() => validateApp(appSource.replace('html = aboutMarkup();', 'html = aboutMarkup() + aboutMarkup();')),
  /Duplicate LG UI control: about\.changelog on about/);
assert.throws(() => validateApp(appSource.replace('html = aboutMarkup();', "html = prefs.lang === 'en' ? '' : aboutMarkup();"), 'en'),
  /Missing UI control: about\./);
assert.throws(() => validateApp(appSource.replace("row('device.about', 'about',", "row('device.about', 'unreachable-about',")),
  /Unexpected LG UI control: device\.startup on about/);
const disableButton = condition => appSource.replace("return '<button data-action=\"' + action",
  "return '<button' + (" + condition + " ? ' disabled' : '') + ' data-action=\"' + action");
const disabledAbout = disableButton("action === 'about'");
const disabledApp = disableButton("action === 'native-app' && view === 'apps' && value === prefs.favourites[1]");
const disabledMethodChoice = disableButton("action === 'choose' && value === 'MUSLIM_WORLD_LEAGUE'");
const emptyHomeLayout = appSource.replace("label + '<span class=\"value segments\">' + segments + '</span>'",
  "action === 'homeLayout' ? '' : label + '<span class=\"value segments\">' + segments + '</span>'");
const disabledPairing = appSource.replace('open.disabled = companion.supported !== true || companion.starting || !!companion.failure;',
  'open.disabled = true;');
const ignoredHiddenLayout = appSource.replace('function saveInline(key, value) {',
  "function saveInline(key, value) { if (key === 'homeLayout' && value === 'hidden') { return; }");
const commentedAbout = appSource.replace("row('device.about', 'about', '')",
  "'<!--' + row('device.about', 'about', '') + '-->'");
const aboutInTemplate = appSource.replace("row('device.about', 'about', '')",
  "'<template>' + row('device.about', 'about', '') + '</template>'");
const aboutInDisabledFieldset = appSource.replace("row('device.about', 'about', '')",
  "'<fieldset disabled>' + row('device.about', 'about', '') + '</fieldset>'");
const aboutAsText = appSource.replace("row('device.about', 'about', '')",
  "'<textarea>' + row('device.about', 'about', '') + '</textarea>'");
const methodOutsideSettingsRows = appSource.replace("row('prayer.method', 'method', methodName(prefs.method || city.method), 'choice')",
  "'</div>' + row('prayer.method', 'method', methodName(prefs.method || city.method), 'choice') + '<div class=\"settings-rows\">'");
const wrongService = appSource.replace("'luna://tv.miqat.webos.service/' + method", "'luna://tv.miqat.unknown/' + method");
const wrongStartupMethod = appSource.replace("function load(retry) {\n    request('status'",
  "function load(retry) {\n    request('invalidStatus'");
const inputsAtStartup = appSource.replace("function load(retry) {\n    request('status'",
  "function load(retry) {\n    request('inputs'");
const pairingWithoutSession = appSource.replace('var payload = {session: companionSession, action: action,',
  'var payload = {action: action,');
const pairingWithoutActivePage = appSource.replace("pairingPage: view === 'pairing'", 'pairingPage: false');
const methodDoesNotSave = appSource.replace("if (action === 'choose') {", "if (action === 'choose') { if (picker === 'method') return;");
const adhanWithoutHdmi = appSource.replace("overlay.className += ' over-input';", '');
const aboutWithDuplicateAction = appSource.replace("row('device.about', 'about', '')",
  `row('device.about', 'about', '').replace('<button ', '<button data-action="unreachable-about" ')`);
const adhanWithMutedHdmi = appSource.replace("if (adhanInputMode === 'lower') { video.volume = 0.15; }",
  "if (adhanInputMode === 'lower') { video.volume = 0.15; video.muted = true; }");
const adhanMuteRemovesVideo = appSource.replace("if (video.muted) { overlay.querySelector('.call-input-sound').textContent = s('adhanHideInput'); return; }",
  "if (video.muted) { releaseVideo(); return; }");
const adhanWithoutVolumeOwner = appSource.replace("{action: 'prepare', id: id}", "{action: 'prepare'}");
const companionRow = "row('device.companion', 'companion', '')";
const pairedPhonesInDetails = appSource.replace(companionRow, `'<details><summary>Other</summary>' + ${companionRow} + '</details>'`);
const pairedPhonesWithHiddenAncestor = appSource.replace(companionRow, `'<div style="display: none !important">' + ${companionRow} + '</div>'`);
const pairingCodeUnavailable = appSource.replace('if (qr && companion.open) {', "if (qr && companion.open) { throw new Error('Pairing code unavailable');");
const layoutWithoutExpected = appSource.replace("request('savePrefs', {expected: prefs, prefs: next}",
  "request('savePrefs', {prefs: next}");
const pairingWithoutSubscription = appSource.replace("'luna://tv.miqat.webos.service/companionForeground', JSON.stringify({subscribe: true})",
  "'luna://tv.miqat.webos.service/companionForeground', JSON.stringify({})");
const duplicateDisabledCredits = appSource.replace('html = aboutMarkup();',
  `html = aboutMarkup() + '<button disabled data-ui="about.credits" data-ui-kind="action"></button>';`);
const unknownDisabledControl = appSource.replace('html = aboutMarkup();',
  `html = aboutMarkup() + '<button disabled data-ui="unknown-control" data-ui-kind="action"></button>';`);
const appsUninstall = appSource.replace(`html = '<section class="page apps-page"><div class="apps-heading">' +`,
  `html = '<section class="page apps-page"><button data-ui="apps.uninstall" data-ui-kind="action"></button><div class="apps-heading">' +`);
const methodOption = "button('choose', escape(item.label), item.value, 'item')";
function extraDisabledMethod(value) {
  return appSource.replace(methodOption, `${methodOption} + (item.value === 'MUSLIM_WORLD_LEAGUE' ?
    '<button disabled data-action="choose" data-value="${value}"></button>' : '')`);
}
for (const language of ['ar', 'en']) {
  assert.throws(() => validateApp(disabledAbout, language), /Disabled LG UI navigation trigger: about/);
  assert.throws(() => validateApp(disabledApp, language), /Cannot focus LG app tile:/);
  assert.throws(() => validateApp(disabledMethodChoice, language), /Missing UI choice: prayer\.method=MUSLIM_WORLD_LEAGUE/);
  assert.throws(() => validateApp(emptyHomeLayout, language), /Missing LG UI choice navigation trigger: homeLayout\[0\]/);
  assert.throws(() => validateApp(disabledPairing, language), /Disabled LG UI navigation trigger: pairing-open/);
  assert.throws(() => validateApp(ignoredHiddenLayout, language), /LG Home Layout did not apply: hidden/);
  assert.throws(() => validateApp(commentedAbout, language), /Missing LG UI navigation trigger: device\.about/);
  assert.throws(() => validateApp(aboutInTemplate, language), /Missing LG UI navigation trigger: device\.about/);
  assert.throws(() => validateApp(aboutInDisabledFieldset, language), /Disabled LG UI navigation trigger: about/);
  assert.throws(() => validateApp(aboutAsText, language), /Missing LG UI navigation trigger: device\.about/);
  assert.throws(() => validateApp(methodOutsideSettingsRows, language), /Missing UI editor binding: method/);
  assert.throws(() => validateApp(wrongService, language), /Unexpected LG service request: luna:\/\/tv\.miqat\.unknown\/status/);
  assert.throws(() => validateApp(wrongStartupMethod, language), /Unexpected LG service request: luna:\/\/tv\.miqat\.webos\.service\/invalidStatus/);
  assert.throws(() => validateApp(inputsAtStartup, language), /LG startup did not read saved settings/);
  assert.throws(() => validateApp(pairingWithoutSession, language), /Unexpected LG service request: .*\/companionPairing/);
  assert.throws(() => validateApp(pairingWithoutActivePage, language), /Unexpected LG service request: .*\/companionPairing/);
  assert.throws(() => validateApp(layoutWithoutExpected, language), /LG Home Layout did not apply:/);
  assert.throws(() => validateApp(pairingWithoutSubscription, language), /Unexpected LG service request: .*\/companionForeground/);
  assert.throws(() => validateApp(duplicateDisabledCredits, language), /Duplicate LG UI control: about\.credits on about/);
  assert.throws(() => validateApp(unknownDisabledControl, language), /Unknown UI control: unknown-control/);
  assert.throws(() => validateApp(appsUninstall, language), /Unexpected LG UI control: apps\.uninstall/);
  assert.throws(() => validateApp(extraDisabledMethod('unknown-method'), language), /Unknown UI choice: prayer\.method=unknown-method/);
  assert.throws(() => validateApp(extraDisabledMethod('MUSLIM_WORLD_LEAGUE'), language), /Duplicate UI choice: prayer\.method=MUSLIM_WORLD_LEAGUE/);
  assert.throws(() => validateApp(methodDoesNotSave, language), /LG calculation method did not save/);
  assert.throws(() => validateApp(adhanWithoutHdmi, language), /LG Adhan HDMI sound control is unavailable/);
  assert.throws(() => validateApp(aboutWithDuplicateAction, language), /Unexpected LG UI control: device\.startup on about/);
  assert.throws(() => validateApp(adhanWithMutedHdmi, language), /LG Adhan HDMI audio was already muted/);
  assert.throws(() => validateApp(adhanMuteRemovesVideo, language), /Muting HDMI removed the LG Adhan video source/);
  assert.throws(() => validateApp(adhanWithoutVolumeOwner, language), /Unexpected LG service request: .*\/audioVolume/);
  assert.throws(() => validateApp(pairedPhonesInDetails, language), /Disabled LG UI navigation trigger: companion/);
  assert.throws(() => validateApp(pairedPhonesWithHiddenAncestor, language), /Disabled LG UI navigation trigger: companion/);
  assert.throws(() => validateApp(pairingCodeUnavailable, language), /LG pairing did not render its QR code/);
}
assert.throws(() => validateApp(appSource.replace("if (action === 'offsets')", "if (action === 'unreachable-offsets')")),
  /Unexpected LG UI control: reminders\.enabled on settings\/offsets/);
assert.throws(() => validateApp(appSource.replace("favouriteMenu.replacing = true; render('favourites-slot'); return;", 'return;')),
  /Missing LG UI navigation trigger: favourites-slot/);
assert.throws(() => validateApp(appSource.replace("show('room-bearing', 'room-confirm'); return;", 'return;')),
  /Missing LG UI navigation trigger: room-confirm/);
assert.throws(() => validateApp(appSource.replace('list.slice(start, start + 6).map(function (item)',
  "list.slice(start, start + 6).filter(function (item) { return item.value !== 'MUSLIM_WORLD_LEAGUE'; }).map(function (item)")),
  /Missing UI choice: prayer\.method=MUSLIM_WORLD_LEAGUE/);
const appinfo = readJson('build/app/appinfo.json');
assert.equal(appinfo.version, process.env.MIQAT_RELEASE_VERSION || version);
assert.equal(readJson('build/service/package.json').version, appinfo.version);
assert.equal(appinfo.title, 'Miqat');
assert.equal(appinfo.id, 'tv.miqat.webos', 'independent Miqat application identity');
const serviceInfo = readJson('build/service/services.json');
assert.equal(serviceInfo.id, appinfo.id + '.service');
assert.equal(serviceInfo.services[0].name, serviceInfo.id);
assert.equal(readJson('build/service/package.json').name, serviceInfo.id);
for (const [property, source, width, height] of [
  ['splashBackground', '../../shared/design/artwork/splash.png', 1920, 1080],
  ['icon', 'app/icon.png', 80, 80],
  ['largeIcon', 'app/icon-large.png', 130, 130]
]) {
  const png = fs.readFileSync(path.join(out, 'app', appinfo[property]));
  assert.deepEqual(png, fs.readFileSync(path.join(__dirname, source)), 'package the exact ' + property + ' image');
  assert.equal(png.subarray(0, 8).toString('hex'), '89504e470d0a1a0a', property + ' must be PNG');
  assert.equal(png.subarray(12, 16).toString(), 'IHDR');
  assert.equal(png.readUInt32BE(16), width, property + ' width');
  assert.equal(png.readUInt32BE(20), height, property + ' height');
  assert.equal(png[25], 2, property + ' uses opaque RGB');
}
const headerMark = fs.readFileSync(path.join(out, 'app/mark.png'));
assert.equal(headerMark[25], 6, 'the in-app C2 mark needs an alpha channel');
assert.doesNotMatch(appSource, /src=["']icon(?:-large)?[.]png/, 'launcher tiles must stay out of themed screens');
assert.deepEqual(fs.readFileSync(path.join(out, 'service/trust/usertrust-rsa.pem')),
  fs.readFileSync(path.join(__dirname, 'service/trust/usertrust-rsa.pem')), 'package the exact verified public HTTPS root');
for (const file of ['trust/isrg-root-x1.pem', 'licenses/update-ca.txt']) {
  assert.deepEqual(fs.readFileSync(path.join(out, 'service', file)),
    fs.readFileSync(path.join(__dirname, 'service', file)), 'package the exact LG update trust file ' + file);
}
assert.deepEqual(fs.readFileSync(path.join(out,'service/companion-lan.json')),fs.readFileSync(path.join(__dirname,'../../companion/protocol/lan.json')));
assert.deepEqual(fs.readFileSync(path.join(out,'service/licenses/node-forge.txt')),fs.readFileSync(path.join(__dirname,'node_modules/node-forge/LICENSE')));
assert.deepEqual(fs.readFileSync(path.join(out,'app/qrcode.js')),fs.readFileSync(require.resolve('qrcode-generator')));
assert.deepEqual(fs.readFileSync(path.join(out,'app/licenses/qrcode-generator.txt')),fs.readFileSync(path.join(__dirname,'../../shared/design/assets/licenses/qrcode-generator.txt')));
assert.ok(fs.readdirSync(path.join(out,'service/vendor/forge')).every(name=>name.endsWith('.js')),'only Forge library sources ship; no upstream examples/test keys');
const { runInNewContext } = require('node:vm');
const data = runInNewContext(fs.readFileSync(path.join(out, 'app/data.js'), 'utf8') + ';MiqatData;');
assert.equal(data.qrMark, 'data:image/png;base64,' + fs.readFileSync(path.join(__dirname, '../../shared/design/assets/qr-mark.png')).toString('base64'), 'package the approved alpha mark unchanged');
const root = path.resolve(__dirname, '../..');
const design = require('../../shared/design/appearance.json');
const tokens = require('../../shared/design/mihrab/tokens.json');
const {AppearanceLighting, parseThemePreset} = require(path.join(appDir, 'Miqat-core.js')).tv.miqat.core;
const baseColors = design.colors.map(role => tokens.color[role].$value);
const presetOptions = [design.colors, baseColors, Array.from(data.backgroundLabelIds), design.surfaces];
const partialColors = {'gold-400': '#8EDBD2', 'lapis-950': '#081921'};
const partialPreset = parseThemePreset(JSON.stringify({version: 1, colors: partialColors}), ...presetOptions);
assert.deepEqual(partialPreset.overrideRoles, Object.keys(partialColors), 'CSS overrides retain source order');
assert.deepEqual(partialPreset.palette, design.colors.map((role, index) => partialColors[role] ?? baseColors[index]),
  'the preset parser merges partial overrides with canonical defaults');
const duplicateRole = '{"version":1,"colors":{"gold-400":"#8EDBD2","gold\\u002d400":"#ABCDEF"}}';
assert.equal(parseThemePreset(duplicateRole, ...presetOptions), null, 'the LG preset parser rejects escaped duplicate keys');
assert.deepEqual(Array.from(data.backgrounds), ['theme', ...design.proceduralBackgrounds.map(id => id === 'solid' ? 'plain' : id), ...design.patterns, ...design.scenes]);
const backgroundArt = runInNewContext('delete Array.prototype.includes;\n'
  + fs.readFileSync(path.join(out, 'app/background-art.js'), 'utf8') + ';window.MiqatBackgroundArt;', {window: {}});
for (const scene of design.proceduralBackgrounds)
  assert.match(backgroundArt.sceneSvg(scene, data.palettes.mihrab, 70, 12), /^<svg .+<\/svg>$/, 'legacy WebKit renders ' + scene);
assert.equal(data.backgroundTile.path, require('../../shared/design/background-tile.json').path);
assert.equal(JSON.stringify(data.prayerIcons), JSON.stringify(JSON.parse(fs.readFileSync(path.join(root,'shared/design/prayer-icons.json'),'utf8'))), 'LG ships exact canonical prayer icons');
for (const theme of data.themes) {
  const preset = theme === 'mihrab' ? {background: data.defaultBackground} : JSON.parse(fs.readFileSync(path.join(root, 'shared/design/assets/themes', theme + '.json')));
  assert.equal(data.presetBackgrounds[theme], preset.background === 'solid' ? 'plain' : preset.background, 'preset carries its canonical paired background: ' + theme);
  assert.equal(data.presetLighting[theme], preset.lighting ?? AppearanceLighting.DEFAULT, 'preset carries its canonical lighting: ' + theme);
  assert.equal(data.surfaces[theme].name, preset.surface || 'classic', 'theme keeps its canonical surface: ' + theme);
  const css = fs.readFileSync(path.join(out, 'app', theme === 'mihrab' ? 'style.css' : 'theme-' + theme + '.css'), 'utf8');
  assert.ok(!css.includes('{{'), 'all design tokens resolved');
  assert.ok(css.includes('background:' + data.surfaces[theme].fill), 'actual stylesheet consumes its surface fill');
  const expectedPalette = Object.fromEntries(design.colors.map((role, index) => [role, preset.colors?.[role] ?? baseColors[index]]));
  assert.equal(JSON.stringify(data.palettes[theme]), JSON.stringify(expectedPalette), 'retain canonical overrides, defaults and role order: ' + theme);
  for (const pattern of data.patterns) {
    const file = theme + '-' + pattern + '.svg';
    const svg = fs.readFileSync(path.join(out, 'app/patterns', file), 'utf8');
    assert.ok(css.includes('patterns/' + file), 'Home loads its own palette mask');
    assert.ok(svg.includes('stroke="' + data.palettes[theme]['gold-400'] + '"'), 'mask ink follows the selected palette');
    const opacity = Number(/stroke-opacity="([^"]+)"/.exec(svg)[1]);
    assert.ok(opacity >= 0.13 && opacity <= 0.22, 'decoration remains visible without overpowering content');
  }
}
for (const id of data.scenes) {
  const name = id + '.jpg';
  assert.deepEqual(fs.readFileSync(path.join(out, 'app/backgrounds', name)), fs.readFileSync(path.join(root, 'shared/design/assets/backgrounds', name)), 'ship the canonical local landscape');
  const css = fs.readFileSync(path.join(out, 'app/style.css'), 'utf8');
  assert.ok(css.includes('[data-pattern=' + id + '] .home') && css.includes('backgrounds/' + name), 'Home binds the scenic choice');
}
for (const font of ['alexandria_regular' , 'alexandria_medium', 'alexandria_semibold']) {
  assert.deepEqual(fs.readFileSync(path.join(out, 'app/fonts', font + '.ttf')),
    fs.readFileSync(path.join(root, 'shared/design/resources/font', font + '.ttf')), 'package the shared typeface: ' + font);
}
console.log('PASS: rebuild removes stale app/service output.');
