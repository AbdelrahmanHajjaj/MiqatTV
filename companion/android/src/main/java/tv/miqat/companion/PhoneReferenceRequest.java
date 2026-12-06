package tv.miqat.companion;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.Timer;
import java.util.TimerTask;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONException;
import org.json.JSONObject;
import tv.miqat.companion.core.PhonePrayerReference;
import tv.miqat.companion.core.PhonePrayerReport;

class PhoneReferenceRequest {
    private static final String[] NAMES = {"Fajr", "Sunrise", "Dhuhr", "Asr", "Maghrib", "Isha"};
    private final PhonePrayerReference snapshot;
    private volatile HttpsURLConnection connection;
    private volatile boolean cancelled;

    PhoneReferenceRequest(PhonePrayerReference snapshot) {
        this.snapshot = snapshot;
    }

    void cancel() {
        cancelled = true;
        HttpsURLConnection active = connection;
        if (active != null) new Thread(active::disconnect, "miqat-reference-cancel").start();
    }

    PhonePrayerReport load() throws IOException, JSONException {
        checkActive();
        Timer deadline = new Timer("miqat-reference-deadline", true);
        deadline.schedule(new TimerTask() {
            @Override public void run() { PhoneReferenceRequest.this.cancel(); }
        }, PhonePrayerReference.DEADLINE_SECONDS * 1000L);
        try {
            connection = (HttpsURLConnection) new URL(snapshot.getUrl()).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setConnectTimeout(6000);
            connection.setReadTimeout(6000);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("Accept-Encoding", "identity");
            checkActive();
            if (connection.getResponseCode() != 200) throw new IOException("Reference response unavailable");
            String type = connection.getContentType();
            if (type == null || !type.split(";", 2)[0].trim().equalsIgnoreCase("application/json")
                    || connection.getContentLengthLong() > PhonePrayerReference.MAX_BYTES)
                throw new IOException("Invalid reference content");
            try (InputStream input = connection.getInputStream(); ByteArrayOutputStream body = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[2048];
                for (int count; (count = input.read(buffer)) != -1;) {
                    checkActive();
                    if (body.size() + count > PhonePrayerReference.MAX_BYTES)
                        throw new IOException("Reference response too large");
                    body.write(buffer, 0, count);
                }
                checkActive();
                String json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(body.toByteArray())).toString();
                PhonePrayerReport result = parse(json);
                checkActive();
                return result;
            }
        } finally {
            deadline.cancel();
            HttpsURLConnection active = connection;
            connection = null;
            if (active != null) active.disconnect();
        }
    }

    private void checkActive() throws IOException {
        if (cancelled) throw new IOException("Reference request ended");
    }

    final PhonePrayerReport parse(String json) throws JSONException, IOException {
        JSONObject root = new JSONObject(json), data = root.getJSONObject("data");
        JSONObject meta = data.getJSONObject("meta"), method = meta.getJSONObject("method");
        int code = integer(root, "code"), authority = integer(method, "id");
        String shafaq = authority == 15 ? string(method.getJSONObject("params"), "shafaq") : null;
        if (!snapshot.matches(code, string(data.getJSONObject("date").getJSONObject("gregorian"), "date"),
                number(meta, "latitude"), number(meta, "longitude"), authority,
                string(meta, "school"), string(meta, "latitudeAdjustmentMethod"), shafaq, string(meta, "timezone")))
            throw new IOException("Reference identity mismatch");
        JSONObject times = data.getJSONObject("timings");
        double[] reference = new double[NAMES.length];
        for (int i = 0; i < reference.length; i++) {
            String value = string(times, NAMES[i]);
            if (!snapshot.acceptsTime(value, i)) throw new IOException("Invalid reference time");
            reference[i] = OffsetDateTime.parse(value).toInstant().toEpochMilli();
        }
        PhonePrayerReport result = snapshot.compare(reference);
        if (result == null) throw new IOException("Invalid reference day");
        return result;
    }

    private static String string(JSONObject object, String key) throws JSONException {
        Object value = object.get(key);
        if (value instanceof String) return (String) value;
        throw new JSONException("Invalid reference text");
    }

    private static double number(JSONObject object, String key) throws JSONException {
        Object value = object.get(key);
        if (value instanceof Number && Double.isFinite(((Number) value).doubleValue()))
            return ((Number) value).doubleValue();
        throw new JSONException("Invalid reference number");
    }

    private static int integer(JSONObject object, String key) throws JSONException {
        double value = number(object, key);
        if (value >= 0 && value == (int) value) return (int) value;
        throw new JSONException("Invalid reference integer");
    }
}
