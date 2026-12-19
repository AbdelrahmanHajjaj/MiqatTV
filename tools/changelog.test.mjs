import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { appChangelog, renderChangelog, requireRelease, stagingChangelog, validateChangelog } from './changelog.mjs';

const changelog = JSON.parse(readFileSync(new URL('../shared/data/changelog.json', import.meta.url), 'utf8'));
validateChangelog(changelog);
const change = {en: 'Radio resumes.', ar: 'تُستأنف الإذاعة.'};
const valid = {title: {ar: 'ميقات {version}', en: 'Miqat {version}'}, unreleased: [], releases: [{version: '1.2.10', changes: []}, {version: '1.2.9', changes: [change]}]};
validateChangelog(valid);
for (const invalid of [
  null, {releases: valid.releases}, {...valid, title: {ar: 'ميقات', en: 'Miqat {version}'}}, {...valid, title: {en: 'Miqat {version}'}}, {...valid, extra: []}, {...valid, releases: []},
  {...valid, unreleased: [{en: 'English only.'}]}, {...valid, unreleased: [{...change, ar: ''}]},
  {...valid, unreleased: [{...change, note: 'x'}]}, {...valid, unreleased: [{...change, en: 'Two\nlines'}]},
  {...valid, unreleased: [{...change, en: 'See [docs](docs/README.md)'}]}, {...valid, unreleased: [{...change, en: ' Padded'}]},
  {...valid, releases: [{version: '1.2.9', changes: [change]}, {version: '1.2.10', changes: []}]},
  {...valid, releases: [{version: '1.2.9', changes: [change]}, {version: '1.2.9', changes: [change]}]},
  {...valid, releases: [{version: 'v1.2.9', changes: [change]}]}, {...valid, releases: [{version: '1.2.9', changes: []}]},
]) assert.throws(() => validateChangelog(invalid));
assert.equal(renderChangelog(valid), [
  '<!-- Generated from shared/data/changelog.json by tools/catalogs.mjs. Do not edit. -->\n# Changelog\n',
  '## Unreleased\n\nNothing yet.\n', '## v1.2.10\n\nNo user-visible changes.\n', '## v1.2.9\n\n- Radio resumes.\n',
  'Earlier changes are in [the archive](docs/CHANGELOG-ARCHIVE.md).\n'].join('\n'));
assert.deepEqual(JSON.parse(appChangelog(valid)),
  {releases: [{title: {ar: 'ميقات \u20661.2.9\u2069', en: 'Miqat \u20661.2.9\u2069'}, changes: [change]}]});
requireRelease(valid, '1.2.10');
assert.throws(() => requireRelease(valid, '1.2.11'), /Add v1\.2\.11/);
assert.throws(() => requireRelease({...valid, unreleased: [change]}, '1.2.10'), /Move Unreleased/);
const pending = {en: 'Radio starts.', ar: 'تبدأ الإذاعة.'};
const draft = {...valid, unreleased: [pending], releases: [{version: '1.2.10', changes: [change]}, valid.releases[1]]};
const same = stagingChangelog(draft, '1.2.10');
assert.deepEqual(same.releases, [{version: '1.2.10', changes: [pending, change]}, valid.releases[1]]);
assert.deepEqual(JSON.parse(appChangelog(same)).releases.map(release => release.changes), [[pending, change]]);
assert.deepEqual(stagingChangelog(draft, '1.2.11').releases, [{version: '1.2.11', changes: [pending]}, ...draft.releases]);
assert.deepEqual(stagingChangelog(valid, '1.2.11').releases[0], {version: '1.2.11', changes: []});
assert.deepEqual(stagingChangelog(valid, '1.2.10'), valid);
assert.deepEqual(draft.unreleased, [pending]);
assert.throws(() => stagingChangelog(draft, '1.2.9'), /Staging version/);
assert.throws(() => stagingChangelog({...draft, unreleased: [{en: 'Missing Arabic'}]}, '1.2.11'), /ar and en/);
const summary = {en: 'Radio updates.', ar: change.ar};
const curated = {...draft, releases: [{...draft.releases[0], highlights: [summary]}, draft.releases[1]]};
assert.equal(renderChangelog(curated), renderChangelog(draft));
assert.deepEqual(JSON.parse(appChangelog(stagingChangelog(curated, '1.2.10'))).releases[0].changes, [summary]);
assert.deepEqual(JSON.parse(appChangelog(stagingChangelog(curated, '1.2.11'))).releases[0].changes, [pending]);
const version = changelog.releases[0].version;
const expected = stagingChangelog(changelog, version);
const run = mode => execFileSync(process.execPath, [fileURLToPath(new URL('./changelog.mjs', import.meta.url)), mode, version], {encoding: 'utf8'});
assert.equal(run('--staging'), appChangelog(expected));
const notes = run('--notes');
const {highlights = [], changes} = expected.releases[0];
for (const {en, ar} of [...highlights, ...changes]) {
  assert.ok(notes.includes('- ' + en + '\n') && notes.includes('- ' + ar + '\n'));
}
if (highlights.length) assert.equal(notes.match(/<details>/g)?.length, 2);
assert.ok(notes.includes('## Changes\n') && notes.includes('## التغييرات\n'));
console.log('PASS: bilingual changelog validation, rendering, bundled app copy and release gate');
