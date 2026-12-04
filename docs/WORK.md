# Current work

## Android paired TVs

The TV tab loads saved devices independently of connection validation.
Android verifies encrypted pairing writes before acknowledging new grants.

## Pause media for scheduled Adhan

Android phone and Android TV offer a default-off Pause control in prayer alert
settings. Android routes the command to its current compatible media player.
The owner confirmed the scheduled test with YouTube on the TCL Android TV.
The shared catalog records the platform limits for iPhone and LG.

## Adhan picker and circle widget follow-up

The phone voice picker has inline Listen and Remove actions for imported
recordings. Android restores the affected voice defaults when a recording is
removed. See [validation](EVIDENCE.md) for the widget recovery investigation.

## Phone and Android TV feedback

The phone TV tab now docks pairing and setup above TV tiles. Android TV's Mihrab
adhan shows the current scene around its bottom-aligned arch. Android phone's
Countdown circle uses fewer background alarms. See [validation](EVIDENCE.md)
for native checks and remaining device acceptance.

## Guided Android TV cleanup

Both phones have the guided review, deferred cleanup and per-app recovery in
the [approved plan](TV-CLEANUP-PLAN.md). See [validation](EVIDENCE.md) for the
emulator and live TV checks. Physical disable and restore acceptance is open.
Manual choices show a bilingual explanation where reviewed and label unknown effects.

## Android TV cleanup catalog

Cleanup checks for TV input services before disabling apps. Both phones use
exact build profiles for TCL 55S450G/55S450G-CA AR24, TCL BeyondTV6 AR10, and
Hisense 65U75K Google TV 14. Android 8 remains the minimum. Live cleanup,
remote, standby, and prayer-service recovery checks with a physical TV
remain open.

## Shared UI and Adhan volume

All 105 base controls are bound or explicitly unavailable on each platform.
The phone inherits Appearance, display, prayer adjustment, Radio, About and
shared alert controls. See UI-GAPS.md for disabled controls and choices.
Prayer time offsets open from the alerts section, including when alerts are off.
Local Android phone and TV UI simulation passed. Physical TV playback and
hardware acceptance remain open.

## Configurable phone-to-TV sync

Use the shared city catalog and saved selections per paired TV. Both phones
copy compatible settings on demand and show the setup timeline with per-item
results and recording transfer progress. Android TV accepts opt-in custom general
and Fajr recordings. LG custom recording playback remains open.

## Phone and TV feedback — 29 November 2026

Android TV setup now preserves unchanged city, prayer and favourite choices.
Phone cleanup uses readable names and recommendation labels. Settings groups
and the Development-only demo switch are shared behavior across both phone apps.
Live TV upgrade and cleanup acceptance remain open.

## Phone and TV feedback — 28 November 2026

The signed Android TV update preserved the migrated favourites, remote mappings
and common settings. The owner confirmed All apps navigation with the TV
remote. Android cleanup reviews each category and points to the TV's uninstall
confirmation for eligible apps. Finish the PR checks before preparing a release.

Home & appearance starts with a Presets carousel and a Customize foldout for
Theme and Background. Apply theme sits above the Home layout section. The shared
appearance flow is the parity target for LG, both phone apps and the web preview. Afnon has
been removed and Miqat is the default launcher on the tested Android TV.

A third-party tester will validate LG hardware after an update is released.
LG discovery and pairing without a QR scan remain open.

## Android update experience

Show download progress in the Android phone and TV self-updater. Show the
bundled changelog once after an upgrade and keep it in About Miqat.

## iPhone

Follow the [iPhone parity queue](IOS-WORK.md). The unsigned app builds, fixtures,
eight simulator journeys and package verification passed. Signed iPhone tests,
system-managed behavior and live TV acceptance remain open. The next installer
check is LG SSH against a local Developer Mode fixture. Android TV recovery,
cleanup, personalisation and wireless debugging pairing still need native acceptance.

## Stable release

Production v0.7.10 was published on 2026-11-25 from v0.7.10-staging.2.
Both Android emulator simulations and the LG browser mock passed for that
candidate. See [validation evidence](EVIDENCE.md) and [release procedure](RELEASING.md).

Physical phone launcher, TV setup, legacy LG layout and newer LG audio checks
remain open. Keep review exports in the existing ignored `state/builds/`
locations and preserve the existing debug review signer and private release keys.
