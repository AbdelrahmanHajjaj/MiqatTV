'use strict';

function requireMatch(ok, message) {
  if (!ok) throw new Error(message);
}

module.exports = function validateLayout(sections, contract, screens, defaults) {
  var presented = Object.create(null), visited = Object.create(null), modes = Object.create(null);
  Object.keys(sections).forEach(function (surface) {
    sections[surface].forEach(function (row) { presented[row.id] = row; });
  });
  screens.forEach(function (screen) {
    var parts = screen.name.split('/');
    var surface = parts[0] === 'settings' ? parts[1] : parts[0] === 'favourites' ? 'app-menu' : parts[0];
    var selectors = {'appearance.countdown': screen.mode, 'device.startup-show-input': String(screen.showInput)};
    var rows = (sections[surface] || []).filter(function (row) {
      if (row.cases) {
        var mode = selectors[row.by];
        requireMatch(row.cases[mode], 'Unknown LG layout mode: ' + mode);
        (modes[row.id] || (modes[row.id] = Object.create(null)))[mode] = true;
        if (row.cases[mode].inactive === 'omitted') return false;
      }
      return (row.screen !== 'customize' || screen.customize) &&
        (!row.when || Object.keys(row.when).every(function (id) { return selectors[id] === row.when[id]; }));
    });
    var ids = rows.map(function (row) { return row.id; });
    var seen = Object.create(null), last = -1;
    screen.bindings.forEach(function (binding) {
      var id = binding.id, control = contract.bind(id, binding.kind), row = presented[id];
      requireMatch(row, 'Unexpected LG UI control: ' + id);
      var key = id === 'pairing.revoke' && binding.value ? id + ':' + binding.value : id;
      requireMatch(!seen[key], 'Duplicate LG UI control: ' + id + ' on ' + screen.name);
      seen[key] = true;
      if (surface === 'prayer-day' && id === 'prayer.facing') return;
      var index = ids.indexOf(id);
      requireMatch(index >= 0, 'Unexpected LG UI control: ' + id + ' on ' + screen.name);
      requireMatch(index >= last, 'Wrong LG UI row order: ' + id + ' on ' + screen.name);
      last = index;
      visited[id] = true;
      if (control.kind === 'choice') {
        requireMatch(binding.editor === (row.component || control.component), 'Wrong LG UI editor: ' + id);
        var expected = row.cases ? row.cases[selectors[row.by]].choices : row.choices;
        if (row.choiceSource === 'available-inputs') {
          expected = screen.inputs.filter(function (input) { return expected.indexOf(input) >= 0; });
        }
        requireMatch(Array.isArray(binding.values), 'Missing LG UI choices: ' + id);
        contract.validateChoices(id, binding.values);
        expected.forEach(function (value) {
          requireMatch(binding.values.indexOf(value) >= 0, 'Missing UI choice: ' + id + '=' + value);
        });
        requireMatch(JSON.stringify(binding.values) === JSON.stringify(expected), 'Wrong LG UI menu: ' + id + ' on ' + screen.name);
      }
    });
    // Radio has one button: Play while stopped, Stop while playing.
    if (surface === 'home-radio') requireMatch(screen.bindings.length === 1, 'Radio needs one Play or Stop button on ' + screen.name);
    if (surface !== 'pairing' && surface !== 'app-menu' && surface !== 'home-radio') ids.forEach(function (id) {
      requireMatch(seen[id], 'Missing UI control: ' + id + ' on ' + screen.name);
    });
  });
  Object.keys(presented).forEach(function (id) {
    var row = presented[id];
    requireMatch(visited[id], 'Missing UI control: ' + id);
    function checkDefault(branch, value) {
      if (defaults && (branch.default !== undefined || branch.defaultSource)) {
        requireMatch(value === (branch.defaultSource || branch.default), 'Wrong LG default: ' + id + ' (' + value + ')');
      }
    }
    if (row.cases) Object.keys(row.cases).forEach(function (mode) {
      requireMatch(modes[id] && modes[id][mode], 'Missing LG layout mode: ' + id + '=' + mode);
      checkDefault(row.cases[mode], defaults && defaults[id] && defaults[id][mode]);
    });
    else checkDefault(row, defaults && defaults[id]);
  });
};
