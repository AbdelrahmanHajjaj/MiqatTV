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

**⋮ → Forget TV** removes a TV from the phone. To revoke a phone, use **Paired
phones** on the TV. [Pairing protocol](../docs/COMPANION-LAN.md)

## Update a paired TV

Open the paired TV on the phone and choose **Check for updates**.

On Android TV, use the TV's app store or the update check in Miqat's About
screen when available. For a manual update, select a local Android TV APK on
the phone, or download a Production or Staging APK while the phone is online.
Save it to USB, open it on the TV and confirm installation. The TV can be
offline throughout a manual update.

For LG, choose Production or Staging and confirm. The phone uses the TV's
authorized Developer Mode session to check its installed version and install
the update.

## Development

- `core/`: portable settings and draft rules (Kotlin).
- `android/`: phone UI, camera and encrypted storage.
- `android-shared/`: LAN and QR code shared with Android TV.
- `ios/`: iPhone app.
- `generate.mjs`: builds profiles and resources from `contract.json` and shared sources.

[Architecture](../docs/ARCHITECTURE.md). With JDK 17, Node 24 and Android SDK 34,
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
