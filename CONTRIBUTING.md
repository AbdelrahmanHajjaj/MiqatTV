# Contributing

Issues and pull requests are welcome in Arabic or English.

## Report a problem

Include the platform, device model, OS, app version and steps to reproduce. Keep
credentials, addresses and other private device details out of public issues.
Report vulnerabilities privately as described in [SECURITY.md](SECURITY.md).

## Change the code

1. Branch from `main` and keep the change to one coherent purpose.
2. Follow the project rules in [AGENTS.md](AGENTS.md) and the module boundaries
   in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).
3. Run the checks for every affected area from [docs/TESTING.md](docs/TESTING.md).
4. Add visible changes in English and Arabic to `unreleased` in
   `shared/data/changelog.json`, run `node tools/catalogs.mjs` to regenerate
   [CHANGELOG.md](CHANGELOG.md), and update the relevant guide for changed setup
   or support.
5. Open a PR to `main` using the template, listing what you verified and what you
   could not.

Edit canonical sources and regenerate outputs; do not hand-edit generated files.
Review the staged diff for keys, credentials, private device data, build outputs
and unapproved audio before committing.

## Prayer data and religious text

Preserve exact religious text and complete Adhan wording. Cite surah and ayah and
a verified source when changing Quranic text. A calculation or city change needs
a six-time comparison for one date against an official authority or local mosque
timetable, stating method, timezone, Asr school and offsets.
