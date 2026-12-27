# Android TV

Miqat for Android TV is a Java Views launcher with package `tv.miqat.home`. It
can be the TV's Home. Rules come from `shared/core`; astronomy, Android ICU
dates, storage, scheduling, playback and UI stay in this shell.
[Setup and recovery](ANDROID-SETUP.md) · [Integration notes](ANDROID-INTEGRATION.md) ·
[Phone companion mode](../companion/README.md) · [Screenshots](screenshots/README.md)

## Home

- Home shows installed favourites. The automatic dock keeps up to nine favourites
  in place and marks them with stars. Use **All apps** for other apps.
  **Home & appearance → App layout → Classic** shows up to four larger tiles.
- **Counterclockwise countdown ring** reverses the direction of the countdown.
  The highlighted arc always shows the time left.
- **All apps → hold OK** adds, reorders or removes a favourite. **Replace a
  favourite** returns to Home to pick the tile. **Uninstall** opens Android's
  confirmation for removable apps.
- **Display & language → Hide system apps in All apps** (off by default) hides
  system utilities and keeps media apps, games and Play Store.
- The quick controls beside Settings are Today & Qibla, Inputs, Radio and
  Wi-Fi. **Inputs** lists Home, the TV's registered HDMI and tuner inputs and
  an **Advanced inputs** entry for the firmware's source chooser. **Wi-Fi**
  opens Android's network panel; Miqat never scans or stores credentials.
- **App focus lighting** (off by default) tints Home with the focused app's
  colours, sampled as in CleanYourTV (MIT, [notice](CLEANYOURTV-LICENSE.txt)).

## Prayer bar and remote buttons

- The prayer service shows a full-width **Prayer bar** over other apps and
  inputs: six prayers, then Home, Inputs, Wi-Fi, Settings and minimize.
  **Display & language** sets it to **Hidden until opened** (default),
  **Small prayer tab** or **Off**, at the top or bottom (default). Close the
  expanded bar manually (default), or set it to close 10, 20 or 30 seconds
  after the last remote key press. The Inputs picker stays open until you leave it.
- **Device settings → Remote buttons** maps a named or pressed button to an
  app, Home, All apps, Inputs, Settings or **Prayer bar**. **Original** returns
  one button to the firmware; **Restore original TV buttons** turns remapping
  off. Home, Back, power, volume and D-pad keys cannot be mapped.
- **Screensaver** lists the installed dream services, including Miqat's.
- **Prayer and reminder service** shows whether the service runs. With
  **Recover prayer service** on and secure-settings access granted, opening Home
  reconnects it after a force stop.

## Settings

- **Settings → Device settings → About Miqat** shows the version and a QR code
  for the GitHub feedback form. GitHub sign-in is required. Email feedback is
  disabled.
- On a sideloaded build, **Check for updates** compares the installed version
  with the stable GitHub release. **Download and install** continues in the
  background when you press Back. Turn on **Install updates automatically**
  to check on opening and every six hours. When Android
  runs the check, Miqat verifies the newer release. Automatic
  installs wait until Miqat is off screen, including its screensaver, and
  radio and prayer audio are idle. Android can restart Miqat during installation.
  If Android needs approval, open the notification or **Check for updates**.
  **Update TV now** on a paired phone opens this page and installs at once,
  after any Adhan or radio that is playing.
  The changelog stays under **About Miqat → Changelog**. Manual installs can
  open Android's approval screen and offer a retry on your next visit.
- **Reminders & adhan → Adhan screen** controls the frame, the full-screen
  background and when the player closes. Turn off the full-screen background
  to see the current programme around the frame. During playback, OK stops the
  Adhan. Back or **Dismiss** closes the player.
- **Reminders & adhan → Adhan volume** runs from 0 to 100% in 5% steps. It
  applies to scheduled Adhan, tests and voice previews. At 100% playback follows
  the TV media volume.
- **Pause other media for Adhan** is off by default. When on, a scheduled Adhan
  asks the current media player to pause. The player must accept Android's
  Pause command. It is set on the TV only.
- **Prayer times → Time zone** follows the TV clock by default, including daylight
  saving time. Choose a fixed UTC offset to use it for prayer times, dates and reminders.
- **Prayer times → Check online** compares today's times with AlAdhan for the
  selected city, method and school. It shows both sets and the minute
  differences. Calculated times include saved offsets; AlAdhan's do not. The
  schedule is not changed. The request uses HTTPS, a 32 KiB body limit, no
  redirects or cache and a 12-second deadline. Pause or Back cancels it.

## Build

With JDK 17, Node 24 and Android SDK 34, from the repository root:

```sh
./gradlew -p platforms/android-tv verifyApkSize lintDebug --no-daemon
```

Set `ANDROID_HOME`, or use an ignored `platforms/android-tv/local.properties`.
The output is `platforms/android-tv/build/outputs/apk/debug/app-debug.apk`.
`verifyApkSize` fails at 25 MB or more. Keep the signing key: updates need it.

The aggregate build and offline checks:

```sh
./gradlew :app:assembleDebug :companion:assembleDebug --no-daemon
python3 -S -B -m unittest discover -s tests -v
```

The build compiles Adhan Java 1.2.1 from its sources jar, replacing only
`CalendarUtil` with an adapter that uses the shared downward minute rounding.
The upstream MIT notice ships in the APK. Edit shared data and design in
`shared/` and regenerate outputs with the existing tools.

## Native runtime check

Build `./gradlew :app:assembleDebug :app:assembleDebugAndroidTest`, then on an
explicitly selected device:

```sh
adb -s "$TV" install -r platforms/android-tv/build/outputs/apk/debug/app-debug.apk
adb -s "$TV" install -r -t platforms/android-tv/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s "$TV" shell am instrument -w -e check prayer tv.miqat.home.test/tv.miqat.home.AppearanceCycleDeviceCheck
```

Without `-e check` the runner cycles appearance. Every mode restores the
preferences it changes.

| Mode | Checks | Notes |
| --- | --- | --- |
| `prayer` | Core and reminder linkage, Android ICU against `calendar-cases.json` | No UI, alerts or sound. |
| `ui` | Every settings section in both languages against the UI contract | Needs four launchable apps for favourites. Gaps are declared in `src/androidTest/assets/ui-{gaps,choice-gaps}.json`; see [UI gaps](UI-GAPS.md). |
| `size` | Size contract and layouts from 80 to 150% | `-e refresh both` or `focused`. |
| `size-windows` | Overlays, dialogs and screensaver sizing | Isolated API 29+ emulator only; changes accessibility and screensaver settings. |
| `dock-timeout` | Prayer bar inactivity, key presses, input picker and passive tab | Owned emulator, API 26+. Temporarily enables the prayer service. |
| `online` | Check online parsing, transport limits and UI | Uses fake connections. |
| `online-network` | One real HTTPS request to AlAdhan | Sends fixed public Cairo test values. |
| `opacity` | Countdown panel opacity 50–100% | |
| `call` | Adhan screen layout in both languages, 80–150% | Owned emulator; no sound. |
| `companion` | Companion loopback TLS and real shell preferences | Owned emulator, never a physical TV. |
| `companion-host` | Second-emulator host for `companion/check-live.ps1` | Owned emulator. |
