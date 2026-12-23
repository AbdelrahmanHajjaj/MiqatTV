package tv.miqat.companion;

import android.content.Context;
import android.text.format.DateFormat;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Native clock/date formatting for phone views, widgets and playback metadata. */
final class PhoneTime {
    private PhoneTime() {}

    static boolean is24Hour(Context context, PhoneStore settings) {
        return PhoneClock.is24Hour(settings.value("display.clock"),
                () -> DateFormat.is24HourFormat(context.getApplicationContext()));
    }

    static SimpleDateFormat formatter(Context context, PhoneStore settings, Locale locale) {
        SimpleDateFormat format =
                new SimpleDateFormat(is24Hour(context, settings) ? "HH:mm" : "h:mm a", locale);
        format.setTimeZone(settings.zone());
        return format;
    }

    static String hijri(PhoneStore settings, long stamp, boolean ar) {
        return hijri(settings, stamp, ar, false);
    }

    static String hijri(PhoneStore settings, long stamp, boolean ar, boolean compact) {
        android.icu.util.IslamicCalendar calendar =
                new android.icu.util.IslamicCalendar(
                        android.icu.util.TimeZone.getTimeZone(settings.zone().getID()),
                        Locale.forLanguageTag(ar ? "ar" : "en"));
        calendar.setCalculationType(
                android.icu.util.IslamicCalendar.CalculationType.ISLAMIC_UMALQURA);
        calendar.setTimeInMillis(stamp);
        calendar.add(android.icu.util.Calendar.DATE, settings.number("prayer.hijri-offset"));
        android.icu.text.DateFormat format =
                android.icu.text.DateFormat.getDateInstance(
                        compact ? android.icu.text.DateFormat.SHORT : android.icu.text.DateFormat.LONG,
                        new android.icu.util.ULocale(
                                (ar ? "ar" : "en") + "@calendar=islamic-umalqura"));
        format.setCalendar(calendar);
        return format.format(calendar.getTime());
    }

    static String at(Context context, PhoneStore settings, double stamp, boolean ar) {
        String time =
                formatter(context, settings, Locale.forLanguageTag(ar ? "ar" : "en")).format(new Date((long) stamp));
        String mode = settings.value("display.digits");
        return tv.miqat.core.DisplayText.INSTANCE.digits(
                time, mode.equals("eastern") || mode.equals("auto") && ar);
    }
}
