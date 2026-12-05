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
}
