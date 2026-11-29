# Cross-platform UI and input contract

This specifies product behavior shared by native shells. Implementation status
and priority live in [WORK.md](WORK.md); verification
facts live in [EVIDENCE.md](EVIDENCE.md). The approved Android phone design is the common presentation and editing
reference; platform renderers, OS APIs and saved preference keys remain separate.

Use [ui-contract.json](../shared/data/ui-contract.json) for new common controls,
and mark them `shared: true`. Define the shared label, value kind, visual
component, options or numeric bounds, and save behavior once. A choice can use
segments, a list picker or a carousel. The default components for toggles,
numbers and actions are switches, steppers and buttons. A disclosure opens
inline content, and the room direction editor uses a compass. Use
[shared design](DESIGN.md) for typography, colours, shapes and spacing, and
[core rules](CORE.md) for interaction policy. Every shell must
bind a shared control or declare why it is disabled. Android TV and LG use the
existing [gap declarations](UI-GAPS.md). The [phone profile](../shared/data/phone-ui-contract.json)
requires exactly one binding or disabled declaration per shared ID. A binding
can specify local placement, default and migration version. Storage aliases
preserve existing values. Disabled controls and individual choices carry a
state and reason. Add a rendered check on each supported shell.

The entire base catalog requires a binding or a reason on each platform. The
phone uses native adapters for IANA time zones and private Adhan recordings.
Its TV companion mode uses the target TV profile for controls that act on that
TV. Standalone phone-only controls such as widget configuration live in the
phone profile.

The Appearance editor uses the ordered contract rows. Presets comes first,
Customize reveals Theme and Background, and Apply theme follows the last
visible carousel. The phone also inherits the shared display size, clock,
digits, language, calculation method, six prayer adjustments, Hijri correction,
scheduled alerts, Adhan voice and volume, Radio and About definitions.
The product website
shows native phone/TV screenshots and a separate simulated TV preview. A static
screenshot is presentation evidence, not proof of a working native binding.
See [website source](../site/README.md) and [capture sources](screenshots/README.md).

## Shared responsibilities

| Contract | Shared definition | Platform binding and proof |
| --- | --- | --- |
| Screens/actions | Stable semantic IDs and action meaning | Bind an ID to the actual screen/control/handler; test activation and return target. |
| Settings | ID, section, value kind, choices/bounds, save/cancel behavior and capability requirement | Bind the existing preference reader/writer and native editor; test rendered coverage and round trips. |
| Input | Logical directions, initial/return focus, Home boundaries and modal ownership | Translate physical keys once, resolve shared targets to visible/enabled controls, then focus/activate native views. |
| Capabilities | Explicit shell implementation and OS conditions | Declare implemented, unimplemented or OS-unsupported; hide/lock unimplemented controls while retaining the universal definition and gap report. |
| Presentation | Canonical bilingual labels, tokens, exact religious text and accessible action names | Check text clipping, Arabic joining, RTL, focus visibility and actual TV picture/sound separately. |

The shared layer returns IDs/models/decisions and has no DOM, Android views,
filesystem, network or device callbacks. It does not draw screens. Shells retain
native layouts, media, scheduling and OS integration. Sharing rules must not reset
or rename a user's settings, input, theme or startup choice.

`prayer.online` is a manual, read-only comparison action. Its view identifies the
date, location, method/school and reference source; shows all six civil-day times
(today's Fajr even after Isha) and signed minute differences; and supports failure,
retry and Back with return focus. Leaving or interrupting it cancels pending work.
It never writes preferences or replaces calculated schedules/reminders. Shells
which have not implemented it must declare a gap and hide the action.

`display.size` is one global numeric control: 80–150 percent in steps of 10, default 100.
The − / + editor stays in its settings row: Left/Right adjust and save immediately
(RTL translated once). OK is not a required confirmation; Back returns to the sidebar
and retains the last valid value.
It scales app-owned text and controls together on every screen, including prayer
bars, alerts and pickers. Video content stays unscaled. Bars retain their screen
edge and fit the available width; larger sizes must keep controls and focus rings
on screen in both languages. There are no separate font or prayer-bar size settings.
`UiScale` owns the preference policy; rendering, fitting and persistence stay native.
At sizes above 110%, shells reflow and scroll content rather than shrink its text.
The Home mihrab narrows from its canonical width to a shared design minimum,
reclaiming space for prayer times and app controls while preserving text sizes.
The enlarged Home toolbar shares the header with clock/date metadata and stays
clear of the mihrab. Labels may wrap within taller controls; their shared order
and Up/Down return routes remain unchanged. Home prayer-row height/name/time
typography comes from shared design tokens at every size; this does not alter the
compact HDMI prayer bar.

## Settings sidebar

Up/Down loads the focused sidebar section immediately, retaining focus in the
sidebar. No OK press is required to preview its controls. The arrow toward the
content enters the section (Right in LTR, Left in RTL). Focus alone never saves
settings or launches an OS settings panel. Only explicit adjustments save.

## Home focus

Directions below use logical start/end. A shell translates physical Left/Right
according to RTL exactly once. Up/Down retain their meaning in either language.
Prayer information and decorative artwork are not focus stops.

- The top controls are Today/Qibla, Inputs, Radio, Network/native settings and
  launcher Settings, in that logical order.
- Home starts at the first app when available, then a recent app, then All apps.
- Within an app row, start/end move one visible enabled item and stop at the edge.
  Vertical movement enters the adjacent content row, clamping incomplete rows to
  a real item. No invisible placeholder receives focus.
- Up from the first app row enters the top controls using Android's mapping:
  first column to Radio, last column to Settings, intermediate columns to Network.
  A single-column row follows Android's first-column rule. The other top controls
  remain reachable with horizontal movement. This is the owner's explicit choice.
- Down past the final app/recent row selects All apps. Decorative distance and
  other nearby buttons must not change that target.
- Moving back up from the final actions restores the last primary app focus when
  available; with no primary apps, use Today/Qibla, matching Android.
- LG's existing Watch input action remains reachable beside All apps. It does
  not replace the downward All apps target.
- OK activates the focused control. An active alert/editor owns its keys; Home
  navigation cannot escape into the background while a modal is active.
- Returning from All apps restores Home's All apps focus. Other return-focus
  behavior must use the originating semantic action, not DOM order or coordinates.

Home Back behavior must respect the shell's OS role: Android is a system HOME
launcher; LG is an app over an embedded input. Preserve that declared lifecycle
difference rather than treating it as an accidental focus-map difference.

## All apps focus

`AllAppsNavigation` owns the five-column grid and Back → Prayer → Settings header.
Up from every column of the first app row selects Back. Logical start/end cycles
through the header in either direction, including Back to Settings; horizontal
keys never descend to apps. Header Up stays put. Down from Back enters the first
visible app; Down from Prayer/Settings enters the final column of that visible row,
clamped to an existing app. Empty grids leave header focus intact.

Grid horizontal movement stops at row edges. Up/Down enters the adjacent row,
clamping a partial final row, and stays at the final row's bottom edge. Shells
retain native scrolling, activation, hold-OK menus and Back/return behavior. The
current scroll row is an explicit input; pixels and platform keys stay outside core.
Android, LG and the browser preview bind this rule and translate RTL once.

## Settings coverage

`choiceEditor` distinguishes segmented inline choices, appearance carousels and
catalog lists. Android validates its actual Row kind against it; LG renders and
edits short choices inline, while long lists retain pickers. Explicit horizontal
adjustments and pointer selections save immediately, with RTL translated once.
Home & appearance on TV, phone and the web preview starts with Presets.
Customize reveals independent Theme and Background carousels. The preview
keeps the last chosen preset in place while either control changes. Apply theme
saves the previewed theme and background. Leaving discards an unapplied preview.
The Home layout section saves changes immediately.
Declared missing options remain missing rather than becoming placeholder segments.

Switches and segments use canonical design dimensions, typefaces, focus colors
and rings. Segments use an inset track, outlined inactive surfaces and a raised,
accent-outlined selected surface; remote focus remains distinct from selection.
Miqat is the first theme, and Miqat signature is the first/default background.
Artwork cards mark the selected option. The Android TV preview reflects the
current draft and the page uses the saved palette until Apply. Theme surface names/tokens govern corners, panel fill, edges and
typographic hierarchy; the next-prayer outline remains semantic across themes.
Visual conformance needs rendered bilingual/size/theme checks in addition to ID
coverage. Core owns editor policy, while shared design owns appearance and shells
perform native drawing. Remaining feature gaps do not justify a second design.

`shared/core` is the root contract for every control's ID, kind, label reference,
range, choices, save policy and declared platform gaps. A renderer translates this
contract into native widgets; it must not invent its own setting definition.
For numeric controls, `numberEditor`, `numberStep` and `adjustNumber` also own the
editor style, increment and validated/clamped draft transition. Android, LG and
the preview call these same rules. Standard numbers edit inline with −/+,
each valid adjustment saves immediately, including appearance. Back/leaving
preserves it; independent controls cannot reset one another. Focus returns to the originating row. Size steps by 10%, volume by
5%, and Hijri/prayer offsets/lighting by 1. The specialized room-bearing card
retains its compass behavior and shared 5° horizontal increment.

The Prayer time offsets action belongs to Reminders & adhan on TVs and the
preview, and to Prayer alerts on phones. It stays available when alerts are off.
Back returns to the alerts section.

Phone-to-TV sync uses the TV setup timeline. Each selected category has a
circular status mark, and the overall percentage measures work processed.
An item waiting for the TV's response shows activity. Recording transfers
use bytes sent for their percentage, and confirmation or failure appears on
the corresponding row. Unsupported selections give a reason.

Adhan volume uses the same bilingual label, 0–100% bounds, 5% step and
immediate-save behavior on phone, Android TV and LG. Android TV applies gain
to Miqat's Adhan player for built-in and custom recordings. It starts at 100% on
existing installs, preserving the current playback level. The phone and LG
keep their existing audio adapters and saved defaults. Older LG models set an
absolute TV level and conditionally restore the previous level. Newer supported
LG SDKs use the media-element range (0–1). The existing LG app audio level also
applies to radio and other audio it plays.

Common product concepts include location/calculation, six prayer adjustments,
Hijri correction, Qibla orientation, reminders/adhan/voices, station/resume behavior,
language/digits/clock, Home layout/prayer information/favourites, appearance and
save/cancel/reset actions. Test-alert actions and their bounded cleanup also have
stable IDs. Existing differences in defaults or option sets need explicit mappings.

OS-owned Home selection, global key interception, screensaver selection, panel-off
audio and global overlays require capabilities. App-local navigation/appearance
work cannot be excused as an OS limitation merely because it has not been ported.
The owner permits those features to remain explicitly unimplemented and hidden or
locked; initial LG policy hides them. Implemented controls must have actual working
bindings. This applies to every shell, without narrowing the universal definition.
An already static renderer needs an explicit reduced-motion policy; absence of a
toggle alone does not establish a behavioral failure or capability restriction.

## Enforcement

`shared/data/ui-contract.json` defines the Settings controls, six-offset editor,
five per-prayer adhan switches and LG test pane. Sunrise is informational, with
no adhan control or focus stop. `tools/catalogs.mjs` generates the portable `UiCatalog`; `UiContract`
checks IDs, kinds and coverage. Android Row objects tag their actual views; LG
rows/carousels expose `data-ui` and use the catalog's canonical label references.
The native `check=ui` instrumentation and LG browser suite enumerate those controls
in Arabic and English, then require every definition to be bound or declared in a
shell's gap file. See [declared gaps](UI-GAPS.md). These checks enforce control
coverage. Numeric range references reuse the core prayer/Hijri limits and shared
percentage bounds, plus room bearing 0–359°; native steppers validate their ranges and LG's editor consumes
them through its actual binding. Semantic choice values resolve canonical catalog
references during generation. Both renderers validate actual option models; native
popup lists also check their IDs/counts and LG validates the chosen offered value
before saving. Coverage aggregates countdown-position and imported-theme variants,
then requires explicit partial-option gaps. Stored keys remain platform-owned; choice IDs retain existing saved values.
Presentation ordering follows the common Miqat-first policy. The actual five switches are exercised in both languages
in each shell, including persisted values and return focus. Native room-direction
checks cover physical compass directions in RTL/LTR, wraparound, save/cancel and
return to the originating control. Clockwise remains physical Right in either
language. The unset saved bearing stays unset until confirmed. LG's absent room
editor remains an explicit gap. Other linked actions require their own conformance.

Favourite menu actions use shared Add/Remove/Move earlier/Move later/Replace/Cancel
IDs and canonical labels; the native Uninstall entry has a separate app action ID.
Native bindings preserve existing package validation and four-to-nine-slot policy.
Conformance opens real long-press menus, checks the opening release cannot select
an action, and exercises mutations, visible favourite markers, cancellation and
return focus in both languages. Replacement confines focus to available slots;
save retains the chosen slot and Back retains the original order. The Uninstall
entry is checked without activating the OS operation. A test-APK fixture supplies
a removable app; preferences are restored exactly. LG's fixed shortcuts expose
none of these editing/uninstall actions, with explicit unimplemented gaps.

The implementation must provide one portable definition, shared focus rules and
per-shell bindings. Conformance checks must:

1. Fail on unknown/duplicate IDs and any required supported setting/action without
   a binding. Enumerate the actual registered/rendered controls, not a second
   hand-maintained list claiming those controls exist.
2. Exercise value kinds/choices/bounds and immediate-save and picker-cancellation round trips without changing
   established storage keys. Preserve deliberate platform defaults.
3. Run the same focus vectors through the JVM and ES5 rules, including empty and
   partial rows, RTL mapping, optional controls and return focus.
4. Test Android/LG adapters themselves, including Home Up/Down boundaries and modal
   key ownership. A passing pure-core test does not prove its renderer uses it.
5. Expose unimplemented features in the gap report even when their controls are
   hidden. OS-unsupported declarations require a platform reason; implementation
   state cannot be invented merely to make the report look complete.

Build/host tests complement physical TV checks. None alone proves native key
interception, screen overscan, Arabic glyph painting, decoder/audio or power behavior.

Home’s full prayer card contains the Hijri date and city, alongside the existing
next-prayer name, time and remaining time. Keep the exact Quran verse without
an additional caption or divider. Other Home layouts retain a visible header
date. The next prayer has the single accent outline; past/current entries retain
readable ordinary surfaces. TV launcher controls remain reachable by the shared
remote focus map. Calendar/GPS/widgets and OS-specific notification delivery are
not inferred from visual contract conformance; see the platform guides and gaps.
