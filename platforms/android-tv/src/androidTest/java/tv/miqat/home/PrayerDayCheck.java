package tv.miqat.home;

import com.batoulapps.adhan.*;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import java.util.TimeZone;

public final class PrayerDayCheck {
    private static PrayerDay day(Date now, int[] offsets) {
        return new PrayerDay(now, new Coordinates(52.2913, -1.5364),
            PrayerMethod.MUSLIM_WORLD_LEAGUE, Madhab.SHAFI, 0, offsets);
    }
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/London"));
        check(PrayerMethod.values().length == 19, "All supported presets are exposed");
        Coordinates here = new Coordinates(52.2913, -1.5364);
        for (String date : new String[] {"2026-03-29", "2026-06-21", "2026-10-25", "2026-12-21"}) {
            Date now = Date.from(LocalDate.parse(date).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant());
            for (PrayerMethod method : PrayerMethod.values()) {
                PrayerDay result = new PrayerDay(now, here, method, Madhab.SHAFI, 0, new int[6]);
                for (Date time : result.times) check(time != null && Math.abs(time.getTime() - now.getTime()) < 36 * 3_600_000L,
                    method + " returns finite nearby times on " + date);
                int[] adjust = {1, -2, 3, 1, 2, 4};
                PrayerDay shifted = new PrayerDay(now, here, method, Madhab.SHAFI, 0, adjust);
                for (int i = 0; i < 6; i++) check(shifted.times[i].getTime() - result.times[i].getTime() == adjust[i] * 60_000L,
                    method + " preserves per-prayer offsets");
            }
            for (CalculationMethod old : CalculationMethod.values()) {
                if (old == CalculationMethod.OTHER) continue;
                PrayerTimes expected = new PrayerTimes(here, com.batoulapps.adhan.data.DateComponents.from(now), old.getParameters());
                PrayerDay actual = new PrayerDay(now, here, PrayerMethod.valueOf(old.name()), Madhab.SHAFI, 0, new int[6]);
                Date[] times = {expected.fajr, expected.sunrise, expected.dhuhr, expected.asr, expected.maghrib, expected.isha};
                for (int i = 0; i < 6; i++) check(actual.times[i].getTime() == times[i].getTime() / 60_000 * 60_000,
                    old + " existing times must not change");
            }
        }
        Date winter = Date.from(LocalDate.parse("2026-12-21").atStartOfDay(ZoneId.systemDefault()).toInstant());
        PrayerDay france = new PrayerDay(winter, here, PrayerMethod.FRANCE, Madhab.SHAFI, 0, new int[6]);
        PrayerDay mwl = day(winter, new int[6]);
        check(france.times[0].after(mwl.times[0]) && france.times[5].before(mwl.times[5]), "France's 12-degree twilight changes both times");
        PrayerDay gulf = new PrayerDay(winter, here, PrayerMethod.GULF, Madhab.SHAFI, 0, new int[6]);
        check(gulf.times[5].getTime() - gulf.times[4].getTime() == 90 * 60_000, "Gulf Isha follows Maghrib by 90 minutes");
        PrayerDay turkey = new PrayerDay(winter, here, PrayerMethod.TURKEY, Madhab.SHAFI, 0, new int[6]);
        check(turkey.times[1].getTime() - mwl.times[1].getTime() == -7 * 60_000, "Turkey sunrise adjustment");
        check(turkey.times[4].getTime() - mwl.times[4].getTime() == 7 * 60_000, "Turkey Maghrib adjustment");
        CalculationParameters modified = PrayerMethod.TURKEY.getParameters();
        modified.methodAdjustments.sunrise = 99;
        check(PrayerMethod.TURKEY.getParameters().methodAdjustments.sunrise == -7, "Method corrections are independent per calculation");
        int[] offsets = {3, -1, 2, 4, -2, 5};
        for (String date : new String[] {"2026-03-29", "2026-06-21", "2026-10-25", "2026-12-21"}) {
            Date noon = Date.from(LocalDate.parse(date).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant());
            PrayerDay plain = day(noon, new int[6]), shifted = day(noon, offsets);
            for (int i = 0; i < 6; i++) {
                check(shifted.times[i].getTime() - plain.times[i].getTime() == offsets[i] * 60_000L,
                    date + " offset for prayer " + i);
            }
            Date nearFajr = new Date(plain.times[0].getTime() + 60_000);
            check(day(nearFajr, new int[6]).nextIndex != PrayerDay.FAJR, "Original Fajr has passed");
            check(day(nearFajr, offsets).nextIndex == PrayerDay.FAJR, "Offset must move the countdown boundary");
            Date afterIsha = new Date(shifted.times[PrayerDay.ISHA].getTime() + 60_000);
            plain = day(afterIsha, new int[6]);
            shifted = day(afterIsha, offsets);
            // At UK midsummer this method's Isha is after midnight; Fajr may already have passed too.
            check(shifted.nextIndex == plain.nextIndex, "Same next prayer after both adjusted times");
            check(shifted.nextTime.getTime() - plain.nextTime.getTime() == offsets[plain.nextIndex] * 60_000L, "Next prayer offset");
            check(shifted.suhoorEnd.getTime() - plain.suhoorEnd.getTime() == 3 * 60_000L, "Suhoor uses adjusted Fajr");
            if (!date.equals("2026-06-21")) check(shifted.nextIndex == PrayerDay.FAJR, "Tomorrow Fajr is next");
        }
        try { day(new Date(), new int[5]); throw new AssertionError("Bad length accepted"); }
        catch (IllegalArgumentException expected) {}
        try { day(new Date(), new int[] {31,0,0,0,0,0}); throw new AssertionError("Bad range accepted"); }
        catch (IllegalArgumentException expected) {}
        for (int invalid : new int[] {Integer.MIN_VALUE, Integer.MAX_VALUE}) {
            try { day(new Date(), new int[] {invalid,0,0,0,0,0}); throw new AssertionError("Extreme offset accepted"); }
            catch (IllegalArgumentException expected) {}
        }
        PrayerDay morning = day(winter, new int[6]);
        int[] beforeCurrent = {-1, 0, -1, 2, 3, 4}, atCurrent = {0, -1, 2, 3, 4, 5};
        int[] beforeNext = {0, 2, 2, 3, 4, 5}, atNext = {2, 2, 3, 4, 5, 0};
        for (int i = 0; i < 6; i++) {
            Date boundary = morning.times[i];
            PrayerDay before = day(new Date(boundary.getTime() - 1), new int[6]);
            PrayerDay at = day(boundary, new int[6]);
            check(before.nowIndex == beforeCurrent[i] && at.nowIndex == atCurrent[i], "Current prayer boundary " + i);
            check(before.nextIndex == beforeNext[i] && at.nextIndex == atNext[i], "Next prayer boundary " + i);
            check(at.upcomingIndex == (i + 1) % 6 && at.upcomingTime.equals(at.times[at.upcomingIndex]), "Countdown boundary " + i);
            check(before.times[0].equals(morning.times[0]), "Keep today's Fajr before Isha");
            if (i < PrayerDay.ISHA) check(at.times[0].equals(morning.times[0]), "Keep today's Fajr at boundary " + i);
            else check(at.times[0].equals(at.nextTime) && at.nextTime.after(boundary), "Only after Isha display tomorrow's Fajr");
        }
        PrayerDay afterIsha = day(morning.times[PrayerDay.ISHA], new int[6]);
        PrayerDay atFajr = day(morning.times[PrayerDay.FAJR], new int[6]);
        check(morning.suhoorEnd.equals(morning.times[0]), "Before dawn Suhoor ends at today's Fajr");
        check(atFajr.suhoorEnd.equals(afterIsha.nextTime), "At Fajr Suhoor rolls to tomorrow without changing today's row");
        for (String zone : new String[] {"Europe/London", "Africa/Cairo"}) {
            TimeZone displayZone = TimeZone.getTimeZone(zone);
            Coordinates location = zone.equals("Europe/London") ? here : new Coordinates(30.0444, 31.2357);
            for (String date : new String[] {"2026-03-28", "2026-03-29", "2026-04-23", "2026-04-24", "2026-10-24", "2026-10-25", "2026-10-29", "2026-10-30", "2026-12-31"}) {
                LocalDate civilDay = LocalDate.parse(date);
                Date noon = Date.from(civilDay.atTime(12, 0).atZone(displayZone.toZoneId()).toInstant());
                PrayerDay today = new PrayerDay(noon, location, PrayerMethod.EGYPTIAN, Madhab.SHAFI, 0, offsets, displayZone);
                PrayerDay after = new PrayerDay(new Date(today.times[5].getTime() + 1), location, PrayerMethod.EGYPTIAN, Madhab.SHAFI, 0, offsets, displayZone);
                Date nextNoon = Date.from(civilDay.plusDays(1).atTime(12, 0).atZone(displayZone.toZoneId()).toInstant());
                PrayerDay tomorrow = new PrayerDay(nextNoon, location, PrayerMethod.EGYPTIAN, Madhab.SHAFI, 0, offsets, displayZone);
                check(after.nextIndex == PrayerDay.FAJR && after.nextTime.equals(tomorrow.times[0]), zone + date + " calendar-day rollover");
                check(after.suhoorEnd.equals(tomorrow.times[0]), "Suhoor rolls with the calendar, including DST");
            }
        }
        try {
            new PrayerDay(winter, new Coordinates(90, 0), PrayerMethod.EGYPTIAN, Madhab.SHAFI, 0, new int[6]);
            throw new AssertionError("Unavailable polar times returned a usable prayer day");
        } catch (RuntimeException expected) { /* Existing native engine supplies nulls; no selectable day is returned. */ }
    }
}
