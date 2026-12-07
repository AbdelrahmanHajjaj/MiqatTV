# Background patterns

These SVGs are the canonical white alpha masks for the eight pattern backgrounds
listed in `shared/design/appearance.json`. The preview and LG draw the SVG paths;
LG tints them per theme. Android ships 1920×1080 PNG masks rendered from them,
tints the selected mask with the active theme and keeps one composited
background bitmap. Never bake a theme colour into these files.

After editing a path, from `site/`:

```sh
npm ci
npm run patterns
npm run build
```

`patterns` uses Sharp (installed with Astro) to write the iPhone mask at
`shared/design/mihrab/patterns/<id>.png` and the Android TV mask at
`platforms/android-tv/src/main/res/drawable-nodpi/bg_<id>.png`. Commit each SVG
and both generated PNGs. `tests/test_java.py` checks that each SVG keeps an
8-unit margin in its 480×270 view box and each Android TV PNG is 1920×1080 and
under 200,000 bytes.
