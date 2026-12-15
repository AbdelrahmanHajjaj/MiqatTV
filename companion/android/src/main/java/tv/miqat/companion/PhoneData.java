package tv.miqat.companion;

import android.content.Context;

import org.json.*;

import tv.miqat.companion.core.AndroidPhoneChoiceDefault;
import tv.miqat.companion.core.AndroidPhoneChoiceMigration;
import tv.miqat.companion.core.AndroidPhoneChoiceMigrations;
import tv.miqat.companion.core.SettingSpec;
import tv.miqat.core.PhoneBackground;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Phone-only UI metadata comes from shared/data/phone-ui-contract.json. */
final class PhoneData {
    private static volatile PhoneData cached;
    final JSONArray cities, voices, stations;
    final JSONObject source;
    final int version;
    final LinkedHashMap<String, JSONObject> controls = new LinkedHashMap<>();
    final LinkedHashMap<String, JSONObject> storage = new LinkedHashMap<>();
    final List<String> presentedIds;
    final LinkedHashMap<String, String> defaults = new LinkedHashMap<>();
    final List<AndroidPhoneChoiceMigration> choiceMigrations, paletteChoiceMigrations;
    final List<AndroidPhoneChoiceDefault> choiceMigrationDefaults;
    final Map<Integer, Map<String, String>> presetBackgroundMigrations;
    private final Map<String, Integer> nativeFieldIntroductions;
    final List<String> themeKeys, themeSurfaces, themeBackgrounds;
    final String[] recipeThemes;
    final float themeGlassOpacity;
    private final Catalog catalog;

    static PhoneData get(Context context) throws IOException, JSONException {
        PhoneData value = cached;
        if (value != null) return value;
        synchronized (PhoneData.class) {
            if (cached == null) cached = new PhoneData(new Catalog(context), readAsset(context));
            return cached;
        }
    }

    private static JSONObject readAsset(Context context) throws IOException, JSONException {
        try (InputStream in = context.getAssets().open("phone.json")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) != -1) {
                if (out.size() + n > 1048576) throw new IOException("Phone metadata too large");
                out.write(b, 0, n);
            }
            return new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
        }
    }

    PhoneData(Catalog catalog, JSONObject source) throws IOException, JSONException {
        this.catalog = catalog;
        this.source = source;
        cities = source.getJSONArray("cities");
        voices = source.getJSONArray("voices");
        stations = source.getJSONArray("stations");
        themeKeys = texts(catalog.data.getJSONArray("themeKeys"));
        themeSurfaces = texts(catalog.data.getJSONArray("themeSurfaces"));
        themeBackgrounds = texts(source.getJSONArray("themeBackgrounds"));
        JSONObject recipes = source.getJSONObject("backgroundArt").getJSONObject("recipes");
        List<String> recipeIds = new ArrayList<>(recipes.length());
        for (Iterator<String> ids = recipes.keys(); ids.hasNext();) recipeIds.add(ids.next());
        recipeThemes = recipeIds.toArray(new String[0]);
        themeGlassOpacity = (float) source.getDouble("themeGlassOpacity");
        JSONObject contract = source.getJSONObject("contract");
        version = contract.getInt("version");
        nativeFieldIntroductions = readNativeFieldIntroductions(source.getJSONObject("nativeFieldIntroductions"));
        choiceMigrations = readChoiceMigrations(source.getJSONArray("choiceMigrations"));
        paletteChoiceMigrations = readChoiceMigrations(source.getJSONArray("paletteChoiceMigrations"));
        presetBackgroundMigrations = readPresetBackgroundMigrations(source.getJSONArray("presetBackgroundMigrations"));
        presentedIds = texts(contract.getJSONArray("presentedIds"));
        JSONArray general = contract.getJSONArray("storage");
        for (int i = 0; i < general.length(); i++) addStored(general.getJSONObject(i));
        JSONArray rows = contract.getJSONArray("controls");
        for (int i = 0; i < rows.length(); i++) addControl(rows.getJSONObject(i));
        JSONArray perPrayer = contract.getJSONArray("perPrayer");
        for (String prayer : PhoneStore.PRAYERS)
            if (!prayer.equals("sunrise"))
                for (int i = 0; i < perPrayer.length(); i++) {
                    JSONObject item = new JSONObject(perPrayer.getJSONObject(i).toString());
                    item.put("id", "call." + prayer + "." + item.getString("suffix"))
                            .put("section", prayer);
                    if (prayer.equals("fajr") && item.getString("suffix").equals("voice"))
                        item.put("default", contract.getString("defaultFajrVoice")).put("semanticId", "reminders.fajr-voice");
                    addStored(item);
                    if (!item.has("semanticId") || presentedIds.contains(item.getString("semanticId"))) addControl(item);
                }
        choiceMigrationDefaults = readChoiceMigrationDefaults(source.getJSONArray("choiceMigrationDefaults"));
        JSONObject city = city(contract.getString("defaultCity"));
        Map<String, String> nativeDefaults = new LinkedHashMap<>();
        nativeDefaults.put("prayer.location", city.getString("id"));
        nativeDefaults.put("prayer.latitude", Double.toString(city.getDouble("lat")));
        nativeDefaults.put("prayer.longitude", Double.toString(city.getDouble("lng")));
        nativeDefaults.put("prayer.location-ready", "false");
        for (String slot : new String[] {"default", "fajr", "dhuhr", "asr", "maghrib", "isha"})
            nativeDefaults.put("audio.custom." + slot, "");
        nativeDefaults.put(PhoneTheme.STORAGE, "");
        if (!nativeDefaults.keySet().equals(nativeFieldIntroductions.keySet()))
            throw new IOException("Native Android settings do not match their storage registry");
        defaults.putAll(nativeDefaults);
        for (AndroidPhoneChoiceMigration rule : choiceMigrations) {
            String id = rule.getId();
            JSONObject control = storage.get(id);
            if (control == null || !control.getString("kind").equals("choice")
                    || control.optInt("since", 1) >= rule.getVersion())
                throw new IOException("Invalid Android phone choice migration control: " + id);
            String migrated = AndroidPhoneChoiceMigrations.INSTANCE.apply(rule.getVersion() - 1, version,
                    Collections.singletonMap(id, rule.getFrom()), choiceMigrations).get(id);
            if (!spec(control).accepts(migrated))
                throw new IOException("Invalid Android phone choice migration destination: " + id);
        }
        for (AndroidPhoneChoiceMigration rule : paletteChoiceMigrations) {
            String id = rule.getId();
            if (!id.equals("appearance.background") || rule.getFrom().equals("theme"))
                throw new IOException("Invalid Android palette background migration: " + id);
            String migrated = AndroidPhoneChoiceMigrations.INSTANCE.apply(rule.getVersion() - 1, version,
                    Collections.singletonMap(id, rule.getFrom()), paletteChoiceMigrations).get(id);
            if (!themeBackgrounds.contains(PhoneBackground.INSTANCE.paletteScene(migrated)))
                throw new IOException("Invalid Android palette background migration destination: " + migrated);
        }
    }

    private Map<String, Integer> readNativeFieldIntroductions(JSONObject fields) throws IOException, JSONException {
        Map<String, Integer> introduced = new LinkedHashMap<>();
        for (Iterator<String> keys = fields.keys(); keys.hasNext();) {
            String id = keys.next();
            int since = fields.getInt(id);
            if (since < 1 || since > version) throw new IOException("Invalid native Android setting introduction: " + id);
            introduced.put(id, since);
        }
        return Collections.unmodifiableMap(introduced);
    }

    private static List<AndroidPhoneChoiceMigration> readChoiceMigrations(JSONArray migrations) throws JSONException {
        List<AndroidPhoneChoiceMigration> rules = new ArrayList<>();
        for (int i = 0; i < migrations.length(); i++) {
            JSONObject rule = migrations.getJSONObject(i);
            rules.add(new AndroidPhoneChoiceMigration(rule.getInt("version"), rule.getString("id"),
                    rule.getString("from"), rule.getString("to")));
        }
        return Collections.unmodifiableList(rules);
    }

    private List<AndroidPhoneChoiceDefault> readChoiceMigrationDefaults(JSONArray items) throws IOException, JSONException {
        List<AndroidPhoneChoiceDefault> historical = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.getJSONObject(i);
            String id = item.getString("id");
            String value = item.getString("value");
            int since = item.getInt("since");
            JSONObject control = storage.get(id);
            if (control == null || !ids.add(id) || since < 2 || since > version || since != control.optInt("since", 1))
                throw new IOException("Invalid Android migration default introduction: " + id);
            historical.add(new AndroidPhoneChoiceDefault(since, id, value));
        }
        return Collections.unmodifiableList(historical);
    }

    private Map<Integer, Map<String, String>> readPresetBackgroundMigrations(JSONArray frames)
            throws IOException, JSONException {
        Set<Integer> expected = new HashSet<>();
        for (AndroidPhoneChoiceMigration rule : choiceMigrations)
            if (rule.getId().equals("appearance.background")) expected.add(rule.getVersion());
        Map<Integer, Map<String, String>> versions = new LinkedHashMap<>();
        for (int i = 0; i < frames.length(); i++) {
            JSONObject frame = frames.getJSONObject(i);
            int schema = frame.getInt("version");
            if (!expected.remove(schema)) throw new IOException("Unexpected Android preset migration schema: " + schema);
            JSONObject saved = frame.getJSONObject("recipes");
            Map<String, String> recipes = new LinkedHashMap<>();
            for (Iterator<String> keys = saved.keys(); keys.hasNext();) {
                String preset = keys.next();
                recipes.put(preset, saved.getString(preset));
            }
            versions.put(schema, Collections.unmodifiableMap(recipes));
        }
        if (!expected.isEmpty()) throw new IOException("Missing Android preset migration schemas: " + expected);
        return Collections.unmodifiableMap(versions);
    }

    static List<String> texts(JSONArray items) throws JSONException {
        List<String> values = new ArrayList<>();
        for (int i = 0; i < items.length(); i++) values.add(items.getString(i));
        return Collections.unmodifiableList(values);
    }

    JSONObject station(String id) {
        for (int i = 0; i < stations.length(); i++) {
            JSONObject station = stations.optJSONObject(i);
            if (station.optString("id").equals(id)) return station;
        }
        return null;
    }

    String actionLabel(String id) {
        JSONArray actions = source.optJSONObject("contract").optJSONArray("actions");
        for (int i = 0; i < actions.length(); i++) {
            JSONObject action = actions.optJSONObject(i);
            if (id.equals(action.optString("id"))) return action.optString("label");
        }
        throw new IllegalArgumentException("Missing phone action " + id);
    }

    private void addControl(JSONObject c) throws IOException, JSONException {
        if (controls.put(c.getString("id"), c) != null) throw new IOException("Duplicate phone control");
    }

    private void addStored(JSONObject c) throws IOException, JSONException {
        String id = c.getString("id");
        if (nativeFieldIntroductions.containsKey(id))
            throw new IOException("Phone control shadows native Android setting: " + id);
        if (storage.put(id, c) != null) throw new IOException("Duplicate phone setting");
        if (c.getString("kind").equals("number") && c.optInt("step", 1) < 1)
            throw new IOException("Invalid numeric step");
        defaults.put(id, c.getString("default"));
    }

    String text(String key, boolean ar) {
        return catalog.label(catalog.data.optJSONObject("text").optJSONObject(key), ar);
    }

    String prayerName(int prayer, boolean ar) {
        return catalog.data
                .optJSONObject("prayerNames")
                .optJSONArray(ar ? "ar" : "en")
                .optString(prayer);
    }

    String background(String selected, String recipe, String customBackground) throws JSONException {
        JSONObject preset = catalog.data.getJSONObject("themes").getJSONObject(recipe);
        return tv.miqat.core.PhoneBackground.INSTANCE.resolve(selected,
                customBackground != null ? customBackground : preset.optString("background", null),
                source.getJSONObject("backgroundArt").getString("defaultScene"));
    }

    JSONObject colors(String theme) throws JSONException {
        return catalog.data.getJSONObject("themes").getJSONObject(theme).getJSONObject("colors");
    }

    String voiceName(String id, boolean ar) throws JSONException {
        if (id.equals("custom")) return text("phone_custom", ar);
        for (int i = 0; i < voices.length(); i++) {
            JSONObject voice = voices.getJSONObject(i);
            if (voice.getString("id").equals(id)) return catalog.label(voice, ar);
        }
        throw new IllegalArgumentException("Unknown adhan voice");
    }

    JSONObject city(String id) throws JSONException {
        for (int i = 0; i < cities.length(); i++)
            if (cities.getJSONObject(i).getString("id").equals(id)) return cities.getJSONObject(i);
        throw new IllegalArgumentException("Unknown city");
    }

    JSONObject nearest(double latitude, double longitude) throws Exception {
        JSONObject best = null;
        double distance = 100.0;
        for (int i = 0; i < cities.length(); i++) {
            JSONObject city = cities.getJSONObject(i);
            double next =
                    tv.miqat.core.LocationRules.INSTANCE.distanceKm(
                            latitude, longitude, city.getDouble("lat"), city.getDouble("lng"));
            if (next <= distance) {
                distance = next;
                best = city;
            }
        }
        return best;
    }

    List<String> options(JSONObject c) throws JSONException {
        Object definition = c.opt("choices");
        List<String> values = new ArrayList<>();
        if (definition instanceof JSONArray) {
            JSONArray items = (JSONArray) definition;
            for (int i = 0; i < items.length(); i++) values.add(items.getString(i));
            return values;
        }
        String kind = String.valueOf(definition);
        switch (kind) {
            case "methods":
                for (PrayerMethod method : PrayerMethod.values()) values.add(method.name());
                break;
            case "voices":
            case "prayerVoices":
                if (kind.equals("prayerVoices")) values.add("inherit");
                for (int i = 0; i < voices.length(); i++)
                    values.add(voices.getJSONObject(i).getString("id"));
                values.add("custom");
                break;
            case "timezones":
                values.add("system");
                List<String> zones = new ArrayList<>(Arrays.asList(TimeZone.getAvailableIDs()));
                Collections.sort(zones);
                values.addAll(zones);
                break;
            case "themes":
                Iterator<String> keys = catalog.data.getJSONObject("themes").keys();
                while (keys.hasNext()) {
                    String id = keys.next();
                    if (!id.equals("custom")) values.add(id);
                }
                break;
            case "backgrounds":
                JSONArray backgrounds = source.getJSONArray("backgrounds");
                for (int i = 0; i < backgrounds.length(); i++) values.add(backgrounds.getString(i));
                break;
            default:
                throw new IllegalArgumentException("Unknown phone choices");
        }
        String preferred = c.optString("default");
        if ((kind.equals("themes") || kind.equals("backgrounds")) && values.remove(preferred))
            values.add(0, preferred);
        return values;
    }

    SettingSpec spec(JSONObject c) throws JSONException {
        String semanticId = c.getString("kind").equals("number") ? c.optString("semanticId") : "";
        tv.miqat.core.UiContract ui = tv.miqat.core.UiContract.INSTANCE;
        return new SettingSpec(
                c.getString("id"),
                c.getString("kind"),
                "",
                c.optString("kind").equals("choice") ? options(c) : Collections.emptyList(),
                semanticId.isEmpty() ? c.optInt("minimum") : ui.minimum(semanticId),
                semanticId.isEmpty() ? c.optInt("maximum") : ui.maximum(semanticId),
                semanticId.isEmpty() ? c.optInt("step", 1) : ui.numberStep(semanticId));
    }

    String presentedValue(JSONObject control, String saved) throws JSONException {
        return control.getString("kind").equals("choice") && !options(control).contains(saved)
                ? control.getString("default") : saved;
    }

    Set<String> idsAt(int version) {
        Set<String> ids = new LinkedHashSet<>(defaults.keySet());
        for (JSONObject c : storage.values())
            if (c.optInt("since", 1) > version) ids.remove(c.optString("id"));
        for (Map.Entry<String, Integer> field : nativeFieldIntroductions.entrySet())
            if (field.getValue() > version) ids.remove(field.getKey());
        return ids;
    }

    void validate(Map<String, String> values) throws JSONException {
        if (!values.keySet().equals(defaults.keySet()))
            throw new IllegalArgumentException("Invalid phone setting IDs");
        for (JSONObject c : storage.values()) {
            String value = values.get(c.getString("id"));
            SettingSpec spec = spec(c);
            spec.validate(value);
            if (c.getString("kind").equals("number")
                    && (Integer.parseInt(value) - spec.getMinimum()) % spec.getStep() != 0)
                throw new IllegalArgumentException("Invalid phone numeric step");
        }
        if (!Arrays.asList("true", "false").contains(values.get("prayer.location-ready")))
            throw new IllegalArgumentException("Invalid location state");
        for (String id : defaults.keySet())
            if (id.startsWith("audio.custom.") && !values.get(id).matches("(?:[a-f0-9]{64})?"))
                throw new IllegalArgumentException("Invalid custom audio identity");
        String place = values.get("prayer.location");
        if (!place.equals("custom") && !place.equals("detected"))
            city(PhoneStore.detectedCityId(place));
    }
}
