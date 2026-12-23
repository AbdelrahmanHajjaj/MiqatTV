package tv.miqat.home;

import android.content.Context;
import android.icu.util.IslamicCalendar;

import com.batoulapps.adhan.CalculationParameters;
import com.batoulapps.adhan.Coordinates;
import com.batoulapps.adhan.Madhab;
import com.batoulapps.adhan.PrayerTimes;
import com.batoulapps.adhan.PrayerAdjustments;
import com.batoulapps.adhan.Qibla;
import com.batoulapps.adhan.data.DateComponents;
import tv.miqat.core.PrayerRules;
import tv.miqat.core.PrayerSelection;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Date;
import java.util.TimeZone;

/** One moment's view of the prayer day: the six times, which prayer is current and which is next. */
final class PrayerDay {
    static final int FAJR = 0, SUNRISE = 1, DHUHR = 2, ASR = 3, MAGHRIB = 4, ISHA = 5;

    /** Today's times, except that after Isha the Fajr slot holds tomorrow's Fajr (it is the next prayer). */
    final Date[] times = new Date[6];
    /** Index of the current prayer, or -1 before Fajr and between Sunrise and Dhuhr. */
    final int nowIndex;
    /** The next prayer, for alerts: never Sunrise, which is a marker, not a prayer. */
    final int nextIndex;
    final Date nextTime;
    /** What the countdown shows: the next prayer, or the sunrise that ends Fajr. */
    final int upcomingIndex;
    final Date upcomingTime;
    final double intervalStart;
    /** The Fajr that ends tonight's Suhoor: today's before dawn, otherwise tomorrow's. */
    final Date suhoorEnd;
    final boolean friday;
    final boolean ramadan;
    final int hijriDay, hijriMonth, hijriYear;
    final double qibla;
    final TimeZone zone;

    /** With the saved location, method, Asr school and Hijri adjustment (Miqat Settings). */
    PrayerDay(Context c, Date now) {
        this(now, Prefs.where(c), Prefs.method(c), Prefs.madhab(c), Prefs.hijriOffset(c), Prefs.prayerOffsets(c), Prefs.zoneOverride(c));
    }

    PrayerDay(Date now, Coordinates where, PrayerMethod method, Madhab madhab, int hijriOffset, int[] offsets) {
        this(now, where, method, madhab, hijriOffset, offsets, null);
    }

    PrayerDay(Date now, Coordinates where, PrayerMethod method, Madhab madhab, int hijriOffset, int[] offsets, TimeZone override) {
        zone = override == null ? TimeZone.getDefault() : override;
        CalculationParameters params = parameters(method, madhab, offsets);
        LocalDate civil = civilDate(now, zone);
        PrayerTimes today = calculate(civil, where, params);
        PrayerTimes tomorrow = calculate(civil.plusDays(1), where, params);
        PrayerTimes previous = now.before(minute(today.fajr)) ? calculate(civil.minusDays(1), where, params) : null;
        Double previousIsha = previous == null || previous.isha == null ? null : (double) minute(previous.isha).getTime();
        int shift = PrayerRules.INSTANCE.prayerDayShift(now.getTime(), civil.atStartOfDay(zone.toZoneId()).toInstant().toEpochMilli(),
            previousIsha, minute(today.fajr).getTime(), minute(tomorrow.fajr).getTime(), Reminders.CALL_WINDOW_MS);
        if (shift > 0) {
            today = tomorrow;
            tomorrow = calculate(civil.plusDays(2), where, params);
        } else if (shift < 0) {
            tomorrow = today;
            today = previous;
        }
        System.arraycopy(times(today), 0, times, 0, 6);
        Date tomorrowFajr = minute(tomorrow.fajr);
        double[] epochs = new double[6];
        for (int i = 0; i < epochs.length; i++) epochs[i] = times[i].getTime();
        PrayerSelection selected = PrayerRules.INSTANCE.select(epochs, tomorrowFajr.getTime(), now.getTime());
        nowIndex = selected.getCurrent();
        nextIndex = selected.getNext();
        // Android displays tomorrow's Fajr in this slot only after today's prayers have passed.
        if (nextIndex == FAJR && !times[FAJR].after(now)) times[FAJR] = tomorrowFajr;
        nextTime = times[nextIndex];
        upcomingIndex = PrayerRules.INSTANCE.upcoming(epochs, tomorrowFajr.getTime(), now.getTime()).getNext();
        upcomingTime = times[upcomingIndex];
        intervalStart = upcomingIndex == FAJR && upcomingTime.getTime() == epochs[FAJR]
                ? previousIsha == null ? Double.NaN : previousIsha
                : epochs[PrayerRules.INSTANCE.previousPrayer(upcomingIndex)];
        suhoorEnd = times[FAJR].after(now) ? times[FAJR] : tomorrowFajr;

        friday = civil.getDayOfWeek() == DayOfWeek.FRIDAY;
        IslamicCalendar h = hijriCalendar(zone);
        h.setTime(now);
        if (hijriOffset != 0) h.add(IslamicCalendar.DAY_OF_MONTH, hijriOffset);
        hijriDay = h.get(IslamicCalendar.DAY_OF_MONTH);
        hijriMonth = h.get(IslamicCalendar.MONTH);
        hijriYear = h.get(IslamicCalendar.YEAR);
        ramadan = hijriMonth == IslamicCalendar.RAMADAN;

        qibla = new Qibla(where).direction;
    }

    static LocalDate civilDate(Date now, TimeZone zone) {
        return LocalDate.ofEpochDay(PrayerRules.INSTANCE.civilEpochDay(now.getTime(), zone.getOffset(now.getTime()) / 1000));
    }

    static IslamicCalendar hijriCalendar(TimeZone zone) {
        IslamicCalendar calendar = new IslamicCalendar(android.icu.util.TimeZone.getTimeZone(zone.getID()));
        calendar.setCalculationType(IslamicCalendar.CalculationType.ISLAMIC_UMALQURA);
        return calendar;
    }

    private static PrayerTimes calculate(LocalDate date, Coordinates where, CalculationParameters params) {
        return new PrayerTimes(where, new DateComponents(date.getYear(), date.getMonthValue(), date.getDayOfMonth()), params);
    }

    static Date[] civilTimes(DateComponents date, Coordinates where, PrayerMethod method, Madhab madhab, int[] offsets) {
        return times(new PrayerTimes(where, date, parameters(method, madhab, offsets)));
    }

    private static CalculationParameters parameters(PrayerMethod method, Madhab madhab, int[] offsets) {
        PrayerRules.INSTANCE.validateOffsets(offsets);
        CalculationParameters params = method.getParameters();
        params.madhab = madhab;
        params.adjustments = new PrayerAdjustments(offsets[0], offsets[1], offsets[2], offsets[3], offsets[4], offsets[5]);
        return params;
    }

    private static Date[] times(PrayerTimes day) {
        return new Date[] {minute(day.fajr), minute(day.sunrise), minute(day.dhuhr), minute(day.asr), minute(day.maghrib), minute(day.isha)};
    }

    /**
     * The time on its whole minute. adhan-java keeps the milliseconds of the moment it was asked, so the same
     * prayer came out a little different on every check, and "already shown" never matched: the reminder and the
     * call kept coming back after being closed.
     */
    private static Date minute(Date d) {
        return new Date(d.getTime() / 60_000 * 60_000);
    }
}
