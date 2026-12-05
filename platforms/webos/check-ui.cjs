const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const acorn = require('acorn');
const validateUi = require('./ui-validator');

function documentFixture() {
  const nodes = new Map();
  const scrollBox = {scrollTop: 0};
  const button = {focus() {}, setAttribute() {}};
  function node() {
    const attributes = new Map();
    return {
      innerHTML: '',
      style: {},
      getAttribute: key => attributes.get(key),
      setAttribute: (key, value) => attributes.set(key, value),
      removeAttribute: key => attributes.delete(key),
      querySelector(selector) {
        if (selector === '.settings-rows' && this.innerHTML.includes('settings-rows')) return scrollBox;
        const action = /^\[data-action=([a-z-]+)\]$/.exec(selector)?.[1];
        if (action && this.innerHTML.includes('data-action="' + action + '"')) return button;
        return selector === 'button' && this.innerHTML.includes('<button') ? button : null;
      },
      querySelectorAll: () => [],
      appendChild() {},
      addEventListener() {},
      pause() {},
    };
  }
  return {
    documentElement: {},
    hidden: true,
    createElement: node,
    getElementById(id) {
      if (!nodes.has(id)) nodes.set(id, node());
      return nodes.get(id);
    },
  };
}

function renderedButtons(html) {
  const read = (tag, key) => new RegExp('(?:^|\\s)' + key + '="([^"]*)"').exec(tag)?.[1]
    .replaceAll('&quot;', '"').replaceAll('&lt;', '<').replaceAll('&amp;', '&');
  const buttons = [];
  for (const [, tag] of html.matchAll(/<button\b((?:[^>"']|"[^"]*"|'[^']*')*)>/g)) {
    const id = read(tag, 'data-ui');
    const values = read(tag, 'data-ui-values');
    buttons.push({id, kind: read(tag, 'data-ui-kind'), action: read(tag, 'data-action'), value: read(tag, 'data-value'),
      values: values === undefined ? undefined : JSON.parse(values)});
  }
  return buttons;
}

function readUiBindings(appDir, source = fs.readFileSync(path.join(appDir, 'app.js'), 'utf8'), language = 'ar') {
  const context = vm.createContext({
    console, localStorage: {getItem: () => null, setItem() {}},
    setTimeout: () => 0, setInterval: () => 0, clearTimeout() {}, clearInterval() {},
  });
  context.window = context;
  for (const name of ['compat.js', 'adhan.js', 'data.js', 'kotlin-kotlin-stdlib.js', 'Miqat-core.js', 'core.js', 'qrcode.js', 'qr-style.js']) {
    const filename = path.join(appDir, name);
    vm.runInContext(fs.readFileSync(filename, 'utf8'), context, {filename});
  }
  const screens = [];
  context.module = {exports: {}};
  vm.runInContext(source, context, {filename: path.join(appDir, 'app.js')});
  context.module.exports(context, documentFixture(), (name, html, triggerId, triggerValue) => {
    const buttons = renderedButtons(html), bindings = buttons.filter(button => button.id);
    screens.push({name, bindings});
    if (!triggerId) return;
    const trigger = triggerValue === undefined ? bindings.find(binding => binding.id === triggerId) :
      buttons.find(button => button.action === triggerId && button.value === triggerValue);
    if (!trigger || !trigger.action) throw new Error('Missing LG UI navigation trigger: ' + triggerId);
    return trigger;
  }, language);
  return {contract: context['tv.miqat:core'].tv.miqat.core.UiContract, screens};
}

function checkUi(appDir) {
  acorn.parse(fs.readFileSync(require.resolve('./ui-validator'), 'utf8'), {ecmaVersion: 5});
  const source = fs.readFileSync(path.join(appDir, 'app.js'), 'utf8');
  for (const language of ['ar', 'en']) {
    const {contract, screens} = readUiBindings(appDir, source, language);
    validateUi(contract, screens);
  }
}

module.exports = {checkUi, readUiBindings};
