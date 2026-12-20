# Android TV setup and recovery

The TV needs Android 8 (API 26) or later. [LG setup](WEBOS.md)

## Install from Miqat Phone

1. Open **TV → Set up my TV → Android / Google TV** and follow the preparation steps.
2. Select **Production** for the stable release or **Staging** for a prerelease.
   To use your own APK, open **Advanced → Choose a local package**.
3. Review the setup. Miqat checks the APK's size, SHA-256 and package ID and
   blocks version-code downgrades. An update needs the same signing key.
4. Choose **Pair TV** and approve with the TV remote.

## Clean up TV apps

Choose **Review apps** during setup or **Do this later**. Return later through
**TV → your Android TV → Manage TV apps**. If the debugging connection is off,
turn it on in the TV's Developer options and reconnect to the same TV.

- Miqat preselects recommendations only for an exact device and build profile.
  A profile can also require the full firmware fingerprint.
- **Choose apps manually** lists other apps with what turning each off may
  affect. Unverified effects are marked. **Package details** shows the package ID.
- Miqat protects core services, Home, the selected and default screensavers,
  input hardware and TV inputs. It shows the connected process when Android cannot identify the app and checks
  again before disabling it. If connections cannot be checked, only recovery
  is available. Android may hide dependencies when apps are idle. Keep services
  for features the household uses, including casting and voice search.
- Apps can be turned off only while Miqat is Home, and never on CVTE boards.
- Confirm the selected apps before Miqat turns them off.

**Manage TV apps** shows each app's current state. Use **Turn back on** for one
app, **Undo last cleanup** for the last batch from this phone, or **Restore
original TV setup** to also restore the original Home and setup settings.
To uninstall an app, open **All apps** on the TV, hold **OK** on the app and
choose **Uninstall** if Android offers it.

## Recovery backup

Before changing the TV, Miqat Phone records the original Home, packages and
settings in its private storage. **Save recovery backup** exports `recovery.json`.
Keep a copy before clearing the app's data. The iPhone development build exports
the same file from **Install Miqat on Android TV → Save recovery backup**.

To restore from a PC, put `recovery.json` in a private folder and pass that
folder with `--backup-dir` to `tools/device.py restore` for the same TV.
Backups contain private device information. Do not commit or publish them.

## Install from a PC

Install Python 3.9+, JDK 17 and Android SDK 34 with platform-tools. The PC
installer builds Miqat from your checkout. Turn on debugging on the TV, connect
and approve the TV prompt. Use your TV's address.

```powershell
adb connect 192.168.1.50:5555
$env:TV = '192.168.1.50:5555'
./tools/install.ps1
python -S -B tools/device.py configure
```

On Linux or macOS, set `TV`, then run `bash tools/install.sh` and
`python3 tools/device.py configure`. Install backs up the TV, keeps the
screensaver and verifies that Miqat becomes Home. `configure` enables the
prayer and remote-button service.

After checking Home, Settings, HDMI and the remote, disable the known stock
Home packages. You can also pass `-Exclusive` to `install.ps1`.

```powershell
python -S -B tools/device.py home --exclusive
```

Exclusive mode refuses CVTE boards. On CVTE, verify Home and ADB after a reboot
before enabling the remote helper.

### Back up and undo

The first command saves packages, the original Home, settings and device
properties under ignored `state/backups/`. A retry keeps the original snapshot.
Put `--backup-dir <folder>` before the command to use another private folder,
and keep using it.

```powershell
python -S -B tools/device.py backup
python -S -B tools/device.py disable com.example.optional
python -S -B tools/device.py restore
```

Protected packages are refused. Each change is recorded before it is made.
Restore re-enables recorded packages that were enabled originally, verifies the
original Home and restores settings this setup still owns. Miqat stays
installed, and later user changes are kept.

## Screensavers

Setup keeps the current screensaver. List services or select one:

```powershell
python -S -B tools/device.py screensaver
python -S -B tools/device.py screensaver miqat
```

Pass a listed `package/service` to select another installed screensaver. Do not
disable the package that provides the selected one.

`tools/check_adhan_screensaver.py --tv $env:TV` checks Adhan over the
screensaver on a real TV. Add `--home-only` to skip the screensaver and
`--dismiss home` to dismiss with Home instead of Back. It plays sound, needs a
debug build with audio, an enabled prayer service and SystemUI's `Somnambulator`
activity, and leaves preferences unchanged. Stop radio first and listen on the
TV speakers.

## Finish on the real TV

Check Home from another app and after a reboot, HDMI/source selection, held
volume keys, Bluetooth, voice, Wi-Fi, prayer alerts, radio and screensaver
wake-up. Keep the stock launcher enabled until setup works. Then turn off
debugging, revoke debugging authorisations, reboot and confirm ADB can no longer
connect. [Update from the TV or USB](../companion/README.md#update-a-paired-tv)
with debugging off. If you keep the authorisation, that phone or PC can reconnect
whenever debugging is on.

## Cleanup catalog

`python -X utf8 -S -B tools/gen-clean-catalog.py <CleanYourTV-checkout>`
regenerates [tools/clean-catalog.tsv](../tools/clean-catalog.tsv); save its
output as UTF-8. Add reviewed device decisions to
[tools/clean-profiles.tsv](../tools/clean-profiles.tsv) and bilingual
explanations to
[android-tv-cleanup-guidance.tsv](../shared/data/android-tv-cleanup-guidance.tsv).
Review recommendation changes before merging. Phone builds bundle the catalog
with its MIT notice.

`python -S -B -m unittest discover -s tests -v` runs simulated-TV checks and
never connects to a TV.
