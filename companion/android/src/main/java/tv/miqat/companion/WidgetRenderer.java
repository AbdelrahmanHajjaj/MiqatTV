package tv.miqat.companion;

import android.content.Context;
import android.graphics.Color;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONObject;

import tv.miqat.companion.core.WidgetFit;
import tv.miqat.core.PrayerSelection;
import tv.miqat.core.ThemePalette;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** One prayer/settings snapshot rendered as native launcher views. */
final class WidgetRenderer {
    private static final String TAG = "MiqatWidgetRenderer";
    private final Context context;
    private final RemoteViews view;
    private final WidgetOptions options;
    private final int width, height, ink, accent;
    private final String layout, fit;
    private final boolean minimal, wide, twin, icons;
    /** Font scale and widget text size together, and how far this size enlarges the design. */
    private final float text, grow;
    private final PhoneStore settings;
    private final PhoneData data;
    private final boolean ar, eastern;
    private final Locale locale;
    private final long now;
    private final SimpleDateFormat time;
    private final JSONObject colors;
    private final String scene;
    private final int backdropOpacity;
    private final ThemePalette.WidgetContrast contrast;
    private final boolean outlineHighlight;

    static RemoteViews create(Context context, WidgetOptions options, int width, int height) {
        return create(context, options, width, height, null, System.currentTimeMillis());
    }

    static RemoteViews initial(Context context, WidgetOptions options, int width, int height) {
        return create(context, options, width, height, options.layout, System.currentTimeMillis());
    }

    static RemoteViews create(Context context, WidgetOptions options, int width, int height, long now) {
        return create(context, options, width, height, null, now);
    }

    /** What the widget shows at this size. A picker preview keeps the chosen timetable or strip. */
    private static String fit(Context context, WidgetOptions options, int width, int height, String initialLayout) {
        if ("day".equals(initialLayout)) return WidgetFit.LIST;
        if ("strip".equals(initialLayout)) return WidgetFit.STRIP;
        return options.fit(width, height, context.getResources().getConfiguration().fontScale);
    }

    private static String layoutOf(String fit) {
        switch (fit) {
            case WidgetFit.LIST: case WidgetFit.GRID: return "day";
            case WidgetFit.STRIP: return "strip";
            case WidgetFit.CIRCLE: case WidgetFit.CIRCLE_ROW: case WidgetFit.CIRCLE_COLUMN: return "circle";
            default: return "next";
        }
    }

    private static boolean pair(String fit) {
        return fit.equals(WidgetFit.PAIR) || fit.equals(WidgetFit.PAIR_TALL);
    }

    private static RemoteViews create(Context context, WidgetOptions options, int width, int height, String initialLayout, long now) {
        try {
            PhoneStore settings = PhoneStore.read(context);
            if (options.look.equals("app") && settings.value("appearance.mode").equals("system")) {
                RemoteViews both = new RemoteViews(context.getPackageName(), R.layout.widget_look);
                for (boolean light : new boolean[] {true, false}) {
                    int side = light ? R.id.widget_light : R.id.widget_dark;
                    both.removeAllViews(side);
                    both.addView(side, create(context, options, width, height, initialLayout, now, light));
                }
                return both;
            }
            return create(context, options, width, height, initialLayout, now,
                    options.look.equals("app") ? settings.light : options.look.equals("light"));
        } catch (Exception unavailable) {
            Log.w(TAG, "Widget appearance unavailable", unavailable);
            return create(context, options, width, height, initialLayout, now, false);
        }
    }

    private static int circle(WidgetOptions options, int width, int height) {
        float size = Math.min(width, height) * options.size / 100f / WidgetOptions.CIRCLE_SIZE;
        return size >= 2.3f ? R.layout.widget_circle_giant : size >= 1.65f ? R.layout.widget_circle_huge
                : size >= 1.2f || options.size == 120 ? R.layout.widget_circle_large : R.layout.widget_circle;
    }

    private static RemoteViews create(Context context, WidgetOptions options, int width, int height, String initialLayout,
            long now, boolean light) {
        String fit = fit(context, options, width, height, initialLayout), presentation = layoutOf(fit);
        RemoteViews view = new RemoteViews(context.getPackageName(),
                presentation.equals("next") ? R.layout.widget_next_host
                : presentation.equals("circle")
                        ? circle(options, width, height)
                        : R.layout.prayer_widget);
        if (presentation.equals("next")) {
            int content = fit.equals(WidgetFit.PAIR) ? R.layout.widget_two_prayers
                    : fit.equals(WidgetFit.PAIR_TALL) ? R.layout.widget_two_prayers_tall
                    : PhoneAlarms.arabic(context) ? R.layout.widget_next_card_ar : R.layout.widget_next_card;
            view.setContentDescription(R.id.widget_next_host, null);
            view.removeAllViews(R.id.widget_next_host);
            view.addView(R.id.widget_next_host, new RemoteViews(context.getPackageName(), content));
        }
        view.setOnClickPendingIntent(R.id.widget_root, PhoneAlarms.open(context));
        try {
            new WidgetRenderer(context, view, options, width, height, fit, now, light).render();
        } catch (Exception unavailable) {
            Log.w(TAG, "Widget render failed", unavailable);
            if (presentation.equals("circle")) {
                view.setTextViewText(R.id.widget_next_label, PhoneAlarms.text(context, "phone_settings_failed"));
                view.setViewVisibility(R.id.widget_next_icon, View.GONE);
                view.setViewVisibility(R.id.widget_next_time, View.GONE);
                view.setViewVisibility(R.id.widget_next_remaining, View.GONE);
                view.setTextViewText(R.id.widget_title, "");
                return view;
            }
            view.setInt(
                    R.id.widget_backdrop,
                    "setColorFilter",
                    context.getColor(R.color.companion_lapis_900));
            view.setTextColor(R.id.widget_title, context.getColor(R.color.companion_gold_400));
            view.setTextColor(R.id.widget_times, context.getColor(R.color.companion_plaster_100));
            view.setTextViewText(R.id.widget_title, "Miqat");
            view.setViewVisibility(R.id.widget_times, View.VISIBLE);
            view.setTextViewText(
                    R.id.widget_times, PhoneAlarms.text(context, "phone_settings_failed"));
            for (int id : new int[] {R.id.widget_next, R.id.widget_prayers, R.id.widget_strip})
                view.setViewVisibility(id, View.GONE);
            view.setViewVisibility(R.id.widget_next_wide_row, View.GONE);
            view.setTextViewText(R.id.widget_updated, "");
            view.setViewVisibility(R.id.widget_next_remaining, View.GONE);
        }
        return view;
    }

    private WidgetRenderer(
            Context context, RemoteViews view, WidgetOptions options, int width, int height, String fit, long now, boolean light)
            throws Exception {
        this.context = context;
        this.now = now;
        this.view = view;
        this.options = options;
        this.fit = fit;
        layout = layoutOf(fit);
        twin = pair(fit);
        this.width = width > 0 ? width : options.layout.equals("strip") ? 400
                : options.layout.equals("next") ? 80 : options.layout.equals("circle") ? options.height() : 280;
        this.height = height > 0 ? height : options.height();
        float scale = Math.max(1f, context.getResources().getConfiguration().fontScale) * options.size / 100f;
        wide = !("next".equals(options.layout) && "one".equals(options.format)) && (!layout.equals("strip") || WidgetFit.INSTANCE.stripHeader(this.height, scale)) && (this.width >= 260 * scale
                || layout.equals("next") && this.width >= 240 && this.width >= this.height * 1.5f);
        minimal = layout.equals("next") && !wide && ("one".equals(options.format)
                || this.width < 180 * scale && this.height < 140 * scale);
        text = scale;
        grow = WidgetFit.INSTANCE.scale(fit, this.width, this.height, text);
        icons = !fit.equals(WidgetFit.LIST) || this.width >= 200 * text;
        settings = PhoneStore.read(context).tone(light);
        data = PhoneData.get(context);
        ar = PhoneAlarms.arabic(context);
        locale = Locale.forLanguageTag(ar ? "ar" : "en");
        String digits = settings.value("display.digits");
        eastern = digits.equals("eastern") || digits.equals("auto") && ar;
        JSONObject palette = options.theme.equals("app") ? settings.colors() : settings.colors(options.theme);
        colors = "paper".equals(options.treatment) ? new JSONObject(palette.toString()) : palette;
        if ("paper".equals(options.treatment)) {
            colors.put("lapis-800", "#F5F6F0").put("lapis-900", "#E3EEE9")
                    .put("plaster-100", "#102E32").put("mist-400", "#44625F")
                    .put("gold-400", "#11645E").put("gold-200", "#11645E");
        }
        ink = Color.parseColor(colors.getString("plaster-100"));
        accent = Color.parseColor(colors.getString("gold-400"));
        boolean custom = options.theme.equals("app") && settings.customTheme();
        if (options.opacity == 0) scene = "plain";
        else scene = settings.background(options.scene.equals("app") ? settings.value("appearance.background") : options.scene,
                options.artworkTheme(settings));
        int opacity = options.opacity * 255 / 100;
        if (custom) {
            boolean plain = scene.equals("plain");
            contrast = PhoneTheme.RULES.widgetContrast(
                    Color.parseColor(colors.getString(plain ? "lapis-800" : "lapis-900")), ink,
                    Color.parseColor(colors.getString("mist-400")), accent, plain ? 255 : 153,
                    accent, 20);
            backdropOpacity = Math.max(opacity, contrast.getMinimumOpacity());
            outlineHighlight = backdropOpacity < contrast.getMinimumHighlightOpacity();
        } else {
            // Light text colours need a lighter veil over photographs; the drawn landscape brings its own.
            contrast = light && !scene.equals("plain") && !scene.equals("miqat_signature") ? PhoneTheme.RULES.widgetContrast(
                    Color.parseColor(colors.getString("lapis-900")), ink, Color.parseColor(colors.getString("mist-400")),
                    accent, 153, accent, 20) : null;
            backdropOpacity = opacity;
            outlineHighlight = false;
        }
        time = PhoneTime.formatter(context, settings, locale);
    }

    private void render() throws Exception {
        if (layout.equals("circle")) {
            circle();
            return;
        }
        if (!twin && (wide || layout.equals("next"))) {
            view.removeAllViews(R.id.widget_next);
            int content = ar ? R.layout.widget_next_wide_ar : R.layout.widget_next_wide;
            if (layout.equals("next")) {
                content = ar ? R.layout.widget_next_card_stacked_ar : R.layout.widget_next_card_stacked;
                if (wide) content = ar ? R.layout.widget_next_card_wide_ar : R.layout.widget_next_card_wide;
            }
            view.addView(R.id.widget_next, new RemoteViews(context.getPackageName(), content));
        }
        if (!twin && layout.equals("next")) {
            int icon = Math.round(Math.max(wide ? 24 : 28, Math.min(72, Math.min(height * (wide ? .3f : .2f), width * .12f))));
            size(view, R.id.widget_next_icon, icon, icon);
        } else if (!layout.equals("next")) {
            for (int id : new int[] {R.id.widget_next_label, R.id.widget_next_time}) if (wide) size(view, id, 0, Math.round(40 * grow));
            if (!wide) size(view, R.id.widget_next_time, 0, Math.round(38 * grow));
            size(view, R.id.widget_next_icon, Math.round((wide ? 24 : 28) * grow), Math.round((wide ? 24 : 28) * grow));
            view.setTextViewTextSize(R.id.widget_next_remaining, android.util.TypedValue.COMPLEX_UNIT_SP, 11 * enlarged());
            view.setTextViewTextSize(R.id.widget_updated, android.util.TypedValue.COMPLEX_UNIT_SP, 11 * enlarged());
            view.setTextViewTextSize(R.id.widget_title, android.util.TypedValue.COMPLEX_UNIT_SP, 12 * enlarged());
            int pad = dp(Math.round(12 * Math.min(grow, 1.6f)));
            if (!compact()) view.setViewPadding(R.id.widget_content, pad, pad, pad, pad);
        }
        PhoneSchedule.Day day = settings.day(now, 0), tomorrow = settings.day(now, 1);
        PrayerSelection next = settings.locationReady && day.times != null
                ? tv.miqat.companion.core.PhonePrayerRules.INSTANCE.nextPrayer(day.times, tomorrow.times, now)
                : null;
        view.setImageViewBitmap(
                R.id.widget_backdrop,
                WidgetBackground.create(context, settings, options, colors, scene, contrast, width, height, next == null ? -1 : next.getNext()));
        view.setInt(R.id.widget_backdrop, "setImageAlpha", backdropOpacity);
        view.setInt(
                R.id.widget_root,
                "setLayoutDirection",
                ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        for (int id :
                new int[] {
                    R.id.widget_title,
                    R.id.widget_updated,
                    R.id.widget_times,
                    R.id.widget_next_label
                }) view.setTextColor(id, ink);
        // Launchers draw their own font, so the name and time need a fixed gap.
        if (wide && !twin) view.setViewPadding(R.id.widget_next_label, ar ? dp(8) : 0, 0, ar ? 0 : dp(8), 0);
        view.setTextColor(R.id.widget_next_label, accent);
        view.setTextColor(R.id.widget_next_time, ink);
        view.setTextColor(R.id.widget_title, Color.parseColor(colors.getString("mist-400")));
        view.setTextColor(R.id.widget_updated, Color.parseColor(colors.getString("mist-400")));
        view.setTextColor(R.id.widget_next_remaining, Color.parseColor(colors.getString("mist-400")));
        SimpleDateFormat date = new SimpleDateFormat("EEE d MMM", locale);
        date.setTimeZone(settings.zone());
        String title =
                (ar ? "ميقات" : "Miqat") + (options.date ? " · " + date.format(new Date(now)) : "");
        boolean compact = compact();
        if (compact) view.setViewPadding(R.id.widget_content, dp(8), dp(6), dp(8), dp(6));
        view.setImageViewResource(R.id.widget_next_highlight,
                outlineHighlight ? R.drawable.widget_highlight_outline : R.drawable.widget_highlight);
        view.setInt(R.id.widget_next_highlight, "setColorFilter", accent);
        view.setViewVisibility(R.id.widget_next_highlight, layout.equals("next") ? View.GONE : View.VISIBLE);
        if (options.hijri) {
            String hijri = PhoneTime.hijri(settings, now, ar);
            title = compact || !options.date ? hijri : hijri + "\n" + date.format(new Date(now));
        }
        if (fit.equals(WidgetFit.GRID)) title = options.hijri ? PhoneTime.hijri(settings, now, ar) : title;
        view.setInt(R.id.widget_title, "setMaxLines", options.hijri && !compact && !fit.equals(WidgetFit.GRID) ? 2 : 1);
        if (layout.equals("strip")) {
            title = options.hijri ? PhoneTime.hijri(settings, now, ar) : "";
            if (options.date) title += (title.isEmpty() ? "" : " · ") + date.format(new Date(now));
            if (title.isEmpty()) title = ar ? "ميقات" : "Miqat";
            view.setInt(R.id.widget_title, "setMaxLines", 1);
            view.setTextViewTextSize(R.id.widget_title, android.util.TypedValue.COMPLEX_UNIT_SP, 11 * enlarged());
        }
        if (wide && !layout.equals("next")) {
            String metadata = options.hijri ? PhoneTime.hijri(settings, now, ar) : options.date ? date.format(new Date(now)) : "";
            title = (metadata.isEmpty() ? "" : metadata + " · ") + place();
            if (options.hijri && options.date) title += "\n" + date.format(new Date(now));
            view.setInt(R.id.widget_title, "setMaxLines", options.hijri && options.date ? 2 : 1);
            view.setTextViewTextSize(R.id.widget_title, android.util.TypedValue.COMPLEX_UNIT_SP, 11 * enlarged());
        }
        if (layout.equals("next")) {
            // Reserve real text height inside the host's rounded outline, including transparent widgets.
            int inset = Math.min(12, Math.max(4, Math.min(width, height) / 10));
            int verticalInset = twin ? 4 : height < 56 ? 1 : inset;
            view.setViewPadding(R.id.widget_content, dp(inset), dp(verticalInset), dp(inset), dp(verticalInset));
            view.setViewPadding(R.id.widget_next_content, 0, 0, 0, 0);
            boolean narrow = width < 180;
            // A thin widget has room for one line of dates.
            boolean stacked = options.hijri && options.date && (narrow || height >= 110);
            title = options.hijri ? PhoneTime.hijri(settings, now, ar) : "";
            if (options.date) title += (title.isEmpty() ? "" : stacked ? "\n" : " · ") + date.format(new Date(now));
            view.setInt(R.id.widget_title, "setMaxLines", narrow ? 4 : stacked ? 2 : 1);
            int dateHeight = Math.round((stacked ? 44 : narrow ? 30 : 24) * Math.min(grow, 1.35f));
            int dateSpace = Math.min(dateHeight, Math.round(height * (fit.equals(WidgetFit.PAIR_TALL) ? .16f : narrow ? .28f : .24f)));
            view.setInt(R.id.widget_title, "setHeight", dp(dateSpace));
            if (twin) {
                boolean tall = fit.equals(WidgetFit.PAIR_TALL);
                int column = tall ? width - 2 * inset : (width - 2 * inset) / 3;
                int space = height - 2 * verticalInset - (title.isEmpty() ? 0 : dateSpace);
                int dial = Math.min(column, tall ? Math.round(space * 1.7f / 3.7f) : space);
                int heading = Math.round(26 * grow), icon = Math.round(18 * grow);
                float font = context.getResources().getConfiguration().fontScale;
                for (int id : new int[] {R.id.widget_next_label, R.id.widget_following_label}) view.setTextViewTextSize(id,
                        android.util.TypedValue.COMPLEX_UNIT_DIP, Math.min(heading * .53f, Math.min(14 * grow * font, (column - icon - 4) / 4.6f)));
                for (int id : new int[] {R.id.widget_next_label, R.id.widget_following_label})
                    view.setInt(id, "setHeight", dp(heading));
                for (int id : new int[] {R.id.widget_next_icon, R.id.widget_following_icon})
                    size(view, id, icon, icon);
                int clearance = dp(Math.max(3, (column - Math.round(dial * .79f)) / 2));
                view.setViewPadding(R.id.widget_next_remaining, clearance, 0, clearance, 0);
            }
            if (!twin) view.setInt(R.id.widget_next_remaining, "setHeight", dp(Math.max(9, Math.min(Math.round(24 * grow), height / (height < 56 ? 5 : 4)))));
            view.setTextColor(R.id.widget_title, ink);
            if (narrow) {
                view.setViewVisibility(R.id.widget_next_icon, View.GONE);
                view.setInt(R.id.widget_next_label, "setGravity", android.view.Gravity.CENTER);
                view.setInt(R.id.widget_next_time, "setGravity", android.view.Gravity.CENTER);
            }
        }
        if (fit.equals(WidgetFit.LIST) && !icons) {
            title = options.hijri ? PhoneTime.hijri(settings, now, ar) : options.date ? date.format(new Date(now)) : title;
            view.setInt(R.id.widget_title, "setMaxLines", 2);
            view.setTextViewTextSize(R.id.widget_title, android.util.TypedValue.COMPLEX_UNIT_SP, 10 * enlarged());
        }
        view.setTextViewText(R.id.widget_title, text(title));
        prayers(day, tomorrow, next);
        view.setTextViewText(
                R.id.widget_updated,
                text(data.text("widget_updated", ar) + " · " + time.format(new Date(now))));
        view.setViewVisibility(
                R.id.widget_updated,
                layout.equals("next") || layout.equals("strip") || compact || minimal || layout.equals("day") && (fit.equals(WidgetFit.GRID) || height < 360 * grow * context.getResources().getConfiguration().fontScale) ? View.GONE : View.VISIBLE);
    }

    private void circle() throws Exception {
        int side = Math.min(width, height);
        boolean row = fit.equals(WidgetFit.CIRCLE_ROW), column = fit.equals(WidgetFit.CIRCLE_COLUMN);
        boolean largeText = circle(options, width, height) != R.layout.widget_circle;
        boolean roomy = largeText && side >= WidgetOptions.CIRCLE_SIZE;
        view.setInt(R.id.widget_root, "setLayoutDirection", ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        view.setImageViewBitmap(R.id.widget_backdrop,
                WidgetBackground.create(context, settings, options, colors, scene, contrast, width, height, side, row || column, -1));
        view.setInt(R.id.widget_backdrop, "setImageAlpha", backdropOpacity);
        int horizontal = Math.round(side * (largeText ? .115f : .13f));
        int top = Math.round(side * .22f);
        int bottom = Math.round(side * (roomy ? .13f : .18f));
        // The circle keeps to the start when the day is shown in the space beside or below it.
        int before = row ? 0 : (width - side) / 2, after = width - side - before;
        int left = ar && row ? after : before, right = ar && row ? before : after;
        int above = column ? 0 : (height - side) / 2, below = height - side - above;
        view.setViewPadding(R.id.widget_circle_ring, dp(left), dp(above), dp(right), dp(below));
        if (android.os.Build.VERSION.SDK_INT >= 31 && !row && !column) {
            // Launchers can draw a slot taller or wider than the size they report. The text stays inside the ring.
            size(view, R.id.widget_content, side, side);
            view.setViewPadding(R.id.widget_content, dp(horizontal), dp(top), dp(horizontal), dp(bottom));
        } else {
            view.setViewPadding(R.id.widget_content, dp(left + horizontal), dp(above + top), dp(right + horizontal), dp(below + bottom));
        }
        // The bottom of the date row has less usable width than the middle of the circle.
        float dateMargin = roomy ? .215f : largeText ? .25f : .235f;
        int dateInset = dp((int) Math.ceil(side * dateMargin) - horizontal);
        view.setViewPadding(R.id.widget_title, dateInset, 0, dateInset, 0);
        view.setTextColor(R.id.widget_next_label, accent);
        view.setTextColor(R.id.widget_next_time, ink);
        view.setTextColor(R.id.widget_next_remaining, Color.parseColor(colors.getString("mist-400")));
        view.setTextColor(R.id.widget_title, ink);

        PhoneSchedule.Day day = settings.day(now, 0), tomorrow = settings.day(now, 1);
        PrayerSelection next = settings.locationReady
                ? tv.miqat.companion.core.PhonePrayerRules.INSTANCE.nextPrayer(day.times, tomorrow.times, now)
                : null;
        String prayer = data.text(settings.locationReady ? "phone_unavailable" : "phone_location_needed", ar);
        double fraction = 0;
        if (next != null) {
            prayer = settings.prayerName(next.getNext(), next.getNextTime(), ar);
            view.setImageViewResource(R.id.widget_next_icon, prayerIcon(next.getNext()));
            view.setInt(R.id.widget_next_icon, "setColorFilter", accent);
            view.setTextViewText(R.id.widget_next_time, text(time.format(new Date((long) next.getNextTime()))));
            fraction = circleRemaining(day, tomorrow, next);
        }
        view.setViewVisibility(R.id.widget_next_icon, next == null ? View.GONE : View.VISIBLE);
        view.setViewVisibility(R.id.widget_next_time, next == null ? View.GONE : View.VISIBLE);
        view.setTextViewText(R.id.widget_next_label, prayer);
        view.setInt(R.id.widget_next_label, "setMaxLines", next == null ? 2 : 1);
        countdown(next);
        SimpleDateFormat civil = new SimpleDateFormat("d MMM", locale);
        civil.setTimeZone(settings.zone());
        String date = options.hijri ? PhoneTime.hijri(settings, now, ar, options.date) : "";
        if (options.date) date += (date.isEmpty() ? "" : "\n") + civil.format(new Date(now));
        // Two even lines read better in the narrow end of the circle than one that wraps.
        else date = date.replaceFirst("[,،]?\\s+(?=\\p{Nd}{4})", "\n");
        view.setTextViewText(R.id.widget_title, text(date));
        view.setViewVisibility(R.id.widget_title, date.isEmpty() ? View.GONE : View.VISIBLE);
        view.setImageViewBitmap(R.id.widget_circle_ring, ring(side, fraction));
        view.removeAllViews(R.id.widget_prayers);
        boolean timetable = (row || column) && next != null;
        view.setViewVisibility(R.id.widget_prayers, timetable ? View.VISIBLE : View.GONE);
        if (!timetable) return;
        int gap = 14, edge = 10;
        view.setViewPadding(R.id.widget_prayers, dp(row ? ar ? gap : side + 4 : gap), dp(column ? side + 2 : edge),
                dp(row ? ar ? side + 4 : gap : gap), dp(edge));
        int panelWidth = row ? width - side - gap - 4 : width - 2 * gap, panelHeight = (column ? height - side : height) - 2 * edge;
        int count = WidgetFit.INSTANCE.rows(panelHeight, text);
        float larger = Math.max(1f, Math.min(3f, Math.min(panelWidth / (125 * text), panelHeight / (Math.max(1, count) * 24 * text))));
        if (count == 6) {
            for (int i = 0; i < 6; i++) view.addView(R.id.widget_prayers,
                    prayer(R.layout.widget_prayer_row, i, day, next.getNextTime() < tomorrow.start && next.getNext() == i,
                            larger, panelWidth >= 160 * text));
            return;
        }
        PrayerSelection later = next;
        for (int i = 0; i < count; i++) {
            later = tv.miqat.companion.core.PhonePrayerRules.INSTANCE.following(day.times, tomorrow.times, later);
            if (later == null) return;
            view.addView(R.id.widget_prayers, prayer(R.layout.widget_prayer_row, later.getNext(),
                    later.getNextTime() >= tomorrow.start ? tomorrow : day, false, larger, panelWidth >= 160 * text));
        }
    }

    private boolean compact() {
        return height < 180 && !layout.equals("day");
    }

    private float enlarged() {
        return grow * options.size / 100f;
    }

    /** Android 12 and later let a widget set exact view sizes. Earlier versions keep the design's own. */
    private static void size(RemoteViews view, int id, int width, int height) {
        if (android.os.Build.VERSION.SDK_INT < 31) return;
        if (width > 0) view.setViewLayoutWidth(id, width, android.util.TypedValue.COMPLEX_UNIT_DIP);
        if (height > 0) view.setViewLayoutHeight(id, height, android.util.TypedValue.COMPLEX_UNIT_DIP);
    }

    private double circleRemaining(PhoneSchedule.Day day, PhoneSchedule.Day tomorrow, PrayerSelection next) {
        int prayer = next.getNext();
        double target = next.getNextTime();
        double[] previousDay = prayer == 0 && (tomorrow.times == null || target != tomorrow.times[0])
                ? settings.day(now, -1).times : day.times;
        if (previousDay == null) return 0;
        tv.miqat.core.PrayerRules rules = tv.miqat.core.PrayerRules.INSTANCE;
        double previous = previousDay[rules.previousPrayer(prayer)];
        return target <= previous ? 0 : 1 - rules.intervalProgress(previous, target, now);
    }

    private android.graphics.Bitmap ring(int side, double fraction) {
        int pixels = Math.max(1, Math.min(320, dp(side)));
        android.graphics.Bitmap image = android.graphics.Bitmap.createBitmap(
                pixels, pixels, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(image);
        android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        paint.setStyle(android.graphics.Paint.Style.STROKE);
        paint.setStrokeWidth(pixels * (twin ? .018f : .0375f));
        paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        paint.setColor((accent & 0xffffff) | 0x55000000);
        float inset = pixels * .06f;
        android.graphics.RectF track = new android.graphics.RectF(inset, inset, pixels - inset, pixels - inset);
        canvas.drawArc(track, twin ? 140 : -90, twin ? 260 : 360, false, paint);
        paint.setColor(accent);
        // What is left ends at the ring's end, so every countdown empties clockwise as on Home.
        float sweep = (float) ((twin ? 260 : 360) * fraction);
        canvas.drawArc(track, (twin ? 400 : 270) - sweep, sweep, false, paint);
        return image;
    }

    private void prayers(PhoneSchedule.Day day, PhoneSchedule.Day tomorrow, PrayerSelection next) throws Exception {
        if (!twin) view.removeAllViews(R.id.widget_prayers);
        if (!twin) view.removeAllViews(R.id.widget_strip);
        boolean ready = settings.locationReady && day.times != null;
        boolean nextOnly = layout.equals("next"), strip = layout.equals("strip");
        view.setViewVisibility(R.id.widget_times, ready ? View.GONE : View.VISIBLE);
        view.setTextViewText(
                R.id.widget_times,
                ready
                        ? ""
                        : data.text(
                                minimal && !settings.locationReady ? "phone_location" : !settings.locationReady
                                        ? "phone_location_needed"
                                        : "phone_unavailable",
                                ar));
        view.setViewVisibility(twin ? R.id.widget_next_wide_row : R.id.widget_next, ready && (!strip || WidgetFit.INSTANCE.stripHeader(height, text)) ? View.VISIBLE : View.GONE);
        view.setViewVisibility(
                R.id.widget_title,
                minimal || nextOnly && !options.hijri && !options.date ? View.GONE : View.VISIBLE);
        view.setViewVisibility(
                R.id.widget_prayers, ready && !nextOnly && !strip ? View.VISIBLE : View.GONE);
        view.setViewVisibility(R.id.widget_strip, ready && strip ? View.VISIBLE : View.GONE);
        if (!ready) {
            countdown(null);
            if (minimal) view.setContentDescription(layout.equals("next") ? R.id.widget_next_host : R.id.widget_root,
                    data.text(!settings.locationReady ? "phone_location_needed" : "phone_unavailable", ar));
            return;
        }
        view.setTextViewText(
                R.id.widget_next_label,
                next == null
                        ? data.text("phone_unavailable", ar)
                        : settings.prayerName(next.getNext(), next.getNextTime(), ar));
        if (next != null) {
            view.setImageViewResource(R.id.widget_next_icon, prayerIcon(next.getNext()));
            view.setInt(R.id.widget_next_icon, "setColorFilter", accent);
        }
        String fullTime=next == null ? "—" : text(time.format(new Date((long) next.getNextTime())));
        if (minimal) view.setContentDescription(layout.equals("next") ? R.id.widget_next_host : R.id.widget_root,
                data.text(next != null && next.getNext() == 1 ? "phone_fajr_ends" : "phone_next", ar) + ", " + (next == null ? data.text("phone_unavailable", ar)
                        : settings.prayerName(next.getNext(), next.getNextTime(), ar) + ", " + fullTime));
        if (minimal && width < 72 * Math.max(1f, context.getResources().getConfiguration().fontScale))
            time.applyPattern(time.toPattern().replace(" a", ""));
        view.setTextViewText(
                R.id.widget_next_time,
                next == null ? "—" : text(time.format(new Date((long) next.getNextTime()))));
        if (!wide && !layout.equals("next")) view.setTextViewTextSize(
                R.id.widget_next_label,
                android.util.TypedValue.COMPLEX_UNIT_SP,
                12 * enlarged());
        if (twin) {
            PrayerSelection following = next == null ? null :
                    tv.miqat.companion.core.PhonePrayerRules.INSTANCE.following(day.times, tomorrow.times, next);
            view.setViewVisibility(R.id.widget_following, following == null ? View.INVISIBLE : View.VISIBLE);
            view.setViewVisibility(R.id.widget_progress, next == null ? View.GONE : View.VISIBLE);
            view.setViewVisibility(R.id.widget_next_icon, next == null ? View.GONE : View.VISIBLE);
            if (following != null) {
                int index = following.getNext();
                double target = following.getNextTime();
                view.setTextViewText(R.id.widget_following_label, settings.prayerName(index, target, ar));
                view.setTextViewText(R.id.widget_following_time, text(time.format(new Date((long) target))));
                view.setTextColor(R.id.widget_following_label, ink);
                view.setTextColor(R.id.widget_following_time, ink);
                view.setImageViewResource(R.id.widget_following_icon, prayerIcon(index));
                view.setInt(R.id.widget_following_icon, "setColorFilter", ink);
            }
            if (next != null) {
                view.setTextColor(R.id.widget_next_remaining, ink);
                view.setImageViewBitmap(R.id.widget_progress,
                        ring(fit.equals(WidgetFit.PAIR_TALL) ? Math.min(width, height / 2) : Math.min(width / 3, height), circleRemaining(day, tomorrow, next)));
            }
        }
        countdown(next);
        if (!nextOnly) {
            boolean grid = fit.equals(WidgetFit.GRID);
            int cell = strip ? R.layout.widget_prayer_cell : grid ? R.layout.widget_prayer_half : R.layout.widget_prayer_row;
            RemoteViews line = null;
            for (int i = 0; i < 6; i++) {
                RemoteViews prayer = prayer(cell, i,
                        strip && i == 0 && next != null && next.getNextTime() >= tomorrow.start ? tomorrow : day,
                        next != null && (strip || next.getNextTime() < tomorrow.start) && next.getNext() == i,
                        grow, icons && (!grid || WidgetFit.INSTANCE.gridIcons(width, text)));
                if (grid && i % 2 == 0) line = new RemoteViews(context.getPackageName(), R.layout.widget_prayer_pair);
                if (grid) line.addView(R.id.widget_prayer_pair, prayer);
                if (!grid || i % 2 == 1) view.addView(strip ? R.id.widget_strip : R.id.widget_prayers, grid ? line : prayer);
            }
        }
    }

    private void countdown(PrayerSelection next) throws Exception {
        int id = R.id.widget_next_remaining;
        view.setViewVisibility(id, next == null ? View.GONE : View.VISIBLE);
        if (next == null) return;
        String format = !twin && layout.equals("next") && width >= 240
                ? data.text("phone_remaining", ar).replace("%s", "\u2066%s\u2069") : null;
        // RemoteViews sets the base before the format, so a detached host could render the old format.
        view.setString(id, "setFormat", format);
        view.setChronometerCountDown(id, true);
        view.setChronometer(id, SystemClock.elapsedRealtime() + (long) next.getNextTime() - now, format, true);
    }

    private RemoteViews prayer(int content, int index, PhoneSchedule.Day day, boolean next, float larger, boolean icon)
            throws Exception {
        boolean strip = content == R.layout.widget_prayer_cell;
        RemoteViews prayer = new RemoteViews(context.getPackageName(), content);
        prayer.setViewVisibility(R.id.widget_prayer_icon, icon ? View.VISIBLE : View.GONE);
        size(prayer, R.id.widget_prayer_icon, Math.round(20 * larger), Math.round(20 * larger));
        String name = settings.prayerName(index, day.start, ar);
        prayer.setTextViewText(R.id.widget_prayer_name, name);
        prayer.setTextViewText(
                R.id.widget_prayer_time, text(time.format(new Date((long) day.times[index]))));
        prayer.setImageViewResource(R.id.widget_prayer_icon, prayerIcon(index));
        prayer.setInt(R.id.widget_prayer_icon, "setColorFilter", next ? accent : ink);
        if (outlineHighlight) prayer.setImageViewResource(R.id.widget_prayer_highlight, R.drawable.widget_highlight_outline);
        else if (strip) prayer.setImageViewResource(R.id.widget_prayer_highlight, R.drawable.widget_strip_highlight);
        prayer.setViewVisibility(R.id.widget_prayer_highlight, next ? View.VISIBLE : View.GONE);
        if (strip && next) prayer.setContentDescription(R.id.widget_prayer_name,
                name + ", " + data.text(index == 1 ? "phone_fajr_ends" : "phone_next", ar)
                        + (day.start > now ? ", " + data.text("phone_tomorrow", ar) : ""));
        prayer.setInt(R.id.widget_prayer_highlight, "setColorFilter", accent);
        prayer.setTextColor(R.id.widget_prayer_name, next ? accent : ink);
        prayer.setTextColor(R.id.widget_prayer_time, next ? accent : ink);
        for (int id : new int[] {R.id.widget_prayer_name, R.id.widget_prayer_time})
            prayer.setTextViewTextSize(
                    id,
                    android.util.TypedValue.COMPLEX_UNIT_SP,
                    (strip ? 11 : 12) * larger * options.size / 100f);
        return prayer;
    }

    private String place() throws Exception {
        return settings.locationLabel(locale, ar);
    }

    private int prayerIcon(int prayer) {
        switch (prayer) {
            case 0: return R.drawable.companion_icon_fajr;
            case 1: return R.drawable.companion_icon_sunrise;
            case 2: return R.drawable.companion_icon_dhuhr;
            case 3: return R.drawable.companion_icon_asr;
            case 4: return R.drawable.companion_icon_maghrib;
            case 5: return R.drawable.companion_icon_isha;
            default: throw new IllegalArgumentException("Invalid prayer icon");
        }
    }

    private int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private String text(String value) {
        return tv.miqat.core.DisplayText.INSTANCE.digits(value, eastern);
    }
}
