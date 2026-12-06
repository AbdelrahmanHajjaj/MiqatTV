(function (root, factory) {
  if (typeof module === 'object' && module.exports) { module.exports = factory(); }
  else { root.MiqatThemeStyle = factory(); }
}(this, function () {
  'use strict';
  function rgb(color) { return [1, 3, 5].map(function (at) { return parseInt(color.slice(at, at + 2), 16); }); }
  function surface(tokens, palette, name) {
    var treatment = tokens.surface[name] || {};
    var panel = palette[name === 'cinema' || name === 'outline' ? 'lapis-950' : name === 'frame' ? 'lapis-900' : name === 'blocks' ? 'lapis-700' : 'lapis-800'];
    var fill = panel, edge = palette['gold-400'];
    if (name === 'glass') {
      var panelRgb = rgb(panel), ink = rgb(palette['plaster-100']), amount = tokens.surface.glass.edge.$value;
      fill = 'rgba(' + panelRgb.join(',') + ',' + tokens.surface.glass.opacity.$value + ')';
      edge = 'rgb(' + panelRgb.map(function (channel, index) { return Math.floor(channel * (1 - amount) + ink[index] * amount); }).join(',') + ')';
    }
    return {name: name, fill: fill, archFill: panel, edge: edge, radius: treatment.radius ? parseFloat(treatment.radius.$value) : null,
      prayerRadius: Math.min(parseFloat(tokens.surface['prayer-radius-max'].$value), parseFloat(treatment.radius ? treatment.radius.$value : tokens.radius.cell.$value)),
      stroke: treatment.stroke ? parseFloat(treatment.stroke.$value) : 0,
      archStroke: name === 'classic' ? parseFloat(tokens.surface['arch-stroke'].$value) : treatment.stroke ? parseFloat(treatment.stroke.$value) : 0,
      archEdge: name === 'cinema' || name === 'soft' ? panel : edge};
  }
  function stylesheet(template, tokens, colors, palette, treatment, custom) {
    var css = template.replace(/\{\{([\w.-]+)\}\}/g, function (_, key) {
      var isColor = key.indexOf('color.') === 0;
      if (isColor && colors[key.slice(6)]) { return colors[key.slice(6)]; }
      var value = tokens;
      key.split('.').forEach(function (part) { value = value[part]; });
      var rgba = isColor && /^rgba\((\d+),(\d+),(\d+),([\d.]+)\)$/.exec(value.$value);
      if (rgba) {
        var hex = '#' + rgba.slice(1, 4).map(function (channel) { return ('0' + Number(channel).toString(16)).slice(-2); }).join('').toUpperCase();
        var names = Object.keys(colors);
        for (var i = 0; i < names.length; i++) {
          var name = names[i];
          if (tokens.color[name] && tokens.color[name].$value.toUpperCase() === hex) {
            return 'rgba(' + rgb(colors[name]).join(',') + ',' + rgba[4] + ')';
          }
        }
      }
      return value.$value;
    });
    var accent = palette['gold-400'], styled = ['.settings-rows button,.app-tile,.prayer,.day-row { background:' + treatment.fill + ';border:' + treatment.stroke + 'px solid ' + treatment.edge + '; }'];
    [['.settings-rows button', 'row'], ['.app-tile', 'tile'], ['.prayer', 'cell'], ['.day-row', 'row']].forEach(function (pair) {
      var radius = pair[0] === '.prayer' ? treatment.prayerRadius + 'px' : treatment.radius === null ? tokens.radius[pair[1]].$value : treatment.radius + 'px';
      styled.push(pair[0] + ' { border-radius:' + radius + '; }');
    });
    var nextPrayerOpacity = custom ? custom.nextPrayerOpacity : tokens.surface['next-prayer-opacity'].$value;
    styled.push('.home-prayers .prayer.current,.day-row.current { background:' + treatment.fill + ';color:' + palette['mist-400'] + '; }',
      '.home-prayers .prayer.next { background:rgba(' + rgb(treatment.archFill).join(',') + ',' + nextPrayerOpacity + ');color:' + accent + '; }',
      '.prayer.next,.day-row.next { border:' + tokens.border['next-prayer'].width.$value + ' solid ' + accent + '; }',
      '.settings-rows button:focus,.app-tile:focus { background:' + accent + ';color:' + palette['lapis-900'] + ';border-color:transparent; }',
      '.arch-shape { fill:' + treatment.fill + ';stroke:' + treatment.archEdge + ';stroke-width:' + treatment.archStroke + '; }',
      '.arch-shape .inner { display:' + (treatment.name === 'classic' || treatment.name === 'frame' ? 'block' : 'none') + '; }');
    if (custom) {
      styled.push('.settings-rows button:focus .segments { background:' + accent + '; }',
        '.settings-rows .carousel-main:focus .row-label { color:' + palette['plaster-100'] + '; }');
    }
    if (treatment.name === 'blocks') { styled.push('.settings-rows button,.app-tile,.prayer,.day-row { border-bottom:' + tokens.surface.blocks.stripe.$value + ' solid ' + accent + '; }'); }
    if (treatment.name !== 'classic' && treatment.name !== 'frame') { styled.push('.home .prayer-name,.home .countdown { font-family:Alexandria,sans-serif;font-weight:600; }[data-layout=mihrab] .home .countdown { font-size:' + 102 * tokens.surface['modern-countdown-scale'].$value + 'px; }'); }
    return css + '\n' + styled.join('\n');
  }
  function pattern(svg, color, lighting, tokens) {
    var opacity = (Math.round(255 * tokens.background['pattern-opacity'].$value) + Math.floor(lighting / 6)) / 255;
    return svg.replace('stroke="white"', 'stroke="' + color + '" stroke-opacity="' + opacity + '"');
  }
  return {surface: surface, stylesheet: stylesheet, pattern: pattern};
}));
