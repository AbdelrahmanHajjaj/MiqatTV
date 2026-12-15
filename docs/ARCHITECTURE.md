# Architecture

The phone, Android TV, LG and browser shells share rules, data and design
sources. Each shell owns native rendering and OS integration.

```mermaid
flowchart TD
  Core[shared/core: JVM and ES5 rules] --> Android[Android TV: Java Views]
  Core --> LG[LG webOS: ES5 UI and service]
  Core --> Preview[Browser preview]
  Core --> Phone[Android phone: Java Views]
  PhoneCore[companion/core: settings and phone event rules] --> Phone
  Installer[installer/runtime: guarded Android TV setup] --> Phone
  Sources[shared/data and shared/design] --> Generators[Validation and generation]
  Generators --> Core
  Generators --> Android
  Sources --> LG
  Sources --> Preview
  Sources --> Phone
```

| Project | Responsibility |
| --- | --- |
| shared/core | Prayer selection/offsets, reminders/comparison, location/quiet/Qibla/digits, UI/input and size rules. |
| shared/data | Catalog IDs, bilingual strings, calculation methods, cities, stations, voices and religious text. |
| shared/design | Tokens, themes, mihrab geometry, SVG patterns, icons, artwork, fonts and notices. |
| shared/media | Approved, checksummed Adhan and announcement recordings packaged by Android and LG. |
| platforms/android-tv | Java Views, Adhan Java/ICU adapters, preferences, Home, accessibility/remote keys, scheduling and media. |
| platforms/webos | ES5 UI, Adhan JS/calendar adapters, preferences, HDMI/audio and Activity Manager service. |
| site | Bilingual product website, screenshots, interactive TV preview and design-resource generators; device APIs are simulated. |
| companion/core | Portable settings drafts, session contracts and phone event/next-prayer rules. |
| companion/android | Phone prayer UI, alerts and media, location, sensors, widgets, and TV setup/control. |
| companion/android-shared | Native Android LAN trust/transport and QR helpers. |
| installer/runtime | Android TV setup and recovery library hosted by Miqat Phone. |

Core accepts explicit inputs and returns decisions. It has no platform, network,
storage, renderer or clock dependency. The JVM artifact is `tv.miqat:core`; JS
emits ES5 UMD and exposes a private `@miqat/core` package. Load
`kotlin-kotlin-stdlib.js` before `Miqat-core.js` in browser hosts.

Shared definitions supply control IDs, labels, value domains and save behaviour.
The phone and TV layout profiles select rows, order and choices for each target.
They record intentional exclusions and point to declarations for missing controls
or choices. Phone storage bindings keep persistent keys, defaults, versions and
aliases. The paired-TV editor uses its versioned remote catalog. Core owns
logical focus and editor policy. Shells translate physical RTL input once and
own rendering, scrolling and persistence. See the [UI contract](UI-CONTRACT.md).

## Platform differences

- Android TV can be the system Home. Its accessibility service hosts prayer
  checks and remote-key handling. Android phone and TV can optionally send Pause
  to the current media-key recipient before a scheduled Adhan. LG does not replace
  Home or wake from standby.
- LG embeds HDMI in the app. Adhan lowers HDMI volume with per-element controls
  and offers mute and input release when needed; popup cleanup restores input
  and volume.
- Home on Android, LG and preview shows tomorrow's Fajr after Isha. Read-only
  prayer comparison keeps civil-day times.
- Native alert eligibility is [0, 120000) ms late. LG accepts [0, 90000] ms with
  persisted claims, deduplication and expiry.
- Prayer calculation is offline and rounds down to whole minutes. Manual online
  comparison is advisory and never replaces the schedule.
- LG's calendar adapter has a finite range and reports unavailable outside it.

Each project builds with the root Gradle wrapper and shared sources; shared JS
generators run sequentially. See [build](BUILD.md), [core API](CORE.md),
[data](DATA.md), [design](DESIGN.md) and [testing](TESTING.md).

## Miqat Phone

Prayer settings are phone-local and independent of any TV. TV companion mode is
optional; see [phone guide](PHONE.md) and [pairing protocol](COMPANION-LAN.md).

Prayer runtime (`companion/android`):

- `PhoneSchedule`: adapts the pinned Adhan source with explicit timezone inputs.
- `PhoneStore`: validates and persists phone settings and claims in
  device-protected storage, excluded from backup and transfer.
- `PhoneAlarms`, `PrayerAlarm`: keep the next exact alarm (or a disclosed inexact
  fallback), reschedule after boot/time changes and durably claim events.
- `PhonePlayback`: foreground service only during Adhan playback, with focus
  loss, Stop, timeout and cleanup. `PhoneVolume` temporarily owns the chosen
  stream volume and restores it unless the user changed it.
- `PhoneAdhanScreen`, `PlaybackWave`: optional foreground Adhan view and Home card
  animation.
- `PhoneAudio`, `PhoneAudioLibrary`: private imported recordings and their named
  index. `PhoneAlertTest`, `PhoneTestUi`: one-shot test alerts that never replace
  the real schedule.
- `PhoneFasting`, `PhoneHijriEvents`, `PhoneCalendar`: corrected Hijri dates,
  fasting reminders, recurring events and calendar navigation.
- `PhoneRadio`, `PhoneRadioUi`: user-started live radio with its own
  MediaSession; paused before Adhan.
- `PhoneLocation`, `PhoneLocationUi`, `PhoneBackgroundPermission`,
  `PhoneBackgroundLocation`, `PhoneLocationJob`: foreground detection, optional
  background consent and one bounded request per periodic job.
- `QiblaUi`: sensors, a bounded location fix and the explicitly loaded Map tab.
  `QiblaMap` draws the offline great-circle viewport.
- `PhoneUi`, `PhoneHome`, `PhoneOnboarding`, `PhoneAppearance`, `PhoneSound`,
  `PhoneDayOverrides`: native settings and journeys.
- `PrayerWidget`, `WidgetUi`, `WidgetOptions`, `WidgetRenderer`: widget update
  lifecycle, per-instance configuration and RemoteViews rendering.

Portable phone policy lives in `companion/core` (`PhonePrayerRules` and event
planning); common location, quiet-hour, digit and Qibla rules live in
`shared/core`.

TV companion mode:

- `TvListUi`, `PairingUi`, `TvSettingsUi`, `TvRemoteUi`, `TvSyncUi`, `TvUpdates`:
  TV workflows. `LanTv` and `companion/android-shared` own LAN transport and trust.
- `TvSetup`, `SetupActivity`: one setup entry; `SetupActivity` hosts
  `installer/runtime` for Android TV. Installation credentials and recovery
  records stay in the app's private storage, separate from LAN credentials.
- `LgSetup`, `LgInstall`, `LgCredentials`: foreground LG SSH install with
  host-key approval and local IPK verification. Opted-in credentials are
  protected by Android Keystore and bound to the TV address and host key.

Neither phone settings nor alarm recovery connect to a TV.
