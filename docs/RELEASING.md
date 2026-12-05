# Releases

Miqat ships **Miqat Phone** (including TV companion mode), Android TV and LG
webOS together. [CI](CI.md) describes the workflows.

| Channel | Where | Android signing |
| --- | --- | --- |
| **Development** | Artifacts on a Build run (seven days) | Debug key, may vary between runs |
| **Staging** | GitHub prerelease `vMAJOR.MINOR.PATCH-staging.N` | Persistent release keys |
| **Production** | GitHub's latest release and the website | The same signed Staging packages |

## Build

Before a Staging build, move the `unreleased` entries in
`shared/data/changelog.json` into a new release for the next patch version and
run `node tools/catalogs.mjs`. Build stops if that version is missing or
`unreleased` is not empty. The phone and Android TV apps bundle the changelog
and open it once after an upgrade; [CHANGELOG.md](../CHANGELOG.md) is generated
from the same file.

1. Open [Build](https://github.com/AbdelrahmanHajjaj/MiqatTV/actions/workflows/build.yml).
2. **development**: any branch. Download `phone-development`,
   `android-tv-development` and `lg-development`.
3. **staging**: `main` only. Build allocates the next Staging tag for the next
   patch version, sets that version on all three apps, derives both Android
   version codes, signs the APKs and publishes a prerelease with
   `miqat-phone.apk`, `miqat.apk`, `tv.miqat.webos_<version>_all.ipk`,
   `screenshots.zip` (from [docs/screenshots](screenshots/README.md)) and
   `SHA256SUMS`.

The run's **Summary** shows **Built app versions**. Development and local builds
use the versions in `companion/android/build.gradle`,
`platforms/android-tv/build.gradle` and the LG package files, so a release needs
no source version bump.

## Promote to Production

1. Open [Promote to Production](https://github.com/AbdelrahmanHajjaj/MiqatTV/actions/workflows/promote.yml)
   on `main`. Leave **Staging tag** blank for the latest Staging candidate or
   enter a full tag such as `v0.7.8-staging.2`. Running it approves publication.
2. The workflow pins the tag, source and asset digests, runs **Device
   simulation** and, in parallel, builds and verifies the website. Any failure
   blocks publication.
3. It then publishes the Production tag (the Staging tag without `-staging.N`)
   at the same commit with the same assets and deploys the website. The apps'
   update check reads `/updates.json`.

[Device simulation](https://github.com/AbdelrahmanHajjaj/MiqatTV/actions/workflows/device-simulation.yml)
can also run alone on `main` for the same evidence.

Retry failed jobs in the same Promote run to keep the candidate pinned; a new
run must name the original Staging tag. Partial uploads resume against matching
assets. If publication succeeded and Pages failed, retry the Pages job while its
artifact exists. A stale run cannot deploy over a newer release.

## Android signing

The phone and TV APKs use separate RSA keys in one encrypted PKCS12 keystore.
`tools/release-certificates.json` holds only the public certificate
fingerprints, aliases and package IDs. Never replace these keys: updates depend
on them.

The `android-release` environment (main only) holds
`MIQAT_SIGNING_KEYSTORE_BASE64` and `MIQAT_SIGNING_PASSWORD`. Only the Staging
job decodes the keystore into the runner's temporary directory, signs, and
deletes it. `tools/check_android_release.py` then verifies signer, package ID,
non-debuggable mode and packaged audio.

The primary checkout's ignored `state/signing/` holds the recovery keystore,
password and notes. Keep a secure off-device copy; GitHub secrets cannot be read
back. Never commit, upload or paste its contents.

Local release build and signing:

```sh
./gradlew :app:assembleRelease :companion:assembleRelease --no-daemon
```

Outputs are unsigned under each module's `build/outputs/apk/release/`. With
Build Tools 35.0.0, run `zipalign -P 16 -f 4`, then `apksigner sign --ks
state/signing/miqat-release.keystore --ks-key-alias ALIAS --ks-pass
env:MIQAT_SIGNING_PASSWORD --key-pass env:MIQAT_SIGNING_PASSWORD`, with the
password only in the process environment. Name the outputs `miqat.apk` and
`miqat-phone.apk` and verify:

```sh
python3 tools/check_android_release.py "$ANDROID_HOME/build-tools/35.0.0" state/release/miqat.apk state/release/miqat-phone.apk
```

Moving from a Development package to Staging or Production requires a fresh
install, which removes the app's data, including phone settings and imported
audio. Staging and Production share signing identities.

## Versions

LG's local version must match `platforms/webos/package.json`, its lockfile,
`app/appinfo.json` and `service/package.json`. Android version codes increase
across Staging builds. Published packages are immutable.

Miqat Phone's TV setup offers **Production** and **Staging** downloads. For a
Development build, download the artifact and choose it under **Advanced** in TV
setup.
