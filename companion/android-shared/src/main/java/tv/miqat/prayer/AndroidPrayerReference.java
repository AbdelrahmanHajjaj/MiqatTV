package tv.miqat.prayer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.Timer;
import java.util.TimerTask;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONException;
import org.json.JSONObject;
import tv.miqat.core.AladhanReference;

public final class AndroidPrayerReference {
    private static final int DEADLINE_MS = 12_000, IO_TIMEOUT_MS = 6000;
    private static final int MAX_BYTES = 32_768, BUFFER_BYTES = 2048;

    public enum ResponsePolicy { TV, PHONE }

    @FunctionalInterface
    public interface ConnectionFactory {
        HttpsURLConnection open() throws IOException;
    }

    @FunctionalInterface
    public interface Parser<T> {
        T parse(String json) throws IOException, JSONException;
    }

    public record Response(String timezone, double[] times) {}

    private final ResponsePolicy policy;
    private volatile HttpsURLConnection connection;
    private volatile boolean cancelled;

    public AndroidPrayerReference(ResponsePolicy policy) {
        this.policy = policy;
    }

    public synchronized void cancel() {
        if (cancelled) return;
        cancelled = true;
        HttpsURLConnection active = connection;
        if (active != null) new Thread(active::disconnect, "prayer-check-cancel").start();
    }

    public <T> T load(ConnectionFactory factory, Parser<T> parser) throws IOException, JSONException {
        checkActive();
        Timer deadline = new Timer("prayer-check-deadline", true);
        deadline.schedule(new TimerTask() {
            @Override public void run() { AndroidPrayerReference.this.cancel(); }
        }, DEADLINE_MS);
        try {
            connection = factory.open();
            connection.setConnectTimeout(IO_TIMEOUT_MS);
            connection.setReadTimeout(IO_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("Accept-Encoding", "identity");
            checkActive();
            if (connection.getResponseCode() != HttpsURLConnection.HTTP_OK) throw new IOException("Reference response unavailable");
            String type = connection.getContentType();
            if (type == null || !type.split(";", 2)[0].trim().equalsIgnoreCase("application/json")
                    || policy == ResponsePolicy.PHONE && connection.getContentLengthLong() > MAX_BYTES)
                throw new IOException("Invalid reference content");
            try (InputStream input = connection.getInputStream(); ByteArrayOutputStream body = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[BUFFER_BYTES];
                for (int count; (count = input.read(buffer)) != -1;) {
                    checkActive();
                    if (body.size() + count > MAX_BYTES) throw new IOException("Reference response too large");
                    body.write(buffer, 0, count);
                }
                checkActive();
                String json = policy == ResponsePolicy.PHONE
                        ? StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(body.toByteArray())).toString()
                        : body.toString(StandardCharsets.UTF_8.name());
                T result = parser.parse(json);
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

    public static Response parse(AladhanReference request, String json) throws IOException, JSONException {
        JSONObject root = new JSONObject(json), data = root.getJSONObject("data");
        JSONObject meta = data.getJSONObject("meta"), method = meta.getJSONObject("method");
        int code = integer(root, "code"), authority = integer(method, "id");
        String zone = string(meta, "timezone");
        String shafaq = authority == 15 ? string(method.getJSONObject("params"), "shafaq") : null;
        if (!request.matches(code, string(data.getJSONObject("date").getJSONObject("gregorian"), "date"),
                number(meta, "latitude"), number(meta, "longitude"), authority,
                string(meta, "school"), string(meta, "latitudeAdjustmentMethod"), shafaq, zone))
            throw new IOException("Reference identity mismatch");

        JSONObject timings = data.getJSONObject("timings");
        double[] times = new double[6];
        for (int i = 0; i < times.length; i++) {
            String value = string(timings, request.timingName(i));
            if (!request.acceptsTime(value, i)) throw new IOException("Invalid reference time");
            times[i] = OffsetDateTime.parse(value).toInstant().toEpochMilli();
        }
        return new Response(zone, times);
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
