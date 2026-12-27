import assert from 'node:assert/strict';
import { armCycle, cycleAppearance, CYCLE_MINUTES } from '../src/lib/appearance-cycle';
import { DEFAULT_PREFS } from '../src/lib/data';
import { makeCtx } from '../src/lib/ctx';
import { rowsFor, rowsHtml, navHtml, sectionName, changePalette, ownPalette, pick, openAppearance, changeAppearance, APPEARANCE, savedDraft, moveDraft, commit } from '../src/screens/settings';
import { backgroundOf, authoredColors, shownColors, validPalette, THEMES, BACKGROUNDS } from '../src/scripts/appearance';
import { loadPrefs } from '../src/scripts/live';

const now = 1_800_000_000_000;
assert.deepEqual(CYCLE_MINUTES, [0, 15, 30]);
for (const minutes of [15, 30]) {
  const p = armCycle({ ...DEFAULT_PREFS, theme:'aurora', background:'theme', homeCountdown:2, appearanceCycle:minutes }, now);
  const at = p.appearanceCycleAt!;
  assert.equal(at - now, minutes * 60_000);
  assert.equal(cycleAppearance(p, at-1), p);
  const rotated = cycleAppearance(p, at, () => 0);
  assert.notEqual(rotated.theme, p.theme);
  assert.notEqual(rotated.background, backgroundOf(p));
  assert.ok(THEMES.includes(rotated.theme!));
  assert.ok(BACKGROUNDS.slice(1).includes(rotated.background!));
  assert.equal(rotated.homeCountdown, 2);
  assert.equal(rotated.appearanceCycleAt, at + minutes * 60_000);
  assert.equal(cycleAppearance(rotated, at), rotated);
  const resumed = cycleAppearance(p, at + 86_400_000);
  assert.equal(resumed.appearanceCycleAt, at + 86_400_000 + minutes * 60_000);
  const rollback = cycleAppearance(p, now - 60_000);
  assert.equal(rollback.theme, p.theme);
  assert.equal(rollback.appearanceCycleAt, now - 60_000 + minutes * 60_000);
  const off = armCycle({ ...rotated, appearanceCycle:0 }, at);
  assert.equal(off.theme, rotated.theme);
  assert.equal(off.appearanceCycleAt, undefined);
  assert.equal(cycleAppearance(off, at + 86_400_000), off);
}
for (const minutes of [undefined, -1, 60, 15.25, 2 ** 32 + 15, NaN]) {
  const p = { ...DEFAULT_PREFS, appearanceCycle:minutes };
  assert.equal(cycleAppearance(p, now), p);
}
const custom = armCycle({ ...DEFAULT_PREFS, theme:'custom', background:'theme', appearanceCycle:15 }, now);
for (const invalid of [NaN, Infinity, -Infinity]) {
  const p = { ...custom, appearanceCycleAt:invalid };
  assert.deepEqual(cycleAppearance(p, now, () => { throw new Error('Rearming must not draw'); }), custom);
}
const samples = [0, 0.999];
const fromCustom = cycleAppearance(custom, custom.appearanceCycleAt!, () => samples.shift()!);
assert.deepEqual(samples, []);
assert.equal(fromCustom.theme, 'mihrab');
assert.equal(fromCustom.background, 'miqat_quiet');
assert.equal(fromCustom.appearanceCycleAt, custom.appearanceCycleAt! + 900_000);
const previewChoices = BACKGROUNDS.slice(1).filter(id => id !== backgroundOf(custom));
assert.equal(previewChoices[0], 'theme');
assert.deepEqual(previewChoices.map((_, index) =>
  cycleAppearance(custom, custom.appearanceCycleAt!, () => (index + 0.5) / previewChoices.length).background), previewChoices);
for (const language of ['ar','en'] as const) {
  const c = makeCtx(language, DEFAULT_PREFS, new Date(now));
  const draft = pick(c, 'appearanceCycle', 2)!;
  assert.equal(c.prefs.appearanceCycle, undefined, 'draft cannot change saved settings');
  assert.equal(draft.appearanceCycle, 30);
  assert.equal(draft.appearanceCycleAt, undefined, 'clock starts on Apply, not while choosing');
  const row = rowsFor({ ...c, prefs:draft }, APPEARANCE).find(r => r.id === 'appearanceCycle')!;
  assert.equal(row.selected, 2);
  assert.equal(row.segs?.length, 3);
  assert.ok(row.label && row.help);
}
console.log('Appearance rotation: intervals, repeat avoidance, pause/resume deadlines and bilingual drafts passed');

for (const language of ['ar','en'] as const) {
  const source = {...DEFAULT_PREFS, theme:'mihrab', background:'solid', lighting:90};
  const ctx = makeCtx(language, source, new Date(now));
  const selected = changeAppearance(openAppearance(source), 'preset', THEMES.indexOf('forest'), source);
  const preset = {...source, theme: selected.theme, background: selected.background, appearancePreset: selected.preset};
  assert.equal(preset.background, 'theme', 'preset restores its tailored background');
  assert.equal(preset.lighting, 90, 'preset preserves immediate lighting settings');
  assert.equal(backgroundOf(preset), 'tea_hills');
  assert.equal(source.background, 'solid', 'preset selection remains a draft');
  const tuned = changeAppearance(selected, 'theme', THEMES.indexOf('mosaic'), preset);
  assert.equal(tuned.background, 'tea_hills', 'Theme changes preserve the inherited artwork');
  assert.equal(tuned.preset, 'forest', 'Theme changes leave the Presets carousel in place');
  const customized = changeAppearance(tuned, 'background', BACKGROUNDS.indexOf('moon_lake'), preset);
  assert.equal(backgroundOf(customized), 'moon_lake', 'manual customization remains available');
  assert.deepEqual(rowsFor(ctx, APPEARANCE).slice(0, 4).map(row => row.id), ['mode', 'preset', 'customize', 'homeCountdown']);
  assert.deepEqual(rowsFor(ctx, APPEARANCE, false, false, true).slice(0, 7).map(row => row.id),
    ['mode', 'preset', 'customize', 'theme', 'background', 'palette', 'homeCountdown']);
  assert.equal((rowsHtml(ctx, APPEARANCE).match(/data-appearance-art="preset"/g) ?? []).length, 3);
}

assert.equal(backgroundOf(DEFAULT_PREFS), 'miqat_signature', 'fresh default uses Miqat flagship artwork');
assert.equal(backgroundOf({...DEFAULT_PREFS,background:'solid'}), 'solid', 'manual background survives the new default');

for (const language of ['en','ar'] as const) {
  const ctx=makeCtx(language, {...DEFAULT_PREFS, background:'solid'}, new Date(now));
  const row=rowsFor(ctx,APPEARANCE).find(r=>r.id==='mihrabOpacity')!;
  assert.equal(savedDraft(ctx,row),85);
  assert.equal(moveDraft(row,50,-1),50);assert.equal(moveDraft(row,100,1),100);
  assert.equal(moveDraft(row,85,1),90);
  const changed=commit(ctx,row,50)!;assert.equal(changed.mihrabOpacity,50);
  assert.equal(ctx.prefs.mihrabOpacity,undefined);
  assert.throws(()=>commit(ctx,row,49));assert.throws(()=>commit(ctx,row,82));
  assert.equal(changed.mihrabOpacity,50,'browsing appearance does not alter an immediately saved opacity');
}

assert.equal(backgroundOf({ ...DEFAULT_PREFS, theme:'mihrab', background:'theme' }), 'miqat_signature', 'original flagship stays default');
assert.ok(BACKGROUNDS.includes('miqat_quiet'), 'quiet artwork is an additional selectable background');
for (const lang of ['ar','en'] as const) {
  const c = makeCtx(lang, {...DEFAULT_PREFS, background:'miqat_quiet'}, new Date(now));
  assert.equal(backgroundOf(c.prefs), 'miqat_quiet', 'manual quiet choice remains selected');
}

// Light or dark, custom colours and the side list.
for (const lang of ['ar','en'] as const) {
  const c = makeCtx(lang, DEFAULT_PREFS, new Date(now));
  const names = Array.from({length: 7}, (_, i) => sectionName(c.t, i));
  assert.deepEqual(names, ['sectionPrayer', 'sectionReminders', 'sectionRadio', 'sectionAppearance', 'sectionDisplay'].map(c.t.s)
    .concat(names[5], c.t.s('sectionDevice')));
  assert.deepEqual([...navHtml(c.t, 0).matchAll(/top:(\d+)px/g)].map(m => +m[1]), [152, 238, 324, 438, 524, 638, 724], 'a gap opens each group');
  const mode = rowsFor(c, APPEARANCE)[0];
  assert.deepEqual(mode.segs, c.t.list('lookModes').slice(0, 2));
  assert.equal(mode.selected, 0, 'dark is the default');
  const bright = pick(c, 'mode', 1)!;
  assert.equal(bright.mode, 'light');

  const own = {...DEFAULT_PREFS, theme:'custom', customPalette: ownPalette({...DEFAULT_PREFS, theme:'forest'})};
  assert.deepEqual(own.customPalette, authoredColors({...DEFAULT_PREFS, theme:'forest'}), 'a custom theme starts from the theme on show');
  const rows = rowsFor({...c, prefs:own}, APPEARANCE, false, false, true);
  assert.deepEqual(rows.slice(5, 9).map(r => r.id), ['accent', 'accentHue', 'page', 'pageHue']);
  for (const row of rows.slice(5, 9)) {
    const changed = changePalette(own, row, row.kind === 'hue' ? 200 : 2);
    assert.ok(validPalette(changed.customPalette), row.id + ' keeps text readable');
    assert.notDeepEqual(changed.customPalette, own.customPalette);
    if (row.kind === 'swatches') assert.equal(rowsFor({...c, prefs:changed}, APPEARANCE, false, false, true).find(r => r.id === row.id)!.selected, 2);
    const light = rowsFor({...c, prefs:{...own, mode:'light'}}, APPEARANCE, false, false, true).find(r => r.id === row.id)!;
    assert.notDeepEqual(light.colors, row.colors, 'pickers show the colour the page will use');
  }
}
const luminance = (color: string) => [1, 3, 5].reduce((sum, i) => sum + parseInt(color.slice(i, i + 2), 16), 0);
for (const theme of THEMES) {
  const light = shownColors({...DEFAULT_PREFS, theme, mode:'light'});
  assert.ok(luminance(light['lapis-900']) > luminance(light['plaster-100']), theme + ' has dark text on a light page');
}
const saved = Object.getOwnPropertyDescriptor(globalThis, 'localStorage');
let stored = '';
Object.defineProperty(globalThis, 'localStorage', {configurable: true, value: {getItem: () => stored}});
try {
  stored = '{"theme":"forest"}';
  assert.equal(loadPrefs().mode, undefined, 'saved settings without a mode still load, dark');
  assert.equal(loadPrefs().theme, 'forest');
  stored = '{"mode":"light"}'; assert.equal(loadPrefs().mode, 'light');
  stored = '{"mode":"auto","theme":"custom","customPalette":{"lapis-900":"red"}}';
  assert.deepEqual([loadPrefs().mode, loadPrefs().theme, loadPrefs().customPalette], [undefined, undefined, undefined]);
} finally {
  if (saved) Object.defineProperty(globalThis, 'localStorage', saved);
  else Reflect.deleteProperty(globalThis, 'localStorage');
}
console.log('Light and dark looks, custom colours and grouped settings passed');
