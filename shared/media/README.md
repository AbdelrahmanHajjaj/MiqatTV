# Shared audio

These are the approved recordings packaged by Android TV, the phone and LG: 13 adhan
recordings in `adhan/` and 12 spoken reminder clips in `announce/`. They are
third-party media, not covered by the code's MIT licence; sources and the
maintainer's distribution approval are in
[third-party notices](../../docs/THIRD-PARTY.md). Do not add unrelated or
unreviewed recordings.

Verify the complete set from the repository root:

```sh
sha256sum --check shared/media/SHA256SUMS
```

The tracked files are the canonical outputs; restore missing audio from Git.

## Provenance and processing

- **Adhan**: from [abodehq/Athan-MP3](https://github.com/abodehq/Athan-MP3), with the
  original filenames in `shared/data/voices.json`. Recordings that ended with a
  spoken site credit were cut in the silence after the final adhan words, without
  re-encoding; no religious wording was changed. `shared/data/adhan-edits.json`
  holds the six retained cuts: original SHA-256, cut point and approved output hash.
  The maintainer then approved mild cleanup of all recordings with FFmpeg
  `highpass=f=50,afftdn=nr=4:nf=-50:tn=1:gs=8`, keeping each file's decoded sample
  count, sample rate, channels and MP3 bitrate, with static attenuation only where
  needed for peak headroom.
- **Reminder clips**: generated from `tools/announce-lines.txt` (the canonical
  wording) with Microsoft's ar-SA-HamedNeural voice through edge-tts, and left
  unprocessed: `before_*` and `now_*` for Fajr, Dhuhr, Jumu'ah, Asr, Maghrib and Isha.
- Al Afasy was removed from selection and distribution at the owner's request.

`tools/fetch-adhans.sh` downloads missing sources and runs
`node tools/prepare-adhans.mjs`, which keeps originals under ignored
`state/media-originals/` and reproduces the approved cuts only, not the cleanup.
Preparation rejects any output that differs from its approved hash. Android
builds and the LG build run
`node tools/prepare-adhans.mjs --check`, which never edits recordings. Originals,
measurements and review material stay under ignored `state/`.
