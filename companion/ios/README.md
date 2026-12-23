# Miqat for iPhone

Development app for iOS 17 and later. The shared prayer and companion Kotlin code
builds into the static `MiqatKit` framework; SwiftUI renders the interface. Core
Location, UserNotifications and the civil/Hijri calendars are iOS adapters.
Offline astronomy runs the same pinned Adhan library as LG in JavaScriptCore.
Feature behavior follows the [Android phone guide](../../docs/PHONE.md) except
where noted below.

## Build

Requires a Mac with Xcode 16.3 and the iOS 18.4 simulator runtime, plus CMake,
JDK 17 and Node 24. Xcode needs that runtime to compile the asset catalog, even
for unsigned builds (`xcodebuild -downloadPlatform iOS -buildVersion 18.4`).
From the repository root:

```sh
npm --prefix companion/ios ci --ignore-scripts
node companion/ios/astronomy.test.mjs
sh companion/ios/prepare-ssh.sh iphonesimulator
sh companion/ios/prepare-adb-crypto.sh iphonesimulator
xcodebuild -project companion/ios/Miqat.xcodeproj -scheme Miqat \
  -configuration Debug -sdk iphonesimulator -destination 'generic/platform=iOS Simulator' \
  -derivedDataPath state/ios-build CODE_SIGNING_ALLOWED=NO build
```

To run from Xcode, open `companion/ios/Miqat.xcodeproj`; Xcode needs Node and
JDK 17 on its PATH. For a physical iPhone, run both prepare scripts with
`iphoneos`. The app and widget share an offline timetable through the
`group.tv.miqat.ios` App Group, so signed widget checks need a development team
with that group enabled. Keep signing identities local.

## CI builds

The [iOS development workflow](../../.github/workflows/ios-development.yml) builds
the Simulator and iPhone targets unsigned and uploads `Miqat-iOS-Simulator.zip`.
To run it on an Apple silicon Mac, boot an iOS 17+ simulator and, from the folder
containing `Miqat.app`:

```sh
xcrun simctl install booted Miqat.app
xcrun simctl launch booted tv.miqat.ios
```

Dispatch inputs: `simulator_launch=true` installs and launches on a fresh iPhone
16 simulator; `simulator_first_use=true` runs the `FirstUseTests` UI journeys,
each on fresh simulator data; `simulator_first_use_case` selects one journey.

### Development IPA

Run **Build** on `main` with **Development** and **iPhone dev IPA** selected.
It needs Ad Hoc profiles for `tv.miqat.ios` and `tv.miqat.ios.widget` with the
registered iPhones, an Apple Distribution certificate and the
`group.tv.miqat.ios` capability
([Apple's registered-device setup](https://developer.apple.com/documentation/xcode/distributing-your-app-to-registered-devices/)).
Restrict the `ios-development` environment to `main` and add these secrets:

| Secret | Value |
| --- | --- |
| `IOS_CERTIFICATE_BASE64` | Base64-encoded Apple Distribution `.p12` |
| `IOS_CERTIFICATE_PASSWORD` | Password for the `.p12` |
| `IOS_APP_PROFILE_BASE64` | Base64-encoded app Ad Hoc profile |
| `IOS_WIDGET_PROFILE_BASE64` | Base64-encoded widget Ad Hoc profile |
| `IOS_IPA_PASSPHRASE` | Random passphrase of at least 32 characters |

The `miqat-ios-dev-ipa` artifact holds `Miqat.ipa.gpg`, encrypted because the
signed IPA lists registered devices and the repository is public. Decrypt with
`gpg --output Miqat.ipa --decrypt Miqat.ipa.gpg` and install on a provisioned
iPhone with Developer Mode on. The artifact expires after seven days.

App Store submission needs Xcode 26 or later
([Apple SDK requirements](https://developer.apple.com/news/upcoming-requirements/))
and a review of the linked dependencies and the archive privacy report. The
privacy manifest declares app-local UserDefaults use.

## TV setup from iPhone

With Miqat open on a sideloaded Android TV, choose **Check for updates**, pick
**Production** or **Staging**, then **Update TV now** on your iPhone. The TV
downloads and installs the update and your iPhone shows its progress.

If the TV cannot update itself, choose **Install from this phone** and connect
to its debugging. For USB, choose **Save APK for USB** or select a local TV APK
from Files. Use Share to save the APK, then open it on the TV.

All under **TV → Set up my TV**:

- **Download latest TV build**: Android/Google TV or LG, Production or Staging.
  Miqat checks the SHA-256 and size, then offers to share or save the package.
- **Choose a local package**: accepts an APK or IPK from Files after checking its
  package identifier and version.
- **Install Miqat on LG webOS**: enable Developer Mode and Key Server, enter the
  address and passphrase, and confirm the SSH fingerprint. Miqat compares
  versions, installs, verifies and offers to launch and pair. The passphrase can
  be remembered or forgotten here. [LG setup](../../docs/WEBOS.md)
- **Find Android TV**: lists the TV's advertised Bonjour debugging and pairing
  services (allow local network access). Or use **Install Miqat on Android TV**
  with the TV's private IPv4 address: classic debugging needs the port and TV
  approval; **Wireless debugging** needs the pairing code and port, then the
  separate debugging port. Miqat installs a build or local APK and checks the
  installed version. [Android setup](../../docs/ANDROID-SETUP.md)

After connecting to an Android TV:

- **Set up Home and remote buttons** saves the prior configuration first;
  **Restore saved TV setup** undoes it on the same TV.
- **Save recovery backup** exports `recovery.json`. Put it in a private folder and
  restore with `python -S -B tools/device.py --backup-dir <folder> restore`.
- **Optional TV setup** grants radio level, sleep timer, startup on supported
  models or Wi-Fi name display, and checks each.
- **Review apps** (once Miqat is Home) uses the bundled cleanup catalog. Return
  later through **TV → your Android TV → Manage TV apps**. **Turn back on** and
  **Undo last cleanup** restore what this phone changed.
- **Personalise Android TV** sets the city, language, Adhan, spoken reminders and
  Home favourites before pairing, then reads them back.

CVTE TVs need the desktop installer.

## Support limits

These differ from Android or are not yet verified on iPhone:

- Not verified on a signed physical iPhone or live TV: signed App Group widget
  transfer, background-location travel refresh, notification delivery and
  permission recovery, live TLS pairing and Keychain, LG SSH and Android TV setup
  over a real connection, Qibla heading and map interaction, VoiceOver, and system
  playback controls.
- Notification sounds must be under 30 seconds. Audible alerts use the short tone
  or an approved recording when spoken reminders or prayer-time announcements
  are enabled. Opening a recent Adhan notification can start full playback.
  iOS owns lock-screen delivery, volume, mute and haptics. There is no alarm stream,
  per-channel vibration, volume-key Stop or lock-screen full-screen start. A
  background notification cannot interrupt radio to start the full Adhan.
- iOS keeps at most the earliest 60 notifications over eight days. Miqat refreshes
  them on app entry, location or time changes and background refresh, which iOS
  schedules; the queue can run out after long periods away.
- Significant-change location replaces Android's periodic location job.
- WidgetKit controls widget refresh and sizes. Android corner shapes and the pin
  flow are not available. The countdown rings update every half hour and at prayer
  times. Widgets follow the app between light and dark. Light ones have a solid
  page, and a widget with a scene stays dark.
- The Home sky breathes and its stars glow, without the drifting haze of Android.
- Text size maps to the nearest Dynamic Type category and never goes below the
  system accessibility size.
- Qibla uses Apple Maps.
- Android TV discovery uses Bonjour and manual entry, not a subnet scan.
- There is no in-app update or pause-other-media option.
