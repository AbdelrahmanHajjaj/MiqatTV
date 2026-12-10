package tv.miqat.companion;

import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import java.io.IOException;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.function.Function;
import org.json.JSONException;
import tv.miqat.companion.core.PhonePrayerReference;
import tv.miqat.companion.core.PhonePrayerReport;
import tv.miqat.core.PrayerComparison;
import tv.miqat.ui.AndroidUiBinding.Widget;

final class PhoneOnlinePrayerUi {
    static final String SECTION = "online-prayer";
    private final PhoneUi ui;
    private final MainActivity a;
    Function<PhonePrayerReference, PhoneReferenceRequest> requestFactory = PhoneReferenceRequest::new;
    private PhoneReferenceRequest request;
    private PhonePrayerReport report;
    private String context;
    private boolean failed;

    PhoneOnlinePrayerUi(PhoneUi ui) {
        this.ui = ui;
        a = ui.a;
    }

    String title() { return a.t(ui.data.actionLabel(PhoneControls.id("prayer.online", Widget.BUTTON))); }

    void clear() {
        PhoneReferenceRequest active = request;
        request = null;
        if (active != null) active.cancel();
        report = null;
        context = null;
        failed = false;
    }

    void render() {
        if (!ui.settings.locationReady) {
            a.body.addView(a.views.text(a.t("phone_location_needed"), 16, a.muted));
            return;
        }
        if (context != null) {
            TextView metadata = a.views.text(context, 16, a.ink);
            metadata.setTag("phone.online.context");
            a.body.addView(metadata);
        }
        if (request != null || failed) {
            TextView status = a.views.text(a.t(failed ? "onlineUnavailable" : "onlineLoading"), 16, a.ink);
            status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            status.setTag("phone.online.status");
            a.body.addView(status);
        }
        if (report != null) {
            for (int index = 0; index < report.getCalculated().length; index++) {
                int difference = report.getDifferences()[index];
                TextView row = a.views.text(ui.data.prayerName(index, a.ar) + "\n"
                        + a.t("onlineCalculated") + "  " + ui.time(report.getCalculated()[index]) + "\n"
                        + a.t("onlineReference") + "  " + ui.time(report.getReference()[index]) + "\n"
                        + a.t("onlineDifference") + "  \u2066" + ui.digits((difference > 0 ? "+" : "") + difference) + "\u2069", 16, a.ink);
                row.setTag("phone.online.prayer." + index);
                a.body.addView(row);
            }
            a.body.addView(a.views.text(a.t("onlineAdvisory"), 14, a.muted));
        }
        a.body.addView(a.views.text(a.t("phone_online_disclosure"), 14, a.muted));
        Button compare = a.views.button(a.body, title(), this::start);
        compare.setEnabled(request == null);
        compare.setTag("phone.online.compare");
    }

    private void start() {
        if (request != null || !ui.settings.locationReady) return;
        report = null;
        context = null;
        failed = false;
        PhoneReferenceRequest started;
        try {
            PhoneStore settings = ui.settings;
            long now = System.currentTimeMillis();
            LocalDate day = Instant.ofEpochMilli(now).atZone(settings.zone().toZoneId()).toLocalDate();
            double[] calculated = settings.day(now, 0).times;
            if (calculated == null || day.getYear() < 2000 || day.getYear() > 9999) {
                failed = true;
                a.render();
                return;
            }
            String method = settings.effectiveMethod.name(), school = settings.value("prayer.asr");
            PhonePrayerReference snapshot = new PhonePrayerReference(day.toString(),
                    day.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli(), settings.latitude, settings.longitude,
                    PrayerComparison.INSTANCE.aladhanMethod(method), school.equals("hanafi"),
                    settings.value("prayer.high-latitude"), calculated);
            context = ui.location() + " · " + ui.digits(day.toString()) + " · " + settings.zone().getID()
                    + "\n" + ui.value("prayer.method", method) + " · " + ui.value("prayer.asr", school) + " · AlAdhan";
            started = requestFactory.apply(snapshot);
        } catch (JSONException | DateTimeException | IllegalArgumentException | IllegalStateException error) {
            Log.w("MiqatReference", "Could not prepare prayer comparison", PhoneFailure.redact(error));
            failed = true;
            a.render();
            return;
        }
        request = started;
        a.render();
        new Thread(() -> load(started), "miqat-reference").start();
    }

    private void load(PhoneReferenceRequest started) {
        PhonePrayerReport result;
        try {
            result = started.load();
        } catch (IOException | JSONException error) {
            Log.w("MiqatReference", "Prayer comparison unavailable" + PhoneFailure.dnsSuffix(error),
                    PhoneFailure.redact(error));
            result = null;
        }
        PhonePrayerReport completed = result;
        a.runOnUiThread(() -> {
            if (request != started || a.isDestroyed() || a.isFinishing()) return;
            request = null;
            failed = completed == null;
            report = completed;
            a.render();
        });
    }
}
