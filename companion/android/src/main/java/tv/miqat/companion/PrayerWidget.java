package tv.miqat.companion;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.*;
import android.content.*;
import android.os.Bundle;
import android.os.Build;
import android.util.Log;
import android.util.SizeF;
import android.widget.RemoteViews;

import java.util.*;
import tv.miqat.companion.core.PhonePrayerRules;
import tv.miqat.core.PrayerSelection;

/** Offline widget rendering, refreshed by the existing prayer lifecycle and launcher. */
public class PrayerWidget extends AppWidgetProvider {
    private static final String TAG = "MiqatPrayerWidget";
    // Android needs a receiver component per default size in the launcher picker.
    public static final class Next extends PrayerWidget {}

    /** Next prayer and Two prayers on one wide row. */
    public static final class Wide extends PrayerWidget {}

    public static final class Strip extends PrayerWidget {}

    public static final class Circle extends PrayerWidget {}

    static ComponentName component(Context context, String layout) {
        return new ComponentName(
                context,
                layout.equals("next")
                        ? Next.class
                        : layout.equals("strip") ? Strip.class
                        : layout.equals("circle") ? Circle.class : PrayerWidget.class);
    }

    static ComponentName component(Context context, WidgetOptions options) {
        return options.format.equals("wide") || options.format.equals("pair")
                ? options.layout.equals("next") ? new ComponentName(context, Wide.class) : component(context, options.layout)
                : component(context, options.layout);
    }

    private static java.util.List<ComponentName> components(Context context) {
        java.util.List<ComponentName> all = new java.util.ArrayList<>();
        for (String layout : WidgetOptions.LAYOUTS) all.add(component(context, layout));
        all.add(new ComponentName(context, Wide.class));
        return all;
    }

    static int[] ids(Context context) {
        java.util.List<Integer> all = new java.util.ArrayList<>();
        for (ComponentName component : components(context))
            for (int id : AppWidgetManager.getInstance(context).getAppWidgetIds(component)) all.add(id);
        int[] ids = new int[all.size()];
        for (int i = 0; i < ids.length; i++) ids[i] = all.get(i);
        return ids;
    }

    /** Android's own picker adds the wide widget before Miqat saves any options for it. */
    static boolean isWide(Context context, int id) {
        AppWidgetProviderInfo info = AppWidgetManager.getInstance(context).getAppWidgetInfo(id);
        return info != null && new ComponentName(context, Wide.class).equals(info.provider);
    }

    static String initialLayout(Context context, int id) {
        if (isWide(context, id)) return "next";
        AppWidgetProviderInfo info = AppWidgetManager.getInstance(context).getAppWidgetInfo(id);
        if (info != null)
            for (String layout : WidgetOptions.LAYOUTS)
                if (component(context, layout).equals(info.provider)) return layout;
        return "day";
    }

    static final String PINNED = "tv.miqat.companion.WIDGET_PINNED";
    private static final String ROLLOVER = "tv.miqat.companion.WIDGET_ROLLOVER";
    private static final String PRAYER_TIME = "prayer-time";
    /** Launchers report two to four sizes. More would exceed Android's limit for widget pictures. */
    private static final int LARGEST_SIZE_COUNT = 8;
    static final long RING_REFRESH_INTERVAL_MS = 10 * 60_000L;

    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (ROLLOVER.equals(intent.getAction()))
            refreshWidgets(context, intent.getLongExtra(PRAYER_TIME, 0) > System.currentTimeMillis());
        if (PINNED.equals(intent.getAction())) {
            int id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1);
            if (owns(context, id)
                    && WidgetOptions.from(context, intent.getStringExtra("options"))
                            .save(context, id)) update(context, id);
        }
    }

    static boolean owns(Context context, int id) {
        AppWidgetProviderInfo info = AppWidgetManager.getInstance(context).getAppWidgetInfo(id);
        return info != null && components(context).contains(info.provider);
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) render(context, id, WidgetOptions.read(context, id));
        scheduleRefresh(context, ids(context));
    }

    @Override
    public void onAppWidgetOptionsChanged(
            Context context, AppWidgetManager manager, int id, Bundle options) {
        update(context, id);
    }

    @Override
    public void onDeleted(Context context, int[] ids) {
        android.content.SharedPreferences.Editor editor = PhoneStore.preferences(context).edit();
        for (int id : ids) editor.remove("widget-" + id);
        editor.apply();
        scheduleRefresh(context, ids(context));
    }

    @Override
    public void onDisabled(Context context) {
        scheduleRefresh(context, ids(context));
    }

    static void update(Context context, int id) {
        render(context, id, WidgetOptions.read(context, id));
        scheduleRefresh(context, ids(context));
    }

    private static void render(Context context, int id, WidgetOptions options) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        manager.updateAppWidget(id, responsive(context, options, manager.getAppWidgetOptions(id)));
    }

    /** The launcher's Add preview. Its size is not known in advance, so Android 12 picks from several. */
    static RemoteViews preview(Context context, WidgetOptions options, int width, int height) {
        if (Build.VERSION.SDK_INT < 31) return WidgetRenderer.initial(context, options, width, height);
        Map<SizeF, RemoteViews> layouts = new LinkedHashMap<>();
        for (float across : new float[] {0.62f, 0.8f, 1f}) for (float down : new float[] {0.7f, 1f}) {
            int w = Math.round(width * across), h = Math.round(height * down);
            if (options.layout.equals("circle")) w = h = Math.round(width * (across + down) / 2);
            layouts.put(new SizeF(w, h), WidgetRenderer.create(context, options, w, h));
        }
        return new RemoteViews(layouts);
    }

    @SuppressWarnings("deprecation")
    static RemoteViews responsive(Context context, WidgetOptions options, Bundle bounds) {
        if (Build.VERSION.SDK_INT >= 31) {
            ArrayList<SizeF> sizes = bounds.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES);
            if (sizes != null && !sizes.isEmpty()) {
                Map<SizeF, RemoteViews> layouts = new LinkedHashMap<>();
                for (Object item : sizes) {
                    if (!(item instanceof SizeF)) continue;
                    SizeF size = (SizeF) item;
                    if (!Float.isFinite(size.getWidth()) || !Float.isFinite(size.getHeight())
                            || size.getWidth() <= 0 || size.getHeight() <= 0) continue;
                    if (layouts.size() == LARGEST_SIZE_COUNT) break;
                    layouts.put(size, WidgetRenderer.create(context, options, Math.round(size.getWidth()), Math.round(size.getHeight())));
                }
                if (!layouts.isEmpty()) return new RemoteViews(layouts);
            }
        }
        int minWidth = bounds.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH),
                minHeight = bounds.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT),
                maxWidth = bounds.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, minWidth),
                maxHeight = bounds.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, minHeight);
        if (minWidth <= 0 || minHeight <= 0)
            return WidgetRenderer.create(context, options, 0, 0);
        if (maxWidth <= 0) maxWidth = minWidth;
        if (maxHeight <= 0) maxHeight = minHeight;
        RemoteViews portrait = WidgetRenderer.create(context, options, minWidth, maxHeight);
        if (minWidth == maxWidth && minHeight == maxHeight) return portrait;
        return new RemoteViews(WidgetRenderer.create(context, options, maxWidth, minHeight), portrait);
    }

    static void updateAll(Context context) {
        refreshWidgets(context, false);
    }

    private static void refreshWidgets(Context context, boolean ringsOnly) {
        try {
            int[] widgets = ids(context);
            scheduleRefresh(context, widgets);
            for (int id : widgets) {
                WidgetOptions options = WidgetOptions.read(context, id);
                if (!ringsOnly || options.drawsRing()) render(context, id, options);
            }
        } catch (RuntimeException unavailable) {
            android.util.Log.w(
                    "MiqatWidget", "Widget host update failed; the host may retry later");
        }
    }

    private static synchronized void scheduleRefresh(Context context, int[] widgets) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        Intent intent = new Intent(context, PrayerWidget.class).setAction(ROLLOVER);
        try {
            if (widgets.length > 0) {
                PhoneStore settings = PhoneStore.read(context);
                long now = System.currentTimeMillis();
                PrayerSelection next = settings.locationReady
                        ? PhonePrayerRules.INSTANCE.nextPrayer(settings.day(now, 0).times, settings.day(now, 1).times, now)
                        : null;
                if (next != null) {
                    long prayer = (long) next.getNextTime();
                    long target = prayer;
                    for (int id : widgets) {
                        if (WidgetOptions.read(context, id).drawsRing()) {
                            // A minute-by-minute redraw exhausts Android's background alarm quota.
                            // Keep capacity for prayer boundaries while the launcher ticks the countdown.
                            long nextRing = (now / RING_REFRESH_INTERVAL_MS + 1) * RING_REFRESH_INTERVAL_MS;
                            target = Math.min(prayer, nextRing);
                            break;
                        }
                    }
                    PendingIntent refresh = PendingIntent.getBroadcast(context, 0,
                            intent.putExtra(PRAYER_TIME, prayer),
                            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
                    if (PhoneAlarms.exact(context)) {
                        try {
                            alarms.setExact(AlarmManager.RTC, target, refresh);
                            return;
                        } catch (SecurityException revoked) {
                            Log.w(TAG, "Timing access revoked", revoked);
                            // Timing access can be revoked while settings are being applied.
                        }
                    }
                    alarms.set(AlarmManager.RTC, target, refresh);
                    return;
                }
            }
        } catch (Exception unavailable) {
            android.util.Log.w("MiqatWidget", "Cannot schedule widget refresh");
        }
        PendingIntent refresh = PendingIntent.getBroadcast(context, 0, intent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_NO_CREATE);
        if (refresh != null) {
            alarms.cancel(refresh);
            refresh.cancel();
        }
    }
}
