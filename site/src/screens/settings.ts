// Settings (SettingsActivity): sections, each section's rows and the Asr preview, as HTML strings so the same
// code renders the page at build time and re-renders it in the browser after every change.
import { homeChoice } from '../lib/home-layout';
import { CYCLE_MINUTES, cycleMinutes } from '../lib/appearance-cycle';
import { THEMES, BACKGROUNDS, PALETTE, authoredColors, backgroundOf, hueColor, mihrabOpacity, paletteChoice, paletteHue, paletteWith, shownColors, type PaletteKind } from '../scripts/appearance';
import design from '../../../shared/design/appearance.json';
import voicesJson from '../../../shared/data/voices.json';
import F from '../../../shared/data/format-text.json';
import { makeCtx, type Ctx } from '../lib/ctx';
import { CITIES, METHODS, REGIONS, STATIONS, cityOf, methodOf, stationOf, type Prefs, type Station } from '../lib/data';
import { ASR, clock, hijri, methodParams, prayerOffsets } from '../lib/prayer';
import type { Text } from '../lib/text';
import { prayerLabel } from '../lib/prayer-icon';
import { loadFacing } from './prayer-day';
import portable from '@miqat/core';
import type { OnlineResult } from '../lib/online-prayer';
import { uiPercent } from '../lib/ui-scale';

const onlineControl = portable.tv.miqat.core.UiContract.bind('prayer.online', 'action');
const offsetsControl = portable.tv.miqat.core.UiContract.bind('prayer.offsets', 'action');
const sizeControl = portable.tv.miqat.core.UiContract.bind('display.size', 'number');
const companionControl = portable.tv.miqat.core.UiContract.bind('device.companion', 'action');
const aboutControl = portable.tv.miqat.core.UiContract.bind('device.about', 'action');
const uiContract = portable.tv.miqat.core.UiContract;
const AppearanceDraft = portable.tv.miqat.core.AppearanceDraft;
export const openAppearance = (p: Prefs) => {
  const theme = p.theme ?? 'mihrab', background = p.background ?? 'theme';
  const preset = p.appearancePreset ?? (backgroundOf(p) === backgroundOf({ ...p, background: 'theme' }) ? theme : 'mihrab');
  return new AppearanceDraft(preset, theme, background);
};
export const changeAppearance = (draft: ReturnType<typeof openAppearance>, id: string, index: number, p: Prefs) =>
  id === 'preset' ? draft.pickPreset(THEMES[index], 'theme') :
    id === 'theme' ? draft.pickTheme(THEMES[index], backgroundOf(p)) : draft.pickBackground(BACKGROUNDS[index]);

/** The prefs with one custom colour moved: a swatch by its index, a hue by its degrees. */
export const changePalette = (p: Prefs, row: Row, value: number): Prefs => {
  const kind = row.palette!, { choices } = PALETTE[kind];
  const color = row.kind === 'hue' ? hueColor(kind, value) : choices[Math.max(0, Math.min(choices.length - 1, value))];
  return { ...p, theme: 'custom', customPalette: paletteWith(p, kind, color) };
};
/** Make your own starts from the saved custom colours, or from the theme on show. */
export const ownPalette = (p: Prefs) => p.customPalette ?? authoredColors(p);

export const PRAYER = 0, REMINDERS = 1, RADIO = 2, APPEARANCE = 3, DISPLAY = 4, NETWORK = 5, DEVICE = 6, SECTIONS = 7;
/** A small gap opens each group: prayer things, app things, support. */
const GROUP_STARTS = [APPEARANCE, NETWORK];
/** Where Settings opens: the section and row, and whether to open that row. Kept for the next visit only. */
export const SETTINGS_FOCUS = 'miqat-settings-focus';
export type Kind = 'value' | 'seg' | 'step' | 'toggle' | 'carousel' | 'swatches' | 'hue';
export const VOICES = voicesJson;

/** Every saved setting is in Prefs; the room direction is the Prayer Day screen's (loadFacing). */
export type SPrefs = Prefs;

export type Row = {
  id: string; kind: Kind; label: string; help: string;
  prayer?: number;
  value?: string; segs?: string[]; selected?: number; on?: boolean; presetMatches?: boolean;
  palette?: PaletteKind; colors?: string[];
};

const esc = (s: string) => s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
const trim = (v: number) => String(+v.toFixed(2));

// ---------------------------------------------------------------- Text.java methods with logic, ported

export const sectionName = (t: Text, i: number) =>
  [t.s('sectionPrayer'), t.s('sectionReminders'), t.s('sectionRadio'), t.s('sectionAppearance'), t.s('sectionDisplay'), F[t.lang].networkLabel, t.s('sectionDevice')][i];

function locationHelp(t: Text, lat: number, lng: number) {
  const copy = F[t.lang];
  const ns = lat >= 0 ? copy.latitudeNorth : copy.latitudeSouth;
  const ew = lng >= 0 ? copy.longitudeEast : copy.longitudeWest;
  return t.d(`${Math.abs(lat).toFixed(2)}° ${ns} · ${Math.abs(lng).toFixed(2)}° ${ew}` + copy.locationSuffix);
}

function methodAngles(t: Text, m: string) {
  const p = methodParams(m);
  const copy = F[t.lang];
  const fajr = copy.fajrAnglePrefix + trim(p.fajrAngle) + '°';
  const isha = p.ishaInterval > 0
    ? copy.ishaIntervalPrefix + p.ishaInterval + copy.ishaIntervalSuffix
    : copy.ishaAnglePrefix + trim(p.ishaAngle) + '°';
  return t.d(fajr + ' · ' + isha);
}

export const stationChoice = (t: Text, s: Station) => (s.reciter ? t.station(s) : t.station(s) + t.sep() + t.stationWhere(s));
const radioRowHelp = (t: Text, s: Station) => t.stationWhere(s) + F[t.lang].radioHelpSuffix;
const radioDarkHelp = (t: Text) => t.d(F[t.lang].radioDarkHelp);
export const voiceName = (t: Text, id: string | undefined, fallback: string) => {
  const v = VOICES.find((x) => x.id === (id ?? fallback)) ?? VOICES[0];
  return t.ar ? v.ar : v.en;
};
export const placeOf = (t: Text, c: (typeof CITIES)[number]) => (t.ar ? t.place(c.ar, c.countryAr) : t.place(c.en, c.countryEn));

// ---------------------------------------------------------------- rows

/** Settings → Reminders, in the order of Text.remindChoices (a list on the TV: six are too many for a seg). */
export const REMIND = [5, 10, 15, 20, 30, 0];
const remindIndex = (p: SPrefs) => (REMIND.indexOf(p.remind) < 0 ? 2 : REMIND.indexOf(p.remind));
export const DOCK_MODES = ['hidden', 'tab', 'off'] as const;
const DARK = [0, 15, -1];
const CLOCKS = ['system', '12', '24'] as const;

export function rowsFor(c: Ctx, section: number, radioOn = false, offsetsPage = false, advanced = false): Row[] {
  const { t } = c;
  const p = c.prefs as SPrefs;
  const facing = loadFacing();
  if (offsetsPage) return t.list('prayerNames').map((label, prayer) => ({
    id: `offset${prayer}`, kind: 'step', prayer, label,
    help: clock(t, c.day.times[prayer], c.h24), value: t.offsetMinutes(prayerOffsets(p)[prayer]),
  }));
  const city = cityOf(p);
  const st = stationOf(p);
  const mode = homeChoice(p.homeCountdown, 2);
  const paletteRow = (id: string, kind: PaletteKind): Row[] => {
    const { label, names, role, choices } = PALETTE[kind];
    const shown = (value: string) => shownColors(p, paletteWith(p, kind, value))[role];
    return [
      { id, kind: 'swatches', palette: kind, label: t.s(label), help: '', segs: t.list(names), selected: paletteChoice(p, kind), colors: choices.map(shown) },
      { id: id + 'Hue', kind: 'hue', palette: kind, label: t.s('paletteColour'), help: '', selected: paletteHue(p, kind),
        colors: [...Array.from({ length: 13 }, (_, i) => shown(hueColor(kind, i * 30))), shownColors(p)[role]] },
    ];
  };
  switch (section) {
    case PRAYER: return [
      { id: 'city', kind: 'value', label: t.s('location'), help: locationHelp(t, city.lat, city.lng), value: placeOf(t, city) },
      { id: 'method', kind: 'value', label: t.s('method'), help: methodAngles(t, methodOf(p)), value: t.methodName(methodOf(p)) },
      { id: 'school', kind: 'seg', label: t.s('asrSchool'), help: t.s('preview') + t.sep() + previewHtml(c), segs: t.list('asrSchools'), selected: p.hanafi ? 1 : 0 },
      { id: 'hijri', kind: 'step', label: t.s('hijriAdjust'), help: (t.ar ? 'اليوم: ' : 'Today: ') + hijri(t, c.day), value: t.days(p.hijriOffset) },
      { id: 'room', kind: 'value', label: t.s('roomTitle'), help: t.s('roomHelp'), value: facing < 0 ? t.s('notSet') : t.bearingLabel(facing) },
      { id: onlineControl.id, kind: 'value', label: t.s(onlineControl.labelKey), help: t.s('onlineHelp') },
    ];
    case REMINDERS: return [
      { id: 'offsets', kind: 'value', label: t.s(offsetsControl.labelKey), help: t.s('prayerOffsetsHelp'), value: t.offsetCount(prayerOffsets(p).filter(n => n !== 0).length) },
      { id: 'remind', kind: 'value', label: t.s('remind'), help: t.s('remindHelp'), value: t.d(t.list('remindChoices')[remindIndex(p)]), selected: remindIndex(p) },
      { id: 'adhan', kind: 'toggle', label: t.s('adhanRow'), help: t.s('adhanHelp'), on: p.adhan },
      { id: 'voice', kind: 'value', label: t.s('voiceRow'), help: t.s('voiceHelp'), value: voiceName(t, p.voice, 'almalki') },
      { id: 'voiceFajr', kind: 'value', label: t.s('fajrVoiceRow'), help: t.s('fajrVoiceHelp'), value: voiceName(t, p.voiceFajr, 'chebae_fajr') },
    ];
    case RADIO: return [
      { id: 'radio', kind: 'toggle', label: t.station(st), help: radioRowHelp(t, st), on: radioOn },
      { id: 'station', kind: 'value', label: t.s('stationRow'), help: t.list('stationGroups')[st.reciter ? 1 : 0], value: stationChoice(t, st) },
      { id: 'resume', kind: 'toggle', label: t.s('afterAdhanRow'), help: t.s('afterAdhanHelp'), on: p.radioResume !== false },
      { id: 'dark', kind: 'seg', label: t.s('radioDarkRow'), help: radioDarkHelp(t), segs: t.list('radioDarkChoices').map(t.d), selected: Math.max(0, DARK.indexOf(p.radioDark ?? 0)) },
    ];
    case DISPLAY: return [
      { id: 'lang', kind: 'seg', label: t.s('language'), help: t.s('languageHelp'), segs: [t.ar ? 'التلفاز' : 'TV', 'العربية', 'English'], selected: t.ar ? 1 : 2 },
      { id: 'digits', kind: 'seg', label: t.s('digits'), help: '', segs: ['0123', '٠١٢٣'], selected: t.eastern ? 1 : 0 },
      { id: 'clock', kind: 'seg', label: t.s('clockRow'), help: t.s('clockHelp'), segs: t.list('clocks').map(t.d), selected: Math.max(0, CLOCKS.indexOf(p.clock)) },
      { id: sizeControl.id, kind: 'step', label: t.s(sizeControl.labelKey), help: t.s('uiSizeHelp'), value: t.d(uiPercent(p.uiScale) + '%') },
      { id: 'quickLabels', kind: 'toggle', label: t.s('quickLabels'), help: '', on: p.quickLabels ?? false },
      { id: 'dockMode', kind: 'value', label: t.s('prayerDock'), help: '', value: t.list('dockModes')[DOCK_MODES.indexOf(p.dockMode ?? 'hidden')] },
      { id: 'dockPosition', kind: 'seg', label: t.s('dockPosition'), help: '', segs: t.list('dockPositions'), selected: p.dockPosition === 'top' ? 0 : 1 },

    ];
    case APPEARANCE: {
      const draft = openAppearance(p);
      const appearance: Record<string, Row> = {
      'appearance.presets':
      { id: 'preset', kind: 'carousel', label: t.s('appearancePresets'), help: '', segs: t.list('themeNames').slice(0, THEMES.length),
        selected: Math.max(0, THEMES.indexOf(draft.preset)),
        presetMatches: draft.matchesPreset(backgroundOf({ ...p, theme: draft.preset, background: 'theme' })) },
      'appearance.advanced':
      { id: 'customize', kind: 'value', label: t.s('customizeAppearance'), help: '', value: advanced ? '−' : '+' },
      'appearance.theme':
      { id: 'theme', kind: 'carousel', label: t.s('themeRow'), help: '', segs: t.list('themeNames').slice(0, THEMES.length), selected: Math.max(0, THEMES.indexOf(p.theme ?? 'mihrab')), presetMatches: p.theme !== 'custom' },
      'appearance.palette':
      { id: 'palette', kind: 'value', label: '', help: '' },
      'appearance.background':
      { id: 'background', kind: 'carousel', label: t.s('backgroundRow'), help: '', segs: BACKGROUNDS.map(id => t.list('backgroundNames')[['theme', ...design.proceduralBackgrounds, ...design.patterns, ...design.scenes].indexOf(id)]), selected: Math.max(0, BACKGROUNDS.indexOf(p.background ?? 'theme')) },
      };
      return [
      { id: 'mode', kind: 'seg', label: t.s('lookRow'), help: '', segs: t.list('lookModes').slice(0, 2), selected: p.mode === 'light' ? 1 : 0 },
      // Cancel and Apply are pinned above the rows.
      ...uiContract.appearanceRows(advanced).filter((id: string) => !['appearance.cancel', 'appearance.apply'].includes(id)).flatMap((id: string) =>
        id === 'appearance.palette' && p.theme === 'custom' ? [...paletteRow('accent', 'accent'), ...paletteRow('page', 'page')]
          : [{ ...appearance[id], label: t.s(uiContract.control(id).labelKey) }]),
      { id: 'homeCountdown', kind: 'seg', label: t.s('homeCountdown'), help: '', segs: t.list('homeCountdowns'), selected: mode },
      ...(mode === 2 ? [] : [
        { id: 'homePosition', kind: 'seg' as const, label: t.s('homePosition'), help: '', segs: t.list(mode === 1 ? 'homeBars' : 'homeSides'), selected: homeChoice(mode === 1 ? p.homeBar : p.homeSide, mode === 1 ? 1 : 2) }
      ]),
      { id: 'homePrayers', kind: 'seg', label: t.s('homePrayers'), help: '', segs: t.list('homePrayerModes'), selected: homeChoice(p.homePrayers, 4) },
      { id: 'homeFavourites', kind: 'seg', label: t.s('homeFavourites'), help: '', segs: t.list('homeLayouts'), selected: p.homeLayout === 'classic' ? 1 : 0 },
      ...(mode === 0 && backgroundOf(p) !== 'miqat_signature' ? [
        { id: 'mihrabOpacity', kind:'step' as const, label:t.s('mihrabOpacity'), help:t.d(t.s('mihrabOpacityHelp')), value:t.d(mihrabOpacity(p.mihrabOpacity)+'%') }
      ] : []),
      { id: 'lighting', kind: 'step', label: t.s('lightingRow'), help: '', value: t.d(`${p.lighting ?? portable.tv.miqat.core.AppearanceLighting.DEFAULT}%`) },
      { id: 'appearanceCycle', kind: 'seg', label: t.s('appearanceCycle'), help: t.s('appearanceCycleHelp'), segs: t.list('appearanceCycleChoices'), selected: CYCLE_MINUTES.indexOf(cycleMinutes(p.appearanceCycle)) },
      { id: 'skyMotion', kind: 'toggle', label: t.s('skyMotion'), help: '', on: p.skyMotion ?? true },
      { id: 'counterclockwise', kind: 'toggle', label: t.s('counterclockwise'), help: '', on: p.counterclockwise ?? false },
      { id: 'prayerGlow', kind: 'toggle', label: t.s('prayerGlow'), help: '', on: p.prayerGlow ?? true },
      { id: 'reduceMotion', kind: 'toggle', label: t.s('reduceMotion'), help: '', on: p.reduceMotion ?? false },
      { id: 'homeReset', kind: 'value', label: t.s('homeReset'), help: '' },
      ];
    }
    case NETWORK: return [{ id: 'network', kind: 'value', label: t.s('networkRow'), help: t.s('networkHelp'), value: '' }];
    default: return [
      { id: 'device', kind: 'value', label: t.s('deviceRow'), help: t.s('deviceHelp'), value: '' },
      ...['homeSettings', 'inputsTitle', 'screensaver', 'remoteButtons', 'serviceHealth'].map(id => ({ id, kind: 'value' as Kind, label: t.s(id), help: id === 'serviceHealth' ? t.s('serviceHelp') : '', value: '' })),
      { id: companionControl.id, kind: 'value', label: t.s(companionControl.labelKey), help: '', value: '' },
      { id: aboutControl.id, kind: 'value', label: t.s(aboutControl.labelKey), help: '' },
      { id: 'repairService', kind: 'toggle', label: t.s('repairService'), help: t.s('repairHelp'), on: p.repairService ?? false },
    ];
  }
}

/** Editing a seg or step row (OK, then ◀▶): the row and its unsaved choice or amount. */
export type Edit = { row: number; draft: number };

/** What editing starts from: the chosen segment, or the Hijri offset. */
export const savedDraft = (c: Ctx, row: Row) => (row.id === 'mihrabOpacity' ? mihrabOpacity(c.prefs.mihrabOpacity) : row.id === sizeControl.id ? uiPercent(c.prefs.uiScale) : row.kind === 'seg' ? row.selected! : row.prayer !== undefined ? prayerOffsets(c.prefs)[row.prayer] : row.id === 'lighting' ? c.prefs.lighting ?? portable.tv.miqat.core.AppearanceLighting.DEFAULT : (c.prefs as SPrefs).hijriOffset);

/** ◀▶ while editing (d = +1 toward the end), held to the row's range. */
export const moveDraft = (row: Row, draft: number, d: number) => {
  if (row.kind === 'seg') return Math.max(0, Math.min(row.segs!.length - 1, draft + d));
  const ids: Record<string, string> = {mihrabOpacity:'appearance.mihrab-opacity', hijri: 'prayer.hijri', lighting: 'appearance.lighting', [sizeControl.id]: sizeControl.id};
  const id = row.prayer !== undefined
    ? 'offsets.' + ['fajr', 'sunrise', 'dhuhr', 'asr', 'maghrib', 'isha'][row.prayer]
    : ids[row.id];
  if (!id || uiContract.numberEditor(id) !== 'inline') throw new Error('Wrong numeric editor: ' + row.id);
  return uiContract.adjustNumber(id, draft, d);
};

/** OK while editing: the new prefs, or null when the draft is what is already saved. 'lang' is the page's. */
export function commit(c: Ctx, row: Row, draft: number): SPrefs | null {
  if (row.id === sizeControl.id && (typeof draft !== 'number' || draft !== uiPercent(draft))) throw new RangeError('Invalid interface size');
  if (row.id === 'mihrabOpacity' && mihrabOpacity(draft) !== draft) throw new RangeError('Invalid mihrab opacity');
  if (draft === savedDraft(c, row)) return null;
  if (row.id === 'mihrabOpacity') return {...c.prefs, mihrabOpacity:draft};
  if (row.id === sizeControl.id) return { ...c.prefs, uiScale: draft };
  if (row.prayer !== undefined) {
    const offsets = prayerOffsets(c.prefs);
    offsets[row.prayer] = moveDraft(row, draft, 0);
    return { ...c.prefs, prayerOffsets: offsets };
  }
  return row.kind === 'seg' ? pick(c, row.id, draft) : row.id === 'lighting' ? { ...c.prefs, lighting: draft } : { ...(c.prefs as SPrefs), hijriOffset: draft };
}

/** Choosing item i of a seg row. 'lang' is handled by the page (it moves to the other language's page). */
export function pick(c: Ctx, id: string, i: number): SPrefs | null {
  const p = { ...(c.prefs as SPrefs) };
  switch (id) {
    case 'mode': return { ...p, mode: i === 1 ? 'light' : 'dark' };
    case 'homeCountdown': return { ...p, homeCountdown: homeChoice(i, 2) };
    case 'homePosition': return p.homeCountdown === 2 ? p : p.homeCountdown === 1 ? { ...p, homeBar: homeChoice(i, 1) } : { ...p, homeSide: homeChoice(i, 2) };
    case 'homePrayers': return { ...p, homePrayers: homeChoice(i, 4) };
    case 'homeFavourites': return { ...p, homeLayout: i === 1 ? 'classic' : 'two_rows' };
    case 'appearanceCycle': return { ...p, appearanceCycle: CYCLE_MINUTES[i] ?? 0 };
    case 'school': return { ...p, hanafi: i === 1 };
    case 'remind': return { ...p, remind: REMIND[i] };
    case 'resume': return { ...p, radioResume: i === 0 };
    case 'dark': return { ...p, radioDark: DARK[i] };
    case 'digits': return { ...p, digits: i === 1 ? 'eastern' : 'western' };
    case 'dockPosition': return { ...p, dockPosition: i === 0 ? 'top' : 'bottom' };
    case 'clock': return { ...p, clock: CLOCKS[i] };
    default: return null;
  }
}

// ---------------------------------------------------------------- HTML

const chevron = '<svg class="chev" width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M9 5l7 7-7 7"/></svg>';

export function rowHtml(t: Text, r: Row, i: number, editing = false, top = 'var(--layout-settings-rows-top)') {
  const choiceId = ({ mode: 'appearance.mode', preset: 'appearance.presets', theme: 'appearance.theme', background: 'appearance.background',
    school: 'prayer.asr', dark: 'radio.screen-off', lang: 'display.language',
    digits: 'display.digits', clock: 'display.clock', dockPosition: 'display.bar-position',
    homeCountdown: 'appearance.countdown', homePosition: 'appearance.position', homePrayers: 'appearance.prayers', homeFavourites: 'appearance.favourites', appearanceCycle: 'appearance.cycle' } as Record<string, string>)[r.id];
  const appearanceAction = r.id === 'customize' ? 'appearance.advanced' : r.id === 'palette' || r.palette ? 'appearance.palette' : null;
  const contract = appearanceAction ? uiContract.bind(appearanceAction, 'action') : r.id === 'mihrabOpacity' ? uiContract.bind('appearance.mihrab-opacity','number') : r.id === 'offsets' ? offsetsControl : r.id === onlineControl.id ? onlineControl : r.id === sizeControl.id ? sizeControl : r.id === companionControl.id ? companionControl : r.id === aboutControl.id ? aboutControl : choiceId ? uiContract.bind(choiceId, 'choice') : null;
  if (choiceId && uiContract.choiceEditor(choiceId) !== (r.kind === 'seg' ? 'segments' : r.kind)) throw new Error('Wrong choice editor: ' + choiceId);
  const binding = contract ? ` data-ui="${contract.id}" data-ui-kind="${contract.kind}"` : '';
  let control = '';
  if (r.kind === 'value') control = `<span class="val">${esc(r.value ?? '')}</span>${r.id === 'customize' ? '' : chevron}`;
  else if (r.kind === 'carousel') {
    const start = portable.tv.miqat.core.AppearanceCarousel.start(r.selected!, r.segs!.length);
    control = r.segs!.slice(start, start + 3).map((label, index) => {
      const k = start + index, current = k === r.selected, selected = current && r.presetMatches !== false;
      return `<span class="slide${current ? ' current' : ''}${selected ? ' on' : ''} home-choice" data-seg="${k}"><span data-appearance-art="${r.id}"></span>${selected ? '✓ ' : ''}${esc(label)}</span>`;
    }).join('');
  }
  else if (r.kind === 'swatches')
    control = r.colors!.map((color, k) => `<span class="swatch${k === r.selected ? ' on' : ''}" data-seg="${k}" title="${esc(r.segs![k])}" style="background:${color}"></span>`).join('');
  else if (r.kind === 'hue') {
    const stops = r.colors!.slice(0, -1).join(',');
    control = `<span class="hue-track" data-hue style="background:linear-gradient(to ${t.ar ? 'left' : 'right'},${stops})"><span class="hue-thumb" style="inset-inline-start:${r.selected! / 3.59}%;background:${r.colors!.at(-1)}"></span></span>`;
  }
  else if (r.kind === 'seg')
    control = `<span class="track">${r.segs!.map((s, k) => `<span class="seg${k === r.selected ? ' on' : ''}" data-seg="${k}">${esc(s)}</span>`).join('')}</span>`;
  else if (r.kind === 'step')
    control = `<span class="stepb" data-step="-1">−</span><span class="stepv">${esc(r.value ?? '')}</span><span class="stepb" data-step="1">+</span>`;
  else control = `<span class="switch${r.on ? ' on' : ''}"><i></i></span>`;
  return `<button class="ft row srow${editing ? ' editing' : ''}${r.prayer !== undefined ? ' offset-row' : ''}" data-row="${i}" data-id="${r.id}" data-kind="${r.kind}"${binding} style="top:calc(${top} + ${i} * (var(--layout-settings-row-height) + var(--layout-settings-row-gap)))">`
    + `<span class="words"><span class="rl">${r.prayer !== undefined ? prayerLabel(r.prayer, esc(r.label)) : esc(r.label)}</span>${r.help && r.prayer === undefined ? `<span class="rh">${esc(r.help)}</span>` : ''}</span>
    ${r.prayer !== undefined ? `<span class="offset-time num" dir="ltr">${esc(r.help)}</span>` : ''}`
    + `<span class="ctl">${control}</span></button>`;
}

export function navHtml(t: Text, section: number) {
  return Array.from({ length: SECTIONS }, (_, i) => {
    const gaps = GROUP_STARTS.filter(start => i >= start).length;
    return `<button class="ft row nav${i === section ? ' open' : ''}" data-nav="${i}"${i === section ? ' data-focus-start' : ''} style="--nav-index:${i};--nav-gaps:${gaps};top:${152 + i * 86 + gaps * 28}px">${esc(sectionName(t, i))}</button>`;
  }).join('');
}

/** The rows; the one being edited shows its draft. */
export const rowsHtml = (c: Ctx, section: number, radioOn = false, edit: Edit | null = null, offsetsPage = false, advanced = false) =>
  rowsFor(c, section, radioOn, offsetsPage, advanced).map((r, i) => {
    const heading = section === APPEARANCE && r.id === 'homeCountdown' ? `<h3 class="appearance-group">${esc(c.t.s('homeLayout'))}</h3>` : '';
    if (edit?.row !== i) return heading + rowHtml(c.t, r, i, false, section === APPEARANCE ? '0px' : 'var(--layout-settings-rows-top)');
    const shown = r.prayer !== undefined ? { ...r, value: c.t.offsetMinutes(edit.draft), help: clock(c.t, new Date(c.day.times[r.prayer].getTime() + (edit.draft - savedDraft(c, r)) * 60000), c.h24) } : r.kind === 'seg' ? { ...r, selected: edit.draft } : { ...r, value: r.id === 'mihrabOpacity' || r.id === 'lighting' || r.id === sizeControl.id ? c.t.d(`${edit.draft}%`) : c.t.days(edit.draft) };
    if (r.id === 'school') shown.help = c.t.s('preview') + c.t.sep() + previewHtml(makeCtx(c.lang, { ...c.prefs, hanafi: edit.draft === 1 }, c.now, c.mode));
    return heading + rowHtml(c.t, shown, i, true, section === APPEARANCE ? '0px' : 'var(--layout-settings-rows-top)');
  }).join('');
export const previewHtml = (c: Ctx) => clock(c.t, c.day.times[ASR], c.h24);

export function onlineHtml(c: Ctx, result: OnlineResult) {
  const {t, h24} = c, source = result.source;
  const context = t.onlineContext(t.ar ? source.city.ar : source.city.en, source.method, source.hanafi, source.date, result.timezone);
  return `<p class="online-context">${esc(context)}</p><table><thead><tr><th></th><th>${esc(t.s('onlineCalculated'))}</th>`
    + `<th>${esc(t.s('onlineReference'))}</th><th>${esc(t.s('onlineDifference'))}</th></tr></thead><tbody>`
    + t.list('prayerNames').map((name, i) => `<tr><th scope="row">${esc(name)}</th>`
      + `<td class="num" dir="ltr">${esc(clock(t, new Date(source.calculated[i]), h24))}</td>`
      + `<td class="num" dir="ltr">${esc(clock(t, new Date(result.reference[i]), h24))}</td>`
      + `<td class="num" dir="ltr">${t.d((result.differences[i] > 0 ? '+' : '') + result.differences[i])}</td></tr>`).join('')
    + '</tbody></table>';
}

// ---------------------------------------------------------------- chooser lists

export type Item = { label: string; chosen: boolean };

/** The region a city's country is in (index into REGIONS). */
export const regionOf = (c: (typeof CITIES)[number]) => REGIONS.findIndex((r) => r.includes(c.countryEn));
/** One region's countries, A to Z in the page's language ("ال" not counted). */
export const countries = (t: Text, region: number) =>
  REGIONS[region]
    .map((en) => CITIES.find((c) => c.countryEn === en)!)
    .map((c) => (t.ar ? c.countryAr : c.countryEn))
    .sort((a, b) => new Intl.Collator(t.ar ? 'ar' : 'en').compare(a.replace(/^ال/, ''), b.replace(/^ال/, '')));
export const citiesOf = (t: Text, country: string) => CITIES.filter((c) => (t.ar ? c.countryAr : c.countryEn) === country);
export const methodItems = (t: Text, p: Prefs): Item[] => METHODS.map((m) => ({ label: t.methodName(m), chosen: m === methodOf(p) }));
export const stationsOf = (reciters: boolean) => STATIONS.filter((s) => !!s.reciter === reciters);

export function chooserHtml(t: Text, title: string, items: Item[]) {
  return `<div class="ch-card"><div class="ch-title display-bold">${esc(title)}</div><div class="ch-list">`
    + items.map((it, i) => `<button class="ft ch-item${it.chosen ? ' chosen' : ''}" data-item="${i}">${esc(it.label)}</button>`).join('')
    + '</div></div>';
}
