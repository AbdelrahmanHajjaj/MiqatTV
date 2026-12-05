export function sceneSvg(mode, palette, lighting, hour, pattern) {
  const dark = palette['lapis-950'], ground = palette['lapis-900'], accent = palette['gold-400'];
  const daylight = mode === 'daylight' ? Math.max(.15, Math.sin((hour - 6) / 12 * Math.PI)) : .7;
  const light = lighting / 100 * daylight;
  let art = '';
  if (pattern) {
    art = `<path d="${pattern.path}" fill="none" stroke="${accent}" stroke-width="${pattern.stroke}" stroke-linecap="round" stroke-linejoin="round" opacity="${pattern.opacity}"/>`;
  } else if (mode === 'mountains') {
    const ridge = [[0,202],[72,155],[148,183],[218,112],[304,186],[390,146],[480,192]];
    for (let layer = 0; layer < 3; layer++) {
      const points = ridge.map(point => `${point[0]},${point[1] + layer * 24}`).join(' ');
      art += `<polygon points="0,270 ${points} 480,270" fill="${dark}" opacity="${.45 + layer * .2}"/>`;
    }
  } else if (mode === 'dunes') {
    for (let layer = 0; layer < 3; layer++) art += `<path d="M0 ${194 + layer * 24} C100 ${132 + layer * 24} 178 ${255 - layer * 10} 288 ${198 + layer * 18} C370 ${156 + layer * 28} 422 ${205 + layer * 18} 480 ${184 + layer * 26} V270 H0Z" fill="${dark}" opacity="${.4 + layer * .2}"/>`;
  } else if (mode === 'halo') art = '<ellipse cx="380" cy="84" rx="172" ry="172" fill="url(#glow)"/>';
  else if (mode === 'night_sky') {
    for (let i = 0; i < 28; i++) art += `<circle cx="${(i * 73 + 11) % 480}" cy="${12 + (i * 47 + 19) % 156}" r="${i % 5 === 0 ? .8 : .4}" fill="${palette['plaster-100']}" opacity="${.24 + light * .18}"/>`;
  }
  if (['panorama', 'daylight', 'night_sky'].indexOf(mode) >= 0) art += `<path d="M0 234 C100 208 175 255 278 226 C374 196 418 225 480 204 V270 H0Z" fill="${dark}"/>`;
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 480 270"><defs><linearGradient id="base" x2="1" y2="1"><stop stop-color="${dark}"/><stop offset="1" stop-color="${ground}"/></linearGradient><radialGradient id="glow"><stop stop-color="${accent}" stop-opacity="${light * .45}"/><stop offset="1" stop-color="${accent}" stop-opacity="0"/></radialGradient></defs><path fill="url(#base)" d="M0 0H480V270H0Z"/><ellipse cx="360" cy="190" rx="210" ry="210" fill="url(#glow)"/>${art}</svg>`;
}

export function latticeSvg(tile, palette) {
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1920 1080"><defs><pattern id="lattice" width="${tile.size}" height="${tile.size}" patternUnits="userSpaceOnUse" viewBox="0 0 ${tile.width} ${tile.height}"><path d="${tile.path}" fill="none" stroke="${palette['gold-400']}" stroke-width="${tile.stroke * tile.width / tile.size}" stroke-opacity="${tile.opacity}"/></pattern></defs><rect width="1920" height="1080" fill="${palette['lapis-900']}"/><rect width="1920" height="1080" fill="url(#lattice)"/></svg>`;
}
