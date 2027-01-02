# Cross-platform UI and input contract

Miqat reuses control definitions and editing rules across Android phone, iPhone,
Android TV, LG and the browser preview. The phone and TV profiles describe their
respective layouts. Shells own rendering, platform APIs and preferences. Visual
values come from [shared design](DESIGN.md) and editing rules from the [core](CORE.md).

## Defining controls

Give each reusable control an ID, value kind, bilingual label reference and
save behaviour in [ui-contract.json](../shared/data/ui-contract.json). Define
its full choice domain or numeric range there. Sharing a definition alone adds
no row to a device. For every definition each target must do one of three things:

- **Present it.** Choose the section, row order, component, offered choices and
  default in the form-factor profile. A choice row may refer to the whole
  definition or give an ordered selection of semantic values.
- **Exclude it by design.** Record the ID and reason in the target's `excluded`
  array. The preview, for example, deliberately offers a subset of TV controls.
- **Declare a gap.** Give the intended control or missing choices a reason and
  the state `unimplemented` or `os-unsupported`. The gap report lists outstanding
  implementation work and platform restrictions. Design exclusions stay in the
  profile. [Declared UI gaps](UI-GAPS.md)

The [phone profile](../shared/data/phone-ui-contract.json) groups ordered rows in
`layout.sections`. Rows select their component and optional Appearance screen.
Native rows use the shell's picker or actions. A row with
`defaultSource: "storage"` takes its default from the matching `storage` binding.
Alternatively a choice row can give an offered semantic value as its own
`default`. The storage binding owns the saved default, ID, introduction version
and choice aliases. Its choice domain is independent of the menu.
Resolve common gaps and the Android phone or iPhone decisions, then remove
declared missing choice values. Local controls, actions and per-prayer fields
retain their own definitions. Preserve stored keys and values across layout
edits. A layout decision never authorizes a preference migration.

The [TV profile](../shared/data/tv-ui-contract.json) lists rows by surface.
Android TV, webOS and preview inherit them. Each target can override row fields,
replace surface ordering, and exclude rows. A row can name its live default
source or select choices conditionally. Resolve target overrides and order along
with the target's control and choice gap files. The preview records its update
limit in its [About gap file](../site/src/screens/about-update-gaps.json).
The phone's paired-TV editor has its own versioned protocol and remote-editing
policy. Its control catalog describes changes the phone can send to the TV.

## Editing

- Short choices are segmented inline; appearance catalogs use carousels; long
  catalogs use list pickers. Declared missing options stay missing.
- Standard numbers edit inline with − / +. Each valid step saves immediately; Back
  keeps the value and returns focus to the originating row. Steps: display size
  10%, Adhan volume and TV countdown panel opacity 5%, Hijri, prayer offsets and lighting
  1. The room bearing
  (0–359°) uses its compass card with a 5° horizontal step; clockwise stays physical
  Right in either language and an unset bearing stays unset until confirmed.
- Appearance starts with Dark or Light, then Themes. Customize reveals the Colours and
  Background carousels and **Make your own**. A choice recolours the whole page; Cancel
  and Apply theme appear while it is unsaved, and leaving discards it. On a TV, OK on a
  choice or Up from the first row moves to Apply theme.
  Other appearance and Home layout controls save immediately.
- Prayer time offsets belong to Reminders & adhan on TVs and the preview, and to
  Prayer alerts on the phone. They stay available when alerts are off.
- **Adhan screen** groups automatic closing, circular frame and background
  settings under Reminders on TV. On Android phones, Prayer alerts holds the
  circular frame switch. Playback uses the saved frame. LG always uses the full background.
  The version 1 remote editor keeps automatic closing under Reminders.
- Segmented choices stay in one horizontal group. Use a dedicated page for
  related controls, with Back returning to the row that opened it.
- `display.size` is one global control, 80–150% in steps of 10, default 100. It
  scales app-owned text and controls on every screen, including prayer bars, alerts
  and pickers; video is not scaled. Above 110% shells reflow and scroll rather than
  shrink text, and controls and focus rings stay on screen in both languages.
- Both phones, Android TV and LG offer Adhan volume from 0–100% in steps of 5.
  Each step saves immediately.
- `prayer.online` is a manual, read-only comparison. It shows the date, location,
  method/school and source, all six civil-day times with signed differences, and
  supports failure, retry and Back. Leaving cancels pending work. It never writes
  preferences or replaces calculated times.

## Settings sidebar

Up/Down loads the focused section immediately while focus stays in the sidebar.
The arrow toward the content enters the section (Right in LTR, Left in RTL). Focus
alone never saves settings or opens an OS panel.

## Home focus

Directions are logical start/end; shells translate physical Left/Right for RTL
exactly once. Prayer information and artwork are not focus stops.
`HomeNavigation` implements these rules.

- Home starts at the first installed favourite or, if there are none, All apps.
- The automatic dock contains Today & Qibla, favourites, Radio, Watch input
  where available, All apps and Settings. Down leaves the dock unchanged.
  Up moves to the header with city, Inputs and Network.
- In grid layouts the top controls are Today & Qibla, Inputs, Radio, Network and Settings.
- Within an app row, start/end move one item and stop at the edge. Up/Down move
  between rows, clamping incomplete rows to a real item.
- Up from the first app row: first column to Radio, last column to Settings, other
  columns to Network.
- In the grid, Down past the last app row selects All apps. Up from All apps restores
  the last app focus, or Today & Qibla when there are no apps.
- LG's Watch input action sits beside All apps and does not replace it as the Down
  target.
- An active alert or editor owns its keys. Returning from All apps restores All apps
  focus.

Android is a system HOME launcher and LG an app over an embedded input; their Back
behaviour on Home differs by design.

## All apps focus

`AllAppsNavigation` defines a five-column grid under a Back → Prayer → Settings
header. Up from any first-row column selects Back. Start/end cycle through the
header in both directions; header Up stays put. Down from Back enters the first
visible app; Down from Prayer or Settings enters the last column of that row,
clamped to an existing app. Grid moves stop at row edges and clamp partial rows.
Shells keep scrolling, activation and hold-OK menus.

## Enforcement

The catalog tools validate the definitions, ordered profiles and individual
target decisions. Unknown IDs, duplicate decisions, missing coverage, incompatible
components and undeclared choice values fail validation. The portable Kotlin
`UiCatalog` joins definitions in catalog order with TV base sections, components
and disclosure screens. `UiContract` exposes these fields and semantic value
domains to JVM and ES5 callers.

The Android phone interface requires a typed method for each presented control.
Android uses catalog 21 but writes the schema 18 values map so 0.8.1 can still read prayer settings.
The optional `motion` object holds two booleans and `look` holds the light or dark choice. The optional `weekdayAudio` object holds non-default per-day volume and length values.
Only an explicit weekday Adhan uses them. Volume −5 and length 0 inherit independently.
An explicit length replaces the older seconds cap for that occurrence. Saving in an older
app drops any optional fields it does not support and restores their defaults on upgrade. The separate installation consent flag remains authoritative.
A saved choice outside the current menu displays the row default and retains
its raw value. iPhone also reads defaults and validates saved choices from
storage. Its Swift protocol still includes typed stubs for unavailable controls.
Android builds check Java row
construction and phone settings groups. The iPhone build checks rendered SwiftUI
from the app scene against the presented iPhone controls. Removing a reachable
row or link can fail the check even if its binding still exists.

Android TV's `-e check ui` instrumentation reads the resolved Android TV profile
from its test APK. It checks collected IDs and editor types, the order of controls
on each screen, fresh defaults, and the position menu in each countdown mode. LG's ES5
validator and browser suite make the same checks against the resolved webOS
profile. Both suites exercise bounds, immediate saves, picker cancellation, focus return
and per-prayer switches. The preview has profile validation and browser tests
for selected interactions.

Storage round trips and JVM/ES5 focus vectors exercise separate contracts.
Physical key interception, overscan, glyph painting, audio and power behaviour
require hardware verification.
