const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const {execFileSync} = require('node:child_process');
const {readUiBindings} = require('./check-ui.cjs');
const validateUi = require('./ui-validator');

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
const {contract, screens} = readUiBindings(appDir);
const mapBindings = change => screens.map(screen => ({...screen, bindings: screen.bindings.map(change)}));
assert.throws(() => validateUi(contract, mapBindings(binding => binding.id === 'about.credits' ? {...binding, kind: 'number'} : binding)),
  /Wrong UI control kind: about\.credits/);
assert.throws(() => validateUi(contract, mapBindings(binding => binding.id === 'appearance.position' ?
  {...binding, values: binding.values.filter(value => value !== 'top')} : binding)),
  /Missing UI choice: appearance\.position=top/);
assert.throws(() => validateUi(contract, [...screens, {name: 'undeclared', bindings: [{id: 'apps.uninstall', kind: 'action'}]}]),
  /Duplicate UI control: apps\.uninstall/);
function validateApp(source, language = 'ar') {
  assert.notEqual(source, appSource);
  const app = readUiBindings(appDir, source, language);
  validateUi(app.contract, app.screens);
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
  /Missing UI control: about\./);
assert.throws(() => validateApp(appSource.replace("if (action === 'offsets')", "if (action === 'unreachable-offsets')")),
  /Missing UI control: offsets\./);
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
  assert.equal(data.surfaces[theme].name, preset.surface || 'classic', 'theme keeps its canonical surface: ' + theme);
  const css = fs.readFileSync(path.join(out, 'app', theme === 'mihrab' ? 'style.css' : 'theme-' + theme + '.css'), 'utf8');
  assert.ok(!css.includes('{{'), 'all design tokens resolved');
  assert.ok(css.includes('background:' + data.surfaces[theme].fill), 'actual stylesheet consumes its surface fill');
  for (const [key, value] of Object.entries(preset.colors || {})) assert.equal(data.palettes[theme][key], value, 'retain all canonical theme colors');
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
