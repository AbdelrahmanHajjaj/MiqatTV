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
  if (!changelog || typeof changelog !== 'object' || Object.keys(changelog).sort().join() !== 'releases,title,unreleased') {
    throw new Error('Changelog needs title, unreleased and releases');
  }
  const title = changelog.title;
  if (!title || Object.keys(title).sort().join() !== 'ar,en' ||
      ['ar', 'en'].some(language => typeof title[language] !== 'string' || title[language].split('{version}').length !== 2)) {
    throw new Error('Changelog title needs {version} once in ar and en');
  }
  validateChanges(changelog.unreleased, 'Unreleased');
  if (!Array.isArray(changelog.releases) || !changelog.releases.length) throw new Error('Changelog needs releases');
  let previous = Infinity;
  for (const release of changelog.releases) {
    if (!release || !['changes,version', 'changes,highlights,version'].includes(Object.keys(release).sort().join()) ||
        typeof release.version !== 'string' || !VERSION.test(release.version) || order(release.version) >= previous) {
      throw new Error('Changelog releases must be unique MAJOR.MINOR.PATCH versions, newest first');
    }
    previous = order(release.version);
    validateChanges(release.changes, release.version);
    if ('highlights' in release) {
      validateChanges(release.highlights, release.version);
      if (!release.highlights.length || !release.changes.length) throw new Error('Highlights need a nonempty release and summary');
    }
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

export function appChangelog(changelog) {
  validateChangelog(changelog);
  const title = version => Object.fromEntries(['ar', 'en'].map(language =>
    [language, changelog.title[language].replace('{version}', '\u2066' + version + '\u2069')]));
  return JSON.stringify({releases: changelog.releases.filter(release => release.changes.length).slice(0, 1)
    .map(release => ({title: title(release.version), changes: release.highlights ?? release.changes}))}, null, 1) + '\n';
}

export function requireRelease(changelog, version) {
  validateChangelog(changelog);
  if (changelog.unreleased.length) throw new Error('Move Unreleased changes to v' + version + ' in shared/data/changelog.json');
  if (changelog.releases[0].version !== version) throw new Error('Add v' + version + ' to shared/data/changelog.json');
}

export function stagingChangelog(changelog, version) {
  validateChangelog(changelog);
  const [latest, ...history] = changelog.releases;
  if (!VERSION.test(version) || order(version) < order(latest.version)) {
    throw new Error('Staging version must be at least v' + latest.version);
  }
  const sameVersion = latest.version === version;
  const changes = [...changelog.unreleased, ...(sameVersion ? latest.changes : [])];
  return {...changelog, unreleased: [], releases: [
    sameVersion ? {...latest, changes} : {version, changes}, ...(sameVersion ? history : changelog.releases),
  ]};
}

if (import.meta.url === pathToFileURL(process.argv[1] ?? '').href) {
  const args = process.argv.slice(2);
  const version = args.at(-1) ?? '';
  const changelog = JSON.parse(readFileSync(new URL('../shared/data/changelog.json', import.meta.url), 'utf8'));
  if (args.length === 1 && version === '--latest-version') {
    validateChangelog(changelog);
    console.log(changelog.releases[0].version);
  } else if (!VERSION.test(version) || !(args.length === 1 ||
      args.length === 2 && ['--staging', '--notes'].includes(args[0]))) {
    throw new Error('Usage: node tools/changelog.mjs --latest-version | [--staging|--notes] MAJOR.MINOR.PATCH');
  } else if (args.length === 1) {
    requireRelease(changelog, version);
    console.log('Changelog has v' + version);
  } else {
    const staged = stagingChangelog(changelog, version);
    if (args[0] === '--staging') {
      process.stdout.write(appChangelog(staged));
    } else {
      const {highlights, changes} = staged.releases[0];
      for (const [language, heading, full, empty] of [['en', 'Changes', 'All changes', 'No user-visible changes.'],
        ['ar', 'التغييرات', 'كل التغييرات', 'لا توجد تغييرات ظاهرة للمستخدم.']]) {
        const bullets = entries => entries.map(change => '- ' + change[language]).join('\n');
        console.log('## ' + heading + '\n\n' + (bullets(highlights ?? changes) || empty) + '\n');
        if (highlights) console.log('<details><summary>' + full + '</summary>\n\n' + bullets(changes) + '\n\n</details>\n');
      }
    }
  }
}
