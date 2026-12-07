package tv.miqat.companion;

import java.io.IOException;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONException;
import tv.miqat.companion.core.PhonePrayerReference;
import tv.miqat.companion.core.PhonePrayerReport;
import tv.miqat.prayer.AndroidPrayerReference;

class PhoneReferenceRequest {
    private final PhonePrayerReference snapshot;
    private final AndroidPrayerReference client = new AndroidPrayerReference(AndroidPrayerReference.ResponsePolicy.PHONE);

    PhoneReferenceRequest(PhonePrayerReference snapshot) {
        this.snapshot = snapshot;
    }

    void cancel() {
        client.cancel();
    }

    PhonePrayerReport load() throws IOException, JSONException {
        return client.load(() -> (HttpsURLConnection) new URL(snapshot.getUrl()).openConnection(), this::parse);
    }

    final PhonePrayerReport parse(String json) throws JSONException, IOException {
        AndroidPrayerReference.Response response = AndroidPrayerReference.parse(snapshot.getRequest(), json);
        PhonePrayerReport report = snapshot.compare(response.times());
        if (report == null) throw new IOException("Invalid reference day");
        return report;
    }
}
