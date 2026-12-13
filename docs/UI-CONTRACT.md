# Cross-platform UI and input contract

This specifies the controls and input behaviour shared by the phone, Android TV,
LG and the browser preview. Shells keep their own renderers, OS APIs and saved
preference keys. The phone design is the common presentation reference; visual
values come from [shared design](DESIGN.md) and editing rules from the
[core](CORE.md).

## Defining controls

Define a common control once in [ui-contract.json](../shared/data/ui-contract.json)
with `shared: true`: ID, section, value kind, label reference, component, choices or
numeric bounds, and save behaviour. Components are segments, a list picker or a
carousel for choices; switches, steppers and buttons for toggles, numbers and
actions; a disclosure for inline content; and a compass for the room bearing.
The base contract also orders the shared Appearance rows.

Every shell must bind each control or declare why it cannot:

- Android TV and LG declare gaps in their `ui-gaps.json` and `ui-choice-gaps.json`;
  these generate the [gap report](UI-GAPS.md).
- The TV browser preview declares its automatic installation limit in the
  [About update gaps](../site/src/screens/about-update-gaps.json).
- The [phone profile](../shared/data/phone-ui-contract.json) gives exactly one
  binding or disabled declaration per shared ID, with its section, default,
  storage ID and choice aliases, plus phone-only controls such as widgets.
  Its TV companion mode uses the target TV's profile for controls that act on
  that TV.

A gap records a reason. Use `unimplemented` for a control awaiting implementation
and `os-unsupported` for an operating system limit. Phone profiles also use
`product-hidden` when the owner chooses to hide a control that the phone could support.
Each phone platform records its own reason. Changes to gap states require owner approval.
Unimplemented controls are hidden or locked but stay in the report. A catalog entry does not implement a
control, and sharing must never reset or rename a user's saved values. OS-owned
features (Home role, global key interception, screensaver selection, panel-off
audio, global overlays) need declared capabilities; app-local features that have
not been ported are gaps, not OS limitations.

## Editing

- Short choices are segmented inline; appearance catalogs use carousels; long
  catalogs use list pickers. Declared missing options stay missing.
- Standard numbers edit inline with − / +. Each valid step saves immediately; Back
  keeps the value and returns focus to the originating row. Steps: display size
  10%, Adhan volume and Home mihrab opacity 5%, Hijri, prayer offsets and lighting
  1. The room bearing
  (0–359°) uses its compass card with a 5° horizontal step; clockwise stays physical
  Right in either language and an unset bearing stays unset until confirmed.
- Appearance starts with Presets. Customize reveals Theme and Background carousels;
  Apply theme saves the previewed pair and leaving discards an unapplied preview.
  Other appearance and Home layout controls save immediately.
- Prayer time offsets belong to Reminders & adhan on TVs and the preview, and to
  Prayer alerts on the phone. They stay available when alerts are off.
- `display.size` is one global control, 80–150% in steps of 10, default 100. It
  scales app-owned text and controls on every screen, including prayer bars, alerts
  and pickers; video is not scaled. Above 110% shells reflow and scroll rather than
  shrink text, and controls and focus rings stay on screen in both languages.
- Adhan volume is 0–100% in steps of 5 on every platform, saved immediately.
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

- Top controls, in logical order: Today & Qibla, Inputs, Radio, Network, Settings.
- Home starts at the first app, else the first recent app, else All apps.
- Within an app row, start/end move one item and stop at the edge. Up/Down move
  between rows, clamping incomplete rows to a real item.
- Up from the first app row: first column to Radio, last column to Settings, other
  columns to Network.
- Down past the last app or recent row selects All apps. Up from All apps restores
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

`tools/catalogs.mjs` generates the portable `UiCatalog`, and `UiContract` checks
IDs, kinds and coverage. The Android Java interface and iPhone Swift protocol
require one typed binding method per shared control. A generated hidden method
carries the ID, state and reason from its gap declaration. Android builds check
row construction and generated phone settings groups against Java syntax trees.
The iPhone build and the Miqat Phone CI job run `node companion/ios/check-ui.mjs`
to check the generated Swift bindings and the controls rendered from the app scene.
Deleting a native row or link can fail the build even when its typed binding and
title remain. The normal webOS
build runs the generated ES5 validator against bindings collected from the app's
renderers and checks choice coverage against the catalog and declared exceptions.

Android rows tag their real views and LG rows expose `data-ui`.
Android's `-e check ui` instrumentation and the LG browser suite
enumerate the rendered controls in Arabic and English and require every
definition to be bound or declared. They also exercise choices and bounds,
immediate saves and picker cancellation, the five per-prayer adhan switches, the
room-bearing editor and favourite menu actions, with return focus.

Conformance checks must:

1. Enumerate real rendered controls, never a second hand-written list, and fail on
   unknown or duplicate IDs or a supported control without a binding.
2. Round-trip values without changing established storage keys.
3. Run the same focus vectors through the JVM and ES5 rules.
4. Test the shell adapters themselves; a passing core test does not prove the
   renderer uses it.
5. Report unimplemented features even when hidden.

None of these checks proves native key interception, overscan, Arabic glyph
painting, audio or power behaviour on real hardware.
