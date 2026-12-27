package tv.miqat.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.format.DateFormat;
import android.util.Log;

import com.batoulapps.adhan.Coordinates;
import com.batoulapps.adhan.Madhab;

import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.TimeZone;

import tv.miqat.core.PrayerRules;
import tv.miqat.core.UiContract;
import tv.miqat.core.UiScale;

/**
 * Miqat's own settings (SharedPreferences "miqat"), read by every screen and the screensaver.
 * Language and digits live in {@link Screen#loadText}; the room direction in {@link
 * Screen#facing()}.
 */
final class Prefs {
    static final String DOCK_TIMEOUT = "dock_timeout";

    static int dockTimeout(Context c) {
        return UiContract.INSTANCE.dockTimeoutSeconds(of(c).getString(DOCK_TIMEOUT, "0"));
    }

    private Prefs() {}

    static SharedPreferences of(Context c) {
        return c.getSharedPreferences("miqat", Context.MODE_PRIVATE);
    }

    static final String PRAYER_ZONE = "prayer_zone";

    static String zoneChoice(Context c) {
        return PrayerRules.INSTANCE.zoneChoice(of(c).getString(PRAYER_ZONE, "system"));
    }

    static TimeZone zone(Context c) {
        TimeZone override = zoneOverride(c);
        return override == null ? TimeZone.getDefault() : override;
    }

    static TimeZone zoneOverride(Context c) {
        String choice = zoneChoice(c);
        if ("system".equals(choice)) return null;
        ZoneOffset offset = ZoneOffset.ofTotalSeconds(Integer.parseInt(choice) * 60);
        return TimeZone.getTimeZone(ZoneId.ofOffset("GMT", offset));
    }

    // ---------------------------------------------------------------- location

    static final class City {
        final String id, ar, en, countryAr, countryEn;
        final double lat, lng;

        /** The method that city's mosques follow; picked for it when the city changes. */
        final PrayerMethod method;

        /** The Asr school most of its mosques follow, also picked when the city changes. */
        final Madhab madhab;

        City(
                String id,
                String ar,
                String en,
                String countryAr,
                String countryEn,
                double lat,
                double lng,
                PrayerMethod method) {
            this(id, ar, en, countryAr, countryEn, lat, lng, method, Madhab.SHAFI);
        }

        City(
                String id,
                String ar,
                String en,
                String countryAr,
                String countryEn,
                double lat,
                double lng,
                PrayerMethod method,
                Madhab madhab) {
            this.id = id;
            this.ar = ar;
            this.en = en;
            this.countryAr = countryAr;
            this.countryEn = countryEn;
            this.lat = lat;
            this.lng = lng;
            this.method = method;
            this.madhab = madhab;
        }
    }

    static final City[] CITIES = CityCatalog.CITIES;

    static int cityIndex(Context c) {
        String id = of(c).getString("city", "cairo");
        for (int i = 0; i < CITIES.length; i++) if (CITIES[i].id.equals(id)) return i;
        return 0;
    }

    static City city(Context c) {
        return CITIES[cityIndex(c)];
    }

    /**
     * A new city also takes that city's usual method and Asr school; their rows can still override
     * them after.
     */
    static void setCity(Context c, int index) {
        City city = CITIES[index];
        SharedPreferences prefs = of(c);
        if (city.id.equals(prefs.getString("city", "cairo"))) return;
        SharedPreferences.Editor save = prefs.edit()
                .putString("city", city.id)
                .putString("madhab", city.madhab == Madhab.HANAFI ? "hanafi" : "shafi");
        applyMethod(save, PrayerRules.INSTANCE.methodAfterCitySelection(methodChoice(c), city.method.name()));
        save.apply();
    }

    /**
     * Location's first step: each region's countries (English names, as in {@link #CITIES}), in the
     * order of {@link Text#regions()}. Every country in CITIES must be in exactly one region, or
     * its cities can't be picked.
     */
    static final String[][] REGIONS = CityCatalog.REGIONS;

    /** The region (index into {@link #REGIONS}) a city's country is in; -1 if it is in none. */
    static int region(City city) {
        for (int r = 0; r < REGIONS.length; r++)
            for (String n : REGIONS[r]) if (n.equals(city.countryEn)) return r;
        return -1;
    }

    static Coordinates where(Context c) {
        City city = city(c);
        return new Coordinates(city.lat, city.lng);
    }

    static final int MAX_PRAYER_OFFSET = PrayerRules.MAX_OFFSET_MINUTES;
    static final int MAX_HIJRI_OFFSET = PrayerRules.MAX_HIJRI_OFFSET_DAYS;

    static int prayerOffset(Context c, int prayer) {
        return PrayerRules.INSTANCE.normalizeOffset(of(c).getInt("prayer_offset_" + prayer, 0));
    }

    static void setPrayerOffset(Context c, int prayer, int minutes) {
        if (prayer < 0 || prayer >= 6 || Math.abs((long) minutes) > MAX_PRAYER_OFFSET)
            throw new IllegalArgumentException("Invalid prayer offset");
        of(c).edit().putInt("prayer_offset_" + prayer, minutes).apply();
    }

    static void resetPrayerOffsets(Context c) {
        SharedPreferences.Editor editor = of(c).edit();
        for (int prayer = 0; prayer < 6; prayer++) editor.putInt("prayer_offset_" + prayer, 0);
        editor.apply();
    }

    static int[] prayerOffsets(Context c) {
        int[] offsets = new int[6];
        for (int i = 0; i < offsets.length; i++) offsets[i] = prayerOffset(c, i);
        return offsets;
    }

    // ---------------------------------------------------------------- calculation

    static String methodChoice(Context c) {
        return PrayerRules.INSTANCE.methodChoice(of(c).getString("method", null));
    }

    static PrayerMethod method(Context c) {
        return PrayerMethod.valueOf(PrayerRules.INSTANCE.effectiveMethod(of(c).getString("method", null), city(c).method.name()));
    }

    static void setMethod(Context c, String choice) {
        SharedPreferences.Editor save = of(c).edit();
        applyMethod(save, choice);
        save.apply();
    }

    static void applyMethod(SharedPreferences.Editor save, String choice) {
        save.putString("method", PrayerRules.CITY_DEFAULT_METHOD.equals(choice) ? null : PrayerMethod.valueOf(choice).name());
    }

    static Madhab madhab(Context c) {
        return "hanafi".equals(of(c).getString("madhab", "shafi")) ? Madhab.HANAFI : Madhab.SHAFI;
    }

    static void setMadhab(Context c, Madhab m) {
        of(c).edit().putString("madhab", m == Madhab.HANAFI ? "hanafi" : "shafi").apply();
    }

    /**
     * Days added to the computed Hijri date, for when the local moon sighting differs: −2 to +2.
     */
    static int hijriOffset(Context c) {
        return of(c).getInt("hijri_offset", 0);
    }

    static void setHijriOffset(Context c, int days) {
        of(c).edit()
                .putInt(
                        "hijri_offset",
                        Math.max(-MAX_HIJRI_OFFSET, Math.min(MAX_HIJRI_OFFSET, days)))
                .apply();
    }

    // ---------------------------------------------------------------- reminders

    static final String SCHEDULED_ALERTS = "scheduled_alerts";

    static boolean scheduledAlerts(Context c) {
        return of(c).getBoolean(SCHEDULED_ALERTS, true);
    }

    /** Minutes before each prayer to show the reminder; 0 is off. */
    static int remindMinutes(Context c) {
        return of(c).getInt("remind", 15);
    }

    static void setRemindMinutes(Context c, int minutes) {
        of(c).edit().putInt("remind", minutes).apply();
    }

    /** Say «اقترب موعد صلاة …» with the reminder card or banner (Announce, on by default). */
    static boolean remindVoice(Context c) {
        return of(c).getBoolean("remind_voice", true);
    }

    static void setRemindVoice(Context c, boolean on) {
        of(c).edit().putBoolean("remind_voice", on).apply();
    }

    /**
     * Say «حان الآن موعد صلاة …» when a prayer's time begins with its adhan off (Announce, on by
     * default).
     */
    static boolean announce(Context c) {
        return of(c).getBoolean("announce", true);
    }

    static void setAnnounce(Context c, boolean on) {
        of(c).edit().putBoolean("announce", on).apply();
    }

    /**
     * When the call screen closes by itself: 1, 5 or 10 minutes after it opens ({@link
     * Tokens#MOTION_CALL_AUTO_DISMISS_MS} by default), or 0 when the adhan ends.
     */
    static int callCloseMinutes(Context c) {
        return of(c).getInt("call_close", (int) (Tokens.MOTION_CALL_AUTO_DISMISS_MS / 60_000));
    }

    static void setCallCloseMinutes(Context c, int minutes) {
        of(c).edit().putInt("call_close", minutes).apply();
    }

    /** The adhan as a whole; each prayer's bell (Prayer day) still applies under it. */
    static boolean adhan(Context c) {
        return of(c).getBoolean("adhan", true);
    }

    static void setAdhan(Context c, boolean on) {
        of(c).edit().putBoolean("adhan", on).apply();
    }

    static final String ADHAN_PAUSE_MEDIA = "adhan_pause_media";

    static boolean pauseMediaForAdhan(Context c) {
        return of(c).getBoolean(ADHAN_PAUSE_MEDIA, false);
    }

    static final String ADHAN_VOLUME = "adhan_volume";

    static int adhanVolume(Context c) {
        return of(c).getInt(ADHAN_VOLUME, tv.miqat.core.UiContract.INSTANCE.maximum("reminders.volume"));
    }

    /**
     * Each prayer's own adhan bell (Prayer day); on by default except Sunrise, which has no adhan.
     */
    static boolean bell(Context c, int prayer) {
        return of(c).getBoolean("bell_" + prayer, prayer != PrayerDay.SUNRISE);
    }

    /**
     * The recording (Adhans id) for every prayer but Fajr, and the one for Fajr, whose adhan has
     * its own line.
     */
    static String voice(Context c, boolean fajr) {
        String selected =
                of(c).getString(fajr ? "voice_fajr" : "voice", fajr ? "chebae_fajr" : "almalki");
        return "alafasy".equals(selected) ? (fajr ? "chebae_fajr" : "almalki") : selected;
    }

    static void setVoice(Context c, boolean fajr, String id) {
        of(c).edit().putString(fajr ? "voice_fajr" : "voice", id).apply();
    }

    // ---------------------------------------------------------------- radio

    /** After the adhan paused the radio: true resumes it (the default), false leaves it off. */
    static boolean radioResume(Context c) {
        return of(c).getBoolean("radio_resume", true);
    }

    static void setRadioResume(Context c, boolean on) {
        of(c).edit().putBoolean("radio_resume", on).apply();
    }

    /**
     * Minutes of screensaver before the screen goes dark while the radio plays: 0 at once (the
     * default), -1 never.
     */
    static int radioScreenOff(Context c) {
        return of(c).getInt("radio_dark", 0);
    }

    static void setRadioScreenOff(Context c, int minutes) {
        of(c).edit().putInt("radio_dark", minutes).apply();
    }

    // ---------------------------------------------------------------- display

    static int testPrayer(Context c) {
        int prayer = of(c).getInt("test_prayer", PrayerDay.FAJR);
        return PrayerRules.INSTANCE.isPrayer(prayer) ? prayer : PrayerDay.FAJR;
    }

    static String digits(Context c) {
        return tv.miqat.core.DisplayText.INSTANCE.digitChoice(of(c).getString("digits", "auto"));
    }

    /** New installations use 12-hour time; explicit system and 24-hour choices remain supported. */
    static String clock(Context c) {
        return of(c).getString("clock", "12");
    }

    static boolean clock24(Context c) {
        String s = clock(c);
        return "system".equals(s) ? DateFormat.is24HourFormat(c) : "24".equals(s);
    }

    /**
     * Everything a built screen depends on; a screen whose key changed while it was away rebuilds.
     */
    static boolean quickLabels(Context c) {
        return of(c).getBoolean("quick_labels", false);
    }

    static int uiScale(Context c) {
        try {
            return UiScale.INSTANCE.percent(of(c).getInt("ui_scale", UiScale.DEFAULT_PERCENT));
        } catch (ClassCastException failure) {
            Log.w("MiqatPrefs", "Saved interface scale is invalid", failure);
            return UiScale.DEFAULT_PERCENT;
        }
    }

    static void setUiScale(Context c, int value) {
        if (UiScale.INSTANCE.percent(value) != value)
            throw new IllegalArgumentException("Invalid UI size");
        of(c).edit().putInt("ui_scale", value).apply();
    }

    static boolean classicHome(Context c) {
        return "classic".equals(of(c).getString("home_layout", "two_rows"));
    }

    static boolean counterclockwise(Context c) {
        return of(c).getBoolean("counterclockwise", false);
    }

    static int mihrabOpacity(Context c) {
        return tv.miqat.core.UiContract.INSTANCE.mihrabOpacity(
                of(c).getInt("mihrab_opacity", tv.miqat.core.UiContract.MIHRAB_OPACITY_DEFAULT));
    }

    static int homeCountdown(Context c) {
        return HomeLayout.clamp(of(c).getInt("home_countdown", 0), HomeLayout.HIDDEN);
    }

    static int homeSide(Context c) {
        return HomeLayout.clamp(of(c).getInt("home_side", 0), 2);
    }

    static int homeBar(Context c) {
        return HomeLayout.clamp(of(c).getInt("home_bar", 0), 1);
    }

    static int homePrayers(Context c) {
        return HomeLayout.clamp(of(c).getInt("home_prayers", 0), HomeLayout.NONE);
    }

    static String key(Context c) {
        SharedPreferences p = of(c);
        return p.getString("locale", "")
                + "|"
                + p.getString("digits", "")
                + "|"
                + clock24(c)
                + "|"
                + cityIndex(c)
                + "|"
                + p.getString(PRAYER_ZONE, "system")
                + "|"
                + zone(c).getID()
                + "|"
                + methodChoice(c)
                + "|"
                + madhab(c)
                + "|"
                + java.util.Arrays.toString(prayerOffsets(c))
                + "|"
                + hijriOffset(c)
                + "|"
                + p.getInt("facing", -1)
                + "|"
                + Appearance.key(c)
                + "|"
                + Appearance.reduced(c)
                + "|"
                + scheduledAlerts(c)
                + "|"
                + p.getBoolean("hide_system_apps", false)
                + "|"
                + p.getString("dock_mode", "hidden")
                + "|"
                + p.getString("dock_position", "bottom")
                + "|"
                + p.getString(DOCK_TIMEOUT, "0")
                + "|"
                + quickLabels(c)
                + "|"
                + classicHome(c)
                + "|"
                + counterclockwise(c) + "|" + mihrabOpacity(c)
                + "|"
                + homeCountdown(c)
                + "|"
                + homeSide(c)
                + "|"
                + homeBar(c)
                + "|"
                + homePrayers(c)
                + "|"
                + Appearance.cycleMinutes(c)
                + "|"
                + uiScale(c);
    }
}
