package tv.miqat.companion;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;

import android.util.Log;
import org.json.*;

import tv.miqat.companion.core.PhonePrayerRules;
import tv.miqat.core.ReminderEvent;

import java.util.*;

/** One next prayer event and a bounded daily recovery check; never an idle service. */
final class PhoneAlarms {
    private static final String TAG = "MiqatPhoneAlarms";
    static final String FIRE = "tv.miqat.companion.PRAYER_ALARM",
            REFRESH = "tv.miqat.companion.REFRESH_ALARMS";
    static final String ALERTS = PhonePrayerRules.ALERTS_CHANNEL,
            REMINDERS = PhonePrayerRules.REMINDERS_CHANNEL,
            FASTING = "phone-fasting",
            PLAYBACK = "phone-adhan",
            SCREEN = "phone-adhan-screen",
            SILENT = PhonePrayerRules.SILENT_CHANNEL,
            VIBRATION = PhonePrayerRules.VIBRATION_CHANNEL,
            ALERTS_VIBRATION = PhonePrayerRules.ALERTS_VIBRATION_CHANNEL,
            REMINDERS_VIBRATION = PhonePrayerRules.REMINDERS_VIBRATION_CHANNEL;
    private static final int EVENT = 41701, MAINTENANCE = 41702;

    private static AlarmManager manager(Context c) {
        return (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
    }

    static boolean exact(Context c) {
        return Build.VERSION.SDK_INT < 31 || manager(c).canScheduleExactAlarms();
    }

    static boolean notifications(Context c) {
        return (Build.VERSION.SDK_INT < 33
                        || c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                                == PackageManager.PERMISSION_GRANTED)
                && c.getSystemService(NotificationManager.class).areNotificationsEnabled();
    }

    static boolean arabic(Context c) {
        String language = PhoneStore.language(c);
        return language.equals("ar")
                || language.equals("system") && Locale.getDefault().getLanguage().equals("ar");
    }

    static String text(Context c, String key) {
        try {
            return PhoneData.get(c).text(key, arabic(c));
        } catch (Exception unavailable) {
            Log.w(TAG, "Localized app name unavailable", unavailable);
            return "Miqat";
        }
    }

    static PendingIntent open(Context c) {
        return PendingIntent.getActivity(
                c,
                41700,
                new Intent(c, MainActivity.class)
                        .putExtra("prayer-home", true)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent pending(Context c, String action, int code, String id) {
        return PendingIntent.getBroadcast(
                c,
                code,
                new Intent(c, PrayerAlarm.class).setAction(action).putExtra("event", id),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void channels(Context c) throws Exception {
        NotificationManager manager = c.getSystemService(NotificationManager.class);
        for (String id : new String[] {ALERTS, REMINDERS, ALERTS_VIBRATION, REMINDERS_VIBRATION, FASTING}) {
            boolean vibrate = id.equals(ALERTS_VIBRATION) || id.equals(REMINDERS_VIBRATION);
            String name = text(c, id.equals(FASTING) ? "phone_fasting"
                    : id.equals(ALERTS) || id.equals(ALERTS_VIBRATION) ? "phone_home" : "phone_audio");
            if (vibrate) name += " · " + text(c, "phone_vibrate");
            NotificationChannel tone = new NotificationChannel(id, name, NotificationManager.IMPORTANCE_HIGH);
            tone.setSound(android.net.Uri.parse("android.resource://" + c.getPackageName() + "/raw/"
                    + c.getResources().getResourceEntryName(R.raw.miqat_short_tone)),
                    new android.media.AudioAttributes.Builder()
                            .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
                            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            tone.enableVibration(vibrate);
            if (vibrate) tone.setVibrationPattern(new long[] {0, 120, 100, 120});
            manager.createNotificationChannel(tone);
        }
        NotificationChannel audio =
                new NotificationChannel(
                        PLAYBACK, text(c, "phone_adhan"), NotificationManager.IMPORTANCE_LOW);
        audio.setSound(null, null);
        audio.enableVibration(false);
        manager.createNotificationChannel(audio);
        for (int mode : new int[] {3, 4}) {
            NotificationChannel quiet =
                    new NotificationChannel(
                            mode == 3 ? VIBRATION : SILENT,
                            text(c, mode == 3 ? "phone_vibration" : "phone_silent"),
                            NotificationManager.IMPORTANCE_HIGH);
            quiet.setSound(null, null);
            quiet.enableVibration(mode == 3);
            if (mode == 3) quiet.setVibrationPattern(new long[] {0, 120, 100, 120});
            manager.createNotificationChannel(quiet);
        }
    }

    static boolean fullScreenAllowed(Context c) {
        return Build.VERSION.SDK_INT < 34
                || c.getSystemService(NotificationManager.class).canUseFullScreenIntent();
    }

    static String playbackChannel(Context c, boolean screen) {
        if (!screen) return PLAYBACK;
        NotificationChannel channel =
                new NotificationChannel(
                        SCREEN, text(c, "phone_full_screen"), NotificationManager.IMPORTANCE_HIGH);
        channel.setSound(null, null);
        channel.enableVibration(false);
        c.getSystemService(NotificationManager.class).createNotificationChannel(channel);
        return SCREEN;
    }

    static boolean channel(Context c, String id) {
        NotificationChannel channel =
                c.getSystemService(NotificationManager.class).getNotificationChannel(id);
        return notifications(c) && available(channel);
    }

    private static boolean available(NotificationChannel channel) {
        return channel != null && channel.getImportance() != NotificationManager.IMPORTANCE_NONE;
    }

    record NoticeChannel(String base, String clip, int prayer) {
        NoticeChannel(String base) {
            this(base, null, -1);
        }

        boolean vibrate() {
            return base.equals(ALERTS_VIBRATION) || base.equals(REMINDERS_VIBRATION);
        }

        String select(Map<String, NotificationChannel> current) {
            NotificationChannel channel = current.get(base);
            if (clip == null || !available(channel) || channel.getSound() == null) return base;
            return "phone-spoken-" + clip + (vibrate() ? "-vibrate" : "");
        }
    }

    private static NoticeChannel noticeChannel(PhoneStore settings, String kind, int mode,
            int prayer, int weekday, boolean vibrate) {
        String base = PhonePrayerRules.INSTANCE.noticeChannel(mode, vibrate, !kind.equals("call"));
        String clip = settings.announcementClip(kind, mode, prayer, weekday);
        return clip == null ? new NoticeChannel(base) : new NoticeChannel(base, clip, prayer);
    }

    private static void requiredMode(Set<NoticeChannel> channels, PhoneStore settings,
            int prayer, int weekday, int mode, boolean vibrate) {
        if (mode == 0) return;
        int callMode = settings.callMode(prayer, mode);
        channels.add(callMode == 2 ? new NoticeChannel(playbackChannelFor(settings))
                : noticeChannel(settings, "call", callMode, prayer, weekday, vibrate));
        if (settings.before[prayer] > 0)
            channels.add(noticeChannel(settings, "before", mode, prayer, weekday, vibrate));
        if (settings.after[prayer] > 0)
            channels.add(noticeChannel(settings, "after", mode, prayer, weekday, vibrate));
    }

    static Set<NoticeChannel> requiredNotices(PhoneStore settings) {
        Set<NoticeChannel> required = new HashSet<>();
        boolean quiet = settings.value("quiet.enabled").equals("true"),
                allDay = quiet && settings.number("quiet.start") == settings.number("quiet.end");
        for (int prayer = 0; prayer < 6; prayer++) {
            if (!settings.prayerEnabled(prayer)) continue;
            int weekdays = settings.number("call." + PhoneStore.PRAYERS[prayer] + ".weekdays");
            for (int weekday = 0; weekday < 7; weekday++) {
                if ((weekdays & (1 << weekday)) == 0) continue;
                if (!allDay) requiredMode(required, settings, prayer, weekday,
                        settings.effectiveMode(prayer, weekday), settings.vibrateOnDay(prayer, weekday));
                if (quiet) requiredMode(required, settings, prayer, weekday, settings.quietMode(), settings.quietMode() == 3);
            }
        }
        return required;
    }

    private static Map<String, NotificationChannel> currentChannels(NotificationManager manager) {
        Map<String, NotificationChannel> current = new HashMap<>();
        for (NotificationChannel channel : manager.getNotificationChannels())
            current.put(channel.getId(), channel);
        return current;
    }

    private static String playbackChannelFor(PhoneStore settings) {
        return settings.value("reminders.full-screen").equals("true") ? SCREEN : PLAYBACK;
    }

    static String status(Context c, PhoneStore settings) {
        if (!settings.enabled || !settings.anyAlerts()) return "phone_alerts_off";
        if (!settings.locationReady) return "phone_location_needed";
        if (!notifications(c)) return "phone_permission_missing";
        Map<String, NotificationChannel> current = currentChannels(c.getSystemService(NotificationManager.class));
        for (NoticeChannel notice : requiredNotices(settings))
            if (!available(current.get(notice.select(current)))) return "phone_permission_missing";
        String error = PhoneStore.preferences(c).getString("alarm-error", "");
        return error.isEmpty() ? exact(c) ? "phone_alerts_ready" : "phone_alerts_approximate" : error;
    }

    static String rebuild(Context context) {
        Context c = context.getApplicationContext();
        try { PhoneVolume.recover(c); }
        catch (Exception restricted) { android.util.Log.w("Miqat","Volume restoration deferred",restricted); }
        PrayerWidget.updateAll(c);
        synchronized (PhoneStore.LOCK) {
            try {
                cancel(c);
                channels(c);
                if (c.getSystemService(UserManager.class).isUserUnlocked())
                    PhoneStore.preferences(c)
                            .edit()
                            .putString(
                                    "language-mode",
                                    c.getSharedPreferences("companion", 0)
                                            .getString("language", "system"))
                            .apply();
                PhoneStore settings = PhoneStore.read(c);
                playbackChannel(c, settings.value("reminders.full-screen").equals("true"));
                PhonePlayback.applySettings(c);
                boolean allowed = notifications(c);
                if (!allowed) PhonePlayback.stop(c);
                boolean prayers = settings.enabled && settings.anyAlerts();
                boolean fasting = PhoneFasting.preferences(settings).getEnabled() && channel(c, FASTING);
                if ((!prayers && !fasting) || !settings.locationReady || !allowed) return status(c, settings);
                if (prayers) provisionSpokenChannels(c, settings);
                long now = System.currentTimeMillis();
                double[][] days = settings.days(now);
                String[] handled = handled(c);
                ReminderEvent event = prayers ? settings.nextEvent(days, now, handled) : null;
                if (fasting) {
                    ReminderEvent fast = PhoneFasting.next(settings, now, handled);
                    if (fast != null && (event == null || fast.getTime() < event.getTime())) event = fast;
                }
                if (event != null) arm(c, event, now);
                else {
                    Calendar tomorrow = new GregorianCalendar(settings.zone());
                    tomorrow.setTimeInMillis(now);
                    tomorrow.add(Calendar.DAY_OF_MONTH, 1);
                    tomorrow.set(Calendar.HOUR_OF_DAY, 0);
                    tomorrow.set(Calendar.MINUTE, 5);
                    tomorrow.set(Calendar.SECOND, 0);
                    tomorrow.set(Calendar.MILLISECOND, 0);
                    manager(c)
                            .setAndAllowWhileIdle(
                                    AlarmManager.RTC_WAKEUP,
                                    tomorrow.getTimeInMillis(),
                                    pending(c, REFRESH, MAINTENANCE, ""));
                }
                if (!PhoneStore.preferences(c)
                        .edit()
                        .putString("alarm-error", days.length == 0 && event == null ? "phone_unavailable" : "")
                        .commit()) return "phone_save_failed";
                return status(c, settings);
            } catch (Exception failure) {
                android.util.Log.w("MiqatAlarms", "Prayer alarms not scheduled", failure);
                PhoneStore.preferences(c)
                        .edit()
                        .putString("alarm-error", "phone_settings_failed")
                        .apply();
                return "phone_settings_failed";
            }
        }
    }

    static void cancel(Context c) {
        manager(c).cancel(pending(c, FIRE, EVENT, ""));
        manager(c).cancel(pending(c, REFRESH, MAINTENANCE, ""));
        if (!PhoneStore.preferences(c).edit().remove("next-event").commit())
            throw new IllegalStateException("Cannot clear scheduled alarm");
    }

    static void arm(Context c, ReminderEvent event, long now) throws Exception {
        JSONObject value =
                new JSONObject()
                        .put("id", event.getId())
                        .put("kind", event.getKind())
                        .put("prayer", event.getPrayer())
                        .put("time", event.getTime())
                        .put("prayerTime", event.getPrayerTime());
        if (!PhoneStore.preferences(c).edit().putString("next-event", value.toString()).commit())
            throw new java.io.IOException("Cannot save alarm");
        long time = Math.max((long) event.getTime(), now + 500);
        PendingIntent operation = pending(c, FIRE, EVENT, event.getId());
        try {
            if (exact(c)) {
                try {
                    manager(c).setAlarmClock(new AlarmManager.AlarmClockInfo(time, open(c)), operation);
                    return;
                } catch (SecurityException revoked) {
                    Log.w(TAG, "Exact alarm access revoked", revoked);
                    // Exact access can be revoked between inspection and registration.
                }
            }
            manager(c).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, operation);
            value.put("approximate", true);
            if (!PhoneStore.preferences(c).edit().putString("next-event", value.toString()).commit()) {
                manager(c).cancel(operation);
                throw new java.io.IOException("Cannot save approximate alarm");
            }
        } catch (RuntimeException failure) {
            PhoneStore.preferences(c).edit().remove("next-event")
                    .putString("alarm-error", "phone_permission_missing").apply();
            throw failure;
        }
    }

    private static String[] handled(Context c) throws Exception {
        String raw = PhoneStore.preferences(c).getString("handled", "[]");
        if (raw.length() > 16384) throw new java.io.IOException("Claim record too large");
        JSONArray saved = new JSONArray(raw);
        if (saved.length() > 64) throw new java.io.IOException("Too many claims");
        String[] result = new String[saved.length()];
        for (int i = 0; i < result.length; i++) {
            if (!(saved.get(i) instanceof String))
                throw new java.io.IOException("Invalid claim type");
            result[i] = saved.getString(i);
        }
        return result;
    }

    static ReminderEvent claim(Context c, String requested, long now) throws Exception {
        synchronized (PhoneStore.LOCK) {
            String raw = PhoneStore.preferences(c).getString("next-event", "");
            if (raw.isEmpty() || raw.length() > 1024 || requested == null) return null;
            JSONObject value = new JSONObject(raw);
            String id = value.getString("id"), kind = value.getString("kind");
            boolean fasting = PhoneFasting.kind(kind);
            int prayer = value.getInt("prayer");
            if (!id.equals(requested)
                    || !tv.miqat.core.PrayerRules.INSTANCE.isPrayer(prayer)
                    || !fasting && !Arrays.asList("call", "before", "after").contains(kind)
                    || !PhonePrayerRules.INSTANCE.due(value.getDouble("time"), now)) return null;
            PhoneStore settings = PhoneStore.read(c);
            if (!settings.locationReady || !notifications(c)) return null;
            if (fasting ? !channel(c, FASTING) : !settings.enabled || !settings.prayerEnabled(prayer))
                return null;
            ReminderEvent event = new ReminderEvent(id, kind, prayer,
                    value.getDouble("time"), value.getDouble("prayerTime"));
            if (fasting && (!PhoneFasting.stillTimely(event, now) || !PhoneFasting.matches(settings, event)))
                return null;
            if (!fasting) {
                int minutes = kind.equals("before") ? -settings.before[prayer]
                        : kind.equals("after") ? settings.after[prayer] : 0;
                if (!kind.equals("call") && (minutes == 0
                        || event.getTime() != event.getPrayerTime() + minutes * 60_000L)) return null;
            }
            List<String> claims = new ArrayList<>(Arrays.asList(handled(c)));
            if (claims.contains(id)) return null;
            claims.add(id);
            while (claims.size() > 64) claims.remove(0);
            if (!PhoneStore.preferences(c)
                    .edit()
                    .putString("handled", new JSONArray(claims).toString())
                    .commit()) throw new java.io.IOException("Cannot save claim");
            return fasting || settings.eventMode(event) > 0 ? event : null;
        }
    }

    static boolean notifyTest(Context c, boolean failure) {
        try {
            channels(c);
            if (!channel(c, ALERTS)) return false;
            Notification notice = new Notification.Builder(c, ALERTS)
                    .setSmallIcon(R.drawable.companion_icon_mihrab)
                    .setContentTitle(text(c, "phone_test_notification"))
                    .setContentText(failure ? text(c, "phone_test_failed") : "Miqat")
                    .setContentIntent(open(c)).setAutoCancel(true)
                    .setCategory(Notification.CATEGORY_REMINDER).build();
            c.getSystemService(NotificationManager.class).notify(PhoneAlertTest.NOTICE, notice);
            return true;
        } catch (Exception unavailable) { Log.w(TAG, "Alarm state unavailable", unavailable); return false; }
    }

    static void notify(Context c, ReminderEvent event, boolean failure) {
        try {
            channels(c);
            PhoneStore settings = PhoneStore.read(c);
            if (PhoneFasting.kind(event.getKind())) {
                notifyFasting(c, settings, event);
                return;
            }
            if (!settings.enabled || !settings.locationReady) return;
            int mode = settings.eventMode(event);
            if (mode == 0) return;
            Calendar date = new GregorianCalendar(settings.zone());
            date.setTimeInMillis((long) event.getPrayerTime());
            NoticeChannel notice = noticeChannel(settings, event.getKind(), mode, event.getPrayer(),
                    date.get(Calendar.DAY_OF_WEEK) - 1, settings.eventVibrate(event));
            String channel = notice.clip() == null ? notice.base()
                    : notice.select(provisionSpokenChannels(c, settings, Collections.singleton(notice)));
            if (!channel(c, channel)) return;
            String name = settings.prayerName(event.getPrayer(), event.getPrayerTime(), arabic(c));
            String key =
                    event.getKind().equals("before")
                            ? "phone_advance_title"
                            : event.getKind().equals("after")
                                    ? "phone_after_title"
                                    : "phone_adhan_title";
            String title = String.format(Locale.getDefault(), text(c, key), name);
            Notification n =
                    new Notification.Builder(c, channel)
                            .setSmallIcon(R.drawable.companion_icon_mihrab)
                            .setContentTitle(title)
                            .setContentText(
                                    failure ? text(c, "phone_audio_failed") : "Miqat · " + name)
                            .setContentIntent(open(c))
                            .setAutoCancel(true)
                            .setCategory(Notification.CATEGORY_REMINDER)
                            .build();
            int kind =
                    event.getKind().equals("call") ? 0 : event.getKind().equals("before") ? 1 : 2;
            c.getSystemService(NotificationManager.class)
                    .notify(42000 + event.getPrayer() * 3 + kind, n);
        } catch (Exception unavailable) {
            android.util.Log.w("MiqatAlarms", "Prayer notice not shown", unavailable);
            PhoneStore.preferences(c)
                    .edit()
                    .putString("alarm-error", "phone_permission_missing")
                    .apply();
        }
    }

    static void provisionSpokenChannels(Context c, PhoneStore settings) {
        Set<NoticeChannel> required = requiredNotices(settings);
        if (required.stream().anyMatch(notice -> notice.clip() != null))
            provisionSpokenChannels(c, settings, required);
    }

    private static Map<String, NotificationChannel> provisionSpokenChannels(Context c,
            PhoneStore settings, Set<NoticeChannel> required) {
        NotificationManager manager = c.getSystemService(NotificationManager.class);
        synchronized (PhoneStore.LOCK) {
            Map<String, NotificationChannel> current = currentChannels(manager);
            List<NotificationChannel> missing = new ArrayList<>();
            for (NoticeChannel notice : required) {
                String id = notice.select(current);
                if (!id.equals(notice.base()) && !current.containsKey(id)) {
                    NotificationChannel spoken = spokenChannel(c, settings, notice, id, current.get(notice.base()));
                    missing.add(spoken);
                    current.put(id, spoken);
                }
            }
            if (!missing.isEmpty()) manager.createNotificationChannels(missing);
            return current;
        }
    }

    private static NotificationChannel spokenChannel(Context c, PhoneStore settings, NoticeChannel notice,
            String id, NotificationChannel base) {
        String clip = notice.clip();
        boolean ar = arabic(c);
        String prayerName = clip.endsWith("_jumuah") ? settings.data.text("jumuah", ar)
                : settings.data.prayerName(notice.prayer(), ar);
        String name = settings.data.text(clip.startsWith("before_") ? "remindVoiceRow" : "announceRow", ar)
                + " · " + prayerName + (notice.vibrate() ? " · " + text(c, "phone_vibrate") : "");
        NotificationChannel spoken = new NotificationChannel(id, name, base.getImportance());
        spoken.setSound(new android.net.Uri.Builder().scheme("android.resource").authority(c.getPackageName())
                .appendPath("raw").appendPath(c.getResources().getResourceEntryName(spokenRecording(clip))).build(), base.getAudioAttributes());
        inheritVibration(spoken, base);
        return spoken;
    }

    static int spokenRecording(String clip) {
        return switch (clip) {
            case "before_fajr" -> R.raw.before_fajr;
            case "before_dhuhr" -> R.raw.before_dhuhr;
            case "before_jumuah" -> R.raw.before_jumuah;
            case "before_asr" -> R.raw.before_asr;
            case "before_maghrib" -> R.raw.before_maghrib;
            case "before_isha" -> R.raw.before_isha;
            case "now_fajr" -> R.raw.now_fajr;
            case "now_dhuhr" -> R.raw.now_dhuhr;
            case "now_jumuah" -> R.raw.now_jumuah;
            case "now_asr" -> R.raw.now_asr;
            case "now_maghrib" -> R.raw.now_maghrib;
            case "now_isha" -> R.raw.now_isha;
            default -> throw new IllegalArgumentException("Unknown spoken notice: " + clip);
        };
    }

    static void inheritVibration(NotificationChannel spoken, NotificationChannel base) {
        spoken.setVibrationPattern(base.getVibrationPattern());
        spoken.enableVibration(base.shouldVibrate());
    }

    private static void notifyFasting(Context c, PhoneStore settings, ReminderEvent event) {
        if (!channel(c, FASTING) || !PhoneFasting.stillTimely(event, System.currentTimeMillis())
                || !PhoneFasting.matches(settings, event)) return;
        boolean eve = tv.miqat.companion.core.FastingRules.EVE.equals(event.getKind());
        boolean suhoor = tv.miqat.companion.core.FastingRules.SUHOOR.equals(event.getKind());
        boolean ar = arabic(c);
        String title = text(c, eve ? "phone_fasting_eve_notice" : suhoor ? "phone_suhoor_notice" : "phone_iftar_notice");
        String details = eve
                ? PhoneTime.hijri(settings, (long) event.getPrayerTime(), ar)
                : String.format(Locale.ROOT, text(c, suhoor ? "phone_suhoor_time" : "phone_iftar_time"),
                        PhoneTime.at(c, settings, event.getPrayerTime(), ar));
        Notification notice = new Notification.Builder(c, FASTING)
                .setSmallIcon(R.drawable.companion_icon_mihrab)
                .setContentTitle(title)
                .setContentText(details)
                .setContentIntent(open(c))
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_REMINDER)
                .build();
        c.getSystemService(NotificationManager.class).notify(eve ? 42032 : suhoor ? 42030 : 42031, notice);
    }
}
