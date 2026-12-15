import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {resolveTvUi, tvCatalog, tvGapFiles} from './tv-ui-profile.mjs';

const json = path => JSON.parse(readFileSync(new URL('../' + path, import.meta.url), 'utf8'));
const controls = json('shared/data/ui-contract.json');
const tv = json('shared/data/tv-ui-contract.json');
function resolve(target, profile = tv, choiceGaps) {
  const paths = tvGapFiles[target];
  return resolveTvUi(controls, profile, target, json(paths.gapFile),
    choiceGaps ?? (paths.choiceGapFile ? json(paths.choiceGapFile) : []));
}
const find = (sections, id) => Object.values(sections).flat().find(row => row.id === id);
const android = resolve('android-tv').sections;
const lg = resolve('webos').sections;
assert.deepEqual(find(android, 'reminders.before').choices, ['5', '10', '15', '20', '30', '0']);
assert.deepEqual(find(lg, 'reminders.before').choices, ['0', '5', '10', '15', '20', '30']);
assert.equal(find(android, 'appearance.position').cases.hidden.inactive, 'placeholder');
assert.equal(find(lg, 'appearance.position').cases.hidden.inactive, 'omitted');
assert.deepEqual(find(lg, 'appearance.position').cases.compact, {choices: ['top', 'bottom'], default: 'top'});
assert.deepEqual(android.appearance.map(row => row.id), tv.layout.sections.appearance.map(row => row.id));
const preview = resolve('preview');
assert.deepEqual(preview.sections['home-links'].map(row => row.id), ['prayer.today', 'device.apps']);
assert.equal(find(preview.sections, 'display.language').default, undefined);
assert.equal(find(preview.sections, 'display.language').defaultSource, 'page-language');
assert.equal(find(preview.sections, 'appearance.lighting').defaultSource, undefined);
assert.equal(find(preview.sections, 'appearance.lighting').default, '35');
assert.deepEqual(tvCatalog(controls, tv).map(row => row.id), controls.map(row => row.id));

for (const change of [
  p => { p.gapFile = '../other.json'; },
  p => { p.excluded.push({id: 'about.auto-updates', reason: 'Overlaps the gap.'}); },
  p => { p.rows.push({id: 'device.startup', default: 'true'}); },
  p => { p.surfaceOrder['home-links'].pop(); },
  p => { p.surfaceOrder.prayer.push('prayer.today'); },
  p => { p.rows.push({id: 'appearance.position', by: 'absent.control'}); },
  p => { p.rows.push({id: 'appearance.position', cases: {hidden: {inactive: 'omitted'}}}); },
  p => { p.rows.push({id: 'appearance.countdown', default: 'unknown'}); },
  p => { p.rows.push({id: 'appearance.mihrab-opacity', default: '48'}); },
]) {
  const profile = structuredClone(tv);
  change(profile.layout.platforms.preview);
  assert.throws(() => resolve('preview', profile), /Invalid TV UI profile/);
}
const gap = {id: 'display.digits', values: ['auto'], state: 'unimplemented', reason: 'Unavailable in this shell.'};
assert.throws(() => resolve('preview', tv, [gap]), /outside intended choices/);
assert.deepEqual(find(resolve('preview', tv, [{...gap, values: ['eastern']}]).sections, 'display.digits').choices, ['western']);
