import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { appChangelog, renderChangelog, requireRelease, validateChangelog } from './changelog.mjs';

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
console.log('PASS: bilingual changelog validation, rendering, bundled app copy and release gate');
