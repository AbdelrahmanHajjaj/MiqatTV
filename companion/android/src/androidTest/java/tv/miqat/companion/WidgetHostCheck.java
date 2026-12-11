package tv.miqat.companion;

import android.Manifest;
import android.app.Instrumentation;
import android.appwidget.*;
import android.content.*;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.os.Build;
import android.view.*;
import android.widget.*;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Real launcher binding, per-instance configuration/cancel and update callbacks. */
final class WidgetHostCheck {
    static void run(Instrumentation test, MainActivity a, boolean capture) throws Exception {
        if (Build.VERSION.SDK_INT < 29)
            throw new IllegalStateException("Widget host fixture requires API 29+");
        PhoneStore original = PhoneStore.read(a);
        AppWidgetHost[] host = {null};
        AppWidgetHostView[] views = new AppWidgetHostView[5];
        int[] ids = new int[5];
        MainActivity[] editor = {null};
        test.getUiAutomation().adoptShellPermissionIdentity(Manifest.permission.BIND_APPWIDGET);
        try {
            PhoneUiCheck.on(
                    test,
                    () -> {
                        a.body.removeAllViews();
                        host[0] = new AppWidgetHost(a, 41939);
                        host[0].startListening();
                        AppWidgetManager manager = AppWidgetManager.getInstance(a);
                        for (int i = 0; i < ids.length; i++) {
                            ids[i] = host[0].allocateAppWidgetId();
                            PhoneUiCheck.check(
                                    manager.bindAppWidgetIdIfAllowed(
                                            ids[i],
                                            PrayerWidget.component(
                                                    a, i == 2 ? "next" : i == 3 ? "strip" : i == 4 ? "circle" : "day")),
                                    "System rejected test-owned widget binding");
                            views[i] =
                                    host[0].createView(a, ids[i], manager.getAppWidgetInfo(ids[i]));
                            a.body.addView(
                                    views[i], i == 4
                                            ? new LinearLayout.LayoutParams(a.views.dp(160), a.views.dp(160))
                                            : new LinearLayout.LayoutParams(-1, a.views.dp(340)));
                            android.os.Bundle initial = new android.os.Bundle();
                            setBounds(initial, i == 2 || i == 4 ? 160 : i == 3 ? 400 : 280,
                                    i == 2 || i == 4 ? 160 : i == 3 ? 140 : 330);
                            manager.updateAppWidgetOptions(ids[i], initial);
                            PrayerWidget.update(a, ids[i]);
                        }
                    });
            LiveUiCheck.untilUi(
                    test,
                    () -> {
                        LinearLayout rows = views[0].findViewById(R.id.widget_prayers);
                        return rows != null && rows.getChildCount() == 6;
                    });
            LiveUiCheck.untilUi(
                    test,
                    () ->
                            views[2].findViewById(R.id.widget_next).getVisibility() == View.VISIBLE
                                    && views[2].findViewById(R.id.widget_prayers).getVisibility()
                                            == View.GONE);
            LiveUiCheck.untilUi(
                    test,
                    () -> {
                        LinearLayout strip = views[3].findViewById(R.id.widget_strip);
                        return strip != null
                                && strip.getVisibility() == View.VISIBLE
                                && strip.getChildCount() == 6;
                    });
            for (int id : ids) {
                WidgetOptions defaults = WidgetOptions.read(a, id);
                PhoneUiCheck.check(defaults.hijri && !defaults.date,
                        "New widgets must default to Hijri without Gregorian date");
            }
            LiveUiCheck.untilUi(test, () -> views[4].findViewById(R.id.widget_circle_ring) != null
                    && ((TextView) views[4].findViewById(R.id.widget_title)).getText().toString()
                            .equals(a.phoneUi.digits(PhoneTime.hijri(a.phoneUi.settings, System.currentTimeMillis(), a.ar))));
            AppWidgetProviderInfo circle = AppWidgetManager.getInstance(a).getAppWidgetInfo(ids[4]);
            PhoneUiCheck.check(WidgetOptions.read(a, ids[4]).layout.equals("circle")
                            && circle.resizeMode == (AppWidgetProviderInfo.RESIZE_HORIZONTAL | AppWidgetProviderInfo.RESIZE_VERTICAL),
                    "Countdown circle must resize in both directions");
            int[] liveWidgets = {0, 2, 3, 4};
            String[] first = new String[liveWidgets.length];
            PhoneUiCheck.on(test, () -> {
                for (int i = 0; i < liveWidgets.length; i++) {
                    Chronometer clock = views[liveWidgets[i]].findViewById(R.id.widget_next_remaining);
                    first[i] = clock.getText().toString();
                    PhoneUiCheck.check(clock.isCountDown() && clock.getVisibility() == View.VISIBLE
                                    && first[i].matches(".*\\p{Nd}{1,2}:\\p{Nd}{2}.*"),
                            "Widget has no visible seconds countdown");
                }
            });
            LiveUiCheck.untilUi(test, () -> {
                for (int i = 0; i < liveWidgets.length; i++) {
                    Chronometer clock = views[liveWidgets[i]].findViewById(R.id.widget_next_remaining);
                    if (first[i].contentEquals(clock.getText())) return false;
                }
                return true;
            });
            responsivePreviews(test, a, capture);
            pickerPreviews(test, a, ids, capture);
            MainActivity circleEditor = (MainActivity) test.startActivitySync(
                    new Intent(a, MainActivity.class)
                            .setAction(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
                            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, ids[4])
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            editor[0] = circleEditor;
            TextView[] hosted = {null};
            float[] hostedSize = {0};
            PhoneUiCheck.on(test, () -> {
                View preview = circleEditor.body.findViewWithTag("widget.preview");
                int edge = View.MeasureSpec.makeMeasureSpec(a.views.dp(WidgetOptions.CIRCLE_SIZE), View.MeasureSpec.EXACTLY);
                View defaultCircle = preview.findViewById(R.id.widget_root);
                defaultCircle.measure(edge, edge);
                float normal = ((TextView) defaultCircle.findViewById(R.id.widget_next_label)).getTextSize();
                hosted[0] = views[4].findViewById(R.id.widget_next_label);
                hostedSize[0] = hosted[0].getTextSize();
                circleEditor.body.findViewWithTag("widget.size.120").performClick();
                View largeCircle = circleEditor.body.findViewWithTag("widget.preview").findViewById(R.id.widget_root);
                largeCircle.measure(edge, edge);
                PhoneUiCheck.check(((TextView) largeCircle.findViewById(R.id.widget_next_label)).getTextSize() > normal,
                        "120% did not enlarge the Circle preview");
            });
            LiveUiCheck.untilUi(test, () -> {
                TextView updated = views[4].findViewById(R.id.widget_next_label);
                return updated != hosted[0] && updated.getTextSize() > hostedSize[0];
            });
            PhoneUiCheck.check(WidgetOptions.read(a, ids[4]).size == 120, "Circle text size was not saved");
            PhoneUiCheck.on(test, circleEditor::finish);
            editor[0] = null;
            WidgetOptions legacy = WidgetOptions.from(a, "{\"background\":false}");
            WidgetOptions invalid = WidgetOptions.from(a, "{\"opacity\":999,\"shape\":\"unknown\",\"scene\":\"../private\"}");
            PhoneUiCheck.check(legacy.opacity == 0 && invalid.opacity == 100
                            && invalid.shape.equals("rounded") && invalid.scene.equals("plain"),
                    "Widget presentation migration/bounds accepted invalid options");
            retainedWidgetBackgrounds(test, a, ids[1], views[1], capture);
            MainActivity cancelled =
                    (MainActivity)
                            test.startActivitySync(
                                    new Intent(a, MainActivity.class)
                                            .setAction(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
                                            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, ids[0])
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            editor[0] = cancelled;
            PhoneUiCheck.on(
                    test,
                    () -> {
                        PhoneUiCheck.check(((Button)cancelled.getWindow().getDecorView().findViewWithTag("widget.add"))
                                .getText().toString().equals(cancelled.t("widget_add")),"A new widget must offer Add");
                        for (String layout : WidgetOptions.LAYOUTS) {
                            cancelled.body.findViewWithTag("widget.layout." + layout).performClick();
                            if (layout.equals("circle")) {
                                PhoneUiCheck.check(cancelled.body.findViewById(R.id.widget_circle_ring) != null
                                                && cancelled.body.findViewWithTag("widget.style.shape") == null,
                                        "Countdown circle preview lost its ring or offered alternate shapes");
                                continue;
                            }
                            PhoneUiCheck.check((cancelled.body.findViewById(R.id.widget_strip).getVisibility()==View.VISIBLE)==layout.equals("strip")
                                    && (cancelled.body.findViewById(R.id.widget_prayers).getVisibility()==View.VISIBLE)==layout.equals("day"),
                                    "Initial presentation selector previewed another widget: "+layout);
                        }
                        cancelled.body.findViewWithTag("widget.layout.next").performClick();
                        cancelled.back();
                    });
            LiveUiCheck.untilUi(test, cancelled::isDestroyed);
            editor[0] = null;
            PhoneUiCheck.check(
                    WidgetOptions.read(a, ids[0]).layout.equals("next"),
                    "Back discarded an immediately saved widget setting");
            MainActivity config =
                    (MainActivity)
                            test.startActivitySync(
                                    new Intent(a, MainActivity.class)
                                            .setAction(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
                                            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, ids[0])
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            editor[0] = config;
            PhoneUiCheck.on(
                    test,
                    () -> {
                        PhoneUiCheck.check(((Button)config.getWindow().getDecorView().findViewWithTag("widget.add"))
                                .getText().toString().equals(config.t("widget_update")),"Editing a placed widget still offers Add instead of Update");
                        config.body.findViewWithTag("widget.layout.next").performClick();
                        config.body.findViewWithTag("widget.size.120").performClick();
                        ((SeekBar) config.body.findViewWithTag("widget.opacity")).setProgress(42);
                        PhoneUiCheck.check(((ImageView) config.body.findViewById(R.id.widget_backdrop)).getImageAlpha() == 107
                                        && config.body.findViewById(R.id.widget_root).getAlpha() == 1f,
                                "Opacity must affect only the widget background");
                        config.body.findViewWithTag("widget.widget_hijri").performClick();
                        config.body.findViewWithTag("widget.widget_date").performClick();
                        config.body.findViewWithTag("widget.style.shape").performClick();
                        config.body.findViewWithTag("widget.shape.soft").performClick();
                        config.body.findViewWithTag("widget.style.appearance.background").performClick();
                        config.body.findViewWithTag("phone.appearance.background.option.app").performClick();
                        WidgetOptions immediate = WidgetOptions.read(config, ids[0]);
                        PhoneUiCheck.check(immediate.layout.equals("next") && immediate.size==120
                                        && immediate.opacity==42 && immediate.shape.equals("soft")
                                        && immediate.scene.equals("app")
                                        && config.getWindow().getDecorView().findViewWithTag("widget.cancel")==null,
                                "Widget edits must save before Android Add completion without a Cancel footer");
                        config.getWindow().getDecorView().findViewWithTag("widget.add").performClick();
                    });
            LiveUiCheck.untilUi(test, config::isDestroyed);
            editor[0] = null;
            LiveUiCheck.untilUi(
                    test,
                    () -> views[0].findViewById(R.id.widget_prayers).getVisibility() == View.GONE);
            PhoneUiCheck.on(
                    test,
                    () -> {
                        TextView time = views[0].findViewById(R.id.widget_next_time);
                        PhoneUiCheck.check(
                                !time.getText().toString().isEmpty(),
                                "Configured next-prayer widget has no time");
                        timetable(views[1], a.phoneUi.data);
                    });
            PhoneUiCheck.capture(
                    test, a, (a.ar ? "ar" : "en") + "-widget-host-independent", capture);
            WidgetOptions saved = WidgetOptions.read(a, ids[0]);
            PhoneUiCheck.check(
                    saved.layout.equals("next")
                            && saved.size == 120 && saved.opacity == 42 && !saved.hijri && saved.date
                            && saved.shape.equals("soft") && saved.scene.equals("app")
                            && WidgetOptions.read(a, ids[1]).layout.equals("day")
                            && WidgetOptions.read(a, ids[1]).opacity == 100
                            && WidgetOptions.read(a, ids[1]).hijri && !WidgetOptions.read(a, ids[1]).date,
                    "Widget instances did not retain independent configuration");
            String hijri = a.phoneUi.digits(PhoneTime.hijri(PhoneStore.read(a), System.currentTimeMillis(), a.ar));
            PhoneUiCheck.on(test, () -> {
                PhoneUiCheck.check(((TextView) views[1].findViewById(R.id.widget_title)).getText().toString().contains(hijri),
                        "Default Hijri date is missing from the actual hosted widget");
                java.text.SimpleDateFormat date = new java.text.SimpleDateFormat(
                        "EEE d MMM", new java.util.Locale(a.ar ? "ar" : "en"));
                date.setTimeZone(original.zone());
                String gregorian = a.phoneUi.digits(date.format(new java.util.Date()));
                PhoneUiCheck.check(((TextView) views[0].findViewById(R.id.widget_title))
                                .getText().toString().contains(gregorian),
                        "Opting into Gregorian did not update the actual hosted widget");
                ImageView background = views[0].findViewById(R.id.widget_backdrop);
                android.graphics.Bitmap bitmap = ((android.graphics.drawable.BitmapDrawable) background.getDrawable()).getBitmap();
                PhoneUiCheck.check(background.getImageAlpha() == 107
                                && android.graphics.Color.alpha(bitmap.getPixel(0, 0)) == 0
                                && bitmap.getByteCount() < 1024 * 1024,
                        "Hosted widget lost opacity/shape or exceeded a bounded image parcel");
                TextView name = views[1].findViewById(R.id.widget_prayer_name);
                TextView prayerTime = views[1].findViewById(R.id.widget_prayer_time);
                PhoneUiCheck.check(name.getTypeface().equals(a.getResources().getFont(R.font.alexandria_regular))
                                && prayerTime.getTypeface().equals(a.getResources().getFont(R.font.alexandria_semibold)),
                        "Hosted widget did not retain app typography");
            });
            PhoneUiCheck.on(
                    test,
                    () -> {
                        android.os.Bundle small =
                                AppWidgetManager.getInstance(a).getAppWidgetOptions(ids[1]);
                        setBounds(small, 280, 160);
                        AppWidgetManager.getInstance(a).updateAppWidgetOptions(ids[1], small);
                    });
            LiveUiCheck.untilUi(
                    test,
                    () -> views[1].findViewById(R.id.widget_prayers).getVisibility() == View.GONE);
            PhoneUiCheck.check(
                    WidgetOptions.read(a, ids[1]).layout.equals("day"),
                    "Resize overwrote chosen widget layout");
            PhoneUiCheck.on(
                    test,
                    () -> {
                        android.os.Bundle large =
                                AppWidgetManager.getInstance(a).getAppWidgetOptions(ids[1]);
                        setBounds(large, 280, 330);
                        AppWidgetManager.getInstance(a).updateAppWidgetOptions(ids[1], large);
                    });
            LiveUiCheck.untilUi(
                    test,
                    () ->
                            views[1].findViewById(R.id.widget_prayers).getVisibility()
                                    == View.VISIBLE);
            PhoneUiCheck.on(test, () -> {
                android.os.Bundle wide = AppWidgetManager.getInstance(a).getAppWidgetOptions(ids[1]);
                setBounds(wide, 400, 140);
                AppWidgetManager.getInstance(a).updateAppWidgetOptions(ids[1], wide);
            });
            MainActivity strip =
                    (MainActivity)
                            test.startActivitySync(
                                    new Intent(a, MainActivity.class)
                                            .setAction(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
                                            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, ids[1])
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            editor[0] = strip;
            PhoneUiCheck.on(
                    test,
                    () -> {
                        strip.body.findViewWithTag("widget.layout.strip").performClick();
                        strip.getWindow().getDecorView().findViewWithTag("widget.add").performClick();
                    });
            LiveUiCheck.untilUi(test, strip::isDestroyed);
            editor[0] = null;
            LiveUiCheck.untilUi(
                    test,
                    () -> {
                        LinearLayout cells = views[1].findViewById(R.id.widget_strip);
                        return cells != null
                                && cells.getVisibility() == View.VISIBLE
                                && cells.getChildCount() == 6;
                    });
            PhoneUiCheck.check(
                    WidgetOptions.read(a, ids[0]).layout.equals("next"),
                    "Editing the second widget changed the first");
            PhoneUiCheck.capture(test, a, (a.ar ? "ar" : "en") + "-widget-host-strip", capture);
            original.changed(Collections.singletonMap("prayer.location-ready", "false")).save(a);
            PrayerWidget.updateAll(a);
            for (AppWidgetHostView view : views)
                LiveUiCheck.untilUi(
                        test,
                        () -> {
                             TextView text = view.findViewById(view == views[4]
                                     ? R.id.widget_next_label : R.id.widget_times);
                            return text != null
                                    && text.getVisibility() == View.VISIBLE
                                    && text.getText()
                                            .toString()
                                            .equals(a.t("phone_location_needed"));
                        });
        } finally {
            if (editor[0] != null) PhoneUiCheck.on(test, editor[0]::finish);
            PhoneUiCheck.on(
                    test,
                    () -> {
                        if (host[0] != null) {
                            for (int id : ids) if (id != 0) host[0].deleteAppWidgetId(id);
                            host[0].stopListening();
                        }
                        for (AppWidgetHostView view : views)
                            if (view != null) a.body.removeView(view);
                    });
            test.getUiAutomation().dropShellPermissionIdentity();
            original.save(a);
            PrayerWidget.updateAll(a);
        }
    }

    private static void retainedWidgetBackgrounds(Instrumentation test, MainActivity a, int id, AppWidgetHostView view,
            boolean capture) throws Exception {
        String background = "appearance.background";
        String widget = "widget-" + id;
        String defaults = "widget-default";
        PhoneData live = PhoneData.get(a);
        JSONObject source = PhoneUiCheck.emptyMigrationFixture(live);
        List<String> choices = live.options(live.controls.get(background));
        choices.removeAll(List.of("dunes", "golden_coast"));
        JSONArray selectable = new JSONArray(choices);
        source.put("backgrounds", selectable);
        JSONArray controls = source.getJSONObject("contract").getJSONArray("controls");
        for (int i = 0; i < controls.length(); i++) {
            JSONObject control = controls.getJSONObject(i);
            if (control.getString("id").equals(background)) control.put("choices", selectable);
        }
        PhoneData retired = new PhoneData(a.catalog, source);
        List<String> retiredChoices = retired.options(retired.controls.get(background));
        PhoneUiCheck.check(!retiredChoices.contains("dunes") && !retiredChoices.contains("golden_coast"),
                "Widget fixture must retire both standalone backgrounds");

        SharedPreferences prefs = PhoneStore.preferences(a);
        String originalWidget = prefs.getString(widget, null);
        String originalDefaults = prefs.getString(defaults, null);
        PhoneUiCheck.check(WidgetOptions.read(a, id).scene.equals("plain"), "The hosted widget must start with Plain");
        Bitmap[] plain = {null};
        LiveUiCheck.untilUi(test, () -> {
            plain[0] = backdropBitmap(view);
            return plain[0] != null;
        });
        Field cache = PhoneUiCheck.cachedPhoneDataField();
        try {
            int opacity = 64;
            String goldenCoastRecord = new JSONObject().put("scene", "golden_coast").put("opacity", opacity)
                    .put("date", true).put("hijri", false).toString();
            PhoneUiCheck.check(prefs.edit().putString(widget, goldenCoastRecord)
                    .putString(defaults, "{\"scene\":\"dunes\"}").commit(), "Could not seed old widget options");
            PhoneUiCheck.on(test, () -> PrayerWidget.update(a, id));
            Bitmap goldenCoast = awaitBackdrop(test, view, opacity, false);
            PhoneUiCheck.check(!goldenCoast.sameAs(plain[0]), "Golden Coast must render before the catalog swap");
            String imageName = (a.ar ? "ar" : "en") + "-widget-golden-coast";
            if (capture) PhoneUiCheck.saveCapture(a, imageName + "-original", goldenCoast);
            synchronized (PhoneStore.LOCK) {
                cache.set(null, retired);
            }
            WidgetOptions hosted = WidgetOptions.read(a, id);
            WidgetOptions gallery = WidgetOptions.from(a, prefs.getString(defaults, "{}"));
            PhoneUiCheck.check(hosted.scene.equals("golden_coast") && hosted.opacity == opacity && gallery.scene.equals("dunes"),
                    "Existing widget and default records must keep drawable scenes outside standalone choices");
            hosted.hijri = true;
            gallery.size = 120;
            PhoneUiCheck.check(hosted.save(a, id) && prefs.edit().putString(defaults, gallery.encode()).commit(),
                    "Could not save the widget edits");
            WidgetOptions reopened = WidgetOptions.read(a, id);
            WidgetOptions reopenedDefaults = WidgetOptions.from(a, prefs.getString(defaults, "{}"));
            PhoneUiCheck.check(reopened.scene.equals("golden_coast") && reopened.date && reopened.hijri && reopened.opacity == opacity
                            && reopenedDefaults.scene.equals("dunes") && reopenedDefaults.size == 120,
                    "Editing other widget settings must preserve both saved scenes after reopening");
            PhoneUiCheck.on(test, () -> PrayerWidget.update(a, id));
            Bitmap artwork = awaitBackdrop(test, view, opacity, true);
            PhoneUiCheck.check(artwork.sameAs(goldenCoast), "Golden Coast must render identically after retirement");
            if (capture) PhoneUiCheck.saveCapture(a, imageName + "-retired", artwork);
            retainedWidgetTheme(test, a, id, view, live, capture);
        } finally {
            synchronized (PhoneStore.LOCK) {
                cache.set(null, live);
                PhoneUiCheck.check(prefs.edit().putString(widget, originalWidget).putString(defaults, originalDefaults).commit(),
                        "Could not restore widget preferences");
            }
            PhoneUiCheck.on(test, () -> PrayerWidget.update(a, id));
            LiveUiCheck.untilUi(test, () -> {
                Bitmap restored = backdropBitmap(view);
                return restored != null && restored.sameAs(plain[0]);
            });
        }
    }

    private static void retainedWidgetTheme(Instrumentation test, MainActivity a, int id, AppWidgetHostView view,
            PhoneData live, boolean capture) throws Exception {
        JSONObject historical = PhoneUiCheck.emptyMigrationFixture(live);
        JSONObject retired = PhoneUiCheck.emptyMigrationFixture(live);
        JSONArray historicalControls = historical.getJSONObject("contract").getJSONArray("controls");
        JSONArray retiredControls = retired.getJSONObject("contract").getJSONArray("controls");
        for (int i = 0; i < retiredControls.length(); i++) {
            JSONObject control = retiredControls.getJSONObject(i);
            String setting = control.getString("id");
            if (!setting.equals("appearance.preset") && !setting.equals("appearance.theme")) continue;
            List<String> choices = live.options(live.controls.get(setting));
            choices.remove("ember");
            if (!choices.contains("mihrab")) choices.add("mihrab");
            control.put("choices", new JSONArray(choices)).put("default", "mihrab");
            choices.add("ember");
            historicalControls.getJSONObject(i).put("choices", new JSONArray(choices));
        }
        historical.getJSONObject("backgroundArt").getJSONObject("recipes").put("ember", PhoneUiCheck.emberDunesRecipe());
        PhoneData historicalData = new PhoneData(a.catalog, historical);
        PhoneData retiredData = new PhoneData(a.catalog, retired);
        JSONObject missingRecipe = new JSONObject(retired.toString());
        missingRecipe.getJSONObject("backgroundArt").getJSONObject("recipes").remove("ember");
        PhoneData fallbackData = new PhoneData(a.catalog, missingRecipe);
        for (String setting : List.of("appearance.preset", "appearance.theme"))
            PhoneUiCheck.check(historicalData.options(historicalData.controls.get(setting)).contains("ember")
                            && !retiredData.options(retiredData.controls.get(setting)).contains("ember"),
                    "The Ember widget fixture must retire Ember from both selectors");

        SharedPreferences prefs = PhoneStore.preferences(a);
        Field cache = PhoneUiCheck.cachedPhoneDataField();
        for (String savedScene : List.of("dunes", "theme")) {
            int opacity = 64;
            boolean hijriDate = savedScene.equals("theme");
            String encoded = new JSONObject().put("theme", "ember").put("scene", savedScene).put("opacity", opacity)
                    .put("date", true).put("hijri", hijriDate).toString();
            synchronized (PhoneStore.LOCK) {
                PhoneUiCheck.check(prefs.edit().putString("widget-" + id, encoded).commit(), "Could not seed an Ember widget");
                cache.set(null, historicalData);
            }
            PhoneUiCheck.on(test, () -> PrayerWidget.update(a, id));
            Bitmap ember = awaitBackdrop(test, view, opacity, hijriDate);
            String imageName = (a.ar ? "ar" : "en") + "-widget-ember-" + savedScene;
            if (capture) PhoneUiCheck.saveCapture(a, imageName + "-original", ember);

            synchronized (PhoneStore.LOCK) {
                cache.set(null, fallbackData);
            }
            PhoneUiCheck.check(PhoneStore.read(a).recipeTheme("ember").equals("mihrab"),
                    "The missing Ember widget recipe must exercise the Mihrab fallback");
            WidgetOptions widget = WidgetOptions.read(a, id);
            widget.hijri = !hijriDate;
            PhoneUiCheck.check(widget.save(a, id), "Could not refresh the fallback widget fixture");
            PhoneUiCheck.on(test, () -> PrayerWidget.update(a, id));
            Bitmap fallback = awaitBackdrop(test, view, opacity, !hijriDate);
            PhoneUiCheck.check(fallback.getWidth() == ember.getWidth() && fallback.getHeight() == ember.getHeight()
                            && !fallback.sameAs(ember),
                    "The fallback recipe must produce a different same-sized widget backdrop for " + savedScene);

            synchronized (PhoneStore.LOCK) {
                cache.set(null, retiredData);
            }
            widget = WidgetOptions.read(a, id);
            PhoneUiCheck.check(widget.theme.equals("ember") && widget.scene.equals(savedScene) && widget.opacity == opacity,
                    "A saved widget must keep its explicit Ember theme and selected scene after selector retirement");
            PhoneUiCheck.check(PhoneStore.read(a).background(savedScene, "ember").equals("dunes"),
                    "The retained Ember widget must resolve " + savedScene + " to Dunes");
            widget.hijri = hijriDate;
            PhoneUiCheck.check(widget.save(a, id), "Could not save the retained Ember widget");
            WidgetOptions reopened = WidgetOptions.read(a, id);
            PhoneUiCheck.check(reopened.theme.equals("ember") && reopened.scene.equals(savedScene) && reopened.opacity == opacity
                            && reopened.date && reopened.hijri == hijriDate,
                    "Reopening the saved widget must retain Ember, the scene and the unrelated date edit");
            PhoneUiCheck.on(test, () -> PrayerWidget.update(a, id));
            Bitmap artwork = awaitBackdrop(test, view, opacity, hijriDate);
            PhoneUiCheck.check(artwork.sameAs(ember), "The retired Ember selectors must leave the saved "
                    + savedScene + " widget raster unchanged");
            if (capture) PhoneUiCheck.saveCapture(a, imageName + "-retired", artwork);
        }
    }

    private static Bitmap awaitBackdrop(Instrumentation test, AppWidgetHostView view, int opacity,
            boolean hijriDate) throws Exception {
        Bitmap[] fresh = {null};
        LiveUiCheck.untilUi(test, () -> {
            ImageView backdrop = view.findViewById(R.id.widget_backdrop);
            TextView title = view.findViewById(R.id.widget_title);
            if (backdrop == null || backdrop.getImageAlpha() != opacity * 255 / 100
                    || !(backdrop.getDrawable() instanceof BitmapDrawable image)
                    || title == null || title.getMaxLines() != (hijriDate ? 2 : 1)) return false;
            fresh[0] = image.getBitmap();
            return fresh[0] != null;
        });
        return fresh[0];
    }

    private static Bitmap backdropBitmap(AppWidgetHostView view) {
        ImageView backdrop = view.findViewById(R.id.widget_backdrop);
        return backdrop != null && backdrop.getDrawable() instanceof BitmapDrawable image ? image.getBitmap() : null;
    }

    private static void setBounds(android.os.Bundle bounds, int width, int height) {
        bounds.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, width);
        bounds.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, width);
        bounds.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, height);
        bounds.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, height);
        if (Build.VERSION.SDK_INT >= 31) {
            java.util.ArrayList<android.util.SizeF> sizes = new java.util.ArrayList<>();
            sizes.add(new android.util.SizeF(width, height));
            bounds.putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, sizes);
        }
    }

    private static void responsivePreviews(Instrumentation test, MainActivity a, boolean capture) throws Exception {
        android.graphics.Bitmap[] stripImage = {null};
        PhoneUiCheck.on(test, () -> {
            WidgetOptions style = new WidgetOptions();
            style.layout="next";style.opacity=42;style.shape="soft";style.theme="frost";
            String saved = style.encode();
            android.content.Context context = a.getApplicationContext();
            float font = Math.max(1f,context.getResources().getConfiguration().fontScale);
            for (int[] size : new int[][] {{140,500,0},{Math.round(500*font),Math.round(150*font),1},
                    {Math.round(500*font),Math.round(250*font),0},
                    {Math.round(300*font),Math.round(400*font),2}}) {
                android.os.Bundle bounds = new android.os.Bundle();
                setBounds(bounds,size[0],size[1]);
                View rendered = PrayerWidget.responsive(context,style,bounds).apply(context,new FrameLayout(a));
                int width = a.views.dp(size[0]), height = a.views.dp(size[1]);
                rendered.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
                rendered.layout(0,0,width,height);
                boolean strip = size[2] == 1, daily = size[2] == 2;
                PhoneUiCheck.check((rendered.findViewById(R.id.widget_strip).getVisibility()==View.VISIBLE)==strip
                        && (rendered.findViewById(R.id.widget_prayers).getVisibility()==View.VISIBLE)==daily,
                        "Allocated widget dimensions did not select its presentation: "+size[0]+"x"+size[1]);
                if(daily||strip) {
                    LinearLayout prayers=rendered.findViewById(strip?R.id.widget_strip:R.id.widget_prayers);
                    PhoneUiCheck.check(prayers.getChildCount()==6,"Responsive timetable lost prayer rows");
                    int outlined=0;
                    for(int i=0;i<6;i++) {
                        View row=prayers.getChildAt(i);
                        PhoneUiCheck.check(((ImageView)row.findViewById(R.id.widget_prayer_icon)).getDrawable()!=null,
                                "Responsive prayer row lacks canonical icon");
                        if(row.findViewById(R.id.widget_prayer_highlight).getVisibility()==View.VISIBLE)outlined++;
                    }
                    PhoneUiCheck.check(outlined<=1,"Widget highlighted more than one next prayer");
                } else PhoneUiCheck.check(((ImageView)rendered.findViewById(R.id.widget_next_icon)).getDrawable()!=null,
                        "Next-prayer widget lacks its canonical prayer icon");
                PhoneUiCheck.check(((ImageView)rendered.findViewById(R.id.widget_backdrop)).getImageAlpha()==107
                        && style.encode().equals(saved),"Responsive rendering overwrote per-instance style or initial presentation");
                if(Build.VERSION.SDK_INT>=31)bounds.remove(AppWidgetManager.OPTION_APPWIDGET_SIZES);
                View legacy=PrayerWidget.responsive(context,style,bounds).apply(context,new FrameLayout(a));
                PhoneUiCheck.check((legacy.findViewById(R.id.widget_strip).getVisibility()==View.VISIBLE)==strip
                        && (legacy.findViewById(R.id.widget_prayers).getVisibility()==View.VISIBLE)==daily,
                        "Legacy min/max widget bounds did not select the same presentation");
            }
            try { stripNextPrayer(a); stripImage[0] = stripDatesAndHeight(a, capture); minimumNext(a); } catch (Exception invalid) { throw new AssertionError(invalid); }
            View wide=WidgetRenderer.create(context,new WidgetOptions(),Math.round(363*font),Math.round(200*font)).apply(context,new FrameLayout(a));
            int wideWidth=a.views.dp(Math.round(363*font)),wideHeight=a.views.dp(Math.round(200*font));
            wide.measure(View.MeasureSpec.makeMeasureSpec(wideWidth,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(wideHeight,View.MeasureSpec.EXACTLY));
            wide.layout(0,0,wideWidth,wideHeight);
            TextView wideName=wide.findViewById(R.id.widget_next_label),wideTime=wide.findViewById(R.id.widget_next_time);
            android.graphics.Rect nameBounds=new android.graphics.Rect(),timeBounds=new android.graphics.Rect();
            wideName.getDrawingRect(nameBounds);wideTime.getDrawingRect(timeBounds);
            ((ViewGroup)wide).offsetDescendantRectToMyCoords(wideName,nameBounds);
            ((ViewGroup)wide).offsetDescendantRectToMyCoords(wideTime,timeBounds);
            PhoneUiCheck.check(wide.findViewById(R.id.widget_next_wide_row)!=null
                    && nameBounds.centerY()==timeBounds.centerY()&&!android.graphics.Rect.intersects(nameBounds,timeBounds),
                    "Wide next card must put the prominent prayer name and time on one row");
            View nextCard = wide.findViewById(R.id.widget_next);
            PhoneUiCheck.check(wide.findViewById(R.id.widget_next_highlight).getVisibility()==View.GONE
                    && nextCard.getHeight()+wide.findViewById(R.id.widget_next_remaining).getHeight()>wideHeight*0.7f
                    && wide.findViewById(R.id.widget_next_wide_row).getHeight()>a.views.dp(70),
                    "Next-prayer card must use allocated height without an inset golden outline");
            android.graphics.Typeface heading=context.getResources().getFont(a.ar?R.font.amiri_bold:R.font.marcellus_regular);
            PhoneUiCheck.check(wideName.getTypeface().equals(heading)&&wideTime.getTypeface().equals(heading)
                    && !((TextView)wide.findViewById(R.id.widget_next_remaining)).getText().toString().isEmpty(),
                    "Wide next card lost canonical heading fonts or real remaining time");
            for(String initial : WidgetOptions.LAYOUTS) {
                style.layout=initial;
                View selected=WidgetRenderer.initial(context,style,363,style.height()).apply(context,new FrameLayout(a));
                if (initial.equals("circle")) {
                    PhoneUiCheck.check(selected.findViewById(R.id.widget_circle_ring) != null,
                            "Wide allocation replaced the fixed circle");
                    continue;
                }
                PhoneUiCheck.check((selected.findViewById(R.id.widget_strip).getVisibility()==View.VISIBLE)==initial.equals("strip")
                        && (selected.findViewById(R.id.widget_prayers).getVisibility()==View.VISIBLE)==initial.equals("day"),
                        "Initial picker preview adapted away from selected presentation "+initial);
            }
            style.layout = "strip";
            if(Build.VERSION.SDK_INT>=31) {
                android.os.Bundle bounds=new android.os.Bundle();setBounds(bounds,300,400);
                java.util.ArrayList<android.util.SizeF> sizes=new java.util.ArrayList<>();
                sizes.add(new android.util.SizeF(140,100));sizes.add(new android.util.SizeF(300,400));
                bounds.putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES,sizes);
                View smallest=PrayerWidget.responsive(context,style,bounds).apply(context,new FrameLayout(a));
                PhoneUiCheck.check(smallest.findViewById(R.id.widget_prayers).getVisibility()==View.GONE,
                        "Modern RemoteViews ignored exact host sizes and their smallest-size fallback");
            }
        });
        if (stripImage[0] != null) {
            try (java.io.FileOutputStream file = new java.io.FileOutputStream(
                    new java.io.File(a.getExternalFilesDir(null),
                            (a.ar ? "ar" : "en") + "-strip-both-dates.png"))) {
                stripImage[0].compress(android.graphics.Bitmap.CompressFormat.PNG, 100, file);
            } finally { stripImage[0].recycle(); }
        }
    }

    private static void stripNextPrayer(MainActivity a) throws Exception {
        PhoneStore settings = PhoneStore.read(a);
        PhoneSchedule.Day today = settings.day(System.currentTimeMillis(), 0);
        long[] stamps = {(long) today.times[0] - 1000, (long) today.times[0],
                (long) today.times[2] + 1000, (long) today.times[5] + 1000,
                settings.day(System.currentTimeMillis(), 1).start + 60000};
        int[] expected = {0, 2, 3, 0, 0};
        customWidgetContrast(a, settings, stamps[0]);
        WidgetOptions options = new WidgetOptions();
        options.layout = "strip";
        for (String scene : new String[]{"plain", "miqat_signature"}) {
            options.scene = scene;
            for (int n = 0; n < stamps.length; n++) {
                View root = WidgetRenderer.create(a, options, 360, 140, stamps[n])
                        .apply(a, new FrameLayout(a));
                root.measure(View.MeasureSpec.makeMeasureSpec(a.views.dp(360), View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(a.views.dp(140), View.MeasureSpec.EXACTLY));
                root.layout(0, 0, a.views.dp(360), a.views.dp(140));
                LinearLayout strip = root.findViewById(R.id.widget_strip);
                for (int i = 0; i < 6; i++) {
                    View column = strip.getChildAt(i);
                    ImageView border = column.findViewById(R.id.widget_prayer_highlight);
                    PhoneUiCheck.check((border.getVisibility() == View.VISIBLE) == (i == expected[n]),
                            "Strip must outline exactly its next prayer, including overnight Fajr");
                    if (i != expected[n]) continue;
                    PhoneSchedule.Day day = settings.day(stamps[n], 0);
                    double at = i == 0 && stamps[n] >= day.times[5]
                            ? settings.day(stamps[n], 1).times[0] : day.times[i];
                    PhoneUiCheck.check(((TextView) column.findViewById(R.id.widget_prayer_time))
                                    .getText().toString().equals(PhoneTime.at(a, settings, at, a.ar)),
                            "Highlighted Fajr must use its actual upcoming day's time");
                    android.graphics.Bitmap pixels = android.graphics.Bitmap.createBitmap(
                            border.getWidth(), border.getHeight(), android.graphics.Bitmap.Config.ARGB_8888);
                    try {
                        border.draw(new android.graphics.Canvas(pixels));
                        PhoneUiCheck.check(android.graphics.Color.alpha(pixels.getPixel(
                                        a.views.dp(1), pixels.getHeight() / 2)) > 200,
                                "Next-prayer rectangular border is not visibly drawn");
                    } finally { pixels.recycle(); }
                }
            }
        }
    }

    private static void customWidgetContrast(MainActivity a, PhoneStore settings, long now) throws Exception {
        org.json.JSONObject colors = new org.json.JSONObject();
        for (String role : new String[] {"lapis-950", "lapis-900", "lapis-800", "lapis-700"})
            colors.put(role, "#767676");
        colors.put("plaster-100", "#FFFFFF").put("mist-400", "#000000").put("gold-400", "#FFFFFF");
        String palette = new org.json.JSONObject().put("version", 1).put("colors", colors).put("background", "daylight").toString();
        java.util.Map<String, String> changes = new java.util.HashMap<>();
        changes.put("appearance.theme", "custom");
        changes.put("appearance.preset", "aurora");
        changes.put("appearance.background", "theme");
        changes.put(PhoneTheme.STORAGE, palette);
        PhoneStore custom = settings.changed(changes);
        PhoneUiCheck.check(custom.background().equals("daylight") && custom.recipeTheme("custom").equals("aurora"),
                "Imported Daylight uses the retained preset recipe");
        PhoneUiCheck.check(custom.changed(java.util.Map.of("appearance.background", "plain")).background().equals("plain"),
                "Explicit plain overrides the imported background");
        custom.save(a);
        try {
            WidgetOptions options = new WidgetOptions();
            for (String scene : new String[] {"plain", "miqat_signature", "app"}) {
                options.scene = scene;
                for (int opacity : new int[] {0, 42, 100}) {
                    options.opacity = opacity;
                    float scale = Math.max(1f, a.getResources().getConfiguration().fontScale);
                    View root = WidgetRenderer.create(a, options, Math.round(500 * scale), Math.round(140 * scale), now)
                            .apply(a, new FrameLayout(a));
                    ImageView backdrop = root.findViewById(R.id.widget_backdrop);
                    android.graphics.Bitmap background = ((android.graphics.drawable.BitmapDrawable) backdrop.getDrawable()).getBitmap();
                    PhoneUiCheck.check(backdrop.getImageAlpha() == 255 && background.getPixel(
                            background.getWidth() / 2, background.getHeight() / 2) == 0xff767676,
                            "Custom artwork and wallpaper must preserve black and white text");
                    View selected = ((LinearLayout) root.findViewById(R.id.widget_strip)).getChildAt(0);
                    ImageView highlight = selected.findViewById(R.id.widget_prayer_highlight);
                    android.graphics.Bitmap pixels = android.graphics.Bitmap.createBitmap(80, 80, android.graphics.Bitmap.Config.ARGB_8888);
                    try {
                        highlight.layout(0, 0, 80, 80);
                        highlight.draw(new android.graphics.Canvas(pixels));
                        PhoneUiCheck.check(highlight.getVisibility() == View.VISIBLE && pixels.getPixel(40, 40) == 0
                                        && android.graphics.Color.alpha(pixels.getPixel(a.views.dp(1), 40)) > 200,
                                "Selected Custom prayer needs a visible outline and a readable fill");
                    } finally { pixels.recycle(); }
                    PhoneUiCheck.check(options.opacity == opacity, "Contrast changed the saved widget opacity");
                }
            }
            options.scene = "plain";
            float scale = Math.max(1f, a.getResources().getConfiguration().fontScale);
            int width = Math.round(240 * scale), height = Math.round(80 + 220 * scale);
            View day = WidgetRenderer.create(a, options, width, height, now).apply(a, new FrameLayout(a));
            ImageView highlight = day.findViewById(R.id.widget_next_highlight);
            PhoneUiCheck.check(highlight.getVisibility() == View.VISIBLE && highlightCenterAlpha(highlight) == 0,
                    "Narrow day widget must outline the next prayer in the Custom palette");
            options.theme = "mihrab";
            WidgetRenderer.create(a, options, width, height, now).reapply(a, day);
            PhoneUiCheck.check(highlight == day.findViewById(R.id.widget_next_highlight)
                            && highlight.getVisibility() == View.VISIBLE && highlightCenterAlpha(highlight) > 0,
                    "Reapplying a built-in palette must restore the existing next-prayer highlight fill");

            PhoneStore halo = custom.changed(java.util.Map.of("appearance.background", "halo"));
            halo.save(a);
            options.scene = "app";
            WidgetRenderer.create(a, options, width, height, now).reapply(a, day);
            ImageView artwork = day.findViewById(R.id.widget_backdrop);
            android.graphics.Bitmap auroraRecipe = ((android.graphics.drawable.BitmapDrawable) artwork.getDrawable()).getBitmap();
            int widgetLabel = android.graphics.Color.parseColor(settings.colors("mihrab").getString("mist-400"));
            PhoneUiCheck.check(((TextView) day.findViewById(R.id.widget_title)).getCurrentTextColor() == widgetLabel,
                    "Using the phone background must retain the independent widget text palette");
            halo.changed(java.util.Map.of("appearance.preset", "carbon")).save(a);
            WidgetRenderer.create(a, options, width, height, now).reapply(a, day);
            PhoneUiCheck.check(!auroraRecipe.sameAs(((android.graphics.drawable.BitmapDrawable) artwork.getDrawable()).getBitmap()),
                    "Phone artwork must follow the retained Custom recipe with an independent widget theme");
            halo.changed(java.util.Map.of("appearance.theme", "aurora")).save(a);
            WidgetRenderer.create(a, options, width, height, now).reapply(a, day);
            PhoneUiCheck.check(!auroraRecipe.sameAs(((android.graphics.drawable.BitmapDrawable) artwork.getDrawable()).getBitmap())
                            && ((TextView) day.findViewById(R.id.widget_title)).getCurrentTextColor() == widgetLabel,
                    "Custom artwork must use phone colours even when the widget text uses a built-in palette");
        } finally { settings.save(a); }
    }

    private static int highlightCenterAlpha(ImageView highlight) {
        android.graphics.Bitmap pixels = android.graphics.Bitmap.createBitmap(80, 80, android.graphics.Bitmap.Config.ARGB_8888);
        try {
            highlight.layout(0, 0, 80, 80);
            highlight.draw(new android.graphics.Canvas(pixels));
            return android.graphics.Color.alpha(pixels.getPixel(40, 40));
        } finally { pixels.recycle(); }
    }

    private static android.graphics.Bitmap stripDatesAndHeight(MainActivity a, boolean capture) throws Exception {
        android.graphics.Bitmap image = null;
        for (float font : new float[] {1f, 1.5f, 2f}) {
            android.content.res.Configuration config = new android.content.res.Configuration(
                    a.getApplicationContext().getResources().getConfiguration());
            config.fontScale = font;
            android.content.Context context = a.getApplicationContext().createConfigurationContext(config);
            PhoneStore settings = PhoneStore.read(context);
            boolean ar = PhoneAlarms.arabic(context);
            java.util.Locale locale = new java.util.Locale(ar ? "ar" : "en");
            java.text.SimpleDateFormat date = new java.text.SimpleDateFormat("EEE d MMM", locale);
            date.setTimeZone(settings.zone());
            long now = System.currentTimeMillis();
            String hijri = a.phoneUi.digits(PhoneTime.hijri(settings, now, ar));
            String gregorian = a.phoneUi.digits(date.format(new java.util.Date(now)));
            for (int size : new int[] {100, 120}) for (int height : new int[] {110, 140, 179}) {
                WidgetOptions options = new WidgetOptions();
                options.layout = "strip";
                options.size = size;
                float scale = font * size / 100f;
                int widthDp = (int) Math.ceil(360 * scale), heightDp = (int) Math.ceil(height * scale);
                for (int dates = 0; dates < 4; dates++) {
                    options.hijri = (dates & 1) != 0;
                    options.date = (dates & 2) != 0;
                    android.os.Bundle bounds = new android.os.Bundle();
                    setBounds(bounds, widthDp, heightDp);
                    for (boolean legacy : new boolean[] {false, true}) {
                        if (legacy) bounds.remove(AppWidgetManager.OPTION_APPWIDGET_SIZES);
                        View rendered = PrayerWidget.responsive(context, options, bounds)
                                .apply(context, new FrameLayout(context));
                        int width = a.views.dp(widthDp), allocatedHeight = a.views.dp(heightDp);
                        rendered.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                                View.MeasureSpec.makeMeasureSpec(allocatedHeight, View.MeasureSpec.EXACTLY));
                        rendered.layout(0, 0, width, allocatedHeight);
                        TextView title = rendered.findViewById(R.id.widget_title);
                        String metadata = title.getText().toString();
                        PhoneUiCheck.check(metadata.contains(hijri) == options.hijri
                                        && metadata.contains(gregorian) == options.date,
                                "Strip date toggles lost independent visibility: " + metadata);
                        String fixture = " ar=" + ar + " font=" + font + " size=" + size
                                + " bounds=" + widthDp + "x" + heightDp + " dates=" + dates
                                + " legacy=" + legacy;
                        textInside(rendered, title, fixture);
                        LinearLayout strip = rendered.findViewById(R.id.widget_strip);
                        LinearLayout content = rendered.findViewById(R.id.widget_content);
                        PhoneUiCheck.check(strip.getVisibility() == View.VISIBLE && strip.getChildCount() == 6
                                        && strip.getBottom() == content.getHeight() - content.getPaddingBottom(),
                                "Prayer strip left unused space below its columns");
                        for (int i = 0; i < 6; i++) {
                            View column = strip.getChildAt(i);
                            PhoneUiCheck.check(column.getHeight() == strip.getHeight(),
                                    "Prayer column did not fill the available strip height");
                            textInside(rendered, column.findViewById(R.id.widget_prayer_name), fixture);
                            textInside(rendered, column.findViewById(R.id.widget_prayer_time), fixture);
                        }
                        PhoneUiCheck.check(rendered.findViewById(R.id.widget_next).getVisibility() == View.GONE
                                        && rendered.findViewById(R.id.widget_updated).getVisibility() == View.GONE,
                                "Prayer strip gained a timer or update footer");
                        if (capture && font == 1f && size == 100 && height == 140 && dates == 3 && !legacy) {
                            image = android.graphics.Bitmap.createBitmap(width, allocatedHeight,
                                    android.graphics.Bitmap.Config.ARGB_8888);
                            rendered.draw(new android.graphics.Canvas(image));
                        }
                    }
                }
            }
        }
        return image;
    }

    private static void textInside(View root, TextView text, String fixture) {
        android.graphics.Rect bounds = new android.graphics.Rect();
        text.getDrawingRect(bounds);
        ((ViewGroup) root).offsetDescendantRectToMyCoords(text, bounds);
        PhoneUiCheck.check(text.getWidth() > 0 && text.getHeight() > 0
                        && new android.graphics.Rect(0, 0, root.getWidth(), root.getHeight()).contains(bounds)
                        && text.getLayout() != null
                        && text.getLayout().getHeight() <= text.getHeight()
                                - text.getCompoundPaddingTop() - text.getCompoundPaddingBottom(),
                "Strip clips date or prayer text: " + text.getText() + fixture
                        + " bounds=" + bounds + " textHeight=" + text.getHeight()
                        + " layoutHeight=" + (text.getLayout() == null ? -1 : text.getLayout().getHeight()));
        for (int line = 0; line < text.getLayout().getLineCount(); line++)
            PhoneUiCheck.check(text.getLayout().getEllipsisCount(line) == 0
                            && text.getLayout().getLineWidth(line) <= text.getWidth()
                                    - text.getCompoundPaddingLeft() - text.getCompoundPaddingRight() + 1,
                    "Strip truncates date or prayer text: " + text.getText() + fixture);
    }

    private static void minimumNext(MainActivity a) throws Exception {
        for(float font : new float[] {1f,1.5f,2f}) {
            android.content.res.Configuration config=new android.content.res.Configuration(a.getApplicationContext().getResources().getConfiguration());
            config.fontScale=font;
            android.content.Context context=a.getApplicationContext().createConfigurationContext(config);
            WidgetOptions options=new WidgetOptions();options.size=120;options.date=true;
            RemoteViews content=WidgetRenderer.create(context,options,140,100);
            content.setTextViewText(R.id.widget_next_label,a.phoneUi.data.prayerName(4,a.ar));
            content.setTextViewText(R.id.widget_next_time,a.phoneUi.digits("11:48 PM"));
            View rendered=content.apply(context,new FrameLayout(context));
            int width=Math.round(140*context.getResources().getDisplayMetrics().density),
                    height=Math.round(100*context.getResources().getDisplayMetrics().density);
            rendered.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
            rendered.layout(0,0,width,height);
            PhoneUiCheck.check(rendered.findViewById(R.id.widget_title).getVisibility()==View.GONE
                    && rendered.findViewById(R.id.widget_updated).getVisibility()==View.GONE,
                    "Minimum widget did not give prayer name/time priority over metadata");
            for(int id : new int[]{R.id.widget_next_label,R.id.widget_next_time}) {
                TextView text=rendered.findViewById(id);
                PhoneUiCheck.check(text.getTypeface().equals(context.getResources().getFont(PhoneAlarms.arabic(context)?R.font.amiri_bold:R.font.marcellus_regular)),
                        "Minimum next widget lost canonical app-language heading font at scale "+font);
                android.graphics.Rect visible=new android.graphics.Rect();text.getDrawingRect(visible);
                ((ViewGroup)rendered).offsetDescendantRectToMyCoords(text,visible);
                PhoneUiCheck.check(text.getVisibility()==View.VISIBLE&&text.getWidth()>0&&text.getHeight()>0
                        && new android.graphics.Rect(0,0,width,height).contains(visible),
                        "Minimum widget core text leaves allocated bounds at font "+font+": "+visible);
                PhoneUiCheck.check(text.getLayout()!=null&&text.getLayout().getHeight()<=text.getHeight()-text.getCompoundPaddingTop()-text.getCompoundPaddingBottom(),
                        "Minimum widget clips core text id="+id+" arabic="+a.ar+" font="+font+" lineHeight="+text.getLineHeight()+" layoutHeight="+(text.getLayout()==null?-1:text.getLayout().getHeight())+" height="+text.getHeight());
                for(int line=0;line<text.getLayout().getLineCount();line++)
                    PhoneUiCheck.check(text.getLayout().getEllipsisCount(line)==0
                            && text.getLayout().getLineWidth(line)<=text.getWidth()-text.getCompoundPaddingLeft()-text.getCompoundPaddingRight()+1,
                            "Minimum widget truncates prayer name/time at font "+font);
            }
        }
    }

    private static void pickerPreviews(Instrumentation test, MainActivity a, int[] ids, boolean capture) throws Exception {
        for (int index : new int[] {0, 2, 3, 4}) {
            String layout = index == 0 ? "day" : index == 2 ? "next" : index == 3 ? "strip" : "circle";
            boolean circle = layout.equals("circle");
            AppWidgetProviderInfo info = AppWidgetManager.getInstance(a).getAppWidgetInfo(ids[index]);
            android.graphics.Bitmap[] image = {null};
            PhoneUiCheck.on(test, () -> {
                android.view.View preview = new RemoteViews(a.getPackageName(), info.previewLayout).apply(a, new FrameLayout(a));
                TextView prayer = preview.findViewById(circle || layout.equals("next") ? R.id.widget_next_label : R.id.widget_prayer_name);
                TextView time = preview.findViewById(circle || layout.equals("next")
                        ? R.id.widget_next_time : R.id.widget_prayer_time);
                PhoneUiCheck.check(prayer != null && !prayer.getText().toString().isEmpty()
                                && time != null && !time.getText().toString().isEmpty(),
                        "Android picker preview is empty for " + layout);
                if (!capture) return;
                preview.setLayoutDirection(a.ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
                int width = a.views.dp(circle ? WidgetOptions.CIRCLE_SIZE : layout.equals("strip") ? 400 : layout.equals("next") ? 80 : 280);
                int height = a.views.dp(circle ? WidgetOptions.CIRCLE_SIZE : layout.equals("day") ? 300 : layout.equals("next") ? 80 : 140);
                preview.measure(android.view.View.MeasureSpec.makeMeasureSpec(width, android.view.View.MeasureSpec.EXACTLY),
                        android.view.View.MeasureSpec.makeMeasureSpec(height, android.view.View.MeasureSpec.EXACTLY));
                preview.layout(0, 0, width, height);
                image[0] = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888);
                preview.draw(new android.graphics.Canvas(image[0]));
            });
            if (image[0] != null) {
                try (java.io.FileOutputStream file = new java.io.FileOutputStream(new java.io.File(a.getExternalFilesDir(null),
                        (a.ar ? "ar" : "en") + "-picker-" + layout + ".png"))) {
                    image[0].compress(android.graphics.Bitmap.CompressFormat.PNG, 100, file);
                } finally { image[0].recycle(); }
            }
        }
    }

    static void timetable(View root, PhoneData data) {
        LinearLayout rows = root.findViewById(R.id.widget_prayers);
        PhoneUiCheck.check(
                rows != null && rows.getVisibility() == View.VISIBLE && rows.getChildCount() == 6,
                "Widget timetable must show six prayer rows");
        for (int i = 0; i < 6; i++) {
            View row = rows.getChildAt(i);
            for (int id : new int[] {R.id.widget_prayer_name, R.id.widget_prayer_time}) {
                TextView text = row.findViewById(id);
                PhoneUiCheck.check(
                        text != null && !text.getText().toString().isEmpty(),
                        "Widget row missing name/time");
                if (text.getLayout() != null)
                    PhoneUiCheck.check(
                            text.getLayout().getHeight()
                                    <= text.getHeight()
                                            - text.getCompoundPaddingTop()
                                            - text.getCompoundPaddingBottom(),
                            "Widget row text clipped");
            }
        }
    }
}
