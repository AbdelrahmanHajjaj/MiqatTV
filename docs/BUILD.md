# Build and install Miqat

Use JDK 17 and Node 24. Android also needs SDK 34 and 36 and `ANDROID_HOME` or an
ignored `local.properties`. Run commands from the repository root. On Windows
use `gradlew.bat` and `npm.cmd` in place of `./gradlew` and `npm`.

## Android phone

```sh
./gradlew :companion:assembleDebug :companion:lintDebug --no-daemon
```

Install `companion/android/build/outputs/apk/debug/companion-debug.apk` on Android
8 or later. The release package is `miqat-phone.apk`. [Phone guide](PHONE.md)

`pwsh -File companion/export-apk.ps1` copies the debug APK to
`state/builds/companion/Miqat-latest.apk` in the primary checkout.

## Android TV

```sh
./gradlew -p platforms/android-tv verifyApkSize lintDebug --no-daemon
```

The APK is `platforms/android-tv/build/outputs/apk/debug/app-debug.apk`. To
install it from Miqat Phone, copy it to the phone, then open **TV → Set up my TV →
Android / Google TV → Advanced → Choose a local package**. The release package is
`miqat.apk`. Keep stock Home available until setup works.
[Android TV setup and recovery](ANDROID-SETUP.md)

## LG webOS

Build and install through Developer Mode as described in [LG setup](WEBOS.md).

## Website and TV preview

```sh
npm --prefix shared/core ci --ignore-scripts
npm --prefix site ci
npm --prefix site run dev
```

Run core, preview and LG builds in sequence; they write the same generated
JavaScript files. [Website deployment](CI.md#website)

## Audio

Android and LG ship the 13 Adhan recordings and 12 announcement clips in
`shared/media/`; restore missing approved files from Git. `tools/fetch-adhans.sh`
retrieves missing upstream Adhan sources and `tools/fetch-announce.sh` regenerates
the spoken clips. Preparation keeps originals under ignored `state/media-originals/`.

```sh
sha256sum --check shared/media/SHA256SUMS
node tools/prepare-adhans.mjs --check
```

Review changed recordings and update the checksums before replacing them.
[Attribution and terms](THIRD-PARTY.md)

## CI builds

The [Build workflow](https://github.com/AbdelrahmanHajjaj/MiqatTV/actions/workflows/build.yml)
produces **Development** artifacts from any branch or a signed **Staging**
prerelease from `main`. [Releasing](RELEASING.md)

## Fresh installation

The app IDs are `tv.miqat.companion`, `tv.miqat.home` and `tv.miqat.webos`.
Before removing an earlier launcher, record its prayer, appearance, input and
startup choices and turn off its alerts and startup. On Android, restore stock
Home first. The phone's recovery export restores Android system setup, not Miqat
preferences; re-enter those and check the schedule before enabling alerts.
