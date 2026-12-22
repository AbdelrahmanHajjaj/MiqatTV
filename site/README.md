# Miqat website

Bilingual Astro product site with phone and TV screenshots, published by
GitHub Pages at [MiqatTV](https://abdelrahmanhajjaj.github.io/MiqatTV/). Arabic is at
the root and English under `/en/`. It presents the Android phone, TV companion
mode, Android/Google TV and LG webOS.

## Product copy

Write for someone meeting Miqat for the first time: introduce prayer times and
Adhan, show what people can do on each device, then offer the matching download.
Each screenshot caption names a useful feature. Keep catalog order, internal preset
names, geometry, save behaviour and implementation history in the development
guides, and use the same approach in both languages.

Reference patterns: [Pillars](https://thepillarsapp.com/) presents prayer features
through daily use; [Things](https://culturedcode.com/things/) explains the app's
purpose before its features and groups downloads by device;
[Flighty](https://flighty.com/) explains features through the user's situations.
Do not copy competitor wording, ratings, awards or unimplemented features.

Keep app capabilities, source builds and public releases
distinct. Link downloads to published releases. Use [PHONE.md](../docs/PHONE.md)
and the [gap report](../docs/UI-GAPS.md) for supported behaviour.

## Content and assets

- `src/components/ProductShowcase.astro`: the product page. The hero steps through five
  prayers; the sky, TV and phone change together, with a pause button, and stay still under
  reduced motion. The TV gallery uses native radio buttons, and gallery images link to the
  original capture.
- `src/lib/day.ts` and `src/pages/sky/`: the captured day and the app's own sky for each
  prayer, drawn by `shared/design/background-art.mjs`.
- `src/assets/day/`: Phone and Android TV Home about 14 minutes before each prayer in Cairo
  on 22 December 2026, converted to WebP from emulator captures.
- `public/film/` and `src/assets/film-poster-*.webp`: the silent 27-second demo, rendered from
  these screenshots by `node site/scripts/film.mjs` (needs ffmpeg and Edge). Rerun it when a
  screenshot it uses changes; add a language and times to preview single frames in `state/film`.
- `src/assets/prayer-pair-*.png`: illustrations from the approved two-prayer widget
  study, with a fixed countdown and Hijri date. The other three examples come from
  the Android widget picker resources.
- `src/assets/android-*.png`: Adhan, Today & Qibla, Quran radio and Settings from the Android
  TV app on an Android TV emulator with Cairo selected. The favourites are demo apps.
  The LG screen comes from the mocked webOS browser documented below.
- The product layout includes the language switcher, metadata, social cards and footer.
- The former TV preview routes redirect to the TV gallery in the matching language.
  The retired phone and TV demos are not imported into public pages.
- `src/lib/stable-release.json`: local release baseline; the Publish website
  workflow replaces it from the published `/updates.json`.
- `../docs/screenshots/`: canonical screenshots ([provenance](../docs/screenshots/README.md)).
  Astro generates responsive WebP; full-size links open the originals.
- `public/branding/product-{en,ar}.png`: 1200×630 social cards captured from the hero.

## Build and review

With JDK 17 and Node 24, from the repository root:

```sh
npm --prefix shared/core ci --ignore-scripts
npm --prefix site ci
npm --prefix site run data:check
npm --prefix site run tokens:check
npm --prefix site test
npm --prefix site run build
npm --prefix site run test:browser
```

`gen` (run by `dev`, `build` and `test`) regenerates catalogs, the core JavaScript,
tokens and preview assets; run shared-core, site and LG generators sequentially.
`npm --prefix site run dev` starts local development. Keep the `/MiqatTV/` base
path in asset and route URLs. CI and deployment are described in
[website CI](../docs/CI.md#website).

To review the product page and refresh the social cards, after building:

```sh
node site/scripts/test-pairing-browser.cjs --showcase-only --capture
npm --prefix site run build
```

This checks Arabic and English at 390, 900 and 1440 px, image loading,
original-image links, page keys, anchors and language switching, writing review
captures to ignored `state/`. `--capture` also refreshes the two social cards;
rebuild, then rerun the browser checks without `--capture`. The browser suite also covers reduced motion and legacy preview redirects.
