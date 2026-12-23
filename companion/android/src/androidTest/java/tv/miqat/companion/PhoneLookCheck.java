package tv.miqat.companion;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.*;

/** Every theme in its light version: palettes, saved choice, following the phone, and text on real pages. */
final class PhoneLookCheck {
    private static final String LOOK = "appearance.mode";
    private static final String[] PAGES = {"prayers", "calendar", "qibla", "widgets", "tvs", "phone-settings"};
    private static final String[] SECTIONS = {"audio", "calculation", "fasting", "appearance", "display", "about",
        "health", "clock", "settings_files", "fajr"};

    private PhoneLookCheck() {}

    static void run(Instrumentation test, boolean captures) throws Exception {
        Context c = test.getTargetContext();
        PhoneStore original = PhoneStore.read(c);
        String language = c.getSharedPreferences("companion", 0).getString("language", "system");
        List<String> failures = new ArrayList<>();
        try {
            palettes(original);
            saved(original);
            for (String look : new String[] {"light", "dark"}) for (String lang : new String[] {"en", "ar"}) {
                Map<String, String> choice = new HashMap<>(Map.of(LOOK, look, "prayer.location", "cairo", "prayer.location-ready", "true",
                        "prayer.latitude", "30.0444", "prayer.longitude", "31.2357", "appearance.cycle", "0", "display.reduce-motion", "true"));
                choice.putAll(theme("mihrab", "miqat_signature"));
                original.changed(choice).save(c);
                c.getSharedPreferences("companion", 0).edit().putString("language", lang).commit();
                MainActivity a = LiveUiCheck.launch(test);
                PhoneUiCheck.check(PhoneStore.read(c).light == look.equals("light"), "The saved look was not used");
                String name = look + "-" + lang;
                for (String page : PAGES) page(test, a, page, "", name, captures, failures);
                for (String section : SECTIONS) page(test, a, "phone-settings", section, name, captures, failures);
                if (look.equals("light") && lang.equals("en")) {
                    for (String theme : original.data.options(original.data.controls.get("appearance.theme"))) {
                        if (theme.equals("custom")) continue;
                        for (String scene : new String[] {"miqat_signature", "theme"}) {
                            PhoneUiCheck.on(test, () -> PhoneUiCheck.check(a.phoneUi.save(theme(theme, scene), false), "Theme not saved"));
                            page(test, a, "prayers", "", name + "-" + theme + "-" + scene, captures, failures);
                            page(test, a, "phone-settings", "", name + "-" + theme + "-" + scene, captures, failures);
                        }
                    }
                }
                if (lang.equals("en")) skies(test, a, name, captures, failures);
                PhoneUiCheck.on(test, a::finish);
            }
            follow(test, original, c);
        } finally {
            original.save(c);
            c.getSharedPreferences("companion", 0).edit().putString("language", language).commit();
            PhoneRuntimeCheck.shell(test, "cmd uimode night no");
        }
        PhoneUiCheck.check(failures.isEmpty(), failures.size() + " unreadable: " + failures.subList(0, Math.min(25, failures.size())));
    }

    /** The sky follows the next prayer, so places around the world show every one at any hour. */
    private static void skies(Instrumentation test, MainActivity a, String name, boolean captures, List<String> failures)
            throws Exception {
        PhoneUiCheck.on(test, () -> PhoneUiCheck.check(a.phoneUi.save(theme("mihrab", "miqat_signature"), false), "Theme not saved"));
        Set<Integer> seen = new TreeSet<>();
        for (int hour = -11; hour <= 11; hour++) {
            Map<String, String> place = Map.of("prayer.location", "custom", "prayer.latitude", "30", "prayer.longitude", "" + hour * 15,
                    "prayer.zone", "Etc/GMT" + (hour > 0 ? "-" : "+") + Math.abs(hour));
            PhoneUiCheck.on(test, () -> PhoneUiCheck.check(a.phoneUi.save(place, false), "Place not saved"));
            int prayer = PhoneAppearance.signaturePrayer(a.phoneUi.settings);
            if (seen.add(prayer)) page(test, a, "phone-settings", "clock", name + "-sky" + prayer, captures, failures);
        }
        PhoneUiCheck.check(seen.equals(Set.of(0, 1, 2, 3, 4, 5)), "Skies not covered: " + seen);
    }

    private static Map<String, String> theme(String theme, String scene) {
        return Map.of("appearance.preset", theme, "appearance.theme", theme, "appearance.background", scene);
    }

    private static void palettes(PhoneStore settings) throws Exception {
        PhoneStore light = settings.tone(true);
        for (String theme : settings.data.options(settings.data.controls.get("appearance.theme"))) {
            if (theme.equals("custom")) continue;
            Map<String, String> colors = new HashMap<>();
            JSONObject source = light.colors(theme);
            for (String role : settings.data.themeKeys) colors.put(role, source.getString(role));
            PhoneUiCheck.check(PhoneTheme.RULES.readable(colors, "classic", 1f, false), "Light " + theme + " is hard to read");
            PhoneUiCheck.check(tv.miqat.core.LightPalette.INSTANCE.isLight(Color.parseColor(colors.get("lapis-900"))),
                    "Light " + theme + " kept a dark page");
        }
    }

    private static void saved(PhoneStore settings) throws Exception {
        PhoneStore light = settings.changed(Map.of(LOOK, "light"));
        PhoneUiCheck.check(light.light && !light.scenic().light, "The light look was not resolved");
        JSONObject record = new JSONObject(light.serialize());
        PhoneUiCheck.check(PhoneStore.parse(settings.data, record.toString()).light, "The light look was not saved");
        PhoneUiCheck.check(!record.getJSONObject("values").has(LOOK), "The look would break an older app");
        record.remove("look");
        PhoneUiCheck.check(!PhoneStore.parse(settings.data, record.toString()).light, "Older settings must stay dark");
        LanCheck.rejects(() -> PhoneStore.parse(settings.data, record.put("look", "sepia").toString()));
    }

    private static void follow(Instrumentation test, PhoneStore original, Context c) throws Exception {
        PhoneRuntimeCheck.shell(test, "cmd uimode night yes");
        original.changed(Map.of(LOOK, "system")).save(c);
        MainActivity a = LiveUiCheck.launch(test);
        PhoneUiCheck.check(!PhoneStore.read(c).light, "Follow phone ignored a dark phone");
        PhoneRuntimeCheck.shell(test, "cmd uimode night no");
        PhoneRuntimeCheck.await(test, () -> {
            MainActivity now = MainActivity.resumed.get();
            return now != null && now != a && now.phoneUi.settings.light
                    && tv.miqat.core.LightPalette.INSTANCE.isLight(now.ground);
        }, 10000, "Follow phone did not turn light with the phone");
        PhoneUiCheck.on(test, () -> MainActivity.resumed.get().finish());
    }

    private static void page(Instrumentation test, MainActivity a, String page, String section, String name,
            boolean captures, List<String> failures) throws Exception {
        PhoneUiCheck.on(test, () -> {
            a.tab("prayers");
            if (!section.isEmpty()) a.phoneUi.open(section);
            else if (!page.equals("prayers")) a.tab(page);
        });
        test.waitForIdleSync();
        LiveUiCheck.untilUi(test, () -> a.body.isLaidOut() && !a.body.isLayoutRequested() && a.body.getAlpha() == 1f);
        android.os.SystemClock.sleep(120);
        Bitmap shot = test.getUiAutomation().takeScreenshot().copy(Bitmap.Config.ARGB_8888, false);
        String place = name + "/" + (section.isEmpty() ? page : section);
        PhoneUiCheck.on(test, () -> text(a, a.getWindow().getDecorView(), shot, place, failures));
        if (captures) try (java.io.OutputStream out = new java.io.FileOutputStream(
                new java.io.File(a.getExternalFilesDir(null), "look-" + place.replace('/', '-') + ".png"))) {
            Bitmap small = Bitmap.createScaledBitmap(shot, shot.getWidth() / 2, shot.getHeight() / 2, true);
            small.compress(Bitmap.CompressFormat.PNG, 100, out);
            small.recycle();
        }
        shot.recycle();
    }

    /** Compares each label's colour with the pixels painted around its letters. */
    private static void text(MainActivity a, View view, Bitmap shot, String place, List<String> failures) {
        if (!view.isShown() || !view.isEnabled() || view.getAlpha() < 1) return;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) text(a, group.getChildAt(i), shot, place, failures);
            return;
        }
        if (!(view instanceof TextView) || ((TextView) view).getText().length() == 0) return;
        Rect box = new Rect();
        if (!view.getGlobalVisibleRect(box) || box.height() < view.getHeight() || !box.intersect(0, 0, shot.getWidth(), shot.getHeight())) return;
        int color = ((TextView) view).getCurrentTextColor();
        TextView label = (TextView) view;
        // Look behind the words, not at an icon that shares the view.
        box.left += label.getCompoundPaddingLeft();
        box.top += label.getCompoundPaddingTop();
        box.right -= label.getCompoundPaddingRight();
        box.bottom -= label.getCompoundPaddingBottom();
        if (box.width() < 6 || box.height() < 6) return;
        // Skip the corners: a round button shows the page there.
        box.inset(box.width() / 6, box.height() / 6);
        Map<Integer, Integer> seen = new HashMap<>();
        int letters = 0, all = 0;
        for (int y = box.top; y < box.bottom; y += 3) for (int x = box.left; x < box.right; x += 3) {
            int pixel = shot.getPixel(x, y) & 0xf8f8f8;
            all++;
            // Heavy countdown digits can cover more of the box than any one shade of sky.
            if (tv.miqat.core.ThemeContrast.INSTANCE.ratio(color & 0xffffff, pixel) < 1.2) letters++;
            else seen.merge(pixel, 1, Integer::sum);
        }
        if (letters > all * .6) {
            failures.add(place + " '" + label.getText() + "' is lost in its background");
            return;
        }
        int behind = Collections.max(seen.entrySet(), Map.Entry.comparingByValue()).getKey();
        double ratio = tv.miqat.core.ThemeContrast.INSTANCE.ratio(color & 0xffffff, behind);
        if (ratio < 3) failures.add(place + " '" + ((TextView) view).getText() + "' "
                + String.format(Locale.ROOT, "%.1f #%06x on #%06x", ratio, color & 0xffffff, behind));
    }
}
