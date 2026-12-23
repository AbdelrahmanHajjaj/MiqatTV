# Miqat Phone and TV setup

**Prayer** holds the phone's own schedule, alerts and widgets. **TV** installs,
pairs and controls Miqat on TVs. Phone and TV prayer settings are independent.
[Android phone guide](../docs/PHONE.md) · [iPhone](ios/README.md)

## Install Miqat on a TV

In **TV → Set up my TV**, choose the platform and follow the steps. Pick
**Production** or **Staging**, or use **Advanced** for a local APK or IPK.

- Android TV uses ADB and offers optional cleanup and recovery. [Android setup](../docs/ANDROID-SETUP.md)
- LG uses Developer Mode and asks you to approve the SSH identity. You can save
  the address and credentials. [LG setup](../docs/WEBOS.md)

## Pair and control

1. Connect the phone and TV to the same home network.
2. On the TV, open **Paired phones → Pair phone**.
3. On the phone, open **TV → Pair a TV** and scan the QR code.
4. Approve the matching code with the TV remote.

Tap a paired TV to change supported settings or use Home, inputs, radio and the
12-second Adhan test. Settings load the TV's current values, save as you change
them and keep unrelated settings. Each phone has its own revocable credential.

After a phone update, you can still use the remote controls an older paired TV
offers. Update Miqat on the older device to sync settings, send recordings or
pair again after forgetting the TV. Rescan a saved TV to repair its address.

**⋮ → Forget TV** removes a TV from the phone. To revoke a phone, use **Paired
phones** on the TV. [Pairing protocol](../docs/COMPANION-LAN.md)

## Update a paired TV

On a compatible sideloaded Android TV, open Miqat. On the phone, choose
**Check for updates → Production → Queue stable update on TV**. The TV accepts
a one-time check and waits until you leave Miqat and playback stops. It needs
internet access. If Android requires approval, open **About → Check for updates**
on the TV. Older builds can update from About or USB. Use the store for store builds.
For a USB install, open the paired TV on your phone and choose **Check for
updates**. Download **Production** or **Staging**, or choose a local TV APK.
Save the APK to USB and open it on the TV to confirm installation. Preparing
the file works without a connection to the TV or debugging access.

On LG, start Developer Mode and Key Server. Open the paired TV on your phone
and choose **Check for updates**. Pick **Production** or **Staging** and
confirm the newer version. [LG setup](../docs/WEBOS.md)

## Development

- `core/`: portable settings and draft rules (Kotlin).
- `android/`: phone UI, camera and encrypted storage.
- `android-shared/`: LAN and QR code shared with Android TV.
- `ios/`: iPhone app.
- `generate.mjs`: builds profiles and resources from `contract.json` and shared sources.

[Architecture](../docs/ARCHITECTURE.md). With JDK 17, Node 24 and Android SDK 34 and 36,
from the repository root:

```sh
node companion/generate.test.mjs
node companion/qr.test.cjs
node companion/android-shared/check.mjs
./gradlew -p companion/core check jvmJar --no-daemon
./gradlew :companion:assembleDebug :companion:lintDebug :companion:assembleDebugAndroidTest --no-daemon
pwsh -File companion/export-apk.ps1
```

The export writes `state/builds/companion/Miqat-latest.apk` in the primary checkout.

Native suites run on an owned emulator with the runner
`tv.miqat.companion.test/tv.miqat.companion.CompanionCheck` and `-e suite <name>`;
add `-e capture true` for screenshots.
[Suite requirements](../docs/TESTING.md#miqat-phone-and-tv-companion-mode)
