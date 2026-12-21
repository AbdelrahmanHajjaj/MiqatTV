package tv.miqat.companion;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONObject;

final class PhoneStorageLayoutCheck {
    static void run(Catalog catalog, JSONObject source) throws Exception {
        PhoneData data = new PhoneData(catalog, source);
        Map<String, String> fields = new LinkedHashMap<>(data.defaults);
        fields.putAll(Map.of("appearance.countdown", "mihrab", "appearance.position", "bottom", "appearance.mihrab-opacity", "70"));
        String record = new JSONObject().put("version", data.version).put("values", new JSONObject(fields)).toString();
        PhoneStore saved = PhoneStore.parse(data, record);
        if (data.controls.containsKey("appearance.position") || data.controls.containsKey("appearance.mihrab-opacity")
                || !"compact".equals(data.presentedValue(data.controls.get("appearance.countdown"), saved.value("appearance.countdown")))
                || !saved.values.equals(fields)) throw new AssertionError("Phone layout changed the saved record");
        fields.put("reminders.volume", "35");
        String edited = saved.changed(Map.of("reminders.volume", "35")).serialize();
        JSONObject output = new JSONObject(edited);
        JSONObject raw = output.getJSONObject("values");
        if (output.getInt("version") != 18 || raw.length() != data.idsAt(18).size()
                || !PhoneStore.parse(data, edited).values.equals(fields))
            throw new AssertionError("Unrelated volume edit changed stored phone fields or broke rollback");
        for (String key : data.idsAt(18))
            if (!fields.get(key).equals(raw.get(key))) throw new AssertionError("Changed phone field: " + key);
        raw.put("appearance.mihrab-opacity", "71");
        try {
            PhoneStore.parse(data, output.toString());
            throw new AssertionError("Accepted an invalid stored opacity");
        } catch (IllegalArgumentException expected) {
            if (!"Invalid value: appearance.mihrab-opacity".equals(expected.getMessage())) throw expected;
        }
    }

    public static void main(String[] args) throws Exception {
        run(new Catalog(asset(args[0], "catalog.json")), asset(args[0], "phone.json"));
    }

    private static JSONObject asset(String directory, String name) throws Exception {
        return new JSONObject(new String(Files.readAllBytes(Paths.get(directory, name)), StandardCharsets.UTF_8));
    }
}
