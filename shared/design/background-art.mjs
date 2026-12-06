const glow = '<ellipse cx="360" cy="190" rx="210" ry="210" fill="url(#glow)"/>';
const halo = '<ellipse cx="380" cy="84" rx="172" ry="172" fill="url(#glow)"/>';

export function daylightAt(hour) {
  return Math.max(.15, Math.sin((hour - 6) / 12 * Math.PI));
}

export function backgroundLayers(mode, lighting, patternOpacity, latticeOpacity) {
  const layer = (mask, role, opacity) => ({mask, role, opacity});
  if (mode === 'lattice' && latticeOpacity != null) return [layer(mode, 'gold-400', latticeOpacity)];
  const light = lighting / 100 * (mode === 'daylight' ? 1 : .7);
  const layers = [layer('glow', 'gold-400', light * .45)];
  if (patternOpacity != null) layers.push(layer(mode, 'gold-400', patternOpacity));
  else if (mode === 'halo') layers.push(layer('halo', 'gold-400', light * .45));
  else {
    if (mode === 'night_sky') layers.push(layer('stars', 'plaster-100', .24 + light * .18));
    if (['panorama', 'daylight', 'night_sky'].indexOf(mode) >= 0) layers.push(layer('panorama', 'lapis-950', 1));
    if (mode === 'mountains' || mode === 'dunes') layers.push(layer(mode, 'lapis-950', 1));
  }
  return layers;
}

export function sceneSvg(mode, palette, lighting, hour, pattern) {
  const dark = palette['lapis-950'], ground = palette['lapis-900'], accent = palette['gold-400'];
  const layers = backgroundLayers(mode, lighting, pattern ? pattern.opacity : null);
  const glowOpacity = layers[0].opacity * (mode === 'daylight' ? daylightAt(hour) : 1);
  const art = layers.slice(1).map(layer => {
    if (pattern) return `<path d="${pattern.path}" fill="none" stroke="${accent}" stroke-width="${pattern.stroke}" stroke-linecap="round" stroke-linejoin="round" opacity="${layer.opacity}"/>`;
    if (layer.mask === 'halo') return halo;
    if (layer.mask === 'stars') return starField(palette[layer.role], layer.opacity);
    return silhouette(layer.mask, palette[layer.role]);
  }).join('');
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 480 270"><defs><linearGradient id="base" x2="1" y2="1"><stop stop-color="${dark}"/><stop offset="1" stop-color="${ground}"/></linearGradient><radialGradient id="glow"><stop stop-color="${accent}" stop-opacity="${glowOpacity}"/><stop offset="1" stop-color="${accent}" stop-opacity="0"/></radialGradient></defs><path fill="url(#base)" d="M0 0H480V270H0Z"/>${glow}${art}</svg>`;
}

function silhouette(mode, color) {
  let art = '';
  if (mode === 'mountains') {
    const ridge = [[0,202],[72,155],[148,183],[218,112],[304,186],[390,146],[480,192]];
    for (let layer = 0; layer < 3; layer++) {
      const points = ridge.map(point => `${point[0]},${point[1] + layer * 24}`).join(' ');
      art += `<polygon points="0,270 ${points} 480,270" fill="${color}" opacity="${.45 + layer * .2}"/>`;
    }
  } else if (mode === 'dunes') {
    for (let layer = 0; layer < 3; layer++) art += `<path d="M0 ${194 + layer * 24} C100 ${132 + layer * 24} 178 ${255 - layer * 10} 288 ${198 + layer * 18} C370 ${156 + layer * 28} 422 ${205 + layer * 18} 480 ${184 + layer * 26} V270 H0Z" fill="${color}" opacity="${.4 + layer * .2}"/>`;
  } else if (['panorama', 'daylight', 'night_sky'].indexOf(mode) >= 0) {
    art = `<path d="M0 234 C100 208 175 255 278 226 C374 196 418 225 480 204 V270 H0Z" fill="${color}"/>`;
  }
  return art;
}

function starField(color, opacity) {
  let stars = '';
  for (let i = 0; i < 28; i++) stars += `<circle cx="${(i * 73 + 11) % 480}" cy="${12 + (i * 47 + 19) % 156}" r="${i % 5 === 0 ? .8 : .4}" fill="${color}" opacity="${opacity}"/>`;
  return stars;
}

export function phoneMaskSvg(mode) {
  if (mode === 'base') return sceneSvg('solid',
    {'lapis-950': 'transparent', 'lapis-900': 'white', 'gold-400': 'transparent'}, 0, 0);
  if (mode === 'glow' || mode === 'halo') {
    return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 480 270"><defs><radialGradient id="glow"><stop stop-color="white"/><stop offset="1" stop-color="white" stop-opacity="0"/></radialGradient></defs>${mode === 'glow' ? glow : halo}</svg>`;
  }
  const art = mode === 'stars' ? starField('white', 1) : silhouette(mode, 'white');
  if (!art) throw new Error('Unknown background mask: ' + mode);
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 480 270">${art}</svg>`;
}

export function latticeSvg(tile, palette) {
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1920 1080"><defs><pattern id="lattice" width="${tile.size}" height="${tile.size}" patternUnits="userSpaceOnUse" viewBox="0 0 ${tile.width} ${tile.height}"><path d="${tile.path}" fill="none" stroke="${palette['gold-400']}" stroke-width="${tile.stroke * tile.width / tile.size}" stroke-opacity="${tile.opacity}"/></pattern></defs><rect width="1920" height="1080" fill="${palette['lapis-900']}"/><rect width="1920" height="1080" fill="url(#lattice)"/></svg>`;
}
