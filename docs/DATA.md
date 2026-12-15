# Shared data

`shared/data/` holds the canonical catalogs and text for Android TV, the phone, LG
and the browser preview. Edit these sources and regenerate consumers; never edit
generated files.

| Source | Owns |
| --- | --- |
| `cities.json`, `regions.json` | City IDs, bilingual names, coordinates, default method and Asr school; country grouping into regions. Cairo is the fallback. See [cities](CITIES.md). |
| `methods.json` | Ordered method IDs, bilingual names, custom angles/intervals, method corrections and `aladhanId`. See [prayer methods](PRAYER-METHODS.md). |
| `stations.json` | Radio and reciter IDs, order, exact stream URLs, bilingual names/locations and the `reciter` flag. |
| `voices.json` | Ordered adhan IDs, names and original download filenames. |
| `strings.json` | Bilingual strings and lists shared with native formatting. |
| `format-text.json` | Locale-specific formatter literals, including significant spaces. |
| `sacred-text.json` | An-Nisa 4:103 as three exact Arabic lines, and the adhan call. |
| `ui-contract.json` | Reusable control IDs, kinds, labels, value domains and save behaviour. |
| `phone-ui-contract.json`, `tv-ui-contract.json` | Phone and TV layout decisions, target overrides, exclusions and gap declarations or references. The phone profile also carries storage bindings and phone-only controls. See [UI contract](UI-CONTRACT.md). |
| `hijri-events.json`, `tv-platforms.json` | Phone Hijri calendar events and TV platform choices, read by `companion/generate.mjs`. |
| `adhan-edits.json` | Approved adhan cut points with source and output hashes, used by `tools/prepare-adhans.mjs`. |
| `credits.json` | Bilingual About credits as titled sections of items. `tools/catalogs.mjs` validates it and bundles it for Android, iPhone and LG. |
| `feedback.json` | Feedback issue URL, used by the LG build. |
| `android-tv-cleanup-guidance.tsv` | Bilingual package guidance, read by `tools/gen-clean-catalog.py`. |

## Generate and check

From the repository root:

```sh
node tools/catalogs.mjs          # write generated consumers
node tools/catalogs.mjs --check  # fail if any are stale
npm --prefix site run gen        # catalogs, core JS, tokens and preview assets
npm --prefix site test           # generators, validation and fixture baselines
```

`tools/catalogs.mjs` validates the sources and writes Android TV's
`CityCatalog`, `PrayerMethod`, `RadioCatalog`, `VoiceCatalog`, `SacredText`,
`ThemeCatalog` and `Text` classes, the phone's `PrayerMethod`, the core's
`UiCatalog`/`ReferenceMethods`, `tools/adhan-sources.tsv` and
[UI-GAPS.md](UI-GAPS.md). The phone projects the same data through
`companion/generate.mjs` at build time; its extra copy is in
`companion/strings.json`. LG and the preview read the JSON directly. Run shared
generators sequentially.

## Rules

- Keep existing city, method, station and voice IDs and order so saved choices
  survive upgrades.
- Built-in method calculations stay in adhan-java/adhan-js. Edit native adapter
  code in `platforms/android-tv/src/main/templates/PrayerMethod.java.template`.
- Edit native formatting in `platforms/android-tv/src/main/templates/Text.java.template`.
  `{name}` parameters and the optional `d` digit-substitution flag must match in
  both languages, as must list sizes. `{{TEXT:ar:key}}` / `{{TEXT:en:key}}`
  markers insert `format-text.json` literals at build time.
- Packaged adhan assets are `adhan/<id>.mp3`; regular and Fajr defaults are
  `almalki` and `chebae_fajr`. The approved recordings are in
  [shared/media](../shared/media/README.md). `tools/fetch-adhans.sh` uses the
  generated TSV to fetch sources with Bash and curl.
- Reciter channels use mp3quran.net's 24/7 streams. Sharjah is excluded: its raw
  ADTS AAC stream does not start in Android's MediaPlayer and its official HLS is
  video. A catalog change does not prove a stream's TLS or codec on a TV.
- Sacred text is exact: keep code points, diacritics and line breaks. Android uses
  generated `SacredText`; web renderers insert escaped text with explicit breaks;
  the site footer joins the lines with spaces.

Frozen baselines for methods, text output, formatting, sacred text and reminder
events are described in [tests/fixtures](../tests/fixtures/README.md).
