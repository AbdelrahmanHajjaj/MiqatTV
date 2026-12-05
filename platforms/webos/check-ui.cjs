const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const acorn = require('acorn');
const validateUi = require('./ui-validator');

function readUiBindings(appDir) {
  const context = vm.createContext({console});
  context.window = context;
  for (const name of ['compat.js', 'adhan.js', 'data.js', 'kotlin-kotlin-stdlib.js', 'Miqat-core.js', 'core.js', 'qrcode.js', 'qr-style.js']) {
    const filename = path.join(appDir, name);
    vm.runInContext(fs.readFileSync(filename, 'utf8'), context, {filename});
  }
  const bindings = [];
  require(path.join(appDir, 'app.js'))(context, null, binding => bindings.push(binding));
  return {contract: context['tv.miqat:core'].tv.miqat.core.UiContract, bindings};
}

function checkUi(appDir) {
  acorn.parse(fs.readFileSync(require.resolve('./ui-validator'), 'utf8'), {ecmaVersion: 5});
  const {contract, bindings} = readUiBindings(appDir);
  validateUi(contract, bindings);
}

module.exports = {checkUi, readUiBindings};
