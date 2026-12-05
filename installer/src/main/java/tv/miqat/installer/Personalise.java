package tv.miqat.installer;

import android.app.AlertDialog;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * "Make it yours", after the install: the city and prayer settings, the favourites, the remote's app buttons
 * and the cleanup. Every choice is read from and written to Miqat on the TV (SetupProvider), so its cities and
 * settings stay the one source of truth; on an Miqat without the provider (0.5) only the cleanup runs.
 */
final class Personalise {
    private final MainActivity a;
    private final Tv tv;
    private final boolean ar;

    /** Miqat’s own data, from the TV. */
    private JSONObject info;
    private JSONArray cities, apps;
    /** The choices so far. */
    private String city, locale;
    private boolean adhan, remind;
    private final List<String> favourites = new ArrayList<>();
    private List<String> initialFavourites = Collections.emptyList();
    /** The remote's app buttons (key without KEYCODE_ to package), read so the cleanup never offers their apps. */
    private final Map<String, String> keys = new LinkedHashMap<>();
    private final Map<String, byte[]> icons = new HashMap<>();

    Personalise(MainActivity a, Tv tv) {
        this.a = a;
        this.tv = tv;
        this.ar = Ui.arabic(a);
    }

    void start() {
        a.frame(MainActivity.PERSONAL, Hero.Mode.CITY, a.getString(R.string.personal_title),
                a.getString(R.string.personal_loading));
        a.back = null;
        int g = a.gen;
        a.work.execute(() -> {
            try {
                info = tv.info();
                if (info != null) {
                    cities = tv.list("cities");
                    apps = tv.list("apps");
                    JSONArray k = tv.list("keys");
                    for (int i = 0; i < k.length(); i++) {
                        keys.put(strip(k.getJSONObject(i).getString("key")), k.getJSONObject(i).getString("p"));
                    }
                    city = info.optString("city", "cairo");
                    locale = info.optString("locale", "system");
                    adhan = info.optBoolean("adhan", true);
                    remind = info.optBoolean("remind_voice", true);
                    List<String[]> fav = new ArrayList<>();
                    for (int i = 0; i < apps.length(); i++) {
                        JSONObject app = apps.getJSONObject(i);
                        if (app.optInt("fav", -1) >= 0) fav.add(new String[] {String.valueOf(app.getInt("fav")), app.getString("p")});
                    }
                    fav.sort((x, y) -> Integer.compare(Integer.parseInt(x[0]), Integer.parseInt(y[0])));
                    for (String[] f : fav) favourites.add(f[1]);
                    initialFavourites = new ArrayList<>(favourites);
                }
                a.post(g, () -> {
                    if (info == null) clean();
                    else prayer();
                });
            } catch (Exception e) {
                Log.w("MiqatInstaller", "Could not read the TV state", e);
                a.post(g, this::clean);
            }
        });
    }

    // Prayer times: city, language, adhan

    private void prayer() {
        a.frame(MainActivity.PERSONAL, Hero.Mode.CITY, a.getString(R.string.prayer_title),
                a.getString(R.string.prayer_lead));
        LinearLayout where = Ui.row(a);
        GradientDrawable bg = Ui.round(Ui.palette(a).surface, 18, a);
        bg.setStroke(Ui.dp(a, 1), Ui.alpha(Ui.palette(a).accent, 0x66));
        Ui.pressable(where, bg, Ui.alpha(Ui.palette(a).accent, 0x33));
        int p = Ui.dp(a, 16);
        where.setPadding(p, p, p, p);
        LinearLayout words = Ui.column(a);
        words.addView(Ui.small(a, a.getString(R.string.city_label)));
        JSONObject c = cityById(city);
        words.addView(Ui.text(a, c == null ? city : name(c) + "  ·  " + country(c), Ui.palette(a).ink, 18, Ui.semibold()),
                Ui.wide(a, 4));
        where.addView(words, Ui.fill(a));
        where.addView(Ui.text(a, "›", Ui.palette(a).accent, 26, Ui.medium()));
        where.setOnClickListener(v -> a.go(this::cityPicker));
        a.add(where, 20);

        LinearLayout lang = Ui.card(a);
        lang.addView(Ui.label(a, a.getString(R.string.lang_label)));
        lang.addView(segmented(new String[] {"ar", "en", "system"},
                new int[] {R.string.lang_ar, R.string.lang_en, R.string.lang_tv}, locale, v -> locale = v), Ui.wide(a, 12));
        a.add(lang, 10);

        LinearLayout toggles = Ui.card(a);
        toggles.addView(toggle(R.string.adhan_label, adhan, on -> adhan = on));
        toggles.addView(toggle(R.string.remind_label, remind, on -> remind = on), Ui.wide(a, 12));
        a.add(toggles, 10);

        a.foot(Ui.primary(a, a.getString(R.string.continue_), v -> save(v, this::savePrayerChanges, this::favourites)));
        a.back = null;
    }

    private boolean savePrayerChanges() throws java.io.IOException, InterruptedException {
        List<String> changes = new ArrayList<>();
        if (!city.equals(info.optString("city", "cairo"))) Collections.addAll(changes, "city", city);
        if (!locale.equals(info.optString("locale", "system"))) Collections.addAll(changes, "locale", locale);
        if (adhan != info.optBoolean("adhan", true)) Collections.addAll(changes, "adhan", adhan ? "on" : "off");
        if (remind != info.optBoolean("remind_voice", true)) Collections.addAll(changes, "remind_voice", remind ? "on" : "off");
        return changes.isEmpty() || tv.set(changes.toArray(new String[0]));
    }

    private void cityPicker() {
        a.frame(MainActivity.PERSONAL, Hero.Mode.CITY, a.getString(R.string.city_title), a.getString(R.string.city_lead));
        EditText search = new EditText(a);
        search.setHint(R.string.city_search);
        search.setHintTextColor(Ui.alpha(Ui.palette(a).muted, 0x80));
        search.setTextColor(Ui.palette(a).ink);
        search.setTextSize(16);
        search.setTypeface(Ui.medium());
        search.setSingleLine();
        search.setInputType(InputType.TYPE_CLASS_TEXT);
        search.setBackground(Ui.round(Ui.palette(a).surface, 14, a));
        search.setPadding(Ui.dp(a, 16), Ui.dp(a, 14), Ui.dp(a, 16), Ui.dp(a, 14));
        a.add(search, 20);
        LinearLayout list = Ui.column(a);
        a.add(list, 8);
        Runnable fill = () -> fillCities(list, search.getText().toString());
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int x, int y, int z) {}
            @Override public void onTextChanged(CharSequence s, int x, int y, int z) {}
            @Override public void afterTextChanged(Editable e) { fill.run(); }
        });
        fill.run();
        a.foot(Ui.secondary(a, a.getString(R.string.back), v -> a.go(this::prayer)));
        a.back = () -> a.go(this::prayer);
    }

    private void fillCities(LinearLayout list, String query) {
        list.removeAllViews();
        String q = query.trim().toLowerCase(Locale.ROOT);
        String lastCountry = null;
        for (int i = 0; i < cities.length(); i++) {
            JSONObject c = cities.optJSONObject(i);
            if (c == null) continue;
            String hay = (c.optString("ar") + " " + c.optString("en") + " " + c.optString("countryAr") + " "
                    + c.optString("countryEn")).toLowerCase(Locale.ROOT);
            if (!q.isEmpty() && !hay.contains(q)) continue;
            String country = country(c);
            if (!country.equals(lastCountry)) {
                TextView h = Ui.text(a, country, Ui.palette(a).muted, 13, Ui.medium());
                h.setPadding(Ui.dp(a, 4), Ui.dp(a, lastCountry == null ? 4 : 18), 0, Ui.dp(a, 6));
                list.addView(h);
                lastCountry = country;
            }
            boolean chosen = c.optString("id").equals(city);
            LinearLayout row = Ui.row(a);
            GradientDrawable bg = Ui.round(chosen ? Ui.palette(a).accentSoft : Ui.palette(a).surface, 12, a);
            if (chosen) bg.setStroke(Ui.dp(a, 1), Ui.palette(a).accent);
            Ui.pressable(row, bg, Ui.alpha(Ui.palette(a).accent, 0x33));
            row.setPadding(Ui.dp(a, 16), Ui.dp(a, 14), Ui.dp(a, 16), Ui.dp(a, 14));
            row.addView(Ui.text(a, name(c), chosen ? Ui.palette(a).accent : Ui.palette(a).ink, 16, Ui.medium()), Ui.fill(a));
            if (chosen) row.addView(Ui.text(a, "✓", Ui.palette(a).accent, 16, Ui.semibold()));
            String id = c.optString("id");
            row.setOnClickListener(v -> {
                city = id;
                a.go(this::prayer);
            });
            LinearLayout.LayoutParams lp = Ui.wide(a, 6);
            list.addView(row, lp);
        }
        if (list.getChildCount() == 0) list.addView(Ui.small(a, a.getString(R.string.city_none)));
    }

    // Favourites

    private void favourites() {
        a.frame(MainActivity.PERSONAL, Hero.Mode.APPS, a.getString(R.string.fav_title), a.getString(R.string.fav_lead));
        TextView count = Ui.latin(Ui.chip(a, "", true));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        cp.gravity = Gravity.CENTER_HORIZONTAL;
        cp.topMargin = Ui.dp(a, 14);
        a.content.addView(count, cp);
        LinearLayout grid = Ui.column(a);
        a.add(grid, 14);
        List<View> tiles = new ArrayList<>();
        Runnable paint = () -> {
            count.setText(a.getString(R.string.fav_count, favourites.size(), Math.max(4, Math.min(9, info.optInt("favourite_slots", 4)))));
            for (View t : tiles) paintTile(t);
        };
        LinearLayout row = null;
        for (int i = 0; i < apps.length(); i++) {
            JSONObject app = apps.optJSONObject(i);
            if (app == null) continue;
            if (tiles.size() % 3 == 0) {
                row = Ui.row(a);
                row.setGravity(Gravity.TOP);
                grid.addView(row, Ui.wide(a, tiles.isEmpty() ? 0 : 10));
            }
            View tile = appTile(app, paint);
            LinearLayout.LayoutParams lp = Ui.fill(a);
            if (tiles.size() % 3 != 0) lp.setMarginStart(Ui.dp(a, 10));
            row.addView(tile, lp);
            tiles.add(tile);
        }
        while (row != null && tiles.size() % 3 != 0) {
            View spacer = new View(a);
            LinearLayout.LayoutParams lp = Ui.fill(a);
            lp.setMarginStart(Ui.dp(a, 10));
            row.addView(spacer, lp);
            tiles.add(spacer);
        }
        paint.run();
        loadIcons(tiles);
        a.foot(Ui.primary(a, a.getString(R.string.continue_), v -> save(v, () ->
                favourites.equals(initialFavourites)
                        || tv.set("favourites", String.join(",", favourites)), this::clean)));
        a.foot(Ui.secondary(a, a.getString(R.string.back), v -> a.go(this::prayer)));
        a.back = () -> a.go(this::prayer);
    }

    private View appTile(JSONObject app, Runnable paint) {
        String pkg = app.optString("p");
        LinearLayout t = Ui.column(a);
        t.setTag(pkg);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setPadding(Ui.dp(a, 8), Ui.dp(a, 12), Ui.dp(a, 8), Ui.dp(a, 10));
        android.widget.FrameLayout iconBox = new android.widget.FrameLayout(a);
        ImageView icon = new ImageView(a);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setImageResource(android.R.drawable.sym_def_app_icon);
        icon.setBackground(Ui.round(Ui.palette(a).raised, 14, a));
        int s = Ui.dp(a, 52);
        iconBox.addView(icon, new android.widget.FrameLayout.LayoutParams(s, s));
        TextView badge = Ui.badge(a, "");
        android.widget.FrameLayout.LayoutParams bp = new android.widget.FrameLayout.LayoutParams(Ui.dp(a, 22), Ui.dp(a, 22));
        bp.gravity = Gravity.TOP | Gravity.END;
        badge.setTextSize(11);
        iconBox.addView(badge, bp);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(Ui.dp(a, 60), Ui.dp(a, 58));
        t.addView(iconBox, ip);
        TextView name = Ui.text(a, ar ? app.optString("ar") : app.optString("en"), Ui.palette(a).ink, 12, Ui.medium());
        name.setGravity(Gravity.CENTER);
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.addView(name, Ui.wide(a, 8));
        t.setOnClickListener(v -> {
            if (favourites.contains(pkg)) favourites.remove(pkg);
            else if (favourites.size() < Math.max(4, Math.min(9, info.optInt("favourite_slots", 4)))) favourites.add(pkg);
            paint.run();
        });
        return t;
    }

    private void paintTile(View t) {
        if (!(t.getTag() instanceof String)) return;
        int slot = favourites.indexOf((String) t.getTag());
        GradientDrawable bg = Ui.round(slot >= 0 ? Ui.palette(a).accentSoft : Ui.palette(a).surface, 16, a);
        bg.setStroke(Ui.dp(a, slot >= 0 ? 2 : 1), slot >= 0 ? Ui.palette(a).accent : Ui.palette(a).lineSoft);
        Ui.pressable(t, bg, Ui.alpha(Ui.palette(a).accent, 0x33));
        TextView badge = (TextView) ((ViewGroup) ((ViewGroup) t).getChildAt(0)).getChildAt(1);
        badge.setVisibility(slot >= 0 ? View.VISIBLE : View.INVISIBLE);
        badge.setText(String.format(Locale.US, "%d", slot + 1));
    }

    private void loadIcons(List<View> tiles) {
        int g = a.gen;
        new Thread(() -> {
            for (View t : tiles) {
                if (g != a.gen) return;
                if (!(t.getTag() instanceof String)) continue;
                String pkg = (String) t.getTag();
                byte[] png = icons.get(pkg);
                try {
                    if (png == null) png = tv.icon(pkg);
                } catch (Exception e) {
                    Log.w("MiqatInstaller", "Could not read an app icon", e);
                    png = null;
                }
                if (png == null) continue;
                icons.put(pkg, png);
                byte[] b = png;
                a.post(g, () -> {
                    android.graphics.Bitmap image = BitmapFactory.decodeByteArray(b, 0, b.length);
                    if (image == null) return;
                    ImageView icon = (ImageView) ((ViewGroup) ((ViewGroup) t).getChildAt(0)).getChildAt(0);
                    icon.setImageBitmap(image);
                    icon.setBackground(null);
                });
            }
        }).start();
    }

    private void clean() {
        a.openCleanup(tv, true, this::done);
    }

    // Done

    private void done() {
        List<String> summary = new ArrayList<>();
        if (info != null) {
            JSONObject c = cityById(city);
            if (c != null) summary.add(a.getString(R.string.sum_city, name(c)));
            if (!favourites.isEmpty()) {
                List<String> names = new ArrayList<>();
                for (String p : favourites) names.add(appName(p));
                summary.add(a.getString(R.string.sum_favourites, String.join(ar ? "، " : ", ", names)));
            }
        }
        a.showDone(summary, info == null);
        // Back to Home, so the TV shows the result.
        a.work.execute(() -> {
            try {
                a.adbOrNull().shell("am start -a android.intent.action.MAIN -c android.intent.category.HOME");
            } catch (Exception failure) {
                Log.w("MiqatInstaller", "Could not return the TV to Home", failure);
            }
        });
    }

    // Helpers

    private void save(View button, Job job, Runnable next) {
        TextView action = (TextView) button;
        button.setEnabled(false);
        action.setText(R.string.saving);
        int g = ++a.gen;
        Runnable failed = () -> {
            button.setEnabled(true);
            action.setText(R.string.try_again);
            android.widget.Toast.makeText(a, R.string.personal_save_failed, android.widget.Toast.LENGTH_LONG).show();
        };
        java.util.concurrent.Future<?> pending = a.work.submit(() -> {
            boolean saved;
            try {
                saved = job.run();
            } catch (Exception unavailable) {
                Log.w("MiqatInstaller", "Could not save the personalisation", unavailable);
                saved = false;
            }
            a.post(g, saved ? next : failed);
        });
        button.postDelayed(() -> {
            if (!pending.isDone()) a.post(g, () -> {
                a.gen++;
                pending.cancel(true);
                failed.run();
            });
        }, 30_000);
    }

    private interface Job { boolean run() throws Exception; }

    private JSONObject cityById(String id) {
        if (cities == null) return null;
        for (int i = 0; i < cities.length(); i++) {
            JSONObject c = cities.optJSONObject(i);
            if (c != null && c.optString("id").equals(id)) return c;
        }
        return null;
    }

    private String name(JSONObject c) { return ar ? c.optString("ar") : c.optString("en"); }
    private String country(JSONObject c) { return ar ? c.optString("countryAr") : c.optString("countryEn"); }

    private String appName(String pkg) {
        if (apps != null) {
            for (int i = 0; i < apps.length(); i++) {
                JSONObject app = apps.optJSONObject(i);
                if (app != null && app.optString("p").equals(pkg)) return ar ? app.optString("ar") : app.optString("en");
            }
        }
        return pkg;
    }

    private static String strip(String key) {
        return key.startsWith("KEYCODE_") ? key.substring(8) : key;
    }

    private interface Choice { void on(String value); }
    private interface Flip { void on(boolean value); }

    private View segmented(String[] values, int[] labels, String current, Choice choice) {
        LinearLayout row = Ui.row(a);
        row.setBackground(Ui.round(Ui.palette(a).ground, 14, a));
        row.setPadding(Ui.dp(a, 4), Ui.dp(a, 4), Ui.dp(a, 4), Ui.dp(a, 4));
        List<TextView> parts = new ArrayList<>();
        String[] now = {current};
        Runnable paint = () -> {
            for (int i = 0; i < parts.size(); i++) {
                boolean on = values[i].equals(now[0]);
                parts.get(i).setBackground(on ? Ui.round(Ui.palette(a).accent, 10, a) : null);
                parts.get(i).setTextColor(on ? Ui.palette(a).ground : Ui.palette(a).ink);
            }
        };
        for (int i = 0; i < values.length; i++) {
            TextView t = Ui.text(a, a.getString(labels[i]), Ui.palette(a).ink, 14, Ui.medium());
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, Ui.dp(a, 10), 0, Ui.dp(a, 10));
            String v = values[i];
            t.setOnClickListener(x -> {
                now[0] = v;
                choice.on(v);
                paint.run();
            });
            parts.add(t);
            row.addView(t, Ui.fill(a));
        }
        paint.run();
        return row;
    }

    private View toggle(int label, boolean on, Flip flip) {
        LinearLayout row = Ui.row(a);
        row.addView(Ui.text(a, a.getString(label), Ui.palette(a).ink, 15, Ui.medium()), Ui.fill(a));
        Toggle t = new Toggle(a, on);
        row.addView(t, new LinearLayout.LayoutParams(Ui.dp(a, 48), Ui.dp(a, 28)));
        row.setClickable(true);
        row.setOnClickListener(v -> flip.on(t.flip()));
        return row;
    }

    /** An on/off pill in Miqat’s colours; on sits at the end of the reading direction. */
    private static final class Toggle extends View {
        private boolean on;
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF r = new android.graphics.RectF();

        Toggle(android.content.Context c, boolean on) {
            super(c);
            this.on = on;
        }

        boolean flip() {
            on = !on;
            invalidate();
            return on;
        }

        @Override protected void onDraw(android.graphics.Canvas c) {
            float w = getWidth(), h = getHeight();
            r.set(0, h * 0.14f, w, h * 0.86f);
            p.setColor(on ? Ui.alpha(Ui.palette(getContext()).accent, 0x80) : Ui.palette(getContext()).raised);
            c.drawRoundRect(r, h, h, p);
            boolean end = on != (getLayoutDirection() == LAYOUT_DIRECTION_RTL);
            float rad = h * 0.42f;
            p.setColor(on ? Ui.palette(getContext()).accent : Ui.palette(getContext()).muted);
            c.drawCircle(end ? w - rad - h * 0.04f : rad + h * 0.04f, h / 2f, rad, p);
        }
    }
}
