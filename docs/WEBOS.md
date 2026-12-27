# LG webOS

Miqat runs alongside LG Home and can show an HDMI input inside the app while the
TV is on. The oldest target is the LF6300 on webOS 2.2 (WebKit 538.2, Node 0.10.25).

## Install from Miqat Phone

1. Open **TV → Set up my TV → LG webOS** and follow the steps to turn on LG
   Developer Mode and Key Server.
2. Choose **Production** or **Staging**, or **Advanced** for a local IPK.
3. Enter the TV's private IPv4 address and the case-sensitive Developer Mode
   passphrase. Approve the TV's SSH identity.
4. Review the installed and selected versions. Miqat verifies the download,
   transfer and installed version and blocks downgrades.
5. Open Miqat on the TV and pair the phone.

After pairing, the phone offers to copy its prayer settings if its location is
confirmed. You can do this later from the paired TV's settings.

Turn on **Remember installation credentials** before connecting to reuse them.
They are encrypted and tied to the approved TV identity. **Check for updates** on
the paired TV then installs newer versions. **Forget installation identity**
clears the saved credentials and SSH identity.

If installation stops, reconnect and check the installed version before
retrying. Extend the Developer Mode session in LG's app before it expires:
expiry can remove developer-installed apps.

## Build from source

Use JDK 17 and Node 24, with the shared audio from [BUILD.md](BUILD.md).
From the repository root:

```sh
npm --prefix shared/core ci --ignore-scripts
npm --prefix platforms/webos ci --ignore-scripts
npm --prefix platforms/webos test
npm --prefix platforms/webos run test:browser
ares-package platforms/webos/build/app platforms/webos/build/service --outdir platforms/webos/build --no-minify
```

`npm test` builds `build/app` and `build/service` and checks ES5 output, IDs and
version alignment. The browser suite drives installed Microsoft Edge with
Luna and media mocks. `--no-minify` keeps the checked ES5 files. CI packages
with `@webos-tools/cli` 3.2.6.

Install on a Developer Mode TV with LG's CLI and your device alias. The version
is in `platforms/webos/package.json`:

```sh
ares-install --device YOUR_LG_ALIAS platforms/webos/build/tv.miqat.webos_VERSION_all.ipk
ares-launch --device YOUR_LG_ALIAS tv.miqat.webos
```

The app is `tv.miqat.webos` and its service is `tv.miqat.webos.service`.

## Controls and settings

- **Settings → TV & startup → About Miqat** shows the version and a QR code for
  the GitHub feedback form. GitHub sign-in is required. Email feedback is disabled.
- **Check for updates** in About checks for a newer Production version over
  HTTPS. To install an update, open **TV** in Miqat Phone, select the paired TV,
  and choose **Check for updates**.
- OK on an input opens the prayer bar. Home has Prayer, radio, Settings, app
  shortcuts and All apps. Back restores focus.
- Settings follow the [UI contract](UI-CONTRACT.md). Numbers change in their row
  with Left/Right and save immediately. Unavailable controls are listed in
  [UI gaps](UI-GAPS.md).
- **Display & controls → Language / Clock** can follow the TV. When the TV
  supplies no usable language, Miqat uses the browser locale, then Arabic if
  the locale is unavailable. The clock uses the selected TV hour format, then
  the available locale convention, then 12-hour time.
- Choose a preset, or open **Customize** to preview a theme and background.
  **Theme** in the Background carousel uses the preset's artwork. **Apply theme**
  saves the selection. [Themes](THEMES.md)
- **Countdown panel opacity** appears for the full panel and runs from 50 to 100% in 5% steps and changes only the
  panel fill.

## Prayer, audio and startup

Prayer times are calculated offline. **Check online** compares them with AlAdhan
over HTTPS without changing the schedule. Old TVs trust the bundled USERTrust
RSA root for that host (`service/trust/`, notice in
`service/licenses/online-ca.txt`).

The Adhan fills the screen with the selected background. Open **Settings →
Adhan & reminders → Adhan screen** to choose the frame and when the screen
closes. **Close** stops playback and restores the input.

On webOS 4 and later, Miqat lowers the HDMI volume or mutes it if that fails.
If the programme is still audible, use **Mute HDMI**, then **Hide HDMI**.

Below webOS 4, Adhan volume sets the TV's absolute level (30% means 30/100).
Afterwards Miqat restores the earlier level unless you changed it with the
remote. It never changes mute. After a crash, the next app start restores it.

Miqat registers automatic startup on first launch and opens Miqat Home once per
TV boot. **TV & startup → Show input at startup** and **Startup input** open an
input instead; Miqat Home opens if that input is unavailable. Scheduled alerts
are opt-in and can reopen the closed app while the TV is on. Each alert runs
once and expires after 90 seconds. The service starts on demand: there is no
closed-app button shortcut and no standby wake.

## Phone pairing

**Paired phones → Pair phone** shows the pairing QR code. Approve or revoke
phones with the remote. Pairing works while Miqat is open.
[Pairing protocol and TLS limits](COMPANION-LAN.md)

## Diagnostics and removal

Private state is in `/media/internal/tv.miqat.webos` and must stay writable
after a reboot. Status, input and media records there are local diagnostics,
not telemetry. On the legacy profile, use Web Inspector for console and timeline
logs. LG capture APIs do not reliably show the video plane.

Before removing the app, turn off scheduled alerts and startup and cancel any
pending test in Settings. Then remove `tv.miqat.webos` with LG's CLI.
Device rules are in the [LG agent rules](../platforms/webos/AGENTS.md).
