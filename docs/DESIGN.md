# Shared design resources

`shared/design/` is the canonical source for Miqat's identity, geometry, tokens,
themes, backgrounds, icons, fonts and notices. Edit these sources and regenerate;
never hand-edit generated Java, XML, CSS or PNG outputs. Font choice, Arabic
shaping, drawing and contrast enforcement stay in each platform adapter. User-facing
theme behaviour is in [themes](THEMES.md).

| Source | Owns | Generator / consumers |
| --- | --- | --- |
| `branding/miqat-tv-v1/` | Owner-selected raster wordmark, icon and splash masters ([provenance](../shared/design/branding/miqat-tv-v1/README.md)) | `node site/scripts/splash.mjs` |
| `mihrab.json`, `background-tile.json` | Mihrab crown/shoulder outline and default tile | `tools/catalogs.mjs` writes `MiqatShape.java` for Android TV, installer and phone; LG and preview read the JSON |
| `mihrab/tokens.json` | Colours, type, spacing, radii, focus, surfaces and background treatment | `npm --prefix site run tokens` writes Android `Tokens.java`, `Palette.java`, `colors.xml` and preview `tokens.css`; `tokens:check` checks them |
| `mihrab/patterns/*.svg` | Eight white alpha-mask patterns | `npm --prefix site run patterns` ([details](../shared/design/mihrab/patterns/README.md)) |
| `themes.json` | Ordered theme IDs: 20 built-ins, then Android's `custom` import slot | `ThemeCatalog.PRESETS`; LG and preview omit `custom` |
| `assets/themes/*.json` | The 19 preset palettes; `mihrab` (Miqat) uses the tokens | Android `assets/themes/`, LG, preview |
| `appearance.json` | 8 procedural backgrounds, 8 patterns, 8 scenes, 7 surfaces, 8 theme colour slots and `defaultBackground` | `ThemeCatalog`; LG; preview |
| `assets/backgrounds/*.jpg` | The 8 scene images | All renderers |
| `icons.json` | UI icon SVG fragments | Preview and LG read them; `companion/generate.mjs` writes phone vectors |
| `prayer-icons.json` | Six prayer paths on a 24-unit grid, stroke 2 | `tools/catalogs.mjs` writes Android TV `ic_prayer_*.xml`; phone, preview and LG read the paths |
| `assets/qr-mark.png`, `assets/qr-style.json` | Pairing QR centre mark and QR style values | `qr.js`, Android `QrImage`, LG |
| `resources/font/` | Seven Alexandria, Amiri and Marcellus TTFs | Android resource root; preview copies; LG bundles five faces |
| `assets/licenses/` | Font OFL notices, QR Code Generator notice and generated MIT copies | Android assets, LG `app/licenses/`, preview `public/licenses/` |
| `phone/portrait/miqat_signature.png` | Tall phone crop of the signature scene | Phone assets only |

`node tools/catalogs.mjs --check` and `npm --prefix site run data:check` detect stale
projections. `tools/design.mjs` validates appearance metadata and restricts SVG
fragments to local geometric elements and attributes, with no active markup or
external references.

## Identity

The identity uses the owner-selected Arabic calligraphy inside the mihrab, with
Miqat in the base and TV below. `node site/scripts/splash.mjs` (after
`npm --prefix site ci`) exports every runtime icon, splash and banner together:
LG 80/130 px icons, Android TV 512 px icon, 1280×720 splash and 320×180 banner,
the iOS 1024 px app icon, preview icon/splash and `artwork/{icon,splash}.png`.
Never redraw the lettering.

The pairing QR mark is a transparent derivative of the icon. Renderers tint its
alpha with the active accent over the QR's theme fill; `qr-style.json` owns error
correction, centre size and clearance.

## Backgrounds

- The default background is `miqat_signature`, original Miqat artwork
  ([notes](../shared/design/artwork/miqat-signature.md)). `miqat_quiet` is a
  second original scene ([notes](../shared/design/artwork/miqat-quiet.md)).
- Six scenes are unmodified CleanYourTV illustrations; attribution is in
  [THIRD-PARTY.md](THIRD-PARTY.md). They pair with the Dusk peaks (`dusk`),
  Golden coast (`sand`), Moon lake (`midnight`), Aurora sky (`aurora`), Tea hills
  (`forest`) and Monsoon (`slate`) themes.
- TV renderers draw scenes under a 20% black readability overlay. The Miqat scenes
  are not mirrored by language. Lighting affects only generated backgrounds.
- Pattern masks stay white alpha masks; never bake a theme colour into them.
  `background.tile-size`, `tile-stroke` and `pattern-opacity` (14%) set their
  treatment. Android rasterizes the selected mask once; LG builds palette-tinted SVGs.
- The phone uses `phone/portrait/miqat_signature.png` when the drawable is portrait,
  centre-cropped; landscape cards keep the wide scene.

## Surfaces and opacity

Surfaces are `classic`, `glass`, `cinema`, `outline`, `blocks`, `soft` and `frame`,
with radii, strokes and glass opacity (0.86) under `surface` in the tokens. Prayer
cards cap their radius at `surface.prayer-radius-max` (28 px).

- The TV Home mihrab fill ranges from 50–100% opacity in steps of 5, default 85 (`UiContract.mihrabOpacity`).
  It applies to the opaque panel colour and does not compound glass opacity; text
  and outlines stay opaque.
- The Home next-prayer card uses the surface's panel colour at an absolute
  `surface.next-prayer-opacity` (75%); its label and gold outline stay opaque.

Every built-in palette's text and accent colours must reach 4.5:1 against the four
surface colours, and glass also over white. `ThemeSpec.validate` enforces this on
Android, including imported themes.

## Fonts and notices

Keep font filenames, bytes and OFL notices together. LG bundles Alexandria
regular/medium/semibold, Amiri regular and Marcellus regular. `Miqat-MIT.txt` and
`CleanYourTV-MIT.txt` are generated by `tools/catalogs.mjs` from the root
`LICENSE` and `docs/CLEANYOURTV-LICENSE.txt`, here and in installer assets.
