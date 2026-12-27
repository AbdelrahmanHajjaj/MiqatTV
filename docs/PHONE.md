# Miqat on Android phones

Miqat runs on Android 8 or later. Prayer times and the city catalog work offline.
[Download the Android app](https://github.com/AbdelrahmanHajjaj/MiqatTV/releases/latest) · [Build from source](BUILD.md#android-phone) · [Screenshots](screenshots/README.md)

To replace a debug-signed build, uninstall it first. Uninstalling clears local
settings and imported audio. Updates signed with the same key keep your data.

## Home

The prayer table adapts to the available height above the navigation bar.
On a shorter screen or with larger text, swipe up on the timer or prayer list
to see the remaining rows. The bottom bar stays on every
page, with **Prayer** in the centre. Widgets and Quran Radio open from the top of Home.

## Location

Allow location access or choose a country and city. Confirm the location, then
allow notifications if you want alerts. You can skip setup and resume it from Home.

Under **Settings → Location & calculation**, the location icon retries detection and **Advanced** takes
coordinates and a timezone. Prayer times use your coordinates. Choose **City
default** under **Calculation method** to follow the selected city's recommendation.
Manual coordinates keep the last associated city. Review the Asr school and offsets
when you move. Some polar prayer times may be unavailable.

**Automatic location** updates the location while Miqat is closed. It needs
background permission (**Allow all the time**); approximate access works. Android
may delay updates to save battery. Choosing a city or coordinates manually turns
it off. After a force stop, reopen Miqat to resume updates.

## Home and Hijri calendar

Home shows today's timetable and a countdown to the next prayer; the ring empties
as the prayer approaches. After Fajr it counts to sunrise, when Fajr ends. Tap the city for location settings or its icon to update
your location. Open the Hijri calendar from the bottom bar or the date; swipe to
change months or days. Browsing does not change scheduled alerts.

The calendar marks Ramadan, Eid, the Hajj days and other observances. Home shows
today's observance or the next one within three days. Dates use Umm al-Qura, your
prayer timezone and your Hijri adjustment. **Settings → Location & calculation →
Start of week** (default Saturday) sets the first day for the calendar and weekday rules.

## Prayer alerts

Tap a prayer and choose **Adhan**, **Short tone** or **Silent**, with vibration
and weekdays set separately. Turning a prayer off keeps its choices. Sunrise is
display-only and has no alert. Weekday overrides change sound and vibration for one prayer.

**Settings → Prayer alerts → Prayer time offsets** lists the adjustment for all six
times; each prayer's page also has its adjustment and before/after reminders. Changes save
immediately and preview today's adjusted time. A quiet-hours rule from an older
version still applies.

**Pause other media for Adhan** (off by default) asks the current media player to
pause when a scheduled Adhan starts.

## Fasting reminders

Under **Settings → Fasting reminders**, all three reminders start off:

- Day before: default 8:00 PM in your prayer timezone.
- Suhoor: 5–120 minutes before Fajr, default 30.
- Iftar: at Maghrib.

Ramadan is selected by default; you can add Ashura, Arafah, the White Days, and
Mondays and Thursdays. Overlapping days send one reminder of each type. 1 Shawwal
and 10–13 Dhul-Hijjah are excluded. Fasting reminders use their own notification
channel, independent of prayer alerts.
[Fasting times](https://www.dar-alifta.org/en/fatwa/details/8075/the-beginning-of-the-fasting-hours) · [Fasting exclusions](https://www.dar-alifta.org/en/fatwa/details/6288/fasting-on-the-days-of-tashreeq)

## Voices, volume and length

Choose a built-in voice or **Choose audio from device** to import and name a
recording (audio only, at most 20 MB and 10 minutes). **Listen** plays a voice and
**Apply** saves it. **Remove** deletes Miqat's copy and restores the default for
prayers that used it. Fajr has its own default. A failed import keeps the old selection.

**Adhan volume** is a percentage of the media stream maximum; **Use alarm sound**
uses the alarm stream instead. Miqat restores temporary volume changes afterwards
and keeps manual adjustments. Zero plays silently. Short tones use the
notification channel.

Length is 5–100% of the recording. **Test Adhan** and **Test notification** start
a 30-second countdown you can cancel. Without exact-alarm access, Android may
deliver them late.

## Playback and permissions

Scheduled Adhan plays while Miqat is closed or the screen is off. Tap the playback
band on Home or the notification for controls, and use **Stop** or dismiss the
notification. Starting media in another app does not end it.

**Show adhan screen** opens the Adhan screen when it starts; **Allow adhan on the
lock screen** shows it over the lock screen. Tap **Stop Adhan and close** to end playback.
**Stop with volume keys on adhan screen** is optional.

Allow notifications for alerts. On Android 12, grant exact timing under **Device
health**; without it delivery is approximate. Channel settings, Do Not
Disturb and battery limits still apply. Miqat reschedules after restart, update or
time changes, and skips alerts more than two minutes late.

## Quran Radio

Open the radio icon on Home, pick a station and tap **Play**. The same button
stops it, and Play always joins the live broadcast. Radio needs the internet and
keeps playing while locked. Control it from Android's media player.
If **Station unavailable** appears, tap **Play** to retry. Adhan pauses radio.

## Qibla

Qibla needs precise location and uses your current position, not the prayer city.
Keep the phone level and away from metal. Without a compass sensor, use the shown
bearing from true north. **Map** loads OpenStreetMap with the route to the Kaaba;
OpenStreetMap receives your IP address and the area you view.

## Home-screen widgets

Add widgets from the widgets icon on Home, **Settings → Home-screen widgets** or the
launcher. Choose one of six types; each shows its shape and starting size. Resize a
widget to any size and it adapts: text and icons grow, and the day becomes a list,
two columns or a row. A stretched **Circle** (**Countdown circle** in the launcher)
shows the day beside or below it. Below Android 12, icons keep their size. **Customize**
sets each widget's theme, brightness (match app, light or dark), background, dates and
text size (100% or 120%). **Circle** and **Two prayers** each have a **Counterclockwise
countdown ring** switch under **Customize**, independent of Home and other widgets.
Tap a widget to open Miqat. If a launcher keeps an old size
limit, remove and re-add the widget.

The countdown ticks every second. While the phone is awake the ring redraws every
ten minutes and the widget refreshes at each prayer. Android can delay updates
while idle; after a force stop, open Miqat to resume them.

## Appearance

**Settings → Appearance** sets **Light or dark**, the palette, background, Home layout
and motion. **Follow phone** switches with Android's dark theme. The Adhan screen, radio
artwork and the sky behind the countdown stay dark.
**Settings → Display & language** sets the language, text size (80–150%), clock
format, digits and **Reduce motion**, and opens the clock screen.
Under **Appearance → Customize**, select **Custom** to edit the palette or **Import theme file**
to choose an existing Miqat JSON theme. **Apply theme** saves the preview. The
palette stays on the phone when you sync settings with a TV.

## Settings files

In **Settings → Settings files**, choose the categories to export or share as
a JSON file. On the receiving phone, choose **Import settings**, open the file
and check the categories you want. Review the values and tap **Overwrite**
to apply them. Unchecked categories stay unchanged. On Android, importing an
Adhan length as a percentage replaces an older playback limit in seconds
unless the file also specifies that limit. The confirmation shows any limit
that will be removed. Location, permissions, automatic updates, custom files
and paired TVs stay on the original phone.

## TV

The **TV** tab has **Pair a TV**, **Set up my TV** and your paired TVs. Tap a TV to
change its settings, use the remote (Home, inputs, Quran Radio, Adhan test) or
**Check for updates**. **Update TV now** makes an Android TV update itself;
**Install from this phone** and **Save APK for USB** are there when it cannot. [TV installation and pairing](../companion/README.md)

In a TV's **Settings → Sync settings**, choose what to copy and select **Sync
now**. Choices are saved per TV. Supported items include the prayer city,
calculation method, Asr school, Hijri adjustment, time adjustments, Adhan,
appearance, language, clock, display and radio station. A phone location saved
as custom coordinates leaves the TV's city unchanged. Each item shows its result.

**Custom Adhan recordings** (Android TV only, off by default) sends the active
general and Fajr recordings.

## Storage and updates

**Reset phone prayer settings** clears prayer and appearance preferences and turns
off alerts; imported recordings and paired TVs stay. Miqat data is excluded from
Android backup and device transfer.

**Settings → About Miqat** shows the version, the changelog and a GitHub feedback
link (sign-in required). **Check for updates** downloads and verifies a newer APK
in the background after you select **Download and install**.
Enable **Install updates automatically** to check on opening and every six hours, and install
newer releases. If you previously enabled automatic checks, turn this setting
on to allow installation. Android can delay scheduled work until the phone is idle and online.
Miqat waits for radio and prayer audio to stop and checks again that the phone
is inactive before committing an automatic install. You can still start an
update manually while using the phone. Android may require confirmation or
a Google Play Protect scan, including when updating an existing installation. With notifications enabled, one quiet notification
shows the target version during the update and confirms the installed version
when it finishes. The changelog stays in About. If Android needs
approval, open the update notification or **Check for updates** in About.
Manual downloads continue after Back. A manual update can open Android's
approval screen or offer a retry when you return.
