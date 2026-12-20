import portable from '@miqat/core';
import tokens from '../../../shared/design/mihrab/tokens.json';
import themes from '../../../shared/design/themes.json';
import design from '../../../shared/design/appearance.json';
import { sceneSvg } from '../../../shared/design/background-art.mjs';
import aurora from '../../../shared/design/assets/themes/aurora.json';
import ember from '../../../shared/design/assets/themes/ember.json';
import forest from '../../../shared/design/assets/themes/forest.json';
import midnight from '../../../shared/design/assets/themes/midnight.json';
import rose from '../../../shared/design/assets/themes/rose.json';
import sand from '../../../shared/design/assets/themes/sand.json';
import slate from '../../../shared/design/assets/themes/slate.json';
import glass from '../../../shared/design/assets/themes/glass.json';
import frost from '../../../shared/design/assets/themes/frost.json';
import cinema from '../../../shared/design/assets/themes/cinema.json';
import carbon from '../../../shared/design/assets/themes/carbon.json';
import neon from '../../../shared/design/assets/themes/neon.json';
import blueprint from '../../../shared/design/assets/themes/blueprint.json';
import signal from '../../../shared/design/assets/themes/signal.json';
import arcade from '../../../shared/design/assets/themes/arcade.json';
import dusk from '../../../shared/design/assets/themes/dusk.json';
import oasis from '../../../shared/design/assets/themes/oasis.json';
import brass from '../../../shared/design/assets/themes/brass.json';
import mosaic from '../../../shared/design/assets/themes/mosaic.json';
import patterns from '../data/background-patterns.json';
import dusk_peaks from '../../../shared/design/assets/backgrounds/dusk_peaks.jpg?url';
import golden_coast from '../../../shared/design/assets/backgrounds/golden_coast.jpg?url';
import moon_lake from '../../../shared/design/assets/backgrounds/moon_lake.jpg?url';
import aurora_sky from '../../../shared/design/assets/backgrounds/aurora_sky.jpg?url';
import tea_hills from '../../../shared/design/assets/backgrounds/tea_hills.jpg?url';
import monsoon from '../../../shared/design/assets/backgrounds/monsoon.jpg?url';
import miqat_signature from '../../../shared/design/assets/backgrounds/miqat_signature.jpg?url';
import signatureRelief from '../../../shared/design/assets/signature-relief.png?url';
import miqat_quiet from '../../../shared/design/assets/backgrounds/miqat_quiet.jpg?url';
const scenes: Record<string, string> = {dusk_peaks, golden_coast, moon_lake, aurora_sky, tea_hills, monsoon, miqat_signature, miqat_quiet};
import type { Prefs } from '../lib/data';
const presets: Record<string, typeof aurora & { surface?: string }> = { aurora, ember, forest, midnight, rose, sand, slate, glass, frost, cinema, carbon, neon, blueprint, signal, arcade, dusk, oasis, brass, mosaic };
export const mihrabOpacity = (value: unknown) => portable.tv.miqat.core.UiContract.mihrabOpacity(typeof value === 'number' ? value : NaN);
export const THEMES = themes.filter(id => id !== 'custom');
export const BACKGROUNDS: string[] = portable.tv.miqat.core.UiContract.choices('appearance.background');
const rendered = new WeakMap<HTMLElement, string>();
export const backgroundOf = (prefs: Prefs) => prefs.background && prefs.background !== 'theme' ? prefs.background : presets[prefs.theme ?? 'mihrab']?.background ?? design.defaultBackground;
export function appearance(stage: HTMLElement, prefs: Prefs) {
  const theme = presets[prefs.theme ?? 'mihrab'];
  const mode = backgroundOf(prefs);
  const key = JSON.stringify([prefs.theme, prefs.background, prefs.lighting, prefs.reduceMotion, mihrabOpacity(prefs.mihrabOpacity), mode === 'daylight' ? Math.floor(Date.now() / 60000) : 0]);
  if (key === rendered.get(stage)) return;
  rendered.set(stage, key);
  for (const name of design.colors) {
    if (theme) stage.style.setProperty('--color-' + name, theme.colors[name as keyof typeof aurora.colors]);
    else stage.style.setProperty('--color-' + name, tokens.color[name as keyof typeof aurora.colors].$value);
  }
  // Match Palette.apply: tinted alpha colours and aliases must resolve on this element,
  // rather than inherit the default palette already resolved on :root.
  const tint = (group: Record<string, any>, prefix = '') => {
    for (const [name, token] of Object.entries(group)) {
      const key = prefix + name;
      if (!('$value' in token)) { tint(token, key + '-'); continue; }
      const value = token.$value as string;
      const rgba = /^rgba\((\d+),(\d+),(\d+),([\d.]+)\)$/.exec(value);
      if (!rgba) continue;
      const hex = '#' + rgba.slice(1, 4).map(v => Number(v).toString(16).padStart(2, '0')).join('').toUpperCase();
      const base = Object.entries(tokens.color).find(([, t]) => '$value' in t && t.$value === hex)?.[0];
      if (base) stage.style.setProperty('--color-' + key, `color-mix(in srgb, var(--color-${base}) ${Number(rgba[4]) * 100}%, transparent)`);
    }
  };
  tint(tokens.color);
  for (const [name, spec] of Object.entries(tokens.border)) {
    if ('color' in spec) stage.style.setProperty('--border-' + name + '-color', `var(--${spec.color.$value.slice(1, -1).replaceAll('.', '-')})`);
  }
  const surface = theme?.surface ?? 'classic';
  stage.dataset.surface = surface;
  const modern = !['classic', 'frame'].includes(surface);
  stage.style.setProperty('--home-display', modern ? 'var(--font-family-ui)' : 'var(--display)');
  stage.style.setProperty('--home-display-weight', modern ? '600' : 'var(--display-weight)');
  stage.style.setProperty('--home-countdown-scale', String(modern ? tokens.surface['modern-countdown-scale'].$value : 1));
  const treatment = tokens.surface[surface as keyof typeof tokens.surface] as { radius?: { $value: string }; stroke?: { $value: string } } | undefined;
  for (const radius of ['cell', 'row', 'tile']) stage.style.setProperty('--radius-' + radius, treatment?.radius?.$value ?? tokens.radius[radius as 'cell' | 'row' | 'tile'].$value);
  const panel = surface === 'cinema' || surface === 'outline' ? 'lapis-950' : surface === 'frame' ? 'lapis-900' : surface === 'blocks' ? 'lapis-700' : 'lapis-800';
  const fill = surface === 'glass' ? `color-mix(in srgb, var(--color-${panel}) ${tokens.surface.glass.opacity.$value * 100}%, transparent)` : `var(--color-${panel})`;
  const edge = surface === 'glass' ? `color-mix(in srgb, var(--color-lapis-800), var(--color-plaster-100) ${tokens.surface.glass.edge.$value * 100}%)` : 'var(--color-gold-400)';
  stage.style.setProperty('--mihrab-fill', `var(--color-${panel})`);
  stage.style.setProperty('--mihrab-opacity', String(mihrabOpacity(prefs.mihrabOpacity) / 100));
  stage.style.setProperty('--surface-fill', fill);
  stage.style.setProperty('--surface-edge', edge);
  stage.style.setProperty('--surface-stroke', treatment?.stroke?.$value ?? '0px');
  stage.style.setProperty('--surface-arch-stroke', surface === 'classic' ? tokens.surface['arch-stroke'].$value : treatment?.stroke?.$value ?? '0px');
  stage.dataset.background = mode;
  const css = getComputedStyle(stage);
  const color = (name: string) => css.getPropertyValue('--color-' + name).trim();
  const palette = {'lapis-950': color('lapis-950'), 'lapis-900': color('lapis-900'), 'gold-400': color('gold-400'), 'plaster-100': color('plaster-100')};
  const now = new Date(), lighting = prefs.lighting ?? theme?.lighting ?? portable.tv.miqat.core.AppearanceLighting.DEFAULT;
  const pattern = patterns[mode as keyof typeof patterns];
  const svg = sceneSvg(mode, palette, lighting, now.getHours() + now.getMinutes() / 60,
    pattern ? {...pattern, opacity: (Math.round(255 * tokens.background['pattern-opacity'].$value) + Math.floor(lighting / 6)) / 255} : null);
  const relief = mode === 'miqat_signature' && palette['lapis-900'] !== tokens.color['lapis-900'].$value;
  const scene = relief ? signatureRelief : scenes[mode];
  const ground = relief ? ',linear-gradient(var(--color-lapis-900),var(--color-lapis-900))' : '';
  stage.style.setProperty('--scene-image', scene ? `linear-gradient(#0003,#0003),url("${scene}")${ground}` : mode === 'solid' ? 'none' : `url("data:image/svg+xml,${encodeURIComponent(svg)}")`);
  stage.dataset.reduced = String(!!prefs.reduceMotion);
  stage.style.setProperty('--ambient-light', `${Math.round((prefs.lighting ?? portable.tv.miqat.core.AppearanceLighting.DEFAULT) * .3)}%`);
}
