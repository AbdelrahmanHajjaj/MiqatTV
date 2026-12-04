# Miqat artwork

The identity uses Arabic calligraphy inside the mihrab, with Miqat in the base and
TV below. The app icon uses the Arabic word alone.

- `miqat-tv-logo-master.png`: selected raster wordmark.
- `miqat-tv-icon-source.png`: square icon master.
- `miqat-tv-splash-source.png`, `miqat-tv-splash-1920x1080.png`: splash source and full-HD splash.
- `miqat-tv-icon-{32,48,80,130,256,512,1024}.png`: size exports.
- `miqat-tv-selected-concept.png`, `icon-size-review.png`: the selected concept and a
  desktop size comparison.
- `manifest.json`: dimensions, hashes and generation provenance.

Run `node site/scripts/splash.mjs` from the repository root to regenerate the
runtime icons, splash, Android TV banner, iOS icon and preview artwork together.
`export.ps1 -Master <png> -Icon <png> -Splash <png>` recreates the source variants,
size exports, size review image and manifest.

Keep the selected lettering intact. These are raster masters with slight tonal
variation; there is no vector calligraphy master or Android adaptive-icon layer.
See [design sources](../../../../docs/DESIGN.md).

The pairing QR mark [`../../assets/qr-mark.png`](../../assets/qr-mark.png) is a
transparent derivative of the selected icon; the masters are unchanged.
