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

// Coordinates from the approved 1280 × 720 Signature study. The Android path
// generator consumes the same silhouette and ridge vertices as LG and preview.
export const signature = {
  dome: 'M-73 65L-73 -14L-52 -14L-52 -26L-36 -26C-43 -61 -13 -57 0 -79C13 -57 43 -61 36 -26L52 -26L52 -14L73 -14L73 65Z',
  tower: 'M-6 60L-4 -65L-7 -65L-7 -69L-4 -69L-3 -94L0 -111L3 -94L4 -69L7 -69L7 -65L4 -65L6 60Z',
  towers: [[-61,0,1.14],[63,0,1.14],[92,8,.76],[-92,5,.76]]
};

export function signatureRidges() {
  let seed = 41;
  const random = () => (seed = seed * 16807 % 2147483647) / 2147483647;
  // Preserve the seed progression of the prototype's 186 four-value stars.
  for (let i = 0; i < 744; i++) random();
  return [[370,1,104],[386,4,88],[398,2,99],[435,5,106]].map(([y,phase,amp]) => {
    const ridge = [];
    for (let x = 0; x <= 1280; x += 4) {
      const edge = Math.pow(Math.abs(x - 640) / 640, 1.55);
      const ripple = Math.sin(x/85 + phase)*22 + Math.cos(x/41 - phase)*9 + Math.cos(x/16)*3 + random()*3;
      ridge.push(Math.round((y - edge*amp + ripple*(.4+edge))*10));
    }
    return ridge;
  });
}

function mosquePaths() {
  const spires = signature.towers.map(([x,y,s]) =>
    `<path transform="translate(${x} ${y}) scale(${s})" d="${signature.tower}"/>`).join('');
  return `<path d="${signature.dome}"/><path d="M0 -72v-21" stroke="currentColor" stroke-width="2"/>${spires}`;
}

// The call frame has a 600-unit viewBox. Keep the silhouette below the controls.
export function callMosque() {
  return `<g transform="translate(300 770) scale(2)" fill="currentColor" opacity=".18">
    ${mosquePaths()}
  </g>`;
}

// Static wallpaper. Hosts cache by palette and upcoming prayer, independently of the clock.
export function stillwaterSvg(palette, prayer) {
  // The dawn sky stays until sunrise.
  if (prayer === 1) prayer = 0;
  const dark = palette['lapis-950'], hill = palette['lapis-900'], gold = palette['gold-400'];
  const sky = ['#4a577d', dark, '#f9ce61', '#33737b', '#874862', '#182953'][prayer] || dark;
  const light = ['#ffb897', dark, '#fff2a0', '#edc28c', '#ff995a', '#645687'][prayer] || hill;
  let stars = '', lamps = '';
  if (prayer === 0 || prayer === 5) {
    for (let i = 1; i <= (prayer === 0 ? 12 : 32); i++) {
      stars += `<circle cx="${i * 379 % 1280}" cy="${i * 73 % 182}" r="${i % 3 ? 1 : 1.6}"/>`;
    }
  }
  if (prayer === 0 || prayer >= 4) {
    for (let j = 0; j < 9; j++) lamps += `<rect x="${j*8-34}" y="-20" width="3" height="9" rx="1.5"/>`;
  }
  const ridges = signatureRidges().map((row,i) =>
    `<polygon fill="${i < 2 ? hill : dark}" opacity="${[.64,.83,.72,.94][i]}" points="0,720 ${row.map((y,j) => j*4+','+y/10).join(' ')} 1280,720"/>`);
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1280 720" preserveAspectRatio="none">
    <defs><linearGradient id="sky" x2="0" y2="1"><stop stop-color="${dark}"/><stop offset=".14" stop-color="${hill}"/>
    <stop offset=".33" stop-color="${sky}"/><stop offset=".49" stop-color="${light}"/><stop offset=".74" stop-color="${dark}"/></linearGradient></defs>
    <rect width="1280" height="720" fill="url(#sky)"/><g fill="#fff" opacity=".65">${stars}</g>
    ${ridges[0]}${ridges[1]}
    <g color="${hill}" fill="${hill}" transform="translate(985 352)">
      ${mosquePaths()}
      <g fill="${gold}" opacity=".74">${lamps}</g>
    </g>
    ${ridges[2]}${ridges[3]}
    <linearGradient id="veil" x2="0" y2="1"><stop offset=".42" stop-color="${dark}" stop-opacity="0"/><stop offset=".67" stop-color="${dark}"/></linearGradient>
    <rect width="1280" height="720" fill="url(#veil)"/>
  </svg>`;
}
