package tv.miqat.companion;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.*;

import tv.miqat.companion.core.AndroidPhoneChoiceMigrations;
import tv.miqat.companion.core.PhoneAdhanAudio;
import tv.miqat.companion.core.PhonePrayerRules;
import tv.miqat.core.PhoneBackground;
import tv.miqat.core.PrayerRules;
import tv.miqat.core.ThemeDocument;

import java.io.IOException;
import java.util.*;

/** Independent local phone settings. No TV credentials or cached TV settings enter this store. */
final class PhoneStore {
    static final String[] PRAYERS = {"fajr", "sunrise", "dhuhr", "asr", "maghrib", "isha"};
    static final Object LOCK = new Object();
    // 0.8.1 rejects unknown keys inside values. Keep the optional preferences
    // outside that map so rolling back preserves prayer alarms and installation consent.
    private static final String[] MOTION_KEYS = {"appearance.sky-motion", "appearance.prayer-glow"};
    /** Present once settings are saved with the motion choices this device actually shows. */
    static final String MOTION_CHOSEN = "motion-chosen";
    private static final String LOOK_KEY = "appearance.mode", LOOK_RECORD = "look";
    private static final String INSTALL_CONSENT = "installUpdatesAutomatically";
    static final String DETECTED_CITY_PREFIX = "detected:";
    final Map<String, String> values;
    final PhoneData data;
    private final String methodCity;
    final PrayerMethod effectiveMethod;
    final double latitude, longitude;
    final int[] modes = new int[6], before = new int[6], after = new int[6], offsets = new int[6];
    final boolean enabled, locationReady;
    final int volume, duration;
    private final JSONObject customColors, activeColors;
    private final String customBackground;
    /** True while pages, cards and dialogs use the theme's light colours. */
    final boolean light;

    private PhoneStore(PhoneData data, Map<String, String> values, String previousCity) throws IOException, JSONException {
        this(data, values, previousCity, light(values.get(LOOK_KEY)));
    }

    private static boolean light(String look) {
        return "light".equals(look) || "system".equals(look) && !phoneIsDark(android.content.res.Resources.getSystem());
    }

    static boolean phoneIsDark(android.content.res.Resources resources) {
        return (resources.getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    private PhoneStore(PhoneData data, Map<String, String> values, String previousCity, boolean light)
            throws IOException, JSONException {
        this.light = light;
        data.validate(values);
        this.data = data;
        this.values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
        String palette = value(PhoneTheme.STORAGE);
        ThemeDocument document = palette.isEmpty() ? null : PhoneTheme.decode(data, palette);
        customColors = document == null ? null : PhoneTheme.colors(data, document);
        customBackground = document == null ? null : document.getBackground();
        if (value("appearance.theme").equals("custom") && customColors == null)
            throw new IllegalArgumentException("Missing custom palette");
        activeColors = colors(value("appearance.theme"));
        String location = value("prayer.location");
        if (location.equals("custom")) methodCity = previousCity;
        else if (location.equals("detected")) methodCity = data.defaults.get("prayer.location");
        else methodCity = detectedCityId(location);
        String cityMethod = data.city(methodCity).getString("method");
        effectiveMethod = PrayerMethod.valueOf(PrayerRules.INSTANCE.effectiveMethod(value("prayer.method"), cityMethod));
        latitude = Double.parseDouble(value("prayer.latitude"));
        longitude = Double.parseDouble(value("prayer.longitude"));
        enabled = value("reminders.enabled").equals("true");
        locationReady = value("prayer.location-ready").equals("true");
        volume = number("reminders.volume");
        duration = number("reminders.duration");
        offsets[1] = number("prayer.sunrise-offset");
        for (int i = 0; i < 6; i++)
            if (i != 1) {
                String key = "call." + PRAYERS[i] + ".";
                modes[i] = PhonePrayerRules.INSTANCE.prayerMode(value(key + "mode"));
                before[i] = PhonePrayerRules.INSTANCE.beforeMinutes(number(key + "before"),
                        value(key + "before-explicit").equals("true"), number("reminders.before"));
                after[i] = number(key + "after");
                offsets[i] = number(key + "offset");
            }
        PhonePrayerRules.INSTANCE.validate(
                latitude, longitude, modes, before, after, volume, duration);
        PrayerRules.INSTANCE.validateOffsets(offsets);
    }

    static SharedPreferences preferences(Context c) {
        return c.createDeviceProtectedStorageContext()
                .getSharedPreferences("phone-prayer", Context.MODE_PRIVATE);
    }

    static boolean counterclockwise(Context context) {
        return preferences(context).getBoolean("appearance.counterclockwise", false);
    }

    static String detectedCityId(String location) {
        return location.startsWith(DETECTED_CITY_PREFIX) ? location.substring(DETECTED_CITY_PREFIX.length()) : location;
    }

    /** The app language choice; before unlock, the copy PhoneAlarms mirrors to device-protected storage. */
    static String language(Context c) {
        return c.getSystemService(android.os.UserManager.class).isUserUnlocked()
                ? c.getSharedPreferences("companion", Context.MODE_PRIVATE).getString("language", "system")
                : preferences(c).getString("language-mode", "system");
    }

    static PhoneStore read(Context context) throws IOException, JSONException {
        synchronized (LOCK) {
            PhoneData data = PhoneData.get(context);
            String stored;
            try {
                stored = preferences(context).getString("settings", null);
            } catch (ClassCastException invalid) {
                throw new IOException("Phone settings have an invalid storage type", PhoneFailure.redact(invalid));
            }
            if (stored == null)
                return shown(context, new PhoneStore(data, data.defaults, data.defaults.get("prayer.location")));
            if (stored.length() > 65536) throw new IOException("Phone settings too large");
            try {
                return shown(context, parse(data, stored));
            } catch (org.json.JSONException | NumberFormatException invalid) {
                throw new IOException("Phone settings invalid: " + invalid.getClass().getSimpleName(),
                        PhoneFailure.redact(invalid));
            }
        }
    }

    /** A low-memory device starts with home motion off, whatever older settings held. The next save keeps the choice. */
    private static PhoneStore shown(Context context, PhoneStore saved) throws IOException, JSONException {
        if (!tv.miqat.ui.LightGraphics.on(context) || preferences(context).contains(MOTION_CHOSEN)) return saved;
        Map<String, String> values = new LinkedHashMap<>(saved.values);
        for (String key : MOTION_KEYS) values.put(key, "false");
        return new PhoneStore(saved.data, values, saved.methodCity);
    }

    static PhoneStore parse(PhoneData data, String stored) throws IOException, JSONException {
        JSONObject record = new JSONObject(stored);
        Object schema = record.get("version");
        if (!(schema instanceof Integer))
            throw new IOException("Invalid phone settings version type");
        int version = (Integer) schema;
        if (version < 1 || version > data.version)
            throw new IOException("Unsupported phone settings version");
        JSONObject fields = record.getJSONObject("values");
        Map<String, String> values = new LinkedHashMap<>();
        Iterator<String> keys = fields.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            Object value = fields.get(key);
            if (key.equals(PhoneTheme.STORAGE) && !(value instanceof String)) {
                android.util.Log.w("MiqatStyle", "Ignoring invalid phone palette setting type");
                value = "";
            }
            if (!(value instanceof String)) throw new IOException("Invalid phone setting type");
            values.put(key, (String) value);
        }
        if (version < data.version && !values.keySet().equals(data.idsAt(version)))
            throw new IOException("Invalid older phone fields");
        values = AndroidPhoneChoiceMigrations.INSTANCE.apply(
                version, data.version, values, data.choiceMigrations, data.presetBackgroundMigrations,
                data.choiceMigrationDefaults);
        if (version < data.version) {
            Map<String, String> merged = new LinkedHashMap<>(data.defaults);
            merged.putAll(values);
            if (version < 14)
                for (String prayer : PRAYERS) {
                    String key = "call." + prayer + ".before";
                    if (!prayer.equals("sunrise"))
                        merged.put(key + "-explicit", Boolean.toString(!merged.get(key).equals("0")));
                }
            values = merged;
        }
        if (version == 18 && data.version >= 19 && record.has("motion")) {
            JSONObject motion = record.getJSONObject("motion");
            for (String key : MOTION_KEYS) {
                Object value = motion.get(key);
                if (!(value instanceof Boolean)) throw new IOException("Invalid motion preference");
                values.put(key, value.toString());
            }
        }
        if (version == 18 && record.has("weekdayAudio")) {
            JSONObject audio = record.getJSONObject("weekdayAudio");
            for (Iterator<String> it = audio.keys(); it.hasNext();) {
                String id = it.next();
                if (!weekdayAudioKey(id) || !values.containsKey(id) || !(audio.get(id) instanceof String))
                    throw new IOException("Invalid weekday audio preference");
                values.put(id, audio.getString(id));
            }
        }
        if (record.has(LOOK_RECORD)) {
            if (!(record.get(LOOK_RECORD) instanceof String)) throw new IOException("Invalid look preference");
            values.put(LOOK_KEY, record.getString(LOOK_RECORD));
        }
        // Check-only releases ignore this record field and discard it when they save settings.
        if ("true".equals(values.get("about.auto-updates")) && !Boolean.TRUE.equals(record.opt(INSTALL_CONSENT)))
            values.put("about.auto-updates", "false");
        String custom = values.get(PhoneTheme.STORAGE);
        if (custom != null && !custom.isEmpty()) {
            try {
                String migrated = PhoneTheme.migrateBackground(data, version, custom);
                PhoneTheme.colors(data, PhoneTheme.decode(data, migrated));
                values.put(PhoneTheme.STORAGE, migrated);
            } catch (IOException | JSONException invalid) {
                android.util.Log.w("MiqatStyle", "Ignoring invalid saved phone palette", PhoneFailure.redact(invalid));
                values.put(PhoneTheme.STORAGE, "");
            }
        }
        if ("custom".equals(values.get("appearance.theme")) && "".equals(values.get(PhoneTheme.STORAGE)))
            values.put("appearance.theme", data.defaults.get("appearance.theme"));
        return new PhoneStore(data, values, record.optString("methodCity", data.defaults.get("prayer.location")));
    }

    PhoneStore changed(Map<String, String> changes) throws Exception {
        Map<String, String> next = new LinkedHashMap<>(values);
        next.putAll(changes);
        for (String id : changes.keySet())
            if (id.startsWith("call.") && id.endsWith(".before") && !changes.containsKey(id + "-explicit"))
                next.put(id + "-explicit", "true");
        return new PhoneStore(data, next, methodCity);
    }

    private static boolean weekdayAudioKey(String id) {
        return id.contains(".day-") && (id.endsWith("-volume") || id.endsWith("-length-percent"));
    }

    String serialize() throws JSONException {
        JSONObject fields = new JSONObject(values);
        JSONObject record = new JSONObject().put("version", data.version).put("values", fields);
        if (data.version == 21) {
            JSONObject audio = new JSONObject();
            for (String id : values.keySet()) {
                if (!weekdayAudioKey(id)) continue;
                fields.remove(id);
                if (!value(id).equals(data.defaults.get(id))) audio.put(id, value(id));
            }
            if (audio.length() > 0) record.put("weekdayAudio", audio);
            JSONObject motion = new JSONObject();
            for (String key : MOTION_KEYS) {
                motion.put(key, Boolean.parseBoolean(value(key)));
                fields.remove(key);
            }
            fields.remove(LOOK_KEY);
            record.put("version", 18).put("motion", motion).put(LOOK_RECORD, value(LOOK_KEY));
        }
        if ("true".equals(values.get("about.auto-updates"))) record.put(INSTALL_CONSENT, true);
        if (value("prayer.location").equals("custom")) record.put("methodCity", methodCity);
        return record.toString();
    }

    void save(Context context) throws Exception {
        save(context, false);
    }

    void save(Context context, boolean saveAlertChoice) throws Exception {
        String stored = serialize();
        synchronized (LOCK) {
            SharedPreferences.Editor edit = preferences(context).edit().putString("settings", stored);
            if (tv.miqat.ui.LightGraphics.on(context)) edit.putBoolean(MOTION_CHOSEN, true);
            if (saveAlertChoice)
                edit.putBoolean("onboarding-enable-with-permission", Boolean.parseBoolean(value("reminders.enabled")));
            if (!edit.commit())
                throw new IOException("Phone settings could not be saved");
        }
    }

    String value(String id) {
        String value = values.get(id);
        if (value == null) throw new IllegalArgumentException("Unknown phone setting: " + id);
        return value;
    }

    String recipeTheme(String theme) {
        return PhoneBackground.INSTANCE.recipeThemeForCatalog(theme, value("appearance.preset"), data.recipeThemes);
    }

    String background() throws JSONException {
        return background(value("appearance.background"), value("appearance.theme"));
    }

    String background(String selected, String theme) throws JSONException {
        String sceneTheme = PhoneBackground.INSTANCE.recipeTheme(theme, value("appearance.preset"));
        return data.background(selected, sceneTheme, theme.equals("custom") ? customBackground : null);
    }

    JSONObject colors() {
        return activeColors;
    }

    /** The same settings drawn light or dark, whatever the saved choice. */
    PhoneStore tone(boolean light) throws IOException, JSONException {
        return light == this.light ? this : new PhoneStore(data, values, methodCity, light);
    }

    /** Landscapes, the Adhan screen and media artwork stay dark, with light text over them. */
    PhoneStore scenic() throws IOException, JSONException {
        return tone(false);
    }

    boolean customTheme() {
        return value("appearance.theme").equals("custom");
    }

    JSONObject colors(String theme) throws JSONException {
        return light ? PhoneTheme.light(data, theme, authoredColors(theme)) : authoredColors(theme);
    }

    /** The colours as the theme defines them, before any light version. */
    JSONObject authoredColors(String theme) throws JSONException {
        return theme.equals("custom") ? Objects.requireNonNull(customColors, "Missing custom palette") : data.colors(theme);
    }

    int number(String id) {
        return Integer.parseInt(value(id));
    }

    TimeZone zone() {
        String id = value("prayer.zone");
        return id.equals("system") ? TimeZone.getDefault() : TimeZone.getTimeZone(id);
    }

    String voice(int prayer) {
        String selected = value("call." + PRAYERS[prayer] + ".voice");
        return selected.equals("inherit") ? value("reminders.voice") : selected;
    }

    boolean vibrate(int prayer) {
        return modes[prayer] == 3 || value("call." + PRAYERS[prayer] + ".vibrate").equals("true");
    }

    boolean anyAlerts() {
        if (value("quiet.enabled").equals("true")
                && value("quiet.mode").equals("off")
                && number("quiet.start") == number("quiet.end")) return false;
        for (int i = 0; i < 6; i++)
            if (i != 1 && prayerEnabled(i) && number("call." + PRAYERS[i] + ".weekdays") > 0)
                return true;
        return false;
    }

    int audioVolume(int prayer) {
        return prayer < 0 || value("call." + PRAYERS[prayer] + ".default-audio").equals("true")
                ? volume
                : number("call." + PRAYERS[prayer] + ".volume");
    }

    int audioDuration(int prayer) {
        return prayer < 0 || value("call." + PRAYERS[prayer] + ".default-audio").equals("true")
                ? duration
                : number("call." + PRAYERS[prayer] + ".duration");
    }

    int quietMode() {
        return PhonePrayerRules.INSTANCE.quietMode(value("quiet.mode"));
    }

    boolean prayerEnabled(int prayer) {
        return prayer != 1 && modes[prayer] > 0
                && value("call." + PRAYERS[prayer] + ".enabled").equals("true");
    }

    int audioPercent(int prayer) {
        return prayer < 0 || value("call." + PRAYERS[prayer] + ".default-audio").equals("true")
                ? number("reminders.length-percent")
                : number("call." + PRAYERS[prayer] + ".length-percent");
    }

    PhoneAdhanAudio audio(int prayer, int weekday) {
        int level = audioVolume(prayer), length = audioPercent(prayer), cap = audioDuration(prayer);
        if (prayer < 0 || weekday < 0) return new PhoneAdhanAudio(level, length, cap);
        String key = "call." + PRAYERS[prayer] + ".day-" + weekday;
        return PhonePrayerRules.INSTANCE.weekdayAudio(
                PhonePrayerRules.INSTANCE.prayerMode(value(key + "-sound")), level, length, cap,
                number(key + "-volume"), number(key + "-length-percent"));
    }

    int prayerWeekday(double prayerTime) {
        Calendar date = new GregorianCalendar(zone());
        date.setTimeInMillis((long) prayerTime);
        return date.get(Calendar.DAY_OF_WEEK) - 1;
    }

    int effectiveMode(int prayer, int weekday) {
        String override = value("call." + PRAYERS[prayer] + ".day-" + weekday + "-sound");
        return PhonePrayerRules.INSTANCE.effectiveMode(modes[prayer], prayerEnabled(prayer),
                PhonePrayerRules.INSTANCE.prayerMode(override));
    }

    boolean vibrateOnDay(int prayer, int weekday) {
        String key = "call." + PRAYERS[prayer] + ".day-" + weekday;
        return value(key + "-sound").equals("inherit")
                ? vibrate(prayer) : value(key + "-vibrate").equals("true");
    }

    private Calendar prayerDate(tv.miqat.core.ReminderEvent event) {
        Calendar date = new GregorianCalendar(zone());
        date.setTimeInMillis((long) event.getPrayerTime());
        return date;
    }

    int eventMode(tv.miqat.core.ReminderEvent event) {
        Calendar date = prayerDate(event);
        int weekday = date.get(Calendar.DAY_OF_WEEK) - 1;
        date.setTimeInMillis((long) event.getTime());
        int minute = date.get(Calendar.HOUR_OF_DAY) * 60 + date.get(Calendar.MINUTE);
        int mode = tv.miqat.core.ReminderRules.INSTANCE.alertMode(
                effectiveMode(event.getPrayer(), weekday),
                weekday,
                number("call." + PRAYERS[event.getPrayer()] + ".weekdays"),
                minute,
                value("quiet.enabled").equals("true"),
                number("quiet.start"),
                number("quiet.end"),
                quietMode());
        return event.getKind().equals("call") ? callMode(event.getPrayer(), weekday, mode) : mode;
    }

    int callMode(int prayer, int weekday, int mode) {
        return PhonePrayerRules.INSTANCE.callMode(mode, value("reminders.adhan").equals("true"),
                value("prayer.adhan-" + PRAYERS[prayer]).equals("true"), audio(prayer, weekday).getVolume() > 0);
    }

    String announcementClip(String kind, int mode, int prayer, int weekday) {
        return PhonePrayerRules.INSTANCE.announcementClip(kind, mode, prayer, weekday == Calendar.FRIDAY - 1,
                value("reminders.spoken").equals("true"), value("reminders.announce").equals("true"));
    }

    boolean eventVibrate(tv.miqat.core.ReminderEvent event) {
        int mode = eventMode(event);
        if (mode == 0) return false;
        Calendar date = prayerDate(event);
        int weekday = date.get(Calendar.DAY_OF_WEEK) - 1;
        date.setTimeInMillis((long) event.getTime());
        int minute = date.get(Calendar.HOUR_OF_DAY) * 60 + date.get(Calendar.MINUTE);
        if (value("quiet.enabled").equals("true")
                && tv.miqat.core.ReminderRules.INSTANCE.alertMode(
                        2, weekday, 127, minute, true, number("quiet.start"), number("quiet.end"), 0) == 0)
            return mode == 3;
        return vibrateOnDay(event.getPrayer(), weekday);
    }

    tv.miqat.core.ReminderEvent nextEvent(double[][] days, long now, String[] handled) {
        List<String> excluded = new ArrayList<>(Arrays.asList(handled));
        for (int i = 0; i < days.length * 15; i++) {
            tv.miqat.core.ReminderEvent event =
                    PhonePrayerRules.INSTANCE.nextEvent(
                            days, now, modes, before, after, excluded.toArray(new String[0]));
            if (event == null || eventMode(event) > 0) return event;
            excluded.add(event.getId());
        }
        return null;
    }

    int weekdayAt(int position) {
        return (number("prayer.week-start") - 1 + position) % 7;
    }

    String prayerName(int prayer, double stamp, boolean ar) {
        if (prayer == 2) {
            Calendar date = new GregorianCalendar(zone());
            date.setTimeInMillis((long) stamp);
            if (date.get(Calendar.DAY_OF_WEEK) == Calendar.FRIDAY) return data.text("jumuah", ar);
        }
        return data.prayerName(prayer, ar);
    }

    String locationLabel(Locale locale, boolean ar) throws JSONException {
        String id = value("prayer.location");
        if (id.equals("custom")) return data.text("phone_custom_location", ar);
        if (id.equals("detected")) return data.text("phone_current_location", ar);
        boolean detected = id.startsWith(DETECTED_CITY_PREFIX);
        JSONObject city = data.city(detectedCityId(id));
        String name = city.getString(ar ? "ar" : "en");
        // shortcut: catalog centers estimate city membership until offline boundaries are available.
        if (detected && tv.miqat.core.LocationRules.INSTANCE.distanceKm(
                latitude, longitude, city.getDouble("lat"), city.getDouble("lng")) > 5)
            return String.format(locale, data.text("phone_near_city", ar), name);
        return name;
    }

    PhoneSchedule.Day day(long now, int offset) {
        com.batoulapps.adhan.HighLatitudeRule high =
                value("prayer.high-latitude").equals("middle")
                        ? com.batoulapps.adhan.HighLatitudeRule.MIDDLE_OF_THE_NIGHT
                        : value("prayer.high-latitude").equals("seventh")
                                ? com.batoulapps.adhan.HighLatitudeRule.SEVENTH_OF_THE_NIGHT
                                : com.batoulapps.adhan.HighLatitudeRule.TWILIGHT_ANGLE;
        return PhoneSchedule.day(
                now,
                zone(),
                offset,
                latitude,
                longitude,
                effectiveMethod,
                value("prayer.asr").equals("hanafi")
                        ? com.batoulapps.adhan.Madhab.HANAFI
                        : com.batoulapps.adhan.Madhab.SHAFI,
                high,
                offsets);
    }

    double[][] days(long now) {
        List<double[]> days = new ArrayList<>();
        for (int offset = -1; offset <= 7; offset++) {
            PhoneSchedule.Day day = day(now, offset);
            if (day.times != null) days.add(day.times);
        }
        return days.toArray(new double[0][]);
    }
}
