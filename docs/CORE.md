# Miqat core

`shared/core` holds pure product rules, compiled from one Kotlin source to a JVM
library and ES5 JavaScript. It has no Android, DOM, filesystem, network or timer
dependency. Shells keep astronomy, calendars and time zones, persistence,
formatting, rendering, media and OS integration. A core pass does not validate a
renderer; see [testing](TESTING.md).

## Rules

All sources are in `src/commonMain/kotlin/tv/miqat/core/`.

- `PrayerRules`: validates six prayer offsets in [-30, 30] and the Hijri offset
  limit; selects the current/next prayer from six epoch-millisecond times plus
  tomorrow's Fajr without changing them. `isPrayer` accepts the five prayer
  indexes; sunrise is a marker with no alert or adhan. `upcoming` is what a
  countdown shows: the next prayer, or during Fajr the sunrise that ends it.
  Alerts must use `select`. `floorToMinute` rounds
  any finite time down to its minute, including before the epoch; shells apply it
  to every method's unrounded times (see [prayer methods](PRAYER-METHODS.md)).
- `PrayerComparison`: six signed whole-minute differences (online minus
  calculated) and the AlAdhan method lookup generated from
  `shared/data/methods.json` (`ReferenceMethods.kt`).
- `AladhanReference`: builds the reference URL from the supplied civil day,
  coordinates, method, school and high-latitude rule. Matches response metadata
  and validates reference timestamps. Shells own networking, decoding,
  timestamp conversion, local calculation and UI.
- `ReminderRules`: alert mode from prayer mode, Sunday-based weekday mask and quiet
  hours (start inclusive, end exclusive, equal endpoints cover the day); due
  call/announcement/reminder checks, LG next-event selection and delivery state.
  Shells own scheduling, claims, persistence and output.
- `LocationRules`: usable fixes need finite coordinates, accuracy 0–10,000 m and
  age 0–120,000 ms; `distanceKm` is great-circle distance.
- `QiblaRules`: degrees clockwise from true north to the Kaaba, with no bearing
  at poles or near the destination and its antipode. It also resolves relative
  room angles, octants and compass draft steps. Shells own sensors, declination
  and saving the room direction.
- `DisplayText.digits`: converts Western, Arabic-Indic and Persian digits to
  Western or Arabic-Indic output.
- `HomeNavigation` and `AllAppsNavigation`: semantic focus nodes and logical
  cardinal moves for Home (up to nine apps and five recent apps) and the
  five-column All apps grid. Shells translate RTL once; no pixels or key codes
  enter the core. Behaviour is specified in the [UI contract](UI-CONTRACT.md).
- `UiContract` reads IDs, kinds, label references, bounds and choices from the
  generated `UiCatalog`. Its section, component and Appearance screen metadata
  come from the TV base layout. Phone menus and per-target TV layouts are
  resolved separately. `numberEditor`,
  `numberStep` and `adjustNumber` define numeric editing; `choices`,
  `choiceEditor` and `validateChoices` define choice values; `validatePresented`
  and `validatePresentedChoices` check rendered controls and menus against a
  target's resolved layout; `prayerAdhanId`
  maps the five prayers to their switches; `mihrabOpacity` resolves 50–100% in
  steps of 5 (default 85).
- `UiScale`: the `display.size` policy, 80–150% in steps of 10; invalid values
  resolve to 100.
- `AppearanceDraft` and `AppearanceCarousel`: preset/theme/background draft
  transitions and carousel window start for the Appearance editor.
- `SettingChanges.conflicts`: detects settings changed since an editor's baseline,
  used by the companion settings handlers on Android TV and LG.

Edit definitions in `shared/data/ui-contract.json` and TV base layout in
`shared/data/tv-ui-contract.json`. Run `node tools/ui-contract.mjs --write` to
regenerate `UiCatalog.kt`, or `node tools/catalogs.mjs` for all native projections
and the [gap report](UI-GAPS.md). The generated Kotlin is checked in so core
builds stand alone.

## API

Java callers use `tv.miqat.core.PrayerRules.INSTANCE` (likewise for the other
objects). JavaScript exposes the same namespace under the UMD module
`tv.miqat:core`; in a browser load `kotlin-kotlin-stdlib.js` first, or use the
CommonJS entry. Numeric-array parameters are `Float64Array` for epoch milliseconds
and `Int32Array` for offsets; validate untrusted values before converting.

## Build and check

Use JDK 17 and Node 24. The build is standalone: no Android SDK, LG sources,
media or keys.

```powershell
npm.cmd --prefix shared/core ci --ignore-scripts
./gradlew.bat -p shared/core check jvmJar --no-daemon
```

On Linux/macOS use `npm` and `./gradlew`. Common tests run on JVM and Node;
`src/jvmTest` checks the Java API. `check` includes `legacyCheck`, which runs
`test-legacy.cjs`: it parses production JavaScript as ES5 (Acorn) and runs
`legacy-proof.js` in browser and CommonJS contexts with modern APIs removed.

`build.gradle.kts` pins Kotlin and overrides the compiler test tooling's glob,
minimatch, diff and serialize-javascript versions. The generated lock is `kotlin-js-store/package-lock.json`;
regenerate it rather than editing entries by hand.

Outputs (never sources): the JVM jar in `build/libs/` and production JavaScript in
`build/compileSync/js/main/productionExecutable/kotlin/`. Android TV and the phone
use the core as the `tv.miqat:core` composite build. LG and the preview call
`build-js.cjs`, which checks generated sources and compiles the production
JavaScript; the private `@miqat/core` npm package exposes it. Kotlin runtime
notices are in `assets/licenses/kotlin/`; see [third-party notices](THIRD-PARTY.md).
