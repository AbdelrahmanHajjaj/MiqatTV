# Validation and deployment

| Workflow | Trigger | Outcome |
| --- | --- | --- |
| [Validate](../.github/workflows/validate.yml) | Pull request to `main`; called by Build | Affected checks and the **Required checks** status. |
| [Build](../.github/workflows/build.yml) | Manual: **development** or **staging** | Development builds, unsigned branch Staging artifacts, signed branch Staging artifacts from a `main` dispatch, or a signed GitHub prerelease from `main`. |
| [Device simulation](../.github/workflows/device-simulation.yml) | Manual on `main`; called by Promote | Android emulator and LG browser-mock results for one Staging candidate. |
| [Promote to Production](../.github/workflows/promote.yml) | Manual on `main` | Device simulation, byte-identical package promotion and release website deployment. |
| [Publish website](../.github/workflows/publish-website.yml) | Manual on `main` | Rebuilds Pages with the existing stable downloads and update feed. |
| [iOS development build](../.github/workflows/ios-development.yml) | Manual, or push to `feature/ios-app-port` | Unsigned iPhone builds, portable checks and optional simulator journeys. |

**Development** has checkboxes for Android phone, Android TV, LG webOS and an
optional [iPhone dev IPA](../companion/ios/README.md#development-ipa)
(on `main` only). **Staging** always builds the phone, Android TV and LG set.
Dispatch from a branch to collect unsigned APKs and the LG package. To get signed
artifacts for a branch, dispatch on `main` and set **staging_branch**. Build pins the
exact branch head and passes that commit to Validate. Leave the input blank on
`main` to publish a Staging prerelease. Nothing builds or deploys automatically on
merge.

## PR gate

**Select checks** runs on every PR: actionlint, CI/release/delivery regressions
(`tests/test_ci.py`, `test_errors.py`, `test_release*.py`, `test_delivery.py`,
`test_stable_promotion.py`), `git diff --check` over the merge-base diff, and
`tools/ci.py select`. When any platform job is selected it also checks canonical
catalogs, shared validation and media hashes before builds can regenerate them.

`tools/ci.py` selects jobs from the changed paths:

- `docs/` (except below), `README.md`, `AGENTS.md`, `CONTRIBUTING.md` and the
  PR template: gate only.
- `docs/screenshots/*.png` and `site/`: Preview.
- `LICENSE`, `docs/CLEANYOURTV-LICENSE.txt`, `docs/THIRD-PARTY.md`,
  `docs/UI-GAPS.md`, the generated `CHANGELOG.md` and shell `ui-gaps.json`/`ui-choice-gaps.json`: all jobs.
- `platforms/android-tv/`: Android build. `platforms/webos/`: LG.
- `installer/`: Android build and Miqat Phone.
- `companion/android/`, `companion/core/`: Miqat Phone. Other `companion/`
  paths also select Android, LG and Preview.
- Anything else, including shared sources, tools and workflows: all jobs.

**Required checks** passes only when every selected job succeeded and every
unselected job was skipped.

| Job | Coverage |
| --- | --- |
| Select checks | Selection, gate and release regressions; canonical data and media hashes. |
| Core | Portable JVM/Java/JS and ES5. |
| Android build | APK size, packaged audio, debug and release build/lint, instrumentation compilation, host regressions. |
| LG build and tests | ES5 app/service tests, full-audio IPK; PRs add a browser smoke check. |
| Preview | Data/token freshness, tests, static build, browser showcase check. |
| Miqat Phone | Contract/QR/LAN checks, `companion/core`, debug and release build/lint, instrumentation compilation, packaged audio. |

Exact commands per area are in [Testing](TESTING.md#required-automated-checks).

## Release evidence

Device simulation and Promote show the Staging tag in the run title (**Latest
Staging** when blank); the **Summary** links the release, source commit and Build
run.

Device simulation boots API 34 emulators, installs and launches the signed
Staging APK, then runs native instrumentation from debug APKs built from the
same commit ([tools/device-simulation.sh](../tools/device-simulation.sh)). LG
runs the full browser suite against the app and service unpacked from the
verified IPK. These are emulated or mocked results; physical acceptance follows
[Testing](TESTING.md#device-acceptance). Validate and Build never boot emulators.

| Production check | Effect |
| --- | --- |
| Candidate provenance, asset digests, signing and versions, website verification | Required |
| Signed launch, native phone and TV instrumentation, LG browser suite | Required |
| Simulation diagnostics upload | Advisory |

Android runner or ADB failures get up to three attempts, each on a fresh AVD and
port. A completed instrumentation failure blocks immediately. A recovered run
reports a warning, and the summary lists every attempt.

Actions are pinned to commits and checkout does not persist credentials. The
branch packages are built in Validate without signing secrets. The signing job
runs scripts from the `main` workflow commit and receives only build artifacts
from Validate. Publication requires a `main` dispatch with **staging_branch**
blank. Release-writing and Pages permissions are limited to the publishing jobs.

## Website

The [Miqat website](https://abdelrahmanhajjaj.github.io/MiqatTV/) publishes the
Arabic and English screenshot galleries and device downloads. Promote builds
it from the candidate's source and screenshots, derives the download URLs and
`/updates.json` from the Production tag and verified APK versions, and deploys
after publishing. A Pages retry reuses the artifact and checks that the release
is still the latest.

For site-only changes, run [Publish website](https://github.com/AbdelrahmanHajjaj/MiqatTV/actions/workflows/publish-website.yml)
on `main`. It requires the live update feed to match the latest stable release
and its downloads, builds and tests both languages, then deploys. **Build and
test only** is a dry run. If the feed and release differ, finish the Production
Pages deployment first.
