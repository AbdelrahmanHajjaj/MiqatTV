package tv.miqat.companion;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

final class PhoneStorageLayoutCheck {
    static void run(Catalog catalog, JSONObject source) throws Exception {
        JSONObject fixture = new JSONObject(source.toString());
        JSONObject contract = fixture.getJSONObject("contract");
        JSONArray controls = contract.getJSONArray("controls"), presented = contract.getJSONArray("presentedIds");
        List<String> excluded = List.of("appearance.position", "appearance.mihrab-opacity");
        for (int i = presented.length() - 1; i >= 0; i--)
            if (excluded.contains(presented.getString(i))) presented.remove(i);
        for (int i = controls.length() - 1; i >= 0; i--) {
            JSONObject control = controls.getJSONObject(i);
            String id = control.getString("id");
            if (excluded.contains(id)) controls.remove(i);
            if (id.equals("appearance.countdown")) control.put("choices", new JSONArray(List.of("compact", "hidden"))).put("default", "compact");
        }
        PhoneData data = new PhoneData(catalog, fixture);
        Map<String, String> fields = new LinkedHashMap<>(data.defaults);
        fields.putAll(Map.of("appearance.countdown", "mihrab", "appearance.position", "bottom", "appearance.mihrab-opacity", "70"));
        String record = new JSONObject().put("version", 18).put("values", new JSONObject(fields)).toString();
        PhoneStore saved = PhoneStore.parse(data, record);
        if (data.controls.containsKey("appearance.position") || data.controls.containsKey("appearance.mihrab-opacity")
                || !"compact".equals(data.presentedValue(data.controls.get("appearance.countdown"), saved.value("appearance.countdown")))
                || !saved.values.equals(fields)) throw new AssertionError("Phone layout changed the saved record");
        fields.put("reminders.volume", "35");
        String edited = saved.changed(Map.of("reminders.volume", "35")).serialize();
        JSONObject output = new JSONObject(edited);
        JSONObject raw = output.getJSONObject("values");
        if (!Integer.valueOf(18).equals(output.get("version")) || raw.length() != fields.size())
            throw new AssertionError("Unrelated volume edit changed stored phone fields");
        for (Map.Entry<String, String> field : fields.entrySet())
            if (!field.getValue().equals(raw.get(field.getKey()))) throw new AssertionError("Changed phone field: " + field.getKey());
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
