# Themes and backgrounds

Appearance settings start with Dark or Light, then complete themes. **Miqat** is the first theme and
**Miqat signature** the default background. Customize reveals separate Colours and
Background choices and **Make your own**. Each row moves sideways through its choices.
A choice colours the whole page at once; Cancel restores the saved look and Apply theme
keeps the new one. Choosing a background
is independent of the theme, and **Theme** uses the preset's own background. Saved
choices are kept on upgrade. Phone backgrounds are composed for portrait; TV
scenes fill the landscape screen. Platform differences are listed in the
[gap report](UI-GAPS.md); design sources are in [design](DESIGN.md).

Quran text uses Amiri; app labels use bundled Alexandria. Everything is local: no
wallpaper downloads, video, blur or idle animation.

## Built-in themes

| Theme | العربية | ID | Surface | Default background |
|---|---|---|---|---|
| Miqat | ميقات | `mihrab` | classic | Miqat signature |
| Aurora sky | الشفق القطبي | `aurora` | glass | Aurora sky |
| Ember | جمر | `ember` | classic | Dunes |
| Tea hills | تلال الشاي | `forest` | soft | Tea hills |
| Moon lake | بحيرة القمر | `midnight` | cinema | Moon lake |
| Rose | وردي | `rose` | classic | Flowing lines |
| Golden coast | الساحل الذهبي | `sand` | classic | Golden coast |
| Monsoon | أمطار موسمية | `slate` | frame | Monsoon |
| Glass | زجاج | `glass` | glass | Halo |
| Frost | صقيع | `frost` | glass | Halo |
| Cinema | سينما | `cinema` | cinema | Solid |
| Carbon | كربون | `carbon` | cinema | Solid |
| Neon | نيون | `neon` | outline | Eight-point stars |
| Blueprint | مخطط | `blueprint` | outline | Hexagon mosaic |
| Signal | إشارة | `signal` | blocks | Solid |
| Arcade | أركيد | `arcade` | blocks | Diamond tiles |
| Dusk peaks | قمم الغسق | `dusk` | classic | Dusk peaks |
| Oasis | واحة | `oasis` | soft | Whole arches |
| Brass | نحاس أصفر | `brass` | frame | Botanical scroll |
| Mosaic | فسيفساء | `mosaic` | frame | Woven lattice |

Surfaces: **classic** panels; **glass** translucent dark panels with fine
highlights; **cinema** near-black panels without a resting border; **outline**
thin accent outlines; **blocks** square blocks with accent underlines; **soft**
large rounded cards without borders; **frame** square frames with accent outlines.
Current and next prayer states stay distinct in every surface.

## Backgrounds

- Scenes: Miqat signature, Miqat quiet, and six illustrated landscapes (Dusk peaks,
  Golden coast, Moon lake, Aurora sky, Tea hills, Monsoon).
- Patterns: Whole arches, Eight-point stars, Woven lattice, Botanical scroll,
  Diamond tiles, Floral rosettes, Hexagon mosaic and Flowing lines. They are
  original linework drawing on the stars, polygons and vegetal forms described by
  [the Met](https://www.metmuseum.org/essays/geometric-patterns-in-islamic-art) and
  [the V&A](https://www.vam.ac.uk/articles/design-and-make-your-own-islamic-tile-and-printed-pattern);
  no museum images are bundled.
- Generated: Geometric lattice, Solid, Panorama, Daylight, Mountains, Dunes, Halo
  and Night sky. Ambient lighting adjusts these only.

Android keeps one decoded background, capped at 1920×1080.
`./gradlew :app:verifyApkSize`, part of `check`, fails unless the Android TV debug
APK is under 25,000,000 bytes.

## Light and dark

Every theme also has a light version. Miqat's is designed in
`shared/design/miqat-light.json`; `LightPalette` in `shared/core` derives the others,
including custom themes, keeping the hue and at least 4.5:1 text contrast. Theme files
always hold the dark palette. Phones can also follow the device. On televisions the
Adhan and clock screens stay dark.

## Android TV extras

- **Random appearance**: Off, every 15 minutes or every 30 minutes (off by
  default). Each change picks one of the 20 built-in themes and 24 backgrounds,
  avoiding the current ones, only while Home is visible. Custom themes are not
  picked.
- **App focus lighting** (off by default): a wash sampled from the focused app's
  banner or icon at 12×12, with a 280 ms transition. It follows CleanYourTV's colour
  sampling approach (MIT; [licence](CLEANYOURTV-LICENSE.txt)).

## Custom themes

Miqat Phone edits or imports a custom palette under **Appearance → Customize**.
**Make your own** starts as a copy of the theme on show. Swatches and hue
sliders set its accent and page colours, and the text colours follow to keep at least
4.5:1 contrast. On Android phones, **Edit custom colours** takes exact codes for all eight.
The phone keeps its separate background choice. Android TV has the same swatches and
hue bars, and can also import a local JSON theme over ADB. Copy a preset from `shared/design/assets/themes/`, edit it and run:

```powershell
python -S -B tools/device.py --tv 192.168.1.50:5555 theme my-theme.json
```

```json
{
  "version": 1,
  "colors": {
    "lapis-950": "#081921",
    "lapis-900": "#0B202C",
    "lapis-800": "#10313E",
    "lapis-700": "#173D49",
    "gold-400": "#8EDBD2",
    "gold-200": "#B9F0D8",
    "plaster-100": "#EFF5ED",
    "mist-400": "#B3D0D8"
  },
  "surface": "glass",
  "background": "panorama",
  "lighting": 35
}
```

`version` must be 1. The eight colours are the dark surfaces, accent, pressed
accent, and primary and secondary text; omitted colours keep the defaults and must
be opaque `#RRGGBB`. `surface` defaults to `classic`, `background` must be a known
background ID and `lighting` is 0–100. Unknown fields, files over 16 KiB and text
below 4.5:1 contrast on any surface colour (or, for glass, on the panel over white)
are rejected before saving. Choose a built-in theme to leave the custom one.
On phones, the four dark surface colours also need 4.5:1 contrast with white system controls.

## Prayer icons

Six line icons identify Fajr, Sunrise, Dhuhr, Asr, Maghrib and Isha beside their
visible names, and inherit the text colour. Friday uses Dhuhr's icon. All
platforms draw the paths from `shared/design/prayer-icons.json`.
