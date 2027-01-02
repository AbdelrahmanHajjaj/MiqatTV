# Releases

Miqat ships **Miqat Phone** (including TV companion mode), Android TV and LG
webOS together. [CI](CI.md) describes the workflows.

| Channel | Where | Android signing |
| --- | --- | --- |
| **Development** | Artifacts on a Build run (seven days) | Debug key, may vary between runs |
| **Branch Staging** | Artifacts on a Build run (seven days) | Unsigned from a branch, or persistent release keys when dispatched from `main` |
| **Staging** | GitHub prerelease `vMAJOR.MINOR.PATCH-staging.N` | Persistent release keys |
| **Production** | GitHub's latest release and the website | The same signed Staging packages |

## Build

Staging builds take their preview notes from `shared/data/changelog.json`.
The GitHub prerelease includes `unreleased` entries and any notes already filed
under the assigned version. If the version has bilingual highlights, all three
apps show those highlights and GitHub puts the full list under **All changes**.
Otherwise the apps show the combined list. You can build a preview before
creating a versioned changelog section.

1. Open [Build](https://github.com/AbdelrahmanHajjaj/MiqatTV/actions/workflows/build.yml).
2. **development**: any branch. Download `phone-development`,
   `android-tv-development` and `lg-development`.
3. **staging** from a branch: download `phone-staging`, `android-tv-staging`
   and `lg-staging`. The APKs are unsigned.
4. **staging** on `main` with **staging_branch** set: enter a branch name such
   as `feature/weekday_adhan` or `release/0.8.0`. Build resolves its head once
   and signs both Android APKs. Download `miqat-staging-<commit>` containing the
   APKs, LG package and `SHA256SUMS`. The Summary shows the source commit and
   checksums. The preview version code is provisional and can match a later
   published build. These builds create no release tags and cannot be promoted.
5. **staging** on `main` with **staging_branch** blank: Build allocates the next Staging tag for the newest
   versioned changelog section if it is ahead of Production. If that section
   has already shipped to Production, Build uses the next Production patch.
   An unpublished target older than Production is an error. Attempts continue
   after the highest existing suffix for the selected version. Its Android
   version code must exceed every published Staging build's code.
   Build sets the version on all three apps, signs the APKs and publishes a prerelease with
   `miqat-phone.apk`, `miqat.apk`, `tv.miqat.webos_<version>_all.ipk`,
   `screenshots.zip` (from [docs/screenshots](screenshots/README.md)) and
   `SHA256SUMS`.

The run's **Summary** shows **Built app versions**. Development and local builds
use the versions in `companion/android/build.gradle`,
`platforms/android-tv/build.gradle` and the LG package files, so a release needs
no source version bump. Branch Staging uses the same allocation rules from its
dispatch checkout, with an explicit version for a `release/MAJOR.MINOR.PATCH`
branch. A cutoff version that has already shipped cannot allocate another preview.

## Release cutoff

Create `release/MAJOR.MINOR.PATCH` from the reviewed cutoff commit on `main`.
Keep the release changelog and cutoff fixes on that branch, validate it with a
signed Branch Staging build, and merge its fixes back into `main`. Continue
feature work on separate branches.

The public pipeline publishes from the commit at `main` when Build is dispatched.
If merging changes the commit SHA, even without changing the tree, the branch
artifact and the public candidate have different provenance. Build and verify a
public Staging candidate from the merged revision, then pass its explicit
`vMAJOR.MINOR.PATCH-staging.N` tag to Promote. Promotion automatically tags the
candidate commit as `vMAJOR.MINOR.PATCH`.

## Promote to Production

For a Production candidate, move the pending entries into the target version
in `shared/data/changelog.json`, run `node tools/catalogs.mjs` and build Staging
from that revision on `main`. Promote checks the candidate's own changelog.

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
signing job decodes the keystore into the runner's temporary directory, signs,
and deletes it. `tools/check_android_release.py` then verifies signer, package ID,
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

To try a preview, install `miqat-phone.apk` on your Android phone or `miqat.apk`
on Android TV from the [GitHub prerelease](https://github.com/AbdelrahmanHajjaj/MiqatTV/releases).
Installing it over Production preserves your settings. In About, **Check for updates**
offers Production builds with a higher version code, including a later candidate
with the same display version. If your preview is promoted, you already have the
Production build.

LG's local version must match `platforms/webos/package.json`, its lockfile,
`app/appinfo.json` and `service/package.json`. Android version codes increase
across Staging builds. Published packages are immutable.

Miqat Phone's TV setup offers **Production** and **Staging** downloads. For a
Development build, download the artifact and choose it under **Advanced** in TV
setup.
