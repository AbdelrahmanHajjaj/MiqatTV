# Prayer methods

Choose a calculation method in Prayer times settings. All 19 presets calculate on
the device, offline. Home, today's prayers, the screensaver, reminders and adhan
use the selected method, Asr school and per-prayer offsets.

Definitions and bilingual names are in
[`shared/data/methods.json`](../shared/data/methods.json); see [data](DATA.md) for
generation. Each definition's `aladhanId` is used only for the manual online
comparison; it changes no offline parameter.

## Rounding

Calculated times round down to the start of their minute in every preset, including
presets whose library default rounds up: 17:00:30 becomes 17:00. This applies to
displayed times, tomorrow's Fajr and alert times. Method corrections and user
offsets are applied once. Android compiles the pinned adhan-java sources with only
the minute rounding delegated to the shared core rule; JavaScript adapters request
unrounded times and apply the same rule.

These are calculated presets, not copies of official calendars. A method with an
official name can still differ from its published calendar by a minute or two
because of rounding, corrections or local conventions.

## Library presets

Egyptian General Authority of Survey, Umm al-Qura, Muslim World League,
University of Islamic Sciences (Karachi), Dubai, Kuwait, Qatar, ISNA North America,
Moonsighting Committee and Singapore use adhan-java/adhan-js parameters unchanged.

## Custom presets

Angles are degrees below the horizon. A fixed Isha interval is measured from sunset.

| Preset | Fajr | Isha |
|---|---:|---:|
| France (UOIF) | 12° | 12° |
| Turkey / Diyanet (approximate) | 18° | 17° |
| Spiritual Administration of Muslims of Russia | 16° | 15° |
| Malaysia (JAKIM) | 20° | 18° |
| Indonesia (KEMENAG) | 20° | 18° |
| Tunisia | 18° | 18° |
| Algeria | 18° | 17° |
| Morocco | 19° | 17° |
| Gulf region | 19.5° | 90 minutes |

Angles and intervals follow [AlAdhan's published method definitions](https://api.aladhan.com/v1/methods).
Turkey also applies Batoul Apps' corrections: sunrise −7, Dhuhr +5, Asr +4 and
Maghrib +7 minutes, as defined in
[adhan-js](https://github.com/batoulapps/adhan-js/blob/master/src/CalculationMethod.ts).
It is labelled approximate because it is calculated, not a downloaded Diyanet
timetable.

## Local timetables

Presets can differ from a mosque timetable, especially at high latitudes or where
seasonal adjustments are used; the library's high-latitude rules apply. Use
prayer time offsets (−30 to +30 minutes per prayer) for fixed differences. Offsets
are kept when the city or method changes.

London Unified is not offered as a method. It is a published timetable for London
and the M25 area, with observation-based conventions described by
[East London Mosque](https://www.eastlondonmosque.org.uk/prayer-times-and-calendar-explained).
