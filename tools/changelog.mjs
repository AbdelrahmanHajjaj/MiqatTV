import { readFileSync } from 'node:fs';
import { pathToFileURL } from 'node:url';

const VERSION = /^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)$/;

function order(version) {
  return version.split('.').map(Number).reduce((total, part) => total * 10000 + part, 0);
}

function validateChanges(changes, where) {
  if (!Array.isArray(changes)) throw new Error('Changelog changes must be a list: ' + where);
  for (const change of changes) {
    if (!change || typeof change !== 'object' || Array.isArray(change) || Object.keys(change).sort().join() !== 'ar,en') {
      throw new Error('Every changelog entry needs exactly ar and en: ' + where);
    }
    for (const text of [change.ar, change.en]) {
      if (typeof text !== 'string' || !text.trim() || text !== text.trim() || /[\u0000-\u001f{}`*\[\]]/.test(text)) {
        throw new Error('Changelog text must be one plain line in each language: ' + where);
      }
    }
  }
}

export function validateChangelog(changelog) {
  if (!changelog || typeof changelog !== 'object' || Object.keys(changelog).sort().join() !== 'releases,unreleased') {
    throw new Error('Changelog needs unreleased and releases');
  }
  validateChanges(changelog.unreleased, 'Unreleased');
  if (!Array.isArray(changelog.releases) || !changelog.releases.length) throw new Error('Changelog needs releases');
  let previous = Infinity;
  for (const release of changelog.releases) {
    if (!release || Object.keys(release).sort().join() !== 'changes,version' || !VERSION.test(release.version) ||
        order(release.version) >= previous) {
      throw new Error('Changelog releases must be unique versions, newest first');
    }
    previous = order(release.version);
    validateChanges(release.changes, release.version);
  }
  if (!changelog.releases.some(release => release.changes.length)) throw new Error('Changelog needs a release with changes');
}

export function renderChangelog(changelog) {
  validateChangelog(changelog);
  const section = (title, changes, empty) => '## ' + title + '\n\n' +
    (changes.length ? changes.map(change => '- ' + change.en).join('\n') : empty) + '\n';
  return [
    '<!-- Generated from shared/data/changelog.json by tools/catalogs.mjs. Do not edit. -->\n# Changelog\n',
    section('Unreleased', changelog.unreleased, 'Nothing yet.'),
    ...changelog.releases.map(release => section('v' + release.version, release.changes, 'No user-visible changes.')),
    'Earlier changes are in [the archive](docs/CHANGELOG-ARCHIVE.md).\n',
  ].join('\n');
}

export function releaseNotes(changelog) {
  validateChangelog(changelog);
  const latest = changelog.releases.find(release => release.changes.length).changes;
  return Object.fromEntries(['ar', 'en'].map(language => [language, latest.map(change => '• ' + change[language]).join('\n')]));
}

export function requireRelease(changelog, version) {
  validateChangelog(changelog);
  if (changelog.unreleased.length) throw new Error('Move Unreleased changes to v' + version + ' in shared/data/changelog.json');
  if (changelog.releases[0].version !== version) throw new Error('Add v' + version + ' to shared/data/changelog.json');
}

if (import.meta.url === pathToFileURL(process.argv[1] ?? '').href) {
  const version = process.argv[2] ?? '';
  if (!VERSION.test(version) || process.argv.length !== 3) throw new Error('Usage: node tools/changelog.mjs MAJOR.MINOR.PATCH');
  requireRelease(JSON.parse(readFileSync(new URL('../shared/data/changelog.json', import.meta.url), 'utf8')), version);
  console.log('Changelog has v' + version);
}
