package tv.miqat.companion;

import android.content.res.ColorStateList;
import android.graphics.drawable.*;
import android.os.*;
import android.view.*;
import android.widget.*;

import java.util.*;
import tv.miqat.companion.core.PhoneHomeLayout;
import tv.miqat.companion.core.PhoneHomePrayer;
import tv.miqat.companion.core.PhonePrayerSelection;
import tv.miqat.companion.core.PhonePrayerRules;
import tv.miqat.core.AppearanceRotation;
import tv.miqat.core.RotationChoices;
import tv.miqat.core.RotationState;

/** Daily prayer rendering and its foreground countdown; no preference or alarm ownership. */
final class PhoneHome {
    private final MainActivity a;
    private final PhoneUi ui;

    PhoneHome(MainActivity activity, PhoneUi ui) {
        a = activity;
        this.ui = ui;
    }

    /** Prefer a full prayer table. Measure the actual text, event and alert rows first.
     *  Leave the whole page in one native scroll view if those cannot fit safely. */
    static final class HomeScroll extends ScrollView {
        private final MainActivity activity;

        HomeScroll(MainActivity activity) {
            super(activity);
            this.activity = activity;
        }

        @Override protected void onMeasure(int width, int height) {
            super.onMeasure(width, height);
            if (MeasureSpec.getMode(height) != MeasureSpec.EXACTLY || getChildCount() == 0) return;
            View content = getChildAt(0);
            LinearLayout table = content.findViewWithTag("phone.prayers");
            if (table == null || table.getChildCount() == 0) return;
            View dial = content.findViewWithTag("phone.dial");
            int rows = (table.getChildCount() + 1) / 2;
            int normal = activity.views.dp(56);
            int fullDial = activity.views.dp(220);
            int excess = content.getMeasuredHeight() - getMeasuredHeight()
                    + (normal - table.getChildAt(0).getMinimumHeight()) * rows
                    + (dial == null ? 0 : fullDial - dial.getMeasuredHeight());
            int reduction = Math.min(normal - activity.views.dp(48),
                    (Math.max(0, excess) + rows - 1) / rows);
            int rowHeight = normal - reduction;
            boolean changed = table.getChildAt(0).getMinimumHeight() != rowHeight;
            if (changed) {
                for (int i = 0; i < table.getChildCount(); i += 2) table.getChildAt(i).setMinimumHeight(rowHeight);
            }
            if (dial != null) {
                int dialHeight = Math.max(activity.views.dp(176), fullDial - Math.max(0, excess - reduction * rows));
                if (dial.getLayoutParams().height != dialHeight) {
                    dial.getLayoutParams().height = dialHeight;
                    // The digits shrink with the ring, so they never reach its line.
                    content.findViewWithTag("phone.countdown").getLayoutParams().width =
                            dialHeight * 18 / 25;
                    dial.requestLayout();
                    changed = true;
                }
            }
            if (changed) super.onMeasure(width, height);
        }
    }

    private TextView countdown, status, clockTime;
    private PlaybackWave playback;
    private tv.miqat.ui.Stillwater.Dial dial;
    final HomeSky sky = new HomeSky();
    private double intervalStart;
    private String dialTime(long target, long now) {
        long seconds = Math.max(0, (target - now + 999) / 1000);
        return ui.digits(String.format(Locale.US, "%02d:%02d:%02d",
                seconds / 3600, seconds / 60 % 60, seconds % 60));
    }

    private void updateTimer(long now) {
        if (dial == null) {
            countdown.setText(remaining(nextTime, now));
            return;
        }
        countdown.setText(dialTime(nextTime, now));
        if (Double.isFinite(intervalStart))
            dial.remaining(1 - tv.miqat.core.PrayerRules.INSTANCE.intervalProgress(intervalStart, nextTime, now));
    }

    private long nextTime, lastTick;
    private int renderedDay;
    private String renderedZone = "";
    private RotationState rotation;
    private RotationChoices rotationChoices;

    PhoneStore displayedAppearance(PhoneStore saved, long now) throws Exception {
        int minutes = saved.number("appearance.cycle");
        String theme = saved.value("appearance.theme"), background = saved.value("appearance.background");
        AppearanceRotation rule = AppearanceRotation.INSTANCE;
        rotation = rule.prepare(rotation, theme, background, minutes, null, background, now, true);
        if (minutes == 0) return saved;
        if (rotationChoices == null)
            rotationChoices = rule.nativeChoices(saved.data.options(saved.data.storage.get("appearance.theme")),
                    saved.data.options(saved.data.storage.get("appearance.background")));
        rotation = rule.advance(rotation, now, rotationChoices, Math::random);
        return saved.changed(Map.of("appearance.theme", rotation.getTheme(), "appearance.background", rotation.getBackground()));
    }

    private int civilDay(long now) {
        Calendar day = new GregorianCalendar(ui.settings.zone());
        day.setTimeInMillis(now);
        return day.get(Calendar.YEAR) * 400 + day.get(Calendar.DAY_OF_YEAR);
    }

    private final Handler clock = new Handler(Looper.getMainLooper());
    private final Runnable tick =
            new Runnable() {
                public void run() {
                    if (!a.phoneForeground) return;
                    long now = System.currentTimeMillis();
                    boolean prayerHome = a.page.equals("prayers");
                    if ((prayerHome || clockTime != null) && ui.settings != null) {
                        if (renderedDay != civilDay(now)
                                || !renderedZone.equals(ui.settings.zone().getID())
                                || lastTick != 0 && (now < lastTick || now - lastTick > 5000)
                                || prayerHome && rotation != null && rotation.due(now)) {
                            lastTick = now;
                            a.render();
                            return;
                        }
                        lastTick = now;
                        if (clockTime != null) clockTime.setText(ui.time(now));
                        if (prayerTransitionDue(now)) {
                            a.render();
                            return;
                        }
                        if (countdown != null && nextTime > 0) {
                            updateTimer(now);
                        }
                        if (status != null && ui.settings != null) {
                            String state = PhoneAlarms.status(a, ui.settings);
                            status.setText(state.equals("phone_location_needed") ? "" : a.t(state));
                            status.setVisibility(state.equals("phone_alerts_ready") || state.equals("phone_location_needed") ? View.GONE : View.VISIBLE);
                        }
                    }
                    if (playback != null)
                        playback.sync();
                    clock.postDelayed(this, 1000 - System.currentTimeMillis() % 1000);
                }
            };

    private String remaining(long target, long now) {
        long seconds = Math.max(0, (target - now + 999) / 1000);
        String duration = String.format(Locale.US, "%02d:%02d:%02d",
                seconds / 3600, seconds / 60 % 60, seconds % 60);
        return String.format(ui.locale(), a.t("phone_remaining"), ui.digits(duration));
    }

    void start() {
        clock.removeCallbacksAndMessages(null);
        if (a.page.equals("prayers") || (a.page.equals("phone-settings") && a.section.equals("clock"))) clock.post(tick);
        else {
            sky.stop();
            countdown = null;
            status = null;
            playback = null;
            clockTime = null;
            nextTime = 0;
        }
    }

    /** Another page replaced Home, so nothing may keep animating behind it. */
    void leave() {
        sky.stop();
    }

    void stop() {
        sky.stop();
        clock.removeCallbacksAndMessages(null);
    }

    boolean prayerTransitionDue(long now) {
        return nextTime > 0 && now >= nextTime;
    }

    void render(long now) throws Exception {
        a.paint(ui.appearance.heroTone(ui.displayedAppearance).colors());
        PhoneSchedule.Day day;
        PhoneHomeLayout layout = new PhoneHomeLayout(ui.settings.value("appearance.countdown"), ui.settings.value("appearance.prayers"));
        PhonePrayerSelection selection;
        int bar = a.barAccent;
        try {
            day = ui.settings.day(now, 0);
            selection = PhonePrayerRules.INSTANCE.selection(day.times, ui.settings.day(now, 1).times, now);
            hero(now, day, selection, layout);
        } finally {
            a.paint(ui.displayedAppearance.colors());
            a.barAccent = bar;
        }
        locationMessage();
        if (a.onboarding.needed()) {
            a.views
                    .navigationRow(
                            a.body, "gear", a.t("setup_resume"), "", () -> a.onboarding.open())
                    .setTag("onboarding.resume");
            ((LinearLayout.LayoutParams)
                                    a.body.findViewWithTag("onboarding.resume").getLayoutParams())
                            .bottomMargin =
                    a.views.dp(16);
        }
        alertStatus();
        renderTimes(layout.prayerRows(selection));
    }

    /** The landscape, countdown, verse and date. */
    private void hero(long now, PhoneSchedule.Day day, PhonePrayerSelection selection, PhoneHomeLayout layout)
            throws Exception {
        sky.stop();
        clockTime = null;
        dial = null;
        countdown = null;
        status = null;
        playback = null;
        nextTime = 0;
        renderedDay = civilDay(now);
        renderedZone = ui.settings.zone().getID();
        lastTick = now;
        LinearLayout hero = ui.appearance.hero(a.body, ui.displayedAppearance);
        hero.setPadding(a.views.dp(12), a.views.dp(4), a.views.dp(12), a.views.dp(12));
        hero.setTag("phone.hero");
        hero.setClipToPadding(false);
        PhoneSchedule.Day tomorrow = ui.settings.day(now, 1);
        if (selection.getNext() != null) nextTime = (long) selection.getNext().getNextTime();
        if (selection.getNext() != null && day.times != null
                && "miqat_signature".equals(ui.displayedAppearance.background())
                && "true".equals(ui.displayedAppearance.value("appearance.home-background"))) {
            FrameLayout frame = (FrameLayout) hero.getParent();
            // Extend only the landscape to the screen edges. The list keeps its safe inset.
            frame.setBackground(a.views.background(a.ground, 0));
            a.body.setClipToPadding(false);
            LinearLayout.LayoutParams bounds = (LinearLayout.LayoutParams) frame.getLayoutParams();
            bounds.leftMargin = -a.body.getPaddingLeft();
            bounds.rightMargin = -a.body.getPaddingRight();
            bounds.topMargin = -a.body.getPaddingTop();
            boolean light = ui.displayedAppearance.light;
            bounds.bottomMargin = light ? a.views.dp(12) : 0;
            if (light) frame.setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View view, android.graphics.Outline outline) {
                    int round = a.views.dp(28);
                    outline.setRoundRect(0, -round, view.getWidth(), view.getHeight(), round);
                }
            });
            hero.setPadding(a.views.dp(20), 0, a.views.dp(20), a.views.dp(8));
            int next = selection.getNext().getNext();
            View landscape = new View(a);
            landscape.setBackground(new tv.miqat.ui.Stillwater(a.ground, a.surface, a.accent, next));
            frame.addView(landscape, 0, new FrameLayout.LayoutParams(-1, -1));
            boolean moving = moves("appearance.sky-motion");
            // On a low-memory device the extra layers appear only when the user turns them on.
            if (moving || !tv.miqat.ui.LightGraphics.on(a)) sky.add(frame, a.accent, next, moving);
            hero.setBackgroundColor(ui.displayedAppearance.customTheme()
                    ? PhoneTheme.artworkShade(ui.appearance.heroTone(ui.displayedAppearance).colors(), a.ground, 0x28)
                    : (a.ground & 0xffffff) | 0x28000000);
        }
        if (layout.getShowsCountdown()) {
            if (selection.getNext() != null && day.times != null &&
                    a.getResources().getConfiguration().fontScale <= 1.3f) {
                renderDial(hero, selection.getNext(), day, tomorrow, now);
            } else nextPrayer(hero, now, true);
        }
        verse(hero);
        cardMetadata(hero, day);
        eventLine(hero, now);
        playback=new PlaybackWave(a);
        LinearLayout.LayoutParams waveSize=new LinearLayout.LayoutParams(-1,a.views.dp(48));
        waveSize.setMargins(-hero.getPaddingLeft(), 0, -hero.getPaddingRight(), -hero.getPaddingBottom());
        hero.addView(playback,waveSize);
    }

    private void renderDial(LinearLayout hero, tv.miqat.core.PrayerSelection next,
            PhoneSchedule.Day today, PhoneSchedule.Day tomorrow, long now) throws Exception {
        final int index = next.getNext();
        nextTime = (long) next.getNextTime();
        double[] prior = index == 0 && nextTime < tomorrow.start ? ui.settings.day(now, -1).times : today.times;
        intervalStart = prior == null ? Double.NaN : prior[tv.miqat.core.PrayerRules.INSTANCE.previousPrayer(index)];
        LinearLayout group = a.views.column();
        group.setGravity(Gravity.CENTER);
        dial = new tv.miqat.ui.Stillwater.Dial(a.ground, a.accent, PhoneStore.counterclockwise(a));
        group.setTag("phone.dial");
        group.setBackground(dial);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, a.views.dp(220));
        hero.addView(group, size);
        String upcoming = a.t(index == 1 ? "phone_fajr_ends" : "phone_next") + (nextTime >= tomorrow.start ? " · " + a.t("phone_tomorrow") : "");
        dialLine(group, upcoming, 12, a.muted, "phone.next.label");
        TextView prayer = dialLine(group, ui.settings.prayerName(index, nextTime, a.ar), 21, a.accent, "phone.next.name");
        Drawable glyph = Icons.get(a, PhoneStore.PRAYERS[index], a.accent);
        glyph.setBounds(0, 0, a.views.dp(20), a.views.dp(20));
        prayer.setCompoundDrawablesRelative(glyph, null, null, null);
        prayer.setCompoundDrawablePadding(a.views.dp(6));
        prayer.getLayoutParams().width = -2;
        prayer.setMaxWidth(a.views.dp(176));
        countdown = dialLine(group, "", 38, a.ink, "phone.countdown");
        countdown.setTextDirection(View.TEXT_DIRECTION_LTR);
        countdown.setTypeface(a.regular);
        countdown.setFontFeatureSettings("tnum");
        dialLine(group, ui.time(nextTime), 16, a.ink, "phone.next.time");
        if (moves("appearance.prayer-glow")) sky.halo(dial::glow);
        updateTimer(now);
    }

    private boolean moves(String setting) {
        return a.views.motionEnabled() && "true".equals(ui.settings.value(setting));
    }

    private TextView dialLine(LinearLayout group, String value, int sp, int color, String tag) {
        TextView line = a.views.text(value, sp, color);
        line.setTag(tag);
        line.setPadding(0, 0, 0, 0);
        line.setGravity(Gravity.CENTER);
        line.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        line.setMaxLines(1);
        line.setAutoSizeTextTypeUniformWithConfiguration(10, sp, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        group.addView(line, new LinearLayout.LayoutParams(a.views.dp(174), a.views.dp(sp * 3 / 2 + 3)));
        return line;
    }

    void renderClock(long now) throws Exception {
        dial = null;
        countdown = null;
        status = null;
        playback = null;
        nextTime = 0;
        renderedDay = civilDay(now);
        renderedZone = ui.settings.zone().getID();
        lastTick = now;
        a.paint(ui.appearance.heroTone(ui.settings).colors());
        try {
            clockFace(now);
        } finally {
            a.paint(ui.settings.colors());
        }
    }

    private void clockFace(long now) throws Exception {
        LinearLayout face = ui.appearance.hero(a.body, ui.settings);
        clockTime = a.views.text(ui.time(now), 64, a.ink);
        clockTime.setTag("phone.clock.time");
        clockTime.setTypeface(a.heading);
        clockTime.setGravity(Gravity.CENTER);
        face.addView(clockTime, new LinearLayout.LayoutParams(-1, -2));
        TextView date = a.views.text(ui.digits(PhoneTime.hijri(ui.settings, now, a.ar)), 18, a.ink);
        date.setTag("phone.clock.hijri");
        date.setGravity(Gravity.CENTER);
        face.addView(date, new LinearLayout.LayoutParams(-1, -2));
        View rule = new View(a);
        rule.setBackgroundColor((a.accent & 0xffffff) | 0x66000000);
        LinearLayout.LayoutParams divider = new LinearLayout.LayoutParams(a.views.dp(48), a.views.dp(1));
        divider.gravity = Gravity.CENTER_HORIZONTAL;
        divider.setMargins(0, a.views.dp(16), 0, a.views.dp(16));
        face.addView(rule, divider);
        nextPrayer(face, now, true);
    }

    private void verse(LinearLayout hero) throws Exception {
        org.json.JSONArray lines = ui.data.source.getJSONArray("prayerVerse");
        StringBuilder sacred = new StringBuilder();
        for (int i = 0; i < lines.length(); i++) {
            if (i != 0) sacred.append(' ');
            sacred.append(lines.getString(i));
        }
        TextView text = a.views.text(sacred.toString(), 19, a.accent);
        text.setTag("phone.verse");
        text.setTypeface(a.getResources().getFont(R.font.amiri_bold));
        text.setTextLocale(Locale.forLanguageTag("ar"));
        text.setTextDirection(View.TEXT_DIRECTION_RTL);
        text.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        text.setGravity(Gravity.CENTER);
        text.setIncludeFontPadding(false);
        text.setPadding(0, 0, 0, a.views.dp(4));
        hero.addView(text);
    }

    private void eventLine(LinearLayout hero, long now) throws Exception {
        PhoneHijriEvents.Entry event = PhoneHijriEvents.upcoming(a, ui.settings, now, a.ar);
        if (event == null) return;
        String when = event.offset == 0 ? a.t("phone_today") : event.offset == 1
                ? a.t("phone_tomorrow")
                : String.format(ui.locale(), a.t("phone_event_in_days"), ui.digits(Integer.toString(event.offset)));
        Button entry = a.views.button(hero, event.label + " · " + when, () -> openCalendar(event.date));
        entry.setTag("phone.hijri.event");
        entry.setBackground(new RippleDrawable(
                ColorStateList.valueOf((a.accent & 0xffffff) | 0x22000000),
                a.views.background(ui.displayedAppearance.customTheme() ? a.ground : (a.accent & 0xffffff) | 0x10000000, 10), null));
        entry.setTextSize(12);
        entry.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        entry.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        entry.setPaddingRelative(a.views.dp(4), a.views.dp(4), a.views.dp(4), a.views.dp(4));
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        entry.setLayoutParams(size);
    }

    private void cardMetadata(LinearLayout hero, PhoneSchedule.Day day) throws Exception {
        LinearLayout metadata = a.views.horizontal(hero);
        metadata.setTag("phone.location.row");
        metadata.setGravity(Gravity.CENTER_VERTICAL);
        Button date = a.views.button(metadata,
                ui.digits(PhoneTime.hijri(ui.settings, day.start, a.ar)), this::openCalendar);
        date.setTag("phone.today");
        date.setTextSize(12);
        date.setMaxLines(2);
        date.setContentDescription(a.t("phone_calendar") + ", " + date.getText());
        date.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        metaButton(date, "calendar", a.muted);
        boolean locating = ui.locationUi.locator.running;
        Button update = a.views.iconButton(metadata, "pin", a.t("phone_use_location"), () -> {
            if (PhoneLocation.allowed(a)) ui.locationUi.useLocation();
            else ui.open("calculation");
        });
        update.setTag("phone.location");
        update.setEnabled(!locating);
        String place = locating ? a.t("phone_location_working") : ui.location();
        Button city = a.views.button(metadata, place, () -> ui.open("calculation"));
        city.setTag("phone.location.settings");
        city.setTextSize(12);
        city.setMaxWidth(a.views.dp(132));
        city.setMaxLines(2);
        city.setEllipsize(android.text.TextUtils.TruncateAt.END);
        city.setContentDescription(a.t("phone_calculation") + ", " + place);
        city.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
        plainButton(city, a.accent);
    }

    private void locationMessage() {
        if (!ui.locationUi.locationMessage.isEmpty()
                && !ui.locationUi.locationMessage.equals("phone_location_updated")
                && !ui.locationUi.locationMessage.equals("phone_location_found")
                && !ui.locationUi.locationMessage.equals("phone_location_working")) {
            TextView message = a.views.text(a.t(ui.locationUi.locationMessage), 12, a.muted);
            message.setTag("phone.location.message");
            a.body.addView(message);
        }
    }

    private void metaButton(Button button, String glyph, int tint) {
        plainButton(button, tint);
        Drawable icon = Icons.get(a, glyph, tint);
        icon.setBounds(0, 0, a.views.dp(16), a.views.dp(16));
        button.setCompoundDrawablesRelative(icon, null, null, null);
        button.setCompoundDrawablePadding(a.views.dp(6));
    }

    private void plainButton(Button button, int tint) {
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPaddingRelative(0, a.views.dp(4), a.views.dp(6), a.views.dp(4));
        button.setTextColor(tint);
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        button.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        button.setBackground(new RippleDrawable(
                ColorStateList.valueOf((a.accent & 0xffffff) | 0x22000000),
                a.views.background(android.graphics.Color.TRANSPARENT, 16), null));
    }

    private void alertStatus() {
        String state = PhoneAlarms.status(a, ui.settings);
        LinearLayout alerts = a.views.horizontal(a.body);
        alerts.setPadding(0, 0, 0, a.views.dp(6));
        status = a.views.text(state.equals("phone_location_needed") ? "" : a.t(state), 12, a.muted);
        status.setTag("phone.status");
        status.setVisibility(state.equals("phone_alerts_ready") || state.equals("phone_location_needed") ? View.GONE : View.VISIBLE);
        status.setPadding(0, 0, 0, 0);
        alerts.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        if (ui.settings.locationReady && state.equals("phone_permission_missing"))
            a.views
                    .iconButton(alerts, "health", a.t("phone_repair"), () -> ui.open("health"))
                    .setTag("phone.setup");
        String audioError = PhoneStore.preferences(a).getString("audio-error", "");
        if (!audioError.isEmpty()) a.body.addView(a.views.text(a.t(audioError), 13, a.accent));
    }

    private void openCalendar() {
        openCalendar(ui.settings.day(System.currentTimeMillis(), 0).start);
    }

    private void openCalendar(long stamp) {
        ui.calendar.open(stamp);
    }

    private void renderTimes(List<PhoneHomePrayer> rows) throws Exception {
        if (rows == null) {
            TextView unavailable = a.views.text(a.t("phone_unavailable"), 16, a.ink);
            unavailable.setTag("phone.prayers.unavailable");
            a.body.addView(unavailable);
            return;
        }
        if (rows.isEmpty()) return;
        LinearLayout prayers = a.views.column();
        prayers.setBackground(a.views.panel(22));
        prayers.setTag("phone.prayers");
        a.body.addView(prayers, new LinearLayout.LayoutParams(-1, -2));
        for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
            PhoneHomePrayer occurrence = rows.get(rowIndex);
            int i = occurrence.getPrayer();
            double prayerTime = occurrence.getTime();
            String name = ui.settings.prayerName(i, prayerTime, a.ar), at = ui.time(prayerTime);
            boolean editable = i != 1;
            LinearLayout row = a.views.horizontal(prayers);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(a.views.dp(56));
            row.setPadding(a.views.dp(12), a.views.dp(8), a.views.dp(12), a.views.dp(8));
            row.setTag("phone.prayer." + PhoneStore.PRAYERS[i]);
            row.setSelected(occurrence.getUpcoming());
            GradientDrawable shape = a.views.background(android.graphics.Color.TRANSPARENT, 18);
            if (row.isSelected()) {
                shape.setColor(ui.displayedAppearance.customTheme() ? a.ground : (a.accent & 0xffffff) | 0x16000000);
                if (ui.displayedAppearance.customTheme()) shape.setStroke(a.views.dp(1), a.accent);
            }
            row.setBackground(
                    editable
                            ? new RippleDrawable(
                                    ColorStateList.valueOf((a.accent & 0xffffff) | 0x22000000),
                                    shape,
                                    null)
                            : shape);
            ImageView glyph = new ImageView(a);
            glyph.setImageDrawable(Icons.get(a, PhoneStore.PRAYERS[i], a.accent));
            glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams glyphSize =
                    new LinearLayout.LayoutParams(a.views.dp(24), a.views.dp(24));
            glyphSize.setMarginEnd(a.views.dp(12));
            row.addView(glyph, glyphSize);
            TextView label = a.views.text(name, 14, a.ink);
            label.setTag("phone.prayer." + PhoneStore.PRAYERS[i] + ".name");
            label.setTypeface(a.regular, android.graphics.Typeface.BOLD);
            label.setPadding(0, 0, 0, 0);
            label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
            TextView stamp = a.views.text(at, 14, row.isSelected() ? a.accent : a.muted);
            stamp.setTag("phone.prayer." + PhoneStore.PRAYERS[i] + ".time");
            stamp.setPaddingRelative(a.views.dp(8), 0, 0, 0);
            stamp.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams stampSize = new LinearLayout.LayoutParams(-2, -2);
            // Sunrise has no alert, but its time stays in line with the others.
            if (!editable) stampSize.setMarginEnd(a.views.dp(28));
            row.addView(stamp, stampSize);
            if (editable) {
                ImageView indicator = new ImageView(a);
                String alert = ui.settings.prayerEnabled(i)
                        ? ui.settings.value("call." + PhoneStore.PRAYERS[i] + ".mode") : "off";
                String statusIcon = alert.equals("adhan") ? "speaker" : alert.equals("off") ? "bell_off" : "bell";
                indicator.setImageDrawable(Icons.get(a, statusIcon, row.isSelected() ? a.accent : a.muted));
                indicator.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                LinearLayout.LayoutParams arrowSize =
                        new LinearLayout.LayoutParams(a.views.dp(18), a.views.dp(18));
                arrowSize.setMarginStart(a.views.dp(10));
                row.addView(indicator, arrowSize);
                row.setOnClickListener(v -> ui.open(PhoneStore.PRAYERS[i]));
            }
            String mode =
                    !editable
                            ? ""
                            : !ui.settings.prayerEnabled(i)
                                    ? a.t("off")
                                    : ui.value(
                                            "call." + PhoneStore.PRAYERS[i] + ".mode",
                                            ui.settings.value(
                                                    "call." + PhoneStore.PRAYERS[i] + ".mode"));
            row.setFocusable(editable);
            row.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            row.setContentDescription(name + ", " + at + (mode.isEmpty() ? "" : ", " + mode));
            if (rowIndex < rows.size() - 1) {
                View separator = new View(a);
                separator.setBackgroundColor((a.muted & 0xffffff) | 0x22000000);
                separator.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, a.views.dp(1));
                size.setMarginStart(a.views.dp(14));
                size.setMarginEnd(a.views.dp(14));
                prayers.addView(separator, size);
            }
        }
    }

    tv.miqat.core.PrayerSelection nextPrayer(LinearLayout hero, long now, boolean live)
            throws Exception {
        PhoneSchedule.Day today = ui.settings.day(now, 0), tomorrow = ui.settings.day(now, 1);
        tv.miqat.core.PrayerSelection next =
                tv.miqat.companion.core.PhonePrayerRules.INSTANCE.nextPrayer(
                        today.times, tomorrow.times, now);
        double target = next == null ? 0 : next.getNextTime();
        TextView label =
                a.views.text(
                        a.t(next != null && next.getNext() == 1 ? "phone_fajr_ends" : "phone_next")
                                + (target >= tomorrow.start ? " · " + a.t("phone_tomorrow") : "")
                                + (live ? "" : " · " + ui.location()),
                        12,
                        a.muted);
        label.setTag("phone.next.label");
        label.setPadding(0, 0, 0, a.views.dp(3));
        hero.addView(label);
        LinearLayout prayer = a.views.horizontal(hero);
        prayer.setPadding(0, a.views.dp(6), 0, a.views.dp(6));
        TextView name =
                a.views.text(
                        next == null
                                ? a.t("phone_unavailable")
                                : ui.settings.prayerName(next.getNext(), target, a.ar),
                        28,
                        a.accent);
        name.setPadding(0, 0, 0, 0);
        name.setIncludeFontPadding(false);
        name.setTag("phone.next.name");
        name.setTypeface(a.heading);
        prayer.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        if (next != null) {
            TextView time = a.views.text(ui.time(target), 32, a.ink);
            time.setPadding(0, 0, 0, 0);
            time.setIncludeFontPadding(false);
            time.setTag("phone.next.time");
            time.setGravity(Gravity.END);
            time.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_END);
            time.setTypeface(a.heading);
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-2, -2);
            size.setMarginStart(a.views.dp(12));
            prayer.addView(time, size);
        }
        if (next != null) {
            TextView remaining =
                    a.views.text(
                            remaining((long) target, now),
                            13,
                            a.accent);
            remaining.setPadding(0, a.views.dp(2), 0, 0);
            remaining.setGravity(Gravity.START);
            remaining.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            remaining.setTag("phone.next.remaining");
            hero.addView(remaining);
            if (live) {
                countdown = remaining;
                countdown.setTag("phone.countdown");
                nextTime = (long) target;
            }
        }
        return next;
    }
}
