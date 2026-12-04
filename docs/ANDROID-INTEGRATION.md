# Android TV integration

The app uses Java Views, Adhan Java for astronomy, Android ICU for calendars and
the portable core for product rules. Commands are in [Android TV](ANDROID-TV.md)
and [setup and recovery](ANDROID-SETUP.md).

## Runtime

- MainActivity, AllAppsActivity, PrayerDayActivity and SettingsActivity are the
  main screens. NowActivity shows the Adhan; MiqatDream is the screensaver.
- RemoteKeys is the accessibility service for remote buttons and overlays. It
  hosts PrayerWatch, which checks reminders and the Adhan every 15 seconds.
- Radio and RadioBars play the selected stream. ScreenOffActivity uses TCL's
  Audio Only mode where the firmware supports it.
- SetupProvider (authority `tv.miqat.home.setup`, DUMP permission) exposes
  guarded setup operations over ADB. Keep it aligned with the installer and
  `tools/device.py`.
- No blur, decorative video or idle animation loops.

## Remote keys and firmware

On TCL firmware with the `com.tcl.software.tinput_shortcut_config` feature and a
`WRITE_SECURE_SETTINGS` grant, TclKeys hands remote buttons to TCL's own
remapping so held volume repeats. Otherwise RemoteKeys filters keys itself.

TCL reads `CustomKeyList` and `CustomKey_<code>` inside system_server without
error handling. A bad write restarts the TV's UI:

- Write the key list first, then the key values.
- Never drop codes from the list; empty their values instead.
- Every intent names its package, and `appnotinstall` is a broadcast.
- Restore only values Miqat still owns.

After a change, check held volume and that no SYSTEM PROCESS crash was logged.

FirmwareKeys detects CVTE boards and leaves their key handling to the firmware.
Source opens CVTE's source menu where available. Test TCL and CVTE paths
separately. Remote mappings and setup must not overwrite later user choices.

## Device tests

- Use an explicitly selected emulator or device and capture its state first.
- Audio and power tests need a ready human watcher.
- Restore temporary preferences and service selections. Keep unrelated
  accessibility entries and later user changes. Remove test-only packages.
- Instrumentation and UI Automator hierarchy dumps can leave RemoteKeys enabled
  but unbound, and dumps close its overlays. Capture the prayer bar with
  `screencap`, without a dump in between.
- Afterwards check `dumpsys accessibility`: Miqat must be bound and absent from
  crashed services. If it was enabled before but is disconnected, reconnect only
  Miqat in the TV's accessibility settings. Do not enable services that were off
  or change the automatic-repair preference.
- Then check **Open prayer bar** in Settings and the physical remote button.
