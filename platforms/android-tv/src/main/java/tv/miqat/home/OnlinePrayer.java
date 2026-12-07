package tv.miqat.home;

import android.content.Context;
import com.batoulapps.adhan.Coordinates;
import com.batoulapps.adhan.Madhab;
import com.batoulapps.adhan.data.DateComponents;
import java.io.IOException;
import java.net.URL;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.TimeZone;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONException;
import tv.miqat.core.AladhanReference;
import tv.miqat.core.PrayerComparison;
import tv.miqat.core.PrayerRules;
import tv.miqat.prayer.AndroidPrayerReference;

/** One manual snapshot; no settings writes or schedule replacement. */
class OnlinePrayer {
    final Prefs.City city;
    final PrayerMethod method;
    final Madhab school;
    final LocalDate date;
    final TimeZone displayZone;
    private final int[] offsets;
    private final AladhanReference reference;
    private final AndroidPrayerReference client = new AndroidPrayerReference(AndroidPrayerReference.ResponsePolicy.TV);

    static OnlinePrayer current(Context context, Date now) {
        TimeZone zone = Prefs.zone(context);
        return new OnlinePrayer(Prefs.city(context), Prefs.method(context), Prefs.madhab(context), Prefs.prayerOffsets(context),
            PrayerDay.civilDate(now, zone), zone);
    }

    OnlinePrayer(Prefs.City city, PrayerMethod method, Madhab school, int[] offsets, LocalDate date, TimeZone displayZone) {
        PrayerRules.INSTANCE.validateOffsets(offsets);
        this.city = city; this.method = method; this.school = school; this.date = date; this.offsets = offsets.clone();
        this.displayZone = displayZone;
        reference = new AladhanReference(date.toString(), date.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli(),
            city.lat, city.lng, PrayerComparison.INSTANCE.aladhanMethod(method.name()), school == Madhab.HANAFI,
            AladhanReference.Adjustment.MIDDLE_OF_THE_NIGHT);
    }

    String day() { return reference.getDay(); }
    URL url() throws IOException { return new URL(reference.getUrl()); }
    HttpsURLConnection open() throws IOException { return (HttpsURLConnection) url().openConnection(); }
    void cancel() { client.cancel(); }

    Result load() throws IOException, JSONException {
        return client.load(this::open, this::parse);
    }

    Result parse(String json) throws IOException, JSONException {
        AndroidPrayerReference.Response response = AndroidPrayerReference.parse(reference, json);
        double[] online = response.times();
        if (!reference.acceptsReferenceTimes(online)) throw new IOException("Invalid reference day");
        Date[] times = PrayerDay.civilTimes(new DateComponents(date.getYear(), date.getMonthValue(), date.getDayOfMonth()),
            new Coordinates(city.lat, city.lng), method, school, offsets);
        double[] calculated = new double[times.length];
        for (int i = 0; i < calculated.length; i++) calculated[i] = times[i].getTime();
        return new Result(this, response.timezone(), calculated, online, PrayerComparison.INSTANCE.minutes(calculated, online));
    }

    static final class Result {
        final OnlinePrayer source;
        final String timezone;
        final double[] calculated, reference;
        final int[] differences;
        Result(OnlinePrayer source, String timezone, double[] calculated, double[] reference, int[] differences) {
            this.source = source; this.timezone = timezone; this.calculated = calculated; this.reference = reference; this.differences = differences;
        }
    }
}
