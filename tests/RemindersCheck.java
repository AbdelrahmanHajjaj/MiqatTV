package tv.miqat.home;

import android.content.Context;
import com.batoulapps.adhan.Coordinates;
import com.batoulapps.adhan.Madhab;
import java.time.Instant;
import java.util.Date;
import java.util.TimeZone;

public final class RemindersCheck {
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        PrefsCheck.Memory saved = new PrefsCheck.Memory();
        Context c = PrefsCheck.context(saved);
        systemMidnightIsha(c, saved);
        Date[] civil = PrayerDay.civilTimes(new com.batoulapps.adhan.data.DateComponents(2026, 11, 12), Prefs.where(c),
            Prefs.method(c), Prefs.madhab(c), new int[6]);
        for (String zone : new String[] {"840", "-720", "345"}) {
            saved.values.put(Prefs.PRAYER_ZONE, zone);
            for (int prayer : new int[] {PrayerDay.FAJR, PrayerDay.MAGHRIB, PrayerDay.ISHA}) {
                Date before = new Date(civil[prayer].getTime() - 60000);
                PrayerDay upcoming = new PrayerDay(c, before);
                check(upcoming.nextIndex == prayer && upcoming.nextTime.equals(civil[prayer]) && Reminders.dueReminder(c, upcoming, before),
                    "The reminder survives a selected-zone date rollover at " + zone);
                check(Reminders.dueCall(c, new PrayerDay(c, civil[prayer]), civil[prayer]) == prayer,
                    "The scheduled prayer survives a selected-zone date rollover at " + zone);
            }
        }
        saved.values.remove(Prefs.PRAYER_ZONE);
        Date dawn = new Date(civil[PrayerDay.SUNRISE].getTime() - 60000);
        PrayerDay fajr = new PrayerDay(c, dawn), risen = new PrayerDay(c, civil[PrayerDay.SUNRISE]);
        check(fajr.upcomingIndex == PrayerDay.SUNRISE && fajr.nextIndex == PrayerDay.DHUHR && !Reminders.dueReminder(c, fajr, dawn),
            "The countdown to sunrise never becomes a reminder");
        check(risen.upcomingIndex == PrayerDay.DHUHR && Reminders.dueCall(c, risen, civil[PrayerDay.SUNRISE]) < 0, "Sunrise never calls");
        PrayerDay day = new PrayerDay(Date.from(Instant.parse("2026-11-10T00:00:00Z")),
            new Coordinates(30.0444, 31.2357), PrayerMethod.EGYPTIAN, Madhab.SHAFI, 0, new int[6]);
        check(Prefs.adhan(c) && Prefs.announce(c) && Prefs.remindVoice(c), "Native audio defaults remain enabled");
        check(!Prefs.bell(c, 1) && Prefs.remindMinutes(c) == 15, "Native bell/lead defaults");
        check(Prefs.testPrayer(c) == PrayerDay.FAJR, "New TV test selector starts at Fajr");
        saved.values.put("test_prayer", PrayerDay.SUNRISE);
        check(Prefs.testPrayer(c) == PrayerDay.FAJR, "Sunrise cannot select an Adhan test recording");
        saved.values.put("test_prayer", PrayerDay.ISHA);
        Date testTime = day.times[Prefs.testPrayer(c)];
        check(Prefs.scheduledAlerts(c), "Existing installations keep their scheduled alerts");
        saved.values.put("bell_0", true);
        saved.values.put("bell_2", false);
        for (boolean enabled : new boolean[] {false, true}) {
            saved.values.put(Prefs.SCHEDULED_ALERTS, enabled);
            check(testTime.equals(day.times[PrayerDay.ISHA]) && Reminders.minutesLeft(testTime, Reminders.previewStart(c, testTime)) == 15,
                "Selected test prayer uses the configured reminder lead");
            check(Reminders.dueCall(c, day, day.times[0]) == (enabled ? 0 : -1), "Scheduled calls obey the master and saved bell");
            check(Reminders.dueAnnounce(c, day, day.times[2]) == (enabled ? 2 : -1), "Silent-prayer announcements obey the master");
            check(Reminders.dueReminder(c, day, new Date(day.nextTime.getTime() - 60_000)) == enabled, "Reminder cards and banners obey the master");
        }
        for (int mask = 0; mask < 64; mask++) {
            for (int i = 0; i < 6; i++) saved.values.put("bell_" + i, (mask & 1 << i) != 0);
            for (boolean adhan : new boolean[] {false, true}) for (boolean announce : new boolean[] {false, true}) {
                saved.values.put("adhan", adhan); saved.values.put("announce", announce);
                for (int i = 0; i < 6; i++) for (long delta : new long[] {-1, 0, 119999, 120000}) {
                    Date now = new Date(day.times[i].getTime() + delta);
                    boolean due = i != 1 && delta >= 0 && delta < 120000;
                    boolean bell = (mask & 1 << i) != 0;
                    check(Reminders.dueCall(c, day, now) == (due && adhan && bell ? i : -1), "Call mask/window boundary");
                    check(Reminders.dueAnnounce(c, day, now) == (due && announce && !(adhan && bell) ? i : -1), "Announcement replaces disabled adhan");
                }
            }
        }
        saved.values.put("remind", 5);
        for (long left : new long[] {-1, 0, 1, 999, 1000, 299999, 300000, 300001}) {
            Date now = new Date(day.nextTime.getTime() - left);
            check(Reminders.dueReminder(c, day, now) == (left > 0 && left <= 300000), "Reminder rounded-second boundary");
        }
        for (int disabled : new int[] {-5, 0}) {
            saved.values.put("remind", disabled);
            check(!Reminders.dueReminder(c, day, new Date(day.nextTime.getTime() - 1)), "Disabled reminders");
        }
        for (long[] sample : new long[][] {{-1,0}, {0,0}, {1,1}, {60000,1}, {60001,2}, {120000,2}}) {
            check(Reminders.minutesLeft(day.nextTime, new Date(day.nextTime.getTime() - sample[0])) == sample[1], "Ceiling minutes");
        }
    }

    private static void systemMidnightIsha(Context c, PrefsCheck.Memory saved) {
        TimeZone original = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/London"));
        saved.values.put("city", "london");
        saved.values.put("method", "EGYPTIAN");
        try {
            Date isha = Date.from(Instant.parse("2026-05-19T23:00:00Z"));
            Date before = new Date(isha.getTime() - 60_000);
            PrayerDay upcoming = new PrayerDay(c, before);
            check(upcoming.nextIndex == PrayerDay.ISHA && upcoming.nextTime.equals(isha) && Reminders.dueReminder(c, upcoming, before),
                "System-zone Isha is the next prayer before local midnight");
            Date late = new Date(isha.getTime() + 15_000);
            PrayerDay savedSettings = new PrayerDay(c, late);
            PrayerDay oldConstructor = new PrayerDay(late, Prefs.where(c), Prefs.method(c), Prefs.madhab(c), 0, new int[6]);
            check(savedSettings.times[PrayerDay.ISHA].equals(isha) && savedSettings.nowIndex == PrayerDay.ISHA
                && savedSettings.nextIndex == PrayerDay.FAJR && Reminders.dueCall(c, savedSettings, late) == PrayerDay.ISHA,
                "System-zone Isha remains due after local midnight");
            check(oldConstructor.zone.equals(savedSettings.zone) && oldConstructor.nextTime.equals(savedSettings.nextTime)
                && Reminders.dueCall(c, oldConstructor, late) == PrayerDay.ISHA,
                "Explicit city and method use the same system-zone rollover");
            saved.values.put("adhan", false);
            check(Reminders.dueAnnounce(c, savedSettings, late) == PrayerDay.ISHA, "System-zone Isha announcement survives midnight");
            Date expired = new Date(isha.getTime() + Reminders.CALL_WINDOW_MS);
            check(Reminders.dueAnnounce(c, new PrayerDay(c, expired), expired) == -1, "Midnight does not extend the delivery window");
        } finally {
            saved.values.remove("adhan");
            saved.values.remove("method");
            saved.values.remove("city");
            TimeZone.setDefault(original);
        }
    }
}
