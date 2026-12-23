// Browser side: prefs saved in this browser, and a once-a-second loop that re-renders the screen model into
// the page's [data-k] (innerHTML) and [data-a] (attributes) elements.
import { appearance, mihrabOpacity, validPalette } from './appearance';
import { cycleAppearance } from '../lib/appearance-cycle';
import { DEFAULT_PREFS, type Prefs } from '../lib/data';
import { makeCtx, type Ctx, type Model } from '../lib/ctx';
import { shiftFor } from '../lib/prayer';
import type { Lang } from '../lib/text';
import { uiPercent } from '../lib/ui-scale';
import { sizeUi, fitUi } from './ui-size';

const KEY = 'miqat-prefs';

export function loadPrefs(): Prefs {
  try {
    const prefs = { ...DEFAULT_PREFS, ...JSON.parse(localStorage.getItem(KEY) ?? '{}') };
    if (prefs.mode !== 'light') delete prefs.mode;
    if (!validPalette(prefs.customPalette)) { delete prefs.customPalette; if (prefs.theme === 'custom') delete prefs.theme; }
    return { ...prefs, ...(prefs.mihrabOpacity === undefined ? {} : {mihrabOpacity: mihrabOpacity(prefs.mihrabOpacity)}), uiScale: uiPercent(prefs.uiScale) };
  } catch {
    return { ...DEFAULT_PREFS, uiScale: uiPercent(undefined) };
  }
}

export function savePrefs(p: Prefs) {
  if (p.mihrabOpacity !== undefined && mihrabOpacity(p.mihrabOpacity) !== p.mihrabOpacity) throw new RangeError('Invalid mihrab opacity');
  if (p.uiScale !== undefined && uiPercent(p.uiScale) !== p.uiScale) throw new RangeError('Invalid interface size');
  try { localStorage.setItem(KEY, JSON.stringify(p)); } catch { /* private mode: this visit only */ }
}

export function bind(root: ParentNode, m: Model) {
  for (const el of root.querySelectorAll<HTMLElement>('[data-k]')) {
    const v = m.html[el.dataset.k!];
    if (v !== undefined && el.innerHTML !== v) el.innerHTML = v;
  }
  for (const el of root.querySelectorAll<HTMLElement>('[data-a]')) {
    const attrs = m.attr?.[el.dataset.a!];
    if (attrs) for (const [k, v] of Object.entries(attrs)) if (el.getAttribute(k) !== v) el.setAttribute(k, v);
  }
}

/**
 * Runs `model` every second for this page's language and test mode (`data-mode` on the stage), the clock
 * shifted as the app's test intents do. `look` puts an unsaved appearance on the stage. Returns a function that re-renders at once (after a prefs change).
 */
export function live(stage: HTMLElement, signal: AbortSignal, model: (c: Ctx) => Model, onTick?: (c: Ctx) => void, look = (p: Prefs) => p) {
  const lang = document.documentElement.lang as Lang;
  const mode = stage.dataset.mode || undefined;
  let prefs = loadPrefs();
  let shift = mode ? shiftFor(mode, prefs) : 0;
  // New rows and opened panels fit before paint; the fitter's style writes are not observed.
  const observer = new MutationObserver(() => fitUi(stage));
  observer.observe(stage.querySelector('.tv-ui')!, { childList: true, subtree: true, attributes: true, attributeFilter: ['hidden'] });
  document.fonts.ready.then(() => { if (!signal.aborted) fitUi(stage); });
  const render = () => {
    if (signal.aborted) return;
    const c = makeCtx(lang, prefs, new Date(Date.now() + shift), mode);
    sizeUi(stage, prefs);
    appearance(stage, look(prefs), c.day.upcomingIndex);
    bind(stage, model(c));
    onTick?.(c);
    fitUi(stage);
    // Keep draft settings, prayer reminders and quick menus steady. No extra timer or reload.
    if (stage.dataset.screen === 'home' && !document.hidden && !stage.querySelector('[data-card]:not([hidden]), [data-radio-card]:not([hidden]), [data-quick]:not([hidden]), [data-screen-off-view]:not([hidden])')) {
      const next = cycleAppearance(prefs, Date.now());
      if (next !== prefs) { prefs = next; savePrefs(prefs); appearance(stage, prefs, c.day.upcomingIndex); }
    }
  };
  render();
  const timer = setInterval(render, 1000);
  signal.addEventListener('abort', () => { clearInterval(timer); observer.disconnect(); }, {once: true});
  return (p?: Prefs) => {
    if (signal.aborted) return;
    if (p) { prefs = p; savePrefs(p); shift = mode ? shiftFor(mode, prefs) : 0; }
    render();
  };
}
