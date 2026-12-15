# Miqat

Prayer times and Adhan for Android phones, Android TV and LG webOS, in Arabic and English, built
from one set of shared rules, data and design sources.

## Layout
- `shared/core/`: portable Kotlin rules and UI/input contracts, compiled for JVM and ES5.
- `shared/data/`: canonical catalogs, bilingual strings, UI contracts and exact religious text.
- `shared/design/`: tokens, themes, mihrab geometry, patterns, artwork, fonts and notices.
- `shared/media/`: the approved, checksummed Adhan and announcement recordings.
- `companion/android/`: Miqat Phone (Java Views): standalone prayers plus the optional TV tab.
- `companion/core/`, `companion/android-shared/`, `companion/ios/`: phone rules, LAN/QR helpers and
  the iPhone port.
- `platforms/android-tv/`: Android TV launcher (Java Views). `platforms/webos/`: LG ES5 app and
  service, with its own [AGENTS.md](platforms/webos/AGENTS.md).
- `installer/`: Android TV setup and recovery library used by Miqat Phone (sources in
  `installer/src/main/`, Gradle module in `installer/runtime/`).
- `site/`: bilingual website and interactive TV preview (Astro).
- `tools/`, `tests/`: generators, CI and release tooling, and host regressions.
- `docs/`: guides and references, indexed in [docs/README.md](docs/README.md).

## Rules
- Edit canonical sources in `shared/` and regenerate consumers; never hand-edit generated Java, XML,
  CSS, catalogs or `docs/UI-GAPS.md`. Run shared JS generators one at a time: core, preview and LG
  builds write the same outputs.
- Product policy goes in `shared/core` or `companion/core` with explicit inputs and results.
  Shells own rendering, storage, scheduling, media, networking and OS APIs.
- Define reusable control IDs, value domains, labels and save behaviour in
  `shared/data/ui-contract.json`. Declare presentation, order, choices, defaults and design exclusions
  in `shared/data/phone-ui-contract.json` or `shared/data/tv-ui-contract.json`, with platform overrides
  where needed. Each target must account for every definition. Record a gap only when an intended
  control or choice is unimplemented or OS-unsupported. Preserve existing saved keys and values.
  See [UI contract](docs/UI-CONTRACT.md).
- Android stays Java Views. Shipped LG app and service code must run on WebKit 538.2 and
  Node 0.10.25 (ES5).
- Preserve Arabic and English, RTL and LTR, joined Arabic and exact religious text. Mirror
  horizontal remote input once, at the shell boundary.
- Runtime networking is limited to selected radio, manual prayer-time comparison, explicit update
  checks and downloads, phone Qibla maps and the household-LAN companion protocol. On Miqat Phone
  and Android TV, enabling automatic updates in About also permits scheduled release checks and APK
  downloads. No ads, analytics, accounts or feeds.
- Use `tv.miqat.*` identifiers. No legacy aliases.
- Keep keys, signing material, `local.properties`, device state and unreviewed or original audio
  out of Git; private material lives in ignored `state/`. Never replace release keys to fix a
  signing failure ([Releasing](docs/RELEASING.md)). Ship the MIT and third-party notices.
- Product copy is short: labels, useful status and required actions. Website copy follows
  [site/README.md](site/README.md).
- Add user-visible changes in English and Arabic to `unreleased` in `shared/data/changelog.json`;
  `CHANGELOG.md` and the in-app changelog are generated from it.
- Audible, remote, power and physical-TV checks need a human watcher and a target the owner
  selected. See [Testing](docs/TESTING.md).

## Checks
Required before delivery. Java, Kotlin and Android Lint warnings fail the build; `lint.xml` holds
the project's lint settings. Run from the repository root with JDK 17, Node 24, Python 3 and Android
SDK 34 and Build Tools 35.0.0 (on Windows use `gradlew.bat`, `npm.cmd`, `python` and
`$env:ANDROID_HOME` in PowerShell). Install dependencies once with
`npm --prefix shared/core ci --ignore-scripts`, `npm --prefix site ci` and
`npm --prefix platforms/webos ci`. Run the rows for the areas you changed; shared, tooling or
workflow changes need all of them. CI selects the same set (`tools/ci.py`).
```text
# Every change
git diff --check origin/main...
node tools/catalogs.mjs --check
node tools/catalogs.test.mjs
node tools/validate-shared.test.mjs
python3 -S -B -m unittest discover -s tests -p "test_ci.py" -v
python3 -S -B -m unittest discover -s tests -p "test_errors.py" -v
# Workflows, CI and release tooling
go run github.com/rhysd/actionlint/cmd/actionlint@v1.7.12
python3 -S -B -m unittest discover -s tests -p "test_release*.py" -v
python3 -S -B -m unittest discover -s tests -p "test_delivery.py" -v
python3 -S -B -m unittest discover -s tests -p "test_stable_promotion.py" -v
# Shared core
./gradlew -p shared/core check jvmJar --no-daemon
# Android TV and installer
./gradlew -p platforms/android-tv verifyApkSize lintDebug assembleDebugAndroidTest assembleRelease lintRelease --no-daemon
python3 -S -B -m unittest discover -s tests -v
python3 tools/check_apk_media.py platforms/android-tv/build/outputs/apk/debug/app-debug.apk
python3 tools/check_apk_media.py platforms/android-tv/build/outputs/apk/release/app-release-unsigned.apk
# Miqat Phone and companion
node companion/generate.test.mjs
node companion/qr.test.cjs
node companion/android-shared/check.mjs
node companion/ios/check-ui.mjs
./gradlew -p companion/core check jvmJar --no-daemon
./gradlew :companion:assembleDebug :companion:lintDebug :companion:assembleDebugAndroidTest :companion:assembleRelease :companion:lintRelease :installer-runtime:lintDebug --no-daemon
python3 tools/check_apk_media.py --phone "$ANDROID_HOME/build-tools/35.0.0" companion/android/build/outputs/apk/debug/companion-debug.apk
python3 tools/check_apk_media.py --phone "$ANDROID_HOME/build-tools/35.0.0" companion/android/build/outputs/apk/release/companion-release-unsigned.apk
# LG webOS
npm --prefix platforms/webos test
npm --prefix platforms/webos run test:browser -- --smoke
# Website and preview
npm --prefix site run data:check
npm --prefix site run tokens:check
npm --prefix site test
npm --prefix site run build
npm --prefix site run test:browser -- --showcase-only
# Media
sha256sum --check shared/media/SHA256SUMS
node tools/prepare-adhans.mjs --check
```

## Run and verify
- Phone: install `companion/android/build/outputs/apk/debug/companion-debug.apk` on an emulator
  (API 26+). Exercise first use, Home and countdown, the Hijri calendar, prayer alerts and a test
  Adhan, Radio, Qibla, widgets and the TV tab, in English and Arabic.
- Android TV: install `platforms/android-tv/build/outputs/apk/debug/app-debug.apk` on an Android TV
  emulator and set it as Home. Exercise Home, All apps, Settings and the Adhan screen with D-pad
  keys. Native suites are in [Android TV](docs/ANDROID-TV.md) and [Testing](docs/TESTING.md).
- LG: `npm --prefix platforms/webos run test:browser` drives the built app in a mocked browser.
- Website and TV preview: `npm --prefix site run dev`, then check both languages and a narrow
  viewport.
- Proof: screenshots and logs go in ignored `state/` or a scratch folder, never in Git unless they
  are public screenshots in `docs/screenshots/`. Label each as browser, emulator or physical TV.

## Delivery
Global `deliver` skill. The owner approves releases, store uploads, website deployments and any
operation on a physical device separately.

<!-- agent-governance:review-rules:start -->
## Code Review Rules
These rules apply to every reviewer of this repository, people and bots alike. The agent governance kit keeps
this block; project-specific review guidance goes in `REVIEW.md` outside it.

### Severity
- Important (Codex P0/P1, blocks the merge): a concrete failure on this head within the pull request's intent,
  naming the input or state and the wrong result, or a broken repository rule. Any change outside the intent is
  one Important finding: drop it or move it to its own pull request.
- Nit: an optional improvement, or a risk with no concrete path to failure on this head.
- Pre-existing: a problem in code the pull request did not change.
- Deferred: a real problem outside the intent. It becomes a follow-up issue.
Only Important blocks. Report each problem once and name every place it occurs.

### Intent
The title and the Intent, Acceptance and (for a fix) Cause sections of the description are frozen by the first
review. Review against them. Changing them needs an owner's `Owner OK: intent change` comment or its recorded
equivalent (Owner approvals); the other sections may change.

### Dispositions
Before the next round the author answers each Important finding in one comment whose first line is
`Dispositions for head <reviewed head sha>`, then one line each: `F<n>: fixed in <sha>`,
`F<n>: deferred to <#issue | follow-up>: <reason>` or `F<n>: disputed: <reason>`. A native review bot's
Important finding (Claude Code Review Important, Codex P0/P1) is `N<n>` and gets the same lines. Raise a disputed
finding again only with new evidence. One disputed or deferred in two rounds waits for an owner's
`Owner ruling on F<n>: upheld` or `Owner ruling on F<n>: overruled`.

### Owner approvals
An owner approves with a comment whose first line is the directive, or at the kit's local checkpoint, after which
the author's agent posts the directive with `confirmed by <owner> through the kit's local checkpoint` as the
record. The kit checks that approval itself on the owner's machine; the comment is its record, not authority on
its own.

### Tests
A new test needs behaviour the pull request changes or a bug it fixes, one focused regression per bug; replacing
or deleting a test beats adding one. Asking for a stronger test or guard is a Nit or Deferred, unless the test
passes on a broken version of the pull request's own change. Process machinery (checkers, ledgers, baselines,
validators of the repository's own process) is a scope finding unless the intent says an owner asked for it.

### Running things
Reviewers do not run tests or builds: the checks in `AGENTS.md` pass before a review and CI runs them. Judge the
Verified and Not verified sections against `VERIFY.md` when the repository has one.
<!-- agent-governance:review-rules:end -->
