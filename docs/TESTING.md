# Testing

Run the checks for the changed behavior and every affected consumer. Report the
commands, results and anything not verified in the PR description.

## 0.9 visual review

Use Arabic and English at each 10% step from 80% through 150%. Inspect captures
as well as the geometry assertions. A visible parent can still clip its children.

- On a phone emulator run `phone-journey`, `phone-ui`, `phone-size`, `phone-tv-tab`,
  `phone-controls`, `phone-dialog`, `widget-small` and `appearance-review`. Check
  both icons, the second prayer time, Hijri date and central countdown on the
  wide widget, then switch to the single-prayer style and resize.
- On Android TV run `size -e refresh both`, `size-windows`, `call`, `opacity` and
  `ui`. Compare Today at 100% and 150%. Each prayer name and time must fit
  between the dial and Qibla, including when a long name has focus. Verify the
  last Home tile's focus outline and the Adhan heading at the largest size.
- After building LG, run `npm --prefix platforms/webos run test:browser -- --visual-matrix --capture`.
  This rotates themes, backgrounds, layout, digits, clock, labels and prayer modes
  in both languages and adds dedicated Signature breakpoint cases. Check the
  captures in `state/webos-port`. Run the full browser suite separately for
  two-row navigation, custom colours, alerts and the top and bottom prayer bars.
- Check both website languages with `npm --prefix site run test:browser -- --showcase-only`.
  Phone and TV navigation should work independently, with four widget examples.

This samples combinations across settings. Keep physical TV, audio, input,
power and live-network results separate from emulator and browser evidence.

## Rules

- Add a focused regression for a bug or new product rule; for a bug, show the
  failure before the fix when practical. Test observable behavior and edge cases,
  not implementation details. Prose-only edits need no runtime test.
- Put portable rule tests in `shared/core/src/commonTest/` so JVM and JS run the
  same cases. Keep OS, storage, network and media tests in the owning shell.
- A shared change needs the union of its consumers' checks. A passing core test
  does not prove UI parity on Android, LG or the preview.
- Keep existing checks enabled. Do not relax assertions, edit frozen fixtures or
  declare a capability gap to make a test pass.
- Label every result by source: unit test, browser mock, emulator, live TV
  diagnostic or human observation.

## Setup

Run from the repository root with JDK 17 and Node 24. Android needs SDK 34, SDK 36 and
Build Tools 35.0.0. Set `ANDROID_HOME` to the SDK path for checks that use Build
Tools. On Windows use `gradlew.bat`, `npm.cmd` and `python` in place of `./gradlew`,
`npm` and `python3`, and use `$env:ANDROID_HOME` in PowerShell.

Install lockfiles as needed: `npm --prefix shared/core ci --ignore-scripts`,
`npm --prefix site ci`, `npm --prefix platforms/webos ci`.

Run core, preview and LG builds **sequentially**: their generators write the same
shared JS outputs. Run `--check` commands before a generator can rewrite stale
files, then inspect `git diff`.

## Required automated checks

| Changed area | Commands |
| --- | --- |
| Every change | `python3 -S -B -m unittest discover -s tests -p "test_errors.py" -v`: every `catch` block and inline promise `.catch` handler in shipped Java and LG code must rethrow or log; comments and strings do not count. Exceptions that are expected answers are exempt: `NumberFormatException`, `NameNotFoundException`, ZXing's `ReaderException` (no QR code in a frame) and a closed, timed-out or unreachable port (`ConnectException`, `SocketTimeoutException`, `NoRouteToHostException`). |
| Documentation and templates | `git diff --check`; check links, paths and documented commands against the files they describe. |
| Portable core (`shared/core`) | `./gradlew -p shared/core check jvmJar --no-daemon` (JVM, JS, Java interop and ES5), then the affected shells and preview. |
| Canonical data, strings, UI catalog, generators | `node tools/catalogs.mjs --check`, `node tools/catalogs.test.mjs`, `node tools/validate-shared.test.mjs`, then the affected consumers. |
| Design tokens and shared layout | `npm --prefix site run tokens:check`, the Preview checks, and the affected Android/LG checks. |
| Media | `sha256sum --check shared/media/SHA256SUMS`, `node tools/prepare-adhans.mjs --check`; when preparation code changes, `node tools/prepare-adhans.test.mjs` (needs FFmpeg). |
| Android TV | `./gradlew -p platforms/android-tv verifyApkSize lintDebug assembleDebugAndroidTest assembleRelease lintRelease --no-daemon`, `python3 tools/check_apk_media.py platforms/android-tv/build/outputs/apk/debug/app-debug.apk`, then `python3 -S -B -m unittest discover -s tests -v` (needs the core jar and generated Adhan sources from the build). |
| Miqat Phone (`companion/`) | `node companion/generate.test.mjs`, `node companion/qr.test.cjs`, `node companion/android-shared/check.mjs`, `./gradlew -p companion/core check jvmJar --no-daemon`, `./gradlew :companion:assembleDebug :companion:lintDebug :companion:assembleDebugAndroidTest :companion:assembleRelease :companion:lintRelease :installer-runtime:lintDebug --no-daemon`, `python3 tools/check_apk_media.py --phone "$ANDROID_HOME/build-tools/35.0.0" companion/android/build/outputs/apk/debug/companion-debug.apk`. |
| Installer (`installer/`) | The Android TV and Miqat Phone rows. |
| LG webOS | `npm --prefix platforms/webos test`, then `npm --prefix platforms/webos run test:browser`. |
| Website and preview (`site/`) | `npm --prefix site run data:check`, `npm --prefix site run tokens:check`, `npm --prefix site test`, `npm --prefix site run build`, `npm --prefix site run test:browser`; check changed flows in Arabic and English. |
| Workflows, CI and release tooling | `python3 -S -B -m unittest discover -s tests -p "test_ci.py" -v`, the same for `test_release*.py`, `test_delivery.py` and `test_stable_promotion.py`; actionlint runs in **Select checks**. |
| Android release signing | `python3 -S -B -m unittest discover -s tests -p test_release_signing.py -v`; verify signed outputs with `tools/check_android_release.py` (see [Releasing](RELEASING.md)). |

The [Validate](CI.md) workflow runs these per affected area on every PR. The TV
APK must stay under 25,000,000 bytes (`verifyApkSize`).

Review iPhone PRs using the required checks and the evidence for the change.
Simulator journeys run on demand through the [iOS development workflow](../.github/workflows/ios-development.yml).
When a run is deferred, list the unverified interactions under **Not verified**.
Reviewers can approve with that disclosure once the required checks pass and
any material findings are resolved.

## UI and input

Use the [UI contract](UI-CONTRACT.md) and the generated [gap report](UI-GAPS.md).
Tests inspect real bound views or DOM controls, including choice values, not a
support manifest.

For changed controls, check Arabic/RTL and English/LTR, immediate persistence,
Back and re-entry, and return focus. Picker cancellation keeps the last saved
choice. Numeric controls use core editor kinds, steps and bounds. Layout changes
check 80–150% sizes, focused-row visibility, joined Arabic and clipping.

## Native instrumentation

Native suites are targeted checks, not routine CI. Run them on an explicitly
selected emulator you own; most change settings or permissions and restore them
afterwards. Build and install the debug app and its test APK first:

```sh
./gradlew :companion:assembleDebug :companion:assembleDebugAndroidTest --no-daemon
adb -s SERIAL install -r companion/android/build/outputs/apk/debug/companion-debug.apk
adb -s SERIAL install -r -t companion/android/build/outputs/apk/androidTest/debug/companion-debug-androidTest.apk
adb -s SERIAL shell am instrument -w -e suite SUITE tv.miqat.companion.test/tv.miqat.companion.CompanionCheck
```

`-e capture true` saves native screenshots where a suite supports it. A pass
prints `INSTRUMENTATION_CODE: -1` and a `PASS:` line. The moving Home sky can keep a
slow emulator from going idle; turn system animations off there first with
`settings put global animator_duration_scale 0`.

### Miqat Phone and TV companion mode

| `-e suite` (extra args) | Checks | Prerequisites |
| --- | --- | --- |
| *(none)* | Phone storage boundary and bilingual TV list, setup entry and companion UI. | — |
| `phone-ui` | Bilingual prayer UI, location confirmation, immediate saves, per-prayer persistence, themes, calendar and verse. | Grant notification permission on API 33+ before testing automatic updates. |
| `phone-ui -e map-network true` | Adds Qibla Map tab and live tiles. | Fine location, mock-location app-op, internet. |
| `phone-size` (`-e orientation portrait\|landscape`) | Every 80–150% size in both languages, navigation geometry, digits. | Run per orientation and with enlarged OS text. |
| `phone-journey` | First use, appearance, hosted widget bind/update and TV setup flow. | API 29+. |
| `home-review -e capture true` | Bilingual ordinary and event-day Home, Settings tab, and upward swipes from the timer and Fajr on a short viewport. | Use a regular and a compact portrait emulator. |
| `appearance-review -e capture true` | Bilingual demo TV preview, remote, prayer controls and offline compass screenshots. | Fine location and mock-location app-op on an emulator. |
| `phone-tv-tab` | TV tab actions, tiles, demo TV, pairing/setup entry, saved-TV retention. | — |
| `phone-controls` | Immediate numeric edits across controls and pages. | — |
| `phone-dialog` | Sheet entrance position and width. | — |
| `phone-calendar-return` | Leaving the calendar by toolbar Back, system Back or the Prayer tab returns to live Home. | — |
| `phone-custom` | Settings migration, per-prayer audio, weekday/quiet policy, private imports. | — |
| `phone-library` | Named Adhan library search, selection and preservation of existing imports. | — |
| `phone-fasting` | Hijri observance ranges and fasting reminders. | — |
| `phone-denied` | Delivery respects notification denial and the approximate-alarm fallback. | Notification or exact-alarm access denied. |
| `phone-runtime` | Real alarm delivery, playback, Stop, focus loss, duplicate/early/expired rejection, cleanup. | Notification and exact-alarm access granted; muted. |
| `phone-tests` | 30-second test alerts survive delayed boot callbacks and preserve the next Fajr alarm. | Notification and exact-alarm access granted; muted; no earlier alarm clock from another app. |
| `phone-focus` | Scheduled Adhan under competing media focus; dismissal stops it. | Notification access granted; muted. |
| `phone-audio-route` | Media versus alarm stream routing and volume restoration. | — |
| `phone-presentation` (`-e case home\|dismiss\|screen\|actions\|actions-ar`, default all but actions) | Adhan card, notification dismissal and actions, foreground screen. | Notification access granted; muted. |
| `phone-radio` (`-e case fixture\|alarm-route\|offline\|dismiss\|artwork`) | Loopback radio playback, media controls, retries, Adhan interruption. | Notification access for scheduling cases; muted. |
| `phone-radio -e case cairo\|qatar` | Live broadcaster playback. | Internet. |
| `phone-location-denied` | Denied foreground location leaves detection off. | Location denied. |
| `phone-location-approx` | Approximate detection through a network test provider. | Coarse only, location on, mock-location app-op. |
| `phone-location` | Precise detection and travel refresh through a GPS test provider. | Fine location, mock-location app-op. |
| `phone-setup-location` | Guided location request, background opt-in and confirmation gating. | Run denied, then granted with mock-location app-op. |
| `phone-background-denied` | Background disclosure cancel and manual fallback. | — |
| `phone-background-prepare`, then `phone-background-verify` | Closed-process periodic location update. | See below. |
| `widget-small` | Every widget at minimum and larger bounds, both languages and text scales, circle ring refresh. | Exact alarms available; up to 11 minutes. |
| `widget-fit` | Every widget type at 18 sizes from 40×40 to 820×420 dp, both languages, two text scales and both brightnesses; `-e capture true` saves sheets. | — |
| `phone-look` | Light, dark and Follow phone: saving, text contrast on every page and theme. | — |
| `public-release` | Release selection, checksums, atomic downloads and APK export, including cancellation under pipe backpressure. | — |
| `manual-update-export` | Offline paired TV, Android document pickers, recreation, Cancel and explicit retry. | Disposable emulator with an empty TV vault and the same Android TV APK at `/sdcard/Download/miqat-offline-source.apk` and in the phone app's cache as `manual-update-fixture.apk`. |
| `update-background` | Scheduling the next six-hour deadline, migrating existing midnight jobs, opt-in and opt-out, a manually accepted offer surviving Back and activity destruction, update progress and a single failure report on return. | Owned offline phone emulator with notifications enabled. |
| `update-opt-out` | Saving an opt-out prevents lookup or commit even with a stale job. A future automatic transfer waits for its saved deadline across time-zone changes. An OS interruption keeps the transfer eligible for retry. | Owned phone emulator with notifications enabled, no pending installer sessions and a newer same-signed `update-fixture.apk` in the app cache. |
| `update-install` | APK identity and commit after the activity finishes. Below API 31 the notification opens Android's confirmation. | Newer same-signed APK at the app cache's `update-fixture.apk`, notifications enabled. |
| `update-approval` | Android approval while About is open, after returning to Credits, and after a translucent activity pauses Miqat without stopping it. A later visit can recover a dismissed approval. Back dismisses the deferred offer, and cancelling the installer returns to About. | Owned English emulator with installs from Miqat allowed and a newer same-signed `update-fixture.apk` in the app cache. Run with notifications disabled for foreground approval and enabled for the automatic approval notification and version. |
| `update-recovery-prepare` or `update-recovery-approved-prepare`, then `update-recovery` | For each preparation, run the recovery check after process death, reboot the emulator and run it again. A live callback survives process death. After reboot, reopening Miqat offers the original update for retry, including when Android never delivered the first callback. | Owned offline emulator with installs from Miqat allowed, an empty installer queue and a newer same-signed `update-fixture.apk` in the app cache. |
| `update-recovery-unsealed-prepare`, then `update-recovery` | Restart the app process between the checks. Opening Miqat offers the original update if the installer was interrupted before commit. | Same setup as `update-recovery-prepare`. |
| `update-recovery-approved-prepare`, then `update-recovery-unavailable` | On the same boot, return to a saved approval that Android cannot open. Miqat offers the original release for retry after it abandons the unusable session. | Same setup as `update-recovery-approved-prepare`. |
| `update-recovery-prepare`, then `update-recovery-lost` or `update-recovery-waiting` | Prepare separately for each check on the same boot. Verify the original release becomes available for retry when Android loses its first response, both on return and while About stays open. | Same setup as `update-recovery-prepare`. |
| `update-recovery-history-prepare`, then `update-recovery-history` | In a fresh process, open Miqat while another release awaits Android approval. The earlier unseen failure still identifies its exact release. The `update-opt-out` suite covers a second release still staging. | Same fixture and installer setup as `update-recovery-approved-prepare`. |
| `update-recovery-overlap` | Start another real install while an earlier result is pending. A late failure, cancellation, success or missing result settles only its own release. | Same fixture and installer setup as `update-recovery-approved-prepare`. |
| `update-recovery-returned` | Keep the Android approval open, return to Miqat and verify that an unresponsive installer becomes retryable in About. | Same fixture and installer setup as `update-recovery-approved-prepare`. |
| `update-recovery-expired` | Repeat the saved-approval preparation and reboot, then run this check to remove the session before reopening Miqat. The original newer release is available for retry. | Same setup as `update-recovery-approved-prepare`. |
| `update-recovery-aborted` | After `update-recovery-approved-prepare`, abort the pending install before presenting approval. Opening Miqat offers the original release again. | Same setup as `update-recovery-approved-prepare`. |
| `update-recovery-approved-prepare`, then `update-recovery-notification` | Between checks, tap the posted notification in the system shade and cancel Android’s approval. Verify the request ends. | Same fixture, notifications enabled and no pending sessions before preparation. |
| `update-recovery-terminal` | Check that a matching external install keeps its changelog and return to Miqat while a final installer status is delayed or lost. | Same fixture on an owned offline phone emulator with Miqat installed through ADB. |
| `update-installed` | On eligible API 31+ devices, after `update-install`, the notification confirms the installed fixture version without opening the changelog. | Build the newer fixture from this checkout with notifications enabled. Wait for the update to finish and watch that no Android confirmation opens. |
| `update-foreground` | Manual progress, offline failure and retry in the open popup. Back leaves the job queued and reopening Check for updates follows it. | Owned offline emulator with notifications disabled. |
| `lan` | Pinned TLS, approval/revocation, credential recovery, QR decoding, no replay. | — |
| `camera` | Scanner opens and releases the virtual camera. | — |
| `guided-tv-cleanup` | Android TV cleanup and app recovery from the phone. | Disposable API 26 TV AVD with input and optional fixtures, plus an enabled catalog app without reviewed guidance such as a no-code `com.tcl.messagebox` fixture. |
| `lg-install` | LG SSH install against a local fixture. | Run through `node companion/check-lg-install.cjs emulator-SERIAL AVD WEBOS_CLI_DIR Miqat.ipk [adb]`. |
| `live` | Phone paired with the real TV app on a second emulator. | Run through `pwsh companion/check-live.ps1`. |
| `live-lg` | Phone paired with the native LG service fixture. | Run through `node companion/check-lg.cjs`. |

For the phone rollback check, grant exact alarms and notifications on an owned emulator.
Use the same signing key for the base and candidate APKs. Run `CompanionCheck` with
`-e suite update-rollback` and `-e phase` set to `legacy`, `prepare`, `rollback` and
`reupgrade` in order. Install the base, candidate, base and candidate app respectively,
preserving app data with `adb install -r -d`. After each replacement, run
`adb shell am wait-for-broadcast-idle` before instrumentation so the package-replaced
receiver can finish. The legacy phase seeds the next prayer alarm. Each later phase
checks the saved About preference and the alarm registered with Android before
opening Miqat or rebuilding alarms.

Background location sequence: grant fine, coarse and background location, run
`phone-background-prepare`, then `adb shell am kill tv.miqat.companion`, confirm
no PID, `adb emu geo fix -0.1278 51.5074`, `adb shell cmd jobscheduler run -f
tv.miqat.companion 41703`, wait about 20 seconds and run
`phone-background-verify`. [tools/device-simulation.sh](../tools/device-simulation.sh)
shows the full order and permission changes.

Widget picker fallback PNGs are native renders: after changing widget picker
layouts, run `phone-journey -e capture true` (and `widget-small -e capture true`
for the one-cell preview, `widget-fit -e capture true` for the wide one) and copy the captures into `res/drawable-nodpi/` and
`res/drawable-ar-nodpi/`.

QR decoding is also checked with `node companion/check-qr.cjs <zxing-core.jar>`.

### Android TV

Runner: `tv.miqat.home.test/tv.miqat.home.AppearanceCycleDeviceCheck` with
`-e check prayer|ui|size|size-windows|dock-timeout|online|online-network|opacity|call|companion|companion-host`;
`-e check update-visit` verifies approval and failure recovery after a translucent activity pauses TV Home or About, including navigation after dismissing an offer. Use an English emulator with notifications disabled and installs from Miqat allowed. With no argument the runner checks the appearance cycle. `size` accepts `-e refresh both|focused`.
`size-windows` needs an isolated API 29+ emulator and changes system settings.
See [Android TV](ANDROID-TV.md#native-runtime-check).

### Device simulation

[Device simulation](CI.md#release-evidence) runs a fixed set of these suites on
API 34 emulators against a Staging candidate: the TV `prayer`, `ui`, `size` and
`online` checks, and the phone suites listed in
[tools/device-simulation.sh](../tools/device-simulation.sh).
On API 33+, grant notification permission before the TV `ui` and phone `phone-ui`
checks so the system prompt does not intercept About navigation. The phone
`phone-denied` check runs with permission revoked.

## Device acceptance

- Physical remote, speaker, HDMI and power behavior need a human watcher on the
  target TV. Run audible and power tests one at a time under the
  [LG rules](../platforms/webos/AGENTS.md) or [Android rules](ANDROID-INTEGRATION.md).
  Read-only diagnostics need no watcher.
- Do not schedule reboots or change firmware as routine QA.
- Label screenshots as browser, emulator or physical TV. LG screenshot APIs do
  not capture the video plane, and live DOM/service state does not show what a
  person saw or heard. One TV model does not certify a brand.
- Moving to the Miqat identity is a fresh install: record the existing TV state,
  restore a working Home and turn off old alerts and startup first. Later
  updates must preserve data.
- Physical LG installation, TV pairing approval, camera and picture/sound remain
  owner acceptance steps; emulator fixtures do not cover them.

## Apple core targets

On Apple-silicon macOS, `./gradlew -p shared/core -PmiqatApple=true macosArm64Test
compileKotlinIosArm64 compileKotlinIosSimulatorArm64 --no-daemon` runs the common
rule tests natively and compiles the iOS library variants. iPhone app checks are
in [companion/ios](../companion/ios/README.md).
