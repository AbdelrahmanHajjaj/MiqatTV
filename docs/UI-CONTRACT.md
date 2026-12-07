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
- The [phone profile](../shared/data/phone-ui-contract.json) gives exactly one
  binding or disabled declaration per shared ID, with its section, default,
  storage ID and choice aliases, plus phone-only controls such as widgets.
  Its TV companion mode uses the target TV's profile for controls that act on
  that TV.

Each gap has a reason. `unimplemented` tracks controls awaiting implementation.
`os-unsupported` records an OS limit, such as the absence of a system Home role.
The phone profile can use `product-hidden` for features the owner has decided to
leave out. Android and iPhone can declare separate states and reasons for a
shared control. Sharing must preserve users' saved values and storage keys.

The owner records approved changes to gap states or affected choice values in
`shared/data/ui-gap-approvals.json`.
Each entry contains the control `id`, `platform`, `decision`, `date` and
`approver`. The decision names the resulting state, `bound` when a gap closes,
or `removed` when a control with an existing gap on that platform is deleted.
A choice decision includes its state and affected values. List the literal
`shared/data/ui-gap-approvals.json` path in `.agents/owner-approval`.
The required catalog check compares the pull request with its merge base and
the merged catalog with its target branch. A change to a gap state or its
affected choice values requires a matching decision.
Owner review of the protected catalog is sufficient when only the wording of
an existing declaration changes. Splitting a common gap into separate platform
declarations records both platform decisions.
An Android action required by a native route can be hidden once that route
handles its absence. Update the required Android action list in
`tools/ui-contract.mjs` when the route no longer requires the action.
An iPhone control can be hidden once its native references to the generated
visible definition are removed.

The phones use the same choice lists for display and saved-value validation.
Catalog checks reject phone choice gaps until those lists can be supplied
separately. Minute picker labels store the Arabic and English text with each
saved value. The Android TV build derives its label arrays from those entries.
The reminder lead-time and Adhan close-time pickers require their
existing choice order while Android TV maps the labels to fixed minutes by
position. The prayer reminder preview also uses that order. To change either
list, bind the affected renderer labels to their saved values first.
The pull request check also rejects hiding or removing a previously
visible phone control when doing so would remove its saved setting, including
native settings whose defaults are defined by the app. It also checks the merged
catalog against the target branch for settings that became persistent there.
Previously accepted values of a shared phone choice require a settings migration
before they can be removed, including values stored by native controls. Renaming
a saved setting's storage key or moving it into or out of the generated settings
schema requires a migration. Android uses saved schema versions to load older
records. A generated Android storage key needs an introduction version later
than the last shipped version. Moving an existing key from a phone control to a
shared control preserves the schema when its introduction version and accepted
values still match. Changes to numeric bounds or steps must preserve all saved
values. [The storage schema](../shared/data/ui-storage-schema.json) supplies the
actual named bounds, steps and prayer keys. The system time zone source must
continue accepting the device's saved zone IDs.
Custom palettes on both phones can also store canonical backgrounds, color
roles and surfaces. Those values need their own migration before retirement,
even if an ordinary phone background setting still uses the same alias.

To retire an Android generated choice, bump the phone settings version and add
its storage key, old value, replacement and version to the
[Android choice migrations](../shared/data/android-phone-choice-migrations.json).
Android applies those entries when reading older settings, before validating the
values. The pull request check verifies the replacement is accepted, including
when an older migration leads to it. Existing migrations stay in the table.
iPhone and Android settings owned by native controls require their own migrations.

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
iPhone resource staging checks the SwiftUI expressions that render shared
controls from the app scene. Deleting a native row or link can therefore fail
the build even when its typed binding and title remain. The normal webOS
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
