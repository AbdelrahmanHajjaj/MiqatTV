const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const acorn = require('acorn');
const validateUi = require('./ui-validator');
const samplePairingCode = fs.readFileSync(path.join(__dirname, '../../companion/android-shared/src/test/resources/qr-vectors.tsv'), 'utf8')
  .split('\n', 1)[0].trim().split('\t')[4];

function attributes(tag) {
  const attrs = new Map();
  for (const [, key, quoted, single, bare] of tag.matchAll(/([^\s"'<>/=]+)(?:\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'<>`=]+)))?/g)) {
    const name = key.toLowerCase();
    if (!attrs.has(name)) attrs.set(name, (quoted ?? single ?? bare ?? '')
      .replaceAll('&quot;', '"').replaceAll('&#39;', "'").replaceAll('&lt;', '<').replaceAll('&gt;', '>').replaceAll('&amp;', '&'));
  }
  return attrs;
}

const voidTags = new Set(['AREA', 'BASE', 'BR', 'COL', 'EMBED', 'HR', 'IMG', 'INPUT', 'LINK', 'META', 'PARAM', 'SOURCE', 'TRACK', 'WBR']);
const textTags = new Set(['IFRAME', 'NOEMBED', 'NOFRAMES', 'NOSCRIPT', 'SCRIPT', 'STYLE', 'TEXTAREA', 'TITLE', 'XMP']);

function renderTree(html, parent, element) {
  const children = [], stack = [{node: parent, children}];
  const tokens = /<!--[\s\S]*?(?:-->|$)|<(\/?)([a-z][\w:-]*)((?:[^>"']|"[^"]*"|'[^']*')*)>/gi;
  for (let token; (token = tokens.exec(html));) {
    const [, close, name, raw] = token;
    if (!name) continue;
    const tag = name.toUpperCase();
    if (close) {
      const ended = stack.findLastIndex(({node}) => node.tagName === tag);
      if (ended > 0) stack.length = ended;
      continue;
    }
    const current = stack.at(-1), siblings = [];
    const textEnd = html.indexOf('<', tokens.lastIndex);
    const text = html.slice(tokens.lastIndex, textEnd < 0 ? html.length : textEnd);
    const node = element(tag, attributes(raw.replace(/\/$/, '')), current.node, siblings, text);
    current.children.push(node);
    if (tag === 'PLAINTEXT') break;
    if (textTags.has(tag)) {
      const end = new RegExp(`</${tag}(?=[\\s/>])[^>]*>`, 'gi');
      end.lastIndex = tokens.lastIndex;
      tokens.lastIndex = end.test(html) ? end.lastIndex : html.length;
      continue;
    }
    if (!voidTags.has(tag) && !raw.endsWith('/')) stack.push({node, children: siblings});
  }
  return children;
}

function buttonDisabled(node) {
  if (node.disabled) return true;
  for (let parent = node.parentNode; parent; parent = parent.parentNode) {
    if (parent.tagName !== 'FIELDSET' || !parent.disabled) continue;
    const legend = parent.childElements().find(child => child.tagName === 'LEGEND');
    if (!legend?.contains(node)) return true;
  }
  return false;
}

function matchesPart(node, part) {
  const tag = part.match(/^[\w-]+/)?.[0];
  if (tag && node.tagName !== tag.toUpperCase()) return false;
  const filters = part.slice(tag?.length ?? 0);
  let matched = 0;
  for (const [token, name, attr, operator, quoted, bare, negated] of filters.matchAll(
    /\.([\w-]+)|\[([\w-]+)(?:(~=|=)(?:"([^"]*)"|([^\]]+)))?\]|:not\(([^)]+)\)/g)) {
    matched += token.length;
    if (name && !node.className.split(/\s+/).includes(name)) return false;
    if (negated && (negated === ':disabled' ? buttonDisabled(node) : matchesPart(node, negated))) return false;
    if (attr) {
      const value = node.getAttribute(attr), expected = quoted ?? bare;
      if (value === null || operator === '=' && value !== expected || operator === '~=' && !value.split(/\s+/).includes(expected)) return false;
    }
  }
  return matched === filters.length;
}

function matchesSelector(node, parts) {
  if (!matchesPart(node, parts.at(-1))) return false;
  let ancestor = node.parentNode;
  for (let i = parts.length - 2; i >= 0; i--) {
    while (ancestor && !matchesPart(ancestor, parts[i])) ancestor = ancestor.parentNode;
    if (!ancestor) return false;
    ancestor = ancestor.parentNode;
  }
  return true;
}

function documentFixture() {
  const nodes = new Map();
  const listeners = new Map();
  const document = {documentElement: {}, hidden: false, addEventListener: (name, listen) => listeners.set(name, listen)};
  function element(tagName = 'DIV', attrs = new Map(), parentNode = null, rendered, text = '') {
    const events = new Map();
    const children = [];
    let html = '';
    const style = Object.fromEntries((attrs.get('style') ?? '').split(';').filter(rule => rule.includes(':'))
      .map(rule => [rule.slice(0, rule.indexOf(':')).trim().toLowerCase(),
        rule.slice(rule.indexOf(':') + 1).replace(/\s*!\s*important\s*$/i, '').trim()]));
    return {
      style, tagName, parentNode, scrollLeft: 0, scrollTop: 0,
      get className() { return attrs.get('class') ?? ''; },
      set className(value) { attrs.set('class', value); },
      get innerHTML() { return html; },
      set innerHTML(value) {
        for (const child of [...children, ...(rendered || [])]) {
          detach(child);
        }
        children.length = 0;
        rendered = undefined;
        html = value;
        text = '';
      },
      get textContent() { return text; },
      set textContent(value) { this.innerHTML = ''; text = String(value); },
      childElements() { return [...(rendered ??= renderTree(html, this, element)), ...children]; },
      get firstElementChild() { return this.childElements()[0] ?? null; },
      get firstChild() { return this.firstElementChild; },
      get disabled() { return attrs.has('disabled'); },
      set disabled(value) {
        if (value) attrs.set('disabled', '');
        else attrs.delete('disabled');
      },
      getAttribute: key => attrs.get(key) ?? null,
      hasAttribute: key => attrs.has(key),
      setAttribute: (key, value) => attrs.set(key, value),
      removeAttribute: key => attrs.delete(key),
      querySelector(selector) {
        return this.querySelectorAll(selector)[0] || null;
      },
      querySelectorAll(selector) {
        const groups = selector.split(/,(?=(?:[^"]*"[^"]*")*[^"]*$)/)
          .map(group => group.match(/(?:\[[^\]]*\]|:not\([^)]+\)|[^\s[])+/g)).filter(Boolean);
        const found = [];
        function visit(node) {
          if (groups.some(parts => matchesSelector(node, parts))) found.push(node);
          if (node.tagName !== 'TEMPLATE') node.childElements().forEach(visit);
        }
        this.childElements().forEach(visit);
        return found;
      },
      contains(target) {
        for (let node = target; node; node = node.parentNode) if (node === this) return true;
        return false;
      },
      focus() { if (interactive(this)) document.activeElement = this; },
      click() { if (interactive(this)) stage.dispatch('click', {target: this}); },
      appendChild(child) {
        if (child.parentNode) child.parentNode.removeChild(child);
        child.parentNode = this;
        children.push(child);
      },
      removeChild(child) {
        const list = children.includes(child) ? children : rendered;
        const index = list?.indexOf(child) ?? -1;
        assert.ok(index >= 0, 'Cannot remove an unmounted LG fixture element');
        list.splice(index, 1);
        detach(child);
      },
      addEventListener: (name, listen) => events.set(name, listen),
      dispatch: (name, event) => events.get(name)(event),
      pause() {},
      load() {},
      play() {},
    };
  }
  function detach(child) {
    if (child.contains(document.activeElement)) document.activeElement = null;
    child.parentNode = null;
  }
  document.createElement = tag => element(tag.toUpperCase());
  document.getElementById = id => {
    if (!nodes.has(id)) nodes.set(id, element());
    return nodes.get(id);
  };
  const stage = document.getElementById('stage');
  const screen = document.getElementById('screen');
  const overlay = document.getElementById('overlay');
  screen.parentNode = overlay.parentNode = stage;

  function interactive(node) {
    if (!stage.contains(node)) return false;
    for (let current = node; current; current = current.parentNode) {
      if (current.hasAttribute('hidden') || current.hasAttribute('inert') || current.style.display === 'none' ||
          current.style.visibility === 'hidden' || current.style.visibility === 'collapse' ||
          current.tagName === 'TEMPLATE' || current.tagName === 'BUTTON' && buttonDisabled(current)) return false;
      if (current.tagName === 'DETAILS' && !current.hasAttribute('open') &&
          !current.childElements().find(child => child.tagName === 'SUMMARY')?.contains(node)) return false;
    }
    return true;
  }

  function button(action, value, surface = screen) {
    const selector = '[data-action=' + JSON.stringify(action) + ']' +
      (value === undefined ? '' : '[data-value=' + JSON.stringify(value) + ']');
    const target = surface.querySelector(selector);
    assert.ok(target, 'Missing LG UI navigation trigger: ' + action);
    return target;
  }
  function click(action, value) {
    const target = button(action, value);
    assert.ok(interactive(target), 'Disabled LG UI navigation trigger: ' + action);
    stage.dispatch('click', {target});
  }
  function clickChoice(action, index) {
    const control = button(action);
    assert.ok(interactive(control), 'Disabled LG UI navigation trigger: ' + action);
    const target = control.querySelector('span[data-choice-index=' + JSON.stringify(String(index)) + ']');
    assert.ok(target, 'Missing LG UI choice navigation trigger: ' + action + '[' + index + ']');
    assert.ok(interactive(target), 'Disabled LG UI choice navigation trigger: ' + action + '[' + index + ']');
    stage.dispatch('click', {target});
  }
  function key(type, keyCode) {
    listeners.get(type)({keyCode, preventDefault() {}});
  }
  return {document, stage, screen, overlay, button, click, clickChoice, key, interactive};
}

function serviceFixture(context, language) {
  const prefs = context.Miqat.prefs;
  const inputs = context.Miqat.inputIds.map(context.Miqat.input);
  const current = context.Miqat.input('HDMI_2');
  const qr = context.PairingQr.decode(samplePairingCode);
  const state = {prefs: prefs(language === 'ar' ? {} : {lang: language}), startup: {enabled: true}};
  const companion = {supported: true, open: false, ownsPairing: false, phones: [
    {id: 'first-phone', name: 'First phone'}, {id: 'second-phone', name: 'Second phone'},
  ]};
  const serviceUri = 'luna://tv.miqat.webos.service/';
  const session = 'render-check';
  const unexpectedCalls = [];
  let subscription, prepareAudio, pairingPage = false, statusRead = false;
  function publish() {
    subscription({returnValue: true, subscribed: true, session, companion});
  }
  function PalmServiceBridge() {
    this.cancel = () => {};
    this.call = (uri, raw) => {
      const payload = JSON.parse(raw);
      const respond = reply => this.onservicecallback(JSON.stringify(reply));
      switch (uri) {
        case serviceUri + 'companionForeground':
          if (payload.subscribe === true) {
            subscription = respond;
            publish();
            return;
          }
          break;
        case serviceUri + 'companionUi':
          if (payload.session === session && typeof payload.editing === 'boolean' && typeof payload.pairingPage === 'boolean') {
            pairingPage = payload.pairingPage;
            respond({returnValue: true});
            return;
          }
          break;
        case serviceUri + 'companionPairing':
          if (payload.action === 'open' && payload.session === session && pairingPage) {
            companion.open = companion.ownsPairing = true;
            companion.attempt = payload.attempt;
            companion.qr = qr;
            respond({returnValue: true});
            publish();
            return;
          }
          break;
        case 'luna://com.webos.settingsservice/getSystemSettings':
          respond({returnValue: false});
          return;
        case serviceUri + 'savePrefs': {
          const merged = context.Miqat.mergePrefs(state.prefs, payload.expected, payload.prefs);
          if (merged.conflicts.length) {
            respond({returnValue: false, conflicts: merged.conflicts, prefs: merged.prefs});
            return;
          }
          state.prefs = merged.prefs;
          respond({returnValue: true, prefs: state.prefs});
          return;
        }
        case serviceUri + 'status':
          statusRead = true;
          respond({returnValue: true, state});
          return;
        case serviceUri + 'audioVolume':
          if (typeof payload.id !== 'string' || !/^[0-9]{1,16}-[0-9]{1,10}$/.test(payload.id) ||
              !['prepare', 'recover', 'release'].includes(payload.action)) break;
          if (payload.action === 'prepare') prepareAudio = respond;
          else respond({returnValue: true, mode: 'element'});
          return;
        case serviceUri + 'inputs':
          respond({returnValue: true, inputs, current, discoveryFailed: false});
          return;
        case serviceUri + 'report':
        case serviceUri + 'media':
          respond({returnValue: true});
          return;
      }
      unexpectedCalls.push(uri);
      respond({returnValue: false});
    };
  }
  function incomingPairing() {
    checkCalls();
    assert.ok(companion.open && companion.ownsPairing);
    companion.pending = {name: 'New phone', code: '123456'};
    publish();
  }
  function checkCalls() {
    assert.ok(!unexpectedCalls.length, 'Unexpected LG service request: ' + unexpectedCalls.join(', '));
    assert.ok(statusRead, 'LG startup did not read saved settings');
  }
  function preparedVolume() {
    assert.ok(prepareAudio, 'LG Adhan test did not prepare audio');
    prepareAudio({returnValue: true, mode: 'element'});
    prepareAudio = null;
  }
  return {state, inputs, PalmServiceBridge, incomingPairing, checkCalls, preparedVolume};
}

function readUiBindings(appDir, source = fs.readFileSync(path.join(appDir, 'app.js'), 'utf8'), language = 'ar') {
  const ui = documentFixture();
  const timers = new Map();
  let nextTimer = 0;
  const context = vm.createContext({
    console, document: ui.document, innerWidth: 1920, innerHeight: 1080, addEventListener() {},
    setTimeout: callback => { timers.set(++nextTimer, callback); return nextTimer; },
    clearTimeout: id => timers.delete(id), setInterval: () => 0, clearInterval() {},
  });
  context.window = context;
  for (const name of ['compat.js', 'adhan.js', 'data.js', 'kotlin-kotlin-stdlib.js', 'Miqat-core.js', 'core.js', 'background-art.js', 'qrcode.js', 'qr-style.js', 'pairing-qr.js', 'theme-template.js', 'theme-style.js']) {
    const filename = path.join(appDir, name);
    vm.runInContext(fs.readFileSync(filename, 'utf8'), context, {filename});
  }
  const service = serviceFixture(context, language);
  context.PalmServiceBridge = service.PalmServiceBridge;
  vm.runInContext(source, context, {filename: path.join(appDir, 'app.js')});
  service.checkCalls();

  const core = context['tv.miqat:core'].tv.miqat.core;
  const screens = [];
  const defaults = language === 'ar' ? {} : undefined;
  const buttons = (surface = ui.screen) => surface.querySelectorAll('button');
  const find = (key, value) => buttons().find(node => node.getAttribute(key) === value);
  function initialValue(node, id, kind, choices) {
    const action = node.getAttribute('data-action'), checked = node.getAttribute('aria-checked');
    const {prefs, startup} = service.state;
    if (id === 'device.startup' || id === 'radio.playback') {
      assert.equal(checked, String(id === 'device.startup' && startup.enabled), id);
      return id === 'device.startup' ? 'registered-startup' : 'live-playback';
    }
    if (kind === 'toggle') return checked;
    if (id === 'prayer.facing') {
      assert.equal(node.querySelector('.value').textContent, context.MiqatData.strings.notSet[language]);
      return 'unset-bearing';
    }
    if (kind === 'number') {
      const digits = node.querySelector('.inline-step strong').textContent.replace(/[٠-٩]/g, n => '٠١٢٣٤٥٦٧٨٩'.indexOf(n));
      const amount = digits.match(/^-?\d+/)[0];
      if (id !== 'appearance.lighting') return amount;
      assert.equal(prefs.lighting, -1, id);
      assert.equal(Number(amount), context.MiqatData.presetLighting[prefs.theme], id);
      return 'active-preset-lighting';
    }
    if (node.querySelector('.segments')) {
      const selected = node.querySelector('.segment.selected');
      return choices[selected?.getAttribute('data-choice-index')];
    }
    if (action === 'carousel') {
      const card = node.querySelector('.carousel-card.selected')?.getAttribute('data-card');
      return card === 'plain' ? 'solid' : card;
    }
    if (action === 'testPrayer') return String(context.MiqatData.strings.prayerNames[language].indexOf(node.querySelector('.value').textContent));
    if (action === 'method') return prefs.method ?? 'city-default';
    if (action === 'zone') return String(prefs.utcOffset ?? 'system');
    return String(prefs[action]);
  }
  function capture(name, surface = ui.screen) {
    const mode = ui.stage.getAttribute('data-layout');
    const rows = new Set(surface.querySelectorAll('.settings-rows button:not([data-action=carousel-step]):not([data-ui-parent])'));
    const bindings = buttons(surface).filter(node => node.hasAttribute('data-ui') || rows.has(node)).map(node => {
      const values = node.getAttribute('data-ui-values');
      const id = node.getAttribute('data-ui'), kind = node.getAttribute('data-ui-kind');
      const choices = values === null ? undefined : JSON.parse(values);
      const segments = node.querySelector('.segments')?.querySelectorAll('[data-choice-index]');
      const choice = segment => choices[segment.getAttribute('data-choice-index')];
      const editor = kind === 'choice' ? segments ? 'segments' : node.querySelector('.carousel-cards') ? 'carousel' : 'list' : undefined;
      if (defaults && id && kind !== 'action' && (rows.has(node) || node.getAttribute('data-action') === 'bell')) {
        if (id === 'appearance.position') (defaults[id] ??= {})[mode] = initialValue(node, id, kind, choices);
        else if (!(id in defaults)) defaults[id] = initialValue(node, id, kind, choices);
      }
      return {id, kind, editor, value: node.getAttribute('data-value'), interactive: ui.interactive(node),
        values: segments ? segments.map(choice) : choices, interactiveValues: segments?.filter(ui.interactive).map(choice)};
    });
    // Cancel and Apply are pinned above the rows; the contract lists them after the choices they save.
    const pinned = buttons(surface).filter(node => node.parentNode.className === 'appearance-bar').length;
    if (pinned) bindings.splice(bindings.findIndex(({id}) => id === 'appearance.countdown') - pinned, 0, ...bindings.splice(0, pinned));
    const customize = find('data-ui', 'appearance.advanced')?.getAttribute('aria-expanded') === 'true';
    screens.push({name, bindings, mode, customize, showInput: service.state.prefs.bootToInput, inputs: service.inputs.map(input => input.id)});
  }
  function open(id) {
    const trigger = find('data-ui', id);
    assert.ok(trigger, 'Missing LG UI navigation trigger: ' + id);
    ui.click(trigger.getAttribute('data-action'), trigger.getAttribute('data-value'));
  }
  function section(id) {
    ui.click('section', id);
  }
  function holdApp(id) {
    const tile = ui.button('native-app', id);
    tile.focus();
    assert.ok(ui.document.activeElement === tile, 'Cannot focus LG app tile: ' + id);
    const boundary = nextTimer;
    ui.key('keydown', 13);
    const scheduled = [...timers].filter(([timer]) => timer > boundary);
    assert.equal(scheduled.length, 1, 'Holding OK schedules the favourite menu');
    const [[timer, run]] = scheduled;
    timers.delete(timer);
    run();
    ui.key('keyup', 13);
  }

  ui.click('settings');
  assert.equal(ui.document.documentElement.lang, language);
  for (const id of ['prayer', 'reminders', 'radio', 'appearance', 'display', 'network', 'device', 'tests']) {
    section(id);
    if (id === 'device' && !service.state.prefs.bootToInput) {
      capture('settings/device');
      open('device.startup-show-input');
    }
    if (id !== 'appearance') {
      capture('settings/' + id);
      continue;
    }
    capture('settings/appearance');
    open('appearance.advanced');
    const layouts = JSON.parse(find('data-ui', 'appearance.countdown').getAttribute('data-ui-values'));
    for (const [index, layout] of layouts.entries()) {
      ui.clickChoice('homeLayout', index);
      assert.equal(ui.stage.getAttribute('data-layout'), layout, 'LG Home Layout did not apply: ' + layout);
      assert.equal(service.state.prefs.homeLayout, layout, 'LG Home Layout did not save: ' + layout);
      capture('settings/' + id + '/' + layout);
    }
    ui.clickChoice('homeLayout', layouts.indexOf('mihrab'));
    assert.equal(ui.stage.getAttribute('data-layout'), 'mihrab');
    assert.equal(service.state.prefs.homeLayout, 'mihrab');
  }

  section('prayer');
  open('prayer.method');
  const methodChoices = [], interactiveMethodChoices = [];
  for (;;) {
    capture('picker/method');
    const page = buttons().filter(node => node.getAttribute('data-action') === 'choose');
    const value = node => {
      const id = node.getAttribute('data-value');
      return id === '' ? 'city-default' : id;
    };
    const choices = page.map(value);
    assert.ok(choices.length && choices.every(choice => !methodChoices.includes(choice)), 'LG method picker must reach a distinct page');
    methodChoices.push(...choices);
    interactiveMethodChoices.push(...page.filter(ui.interactive).map(value));
    if (!find('data-action', 'next')) break;
    ui.click('next');
  }
  const chosenMethod = buttons().find(node => node.getAttribute('data-action') === 'choose' && node.getAttribute('data-value') && ui.interactive(node));
  assert.ok(chosenMethod, 'LG method picker did not offer an interactive calculation method');
  const methodId = chosenMethod.getAttribute('data-value');
  ui.click('choose', methodId);
  assert.equal(service.state.prefs.method, methodId, 'LG calculation method did not save');
  section(core.UiContract.control('prayer.offsets').section);
  open('reminders.screen');
  capture('settings/adhan-screen');
  ui.key('keydown', 27);
  open('prayer.offsets');
  capture('settings/offsets');
  section('device');
  open('device.about');
  capture('about');
  if (!find('data-action', 'section')) ui.key('keydown', 27);
  open('device.companion');
  capture('pairing');
  open('pairing.open');
  service.checkCalls();
  const pairingCode = ui.screen.querySelector('.pairing-symbol svg');
  assert.ok(pairingCode, 'LG pairing did not render its QR code');
  service.incomingPairing();
  assert.equal(ui.screen.querySelector('.pairing-symbol svg'), pairingCode, 'LG pairing replaced its QR code on arrival');
  capture('pairing/request');
  ui.click('pairing-back');

  section('prayer');
  open('prayer.facing');
  ui.button('room-confirm', '');
  capture('room-bearing/settings');
  ui.click('room-cancel');
  open('prayer.today');
  capture('prayer-day');
  open('prayer.facing');
  ui.button('room-confirm', '');
  capture('room-bearing/prayer-day');
  ui.click('room-cancel');
  ui.click('home');

  ui.click('radio');
  capture('home-radio');
  open('radio.play');
  service.checkCalls();
  capture('home-radio/playing');
  open('radio.stop');
  ui.button('radio-play', '');
  ui.key('keydown', 27);

  ui.click('apps');
  capture('apps');
  const favourites = service.state.prefs.favourites;
  holdApp(favourites[1]);
  capture('favourites/member');
  open('favourites.cancel');
  const candidate = buttons().find(node => node.getAttribute('data-action') === 'native-app' &&
    !favourites.includes(node.getAttribute('data-value')));
  assert.ok(candidate, 'All apps offers a non-favourite');
  holdApp(candidate.getAttribute('data-value'));
  capture('favourites/candidate');
  open('favourites.replace');
  ui.button('favourites-slot', '0');
  capture('favourites/replacement');
  open('favourites.cancel');
  open('favourites.cancel');

  ui.click('settings');
  section('tests');
  ui.click('test-adhan');
  service.checkCalls();
  const sound = ui.button('quiet-input', '', ui.overlay);
  const video = ui.document.getElementById('input-video');
  assert.ok(!ui.overlay.className.split(/\s+/).includes('over-input'), 'LG audio is ready before the volume reply');
  service.preparedVolume();
  assert.ok(ui.overlay.className.split(/\s+/).includes('over-input') && video.firstChild && ui.interactive(sound),
    'LG Adhan HDMI sound control is unavailable after volume preparation');
  capture('adhan', ui.overlay);
  const videoSource = video.firstChild;
  assert.equal(video.muted, false, 'LG Adhan HDMI audio was already muted');
  sound.click();
  assert.equal(video.muted, true, 'LG Adhan sound control did not mute HDMI');
  assert.equal(video.firstChild, videoSource, 'Muting HDMI removed the LG Adhan video source');

  for (const screen of screens) for (const binding of screen.bindings) {
    if (binding.id !== 'prayer.method') continue;
    binding.values = methodChoices;
    binding.interactiveValues = interactiveMethodChoices;
  }
  service.checkCalls();
  return {contract: core.UiContract, screens, defaults};
}

function validateBindings(contract, screens, defaults) {
  validateUi(contract, screens, defaults);
  validateUi(contract, screens.map(screen => ({...screen, bindings: screen.bindings.filter(binding => binding.interactive)
    .map(binding => ({...binding, values: binding.interactiveValues ?? binding.values}))})));
}

function checkUi(appDir) {
  for (const file of ['./ui-validator', './validate-layout.cjs']) {
    acorn.parse(fs.readFileSync(require.resolve(file), 'utf8'), {ecmaVersion: 5});
  }
  const source = fs.readFileSync(path.join(appDir, 'app.js'), 'utf8');
  for (const language of ['ar', 'en']) {
    const {contract, screens, defaults} = readUiBindings(appDir, source, language);
    validateBindings(contract, screens, defaults);
  }
}

module.exports = {checkUi, readUiBindings, validateBindings};
