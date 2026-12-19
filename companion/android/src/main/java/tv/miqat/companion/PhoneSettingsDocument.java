package tv.miqat.companion;

import android.util.JsonReader;
import android.util.JsonToken;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;
import tv.miqat.companion.core.PhoneSettingsFile;

final class PhoneSettingsDocument {
    private static final PhoneSettingsFile POLICY = PhoneSettingsFile.INSTANCE;
    private static final Set<String> LANGUAGES = Set.of("system", "ar", "en");

    static Map<String, String> exportable(MainActivity a, PhoneStore store) throws JSONException {
        Map<String, String> values = new LinkedHashMap<>();
        for (var entry : store.data.controls.entrySet()) {
            String id = entry.getKey();
            if (!POLICY.portable(id)) continue;
            String value = id.equals(PhoneSettingsFile.FAJR_VOICE) ? store.voice(0)
                    : store.data.presentedValue(entry.getValue(), store.value(id));
            if (id.startsWith("call.") && id.endsWith(".before") && store.value(id + "-explicit").equals("false"))
                value = "inherit";
            if (POLICY.accepts(store.data.spec(entry.getValue()), value)) values.put(id, value);
        }
        if (values.containsKey(PhoneSettingsFile.FAJR_VOICE) && store.value(PhoneSettingsFile.FAJR_VOICE).equals("inherit"))
            values.put(PhoneSettingsFile.FAJR_SOURCE, POLICY.fajrSource(false));
        values.put("display.language", PhoneStore.language(a));
        values.put("radio.station", PhoneRadio.selected(a, store.data));
        values.put("radio.resume", Boolean.toString(PhoneRadio.resumeAfterAdhan(a)));
        return values;
    }

    static Map<String, String> compatible(PhoneData data, Map<String, String> input) throws JSONException {
        Map<String, String> supported = new LinkedHashMap<>();
        for (var entry : input.entrySet()) {
            String id = entry.getKey(), value = entry.getValue();
            if (!POLICY.portable(id)) continue;
            JSONObject control = data.controls.get(id);
            boolean valid;
            switch (id) {
                case "display.language" -> valid = LANGUAGES.contains(value);
                case "radio.station" -> valid = data.station(value) != null;
                case "radio.resume" -> valid = value.equals("true") || value.equals("false");
                default -> {
                    if (control == null) continue;
                    valid = POLICY.accepts(data.spec(control), value);
                }
            }
            if (!valid) throw new IllegalArgumentException("Invalid setting value");
            supported.put(id, value);
        }
        var reviewed = POLICY.review(supported, input.get(PhoneSettingsFile.FAJR_SOURCE), false);
        if (reviewed.isEmpty()) throw new IllegalArgumentException("No supported settings");
        return reviewed;
    }

    static byte[] encode(Map<String, String> values) throws JSONException {
        if (values.isEmpty()) throw new IllegalArgumentException("No settings selected");
        return new JSONObject().put("format", PhoneSettingsFile.FORMAT).put("version", PhoneSettingsFile.VERSION)
                .put("settings", new JSONObject(values)).toString().getBytes(StandardCharsets.UTF_8);
    }

    static Map<String, String> read(InputStream stream) throws IOException {
        if (stream == null) throw new IOException("No settings stream");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] block = new byte[4096];
        for (int n; (n = stream.read(block)) != -1;) {
            if (bytes.size() + n > PhoneSettingsFile.LIMIT) throw new IOException("Settings file too large");
            bytes.write(block, 0, n);
        }
        String json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())).toString();
        Map<String, String> values = new LinkedHashMap<>();
        Set<String> seen = new HashSet<>();
        try (JsonReader reader = new JsonReader(new StringReader(json))) {
            reader.beginObject();
            while (reader.hasNext()) {
                String field = reader.nextName();
                if (!seen.add(field)) throw new IOException("Repeated settings header");
                switch (field) {
                    case "format" -> {
                        if (reader.peek() != JsonToken.STRING || !PhoneSettingsFile.FORMAT.equals(reader.nextString()))
                            throw new IOException("Unrecognized settings format");
                    }
                    case "version" -> {
                        if (reader.peek() != JsonToken.NUMBER || !Integer.toString(PhoneSettingsFile.VERSION).equals(reader.nextString()))
                            throw new IOException("Unsupported settings version");
                    }
                    case "settings" -> {
                        reader.beginObject();
                        while (reader.hasNext()) {
                            String id = reader.nextName();
                            if (values.containsKey(id) || reader.peek() != JsonToken.STRING)
                                throw new IOException("Invalid setting entry");
                            values.put(id, reader.nextString());
                        }
                        reader.endObject();
                    }
                    default -> throw new IOException("Unknown header");
                }
            }
            reader.endObject();
            if (reader.peek() != JsonToken.END_DOCUMENT || seen.size() != 3 || values.isEmpty())
                throw new IOException("Invalid settings document");
        }
        return values;
    }
}
