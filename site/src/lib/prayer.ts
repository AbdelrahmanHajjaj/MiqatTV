// PrayerDay.java and Screen.java's clock helpers, on adhan-js (the JavaScript port of the app's adhan-java).
import { CalculationMethod, Coordinates, Madhab, PrayerTimes, Qibla, Rounding } from 'adhan';
import portable from '@miqat/core';
import type { Text } from './text';
import { cityOf, methodOf, METHOD_DEFINITIONS, type Prefs } from './data';

const rules = portable.tv.miqat.core.PrayerRules;
export const MAX_PRAYER_OFFSET = rules.MAX_OFFSET_MINUTES;
export const MAX_HIJRI_OFFSET = rules.MAX_HIJRI_OFFSET_DAYS;
/** Old or malformed saved preferences must not break every preview screen. */
export const prayerOffsets = (prefs: Prefs): number[] => Array.from({ length: 6 }, (_, i) => {
  const n = prefs.prayerOffsets?.[i];
  return typeof n === 'number' ? rules.normalizeOffset(n) : 0;
});

export const FAJR = 0, SUNRISE = 1, DHUHR = 2, ASR = 3, MAGHRIB = 4, ISHA = 5;
const RAMADAN = 8; // 0-based, as IslamicCalendar.RAMADAN

const METHOD: Record<string, () => ReturnType<typeof CalculationMethod.Egyptian>> = {
  EGYPTIAN: CalculationMethod.Egyptian,
  UMM_AL_QURA: CalculationMethod.UmmAlQura,
  MUSLIM_WORLD_LEAGUE: CalculationMethod.MuslimWorldLeague,
  KARACHI: CalculationMethod.Karachi,
  DUBAI: CalculationMethod.Dubai,
  KUWAIT: CalculationMethod.Kuwait,
  QATAR: CalculationMethod.Qatar,
  NORTH_AMERICA: CalculationMethod.NorthAmerica,
  MOON_SIGHTING_COMMITTEE: CalculationMethod.MoonsightingCommittee,
  SINGAPORE: CalculationMethod.Singapore,
  TURKEY: CalculationMethod.Turkey,
};
export const methodParams = (m: string) => {
  const method = METHOD_DEFINITIONS.find(value => value.id === m) ?? METHOD_DEFINITIONS[0];
  const params = METHOD[method.id] ? METHOD[method.id]() : CalculationMethod.Other();
  if (method.preset) {
    params.fajrAngle = method.preset.fajr;
    params.ishaAngle = method.preset.isha;
    params.ishaInterval = method.preset.interval;
  }
  if (method.methodAdjustments) {
    const a = method.methodAdjustments;
    params.methodAdjustments = {fajr: a[0], sunrise: a[1], dhuhr: a[2], asr: a[3], maghrib: a[4], isha: a[5]};
  }
  params.rounding = Rounding.None;
  return params;
};

const minute = (d: Date) => new Date(rules.floorToMinute(d.getTime()));
const addDays = (d: Date, n: number) => { const c = new Date(d); c.setDate(c.getDate() + n); return c; };

/** Umm al-Qura Hijri date: 0-based month, as the app's IslamicCalendar. */
export function hijriOf(date: Date, offsetDays = 0) {
  const parts = new Intl.DateTimeFormat('en-u-ca-islamic-umalqura-nu-latn', { day: 'numeric', month: 'numeric', year: 'numeric' })
    .formatToParts(addDays(date, offsetDays));
  const get = (t: string) => parseInt(parts.find((p) => p.type === t)?.value ?? '0', 10);
  return { day: get('day'), month: get('month') - 1, year: get('year') };
}

export type PrayerDay = ReturnType<typeof prayerDay>;

function calculation(prefs: Prefs) {
  const city = cityOf(prefs);
  const where = new Coordinates(city.lat, city.lng);
  const params = methodParams(methodOf(prefs));
  params.madhab = prefs.hanafi ? Madhab.Hanafi : Madhab.Shafi;
  const offsets = prayerOffsets(prefs);
  rules.validateOffsets(new Int32Array(offsets));
  params.adjustments = { fajr: offsets[0], sunrise: offsets[1], dhuhr: offsets[2], asr: offsets[3], maghrib: offsets[4], isha: offsets[5] };
  const at = (d: Date) => new PrayerTimes(where, d, params);
  return {city, where, at};
}

const timesOf = (day: PrayerTimes) => [day.fajr, day.sunrise, day.dhuhr, day.asr, day.maghrib, day.isha].map(minute);

/** All six times for the selected civil day, including today's Fajr after Isha. */
export function civilPrayerTimes(now: Date, prefs: Prefs) {
  return timesOf(calculation(prefs).at(now));
}

/** One moment's view of the prayer day: the six times, the current prayer and the next. */
export function prayerDay(now: Date, prefs: Prefs, civilDate = now) {
  const {city, where, at} = calculation(prefs);
  const times = timesOf(at(civilDate));

  const tomorrowFajr = minute(at(addDays(civilDate, 1)).fajr);
  const epochs = new Float64Array(times.map(Number));
  const selected = rules.select(epochs, +tomorrowFajr, +now), upcoming = rules.upcoming(epochs, +tomorrowFajr, +now);
  const nowIndex = selected.current, next = selected.next;
  const start = upcoming.next === FAJR && now < times[FAJR] ? minute(at(addDays(civilDate, -1)).isha) : times[rules.previousPrayer(upcoming.next)];
  const progress = rules.intervalProgress(+start, upcoming.nextTime, +now);
  if (next === FAJR && times[FAJR] <= now) times[FAJR] = tomorrowFajr;
  const h = hijriOf(civilDate, prefs.hijriOffset);
  return {
    city, times, progress, nowIndex, nextIndex: next, nextTime: times[next],
    // What the countdown shows: the next prayer, or the sunrise that ends Fajr. Alerts use nextIndex.
    upcomingIndex: upcoming.next, upcomingTime: times[upcoming.next],
    suhoorEnd: times[FAJR] > now ? times[FAJR] : tomorrowFajr,
    friday: civilDate.getDay() === 5,
    ramadan: h.month === RAMADAN,
    hijri: h,
    qibla: Qibla(where) as number, // degrees clockwise from true north
  };
}

export const secondsUntil = (when: Date, now: Date) => Math.max(0, Math.floor((when.getTime() - now.getTime() + 999) / 1000));

const p2 = (n: number) => String(n).padStart(2, '0');
/** mm:ss under an hour; above it h:mm:ss, or h:mm without seconds. Western digits: pass through t.d(). */
export function duration(seconds: number, withSeconds: boolean) {
  const h = Math.floor(seconds / 3600), m = Math.floor((seconds % 3600) / 60), s = seconds % 60;
  if (h === 0) return `${p2(m)}:${p2(s)}`;
  return withSeconds ? `${h}:${p2(m)}:${p2(s)}` : `${h}:${p2(m)}`;
}

/** 12/24-hour setting; "system" follows this browser's locale, as the TV follows its own. */
export function is24h(prefs: Prefs) {
  if (prefs.clock !== 'system') return prefs.clock === '24';
  if (typeof Intl === 'undefined') return false;
  return new Intl.DateTimeFormat(undefined, { hour: 'numeric' }).resolvedOptions().hourCycle?.startsWith('h2') ?? false;
}

/** A clock time as HTML; in 12-hour the ص/م (AM/PM) marker is drawn at markerScale of the digits. */
export function clock(t: Text, d: Date, h24: boolean, markerScale = 1) {
  if (h24) return t.d(`${p2(d.getHours())}:${p2(d.getMinutes())}`);
  const hm = t.d(`${d.getHours() % 12 || 12}:${p2(d.getMinutes())}`);
  const mark = t.ampm(d.getHours() < 12);
  return markerScale === 1 ? `${hm} ${mark}` : `${hm} <small style="font-size:${markerScale}em">${mark}</small>`;
}

/** "Thursday 22 October 2026" in the page's language and digits. */
export function gregorian(t: Text, d: Date) {
  const parts = new Intl.DateTimeFormat(t.ar ? 'ar-EG-u-nu-latn' : 'en-GB', { weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' }).formatToParts(d);
  const get = (k: string) => parts.find((p) => p.type === k)?.value ?? '';
  return t.d(`${get('weekday')} ${get('day')} ${get('month')} ${get('year')}`);
}

/** "11 Jumada al-Ula 1448 AH". */
export function hijri(t: Text, day: PrayerDay) {
  return t.d(`${day.hijri.day} ${t.list('hijriMonths')[day.hijri.month]} ${day.hijri.year}${t.s('hijriSuffix')}`);
}

/** Test moments, as `adb … --es test friday|ramadan` on the TV: the clock jumps there and keeps ticking. */
export function shiftFor(mode: string, prefs: Prefs, real = new Date()): number {
  const c = new Date(real);
  if (mode === 'friday') {
    while (c.getDay() !== 5) c.setDate(c.getDate() + 1);
    c.setHours(10, 30, 0, 0);
  } else if (mode === 'ramadan') {
    for (let i = 0; i < 400; i++) {
      const h = hijriOf(c);
      if (h.month === RAMADAN && h.day === 15) break;
      c.setDate(c.getDate() + 1);
    }
    c.setHours(16, 30, 0, 0);
  } else if (mode === 'reminder' || mode === 'call') {
    const day = prayerDay(real, prefs);
    const lead = mode === 'reminder' ? prefs.remind * 60000 - 1000 : -2000;
    return day.nextTime.getTime() - lead - real.getTime();
  } else return 0;
  return c.getTime() - real.getTime();
}
