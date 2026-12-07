import portable from '@miqat/core';
import type { Prefs } from './data';
import { THEMES, BACKGROUNDS, backgroundOf } from '../scripts/appearance';

const rotation = portable.tv.miqat.core.AppearanceRotation;
const choices = rotation.previewChoices(THEMES, BACKGROUNDS);
export const CYCLE_MINUTES: number[] = Array.from(rotation.intervals());
export const cycleMinutes = (value: number | undefined) => CYCLE_MINUTES.includes(value ?? 0) ? value ?? 0 : 0;

/** Manual Apply starts a full interval; Off retains the displayed theme/background. */
export function armCycle(p: Prefs, now: number): Prefs {
  const next = { ...p }, minutes = cycleMinutes(p.appearanceCycle);
  if (minutes) { next.appearanceCycle = minutes; next.appearanceCycleAt = rotation.next(now, minutes); }
  else { delete next.appearanceCycle; delete next.appearanceCycleAt; }
  return next;
}

/** Caller owns foreground/menu guards and the existing clock tick. */
export function cycleAppearance(p: Prefs, now: number, random = Math.random): Prefs {
  const minutes = cycleMinutes(p.appearanceCycle);
  if (!minutes) return p;
  const at = typeof p.appearanceCycleAt === 'number' ? p.appearanceCycleAt : 0;
  if (rotation.needsStart(now, at, minutes)) return armCycle(p, now);
  if (!rotation.due(now, at, minutes)) return p;
  const selected = rotation.choose(p.theme ?? 'mihrab', backgroundOf(p), choices, random);
  return armCycle({ ...p, theme: selected.theme, background: selected.background }, now);
}
