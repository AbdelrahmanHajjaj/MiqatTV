package tv.miqat.companion;

import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;

/** Paired-TV inventory and explicit forget action; credentials stay in Phones. */
final class TvListUi {
    private final MainActivity a;

    TvListUi(MainActivity activity) {
        a = activity;
    }

    void renderActions(LinearLayout shell, int inset) {
        LinearLayout actions = a.views.horizontal(shell);
        actions.setPadding(inset, 0, inset, a.views.dp(12));
        Button pair = action(actions, "pair.open", "pair", "add", () -> a.navigate("pair"));
        pair.setEnabled(!a.vaultFailed && !a.networkBusy);
        pair.setTextColor(new ColorStateList(
                new int[][] {{android.R.attr.state_enabled}, {}}, new int[] {a.ground, a.muted}));
        pair.setCompoundDrawableTintList(pair.getTextColors());
        pair.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22000000),
                a.views.background(pair.isEnabled() ? a.accent : a.surface, 20), null));
        action(actions, "install.open", "tv_setup", "tv", () -> a.tvSetup.open())
                .setEnabled(!a.networkBusy);
    }

    private Button action(LinearLayout actions, String tag, String label, String icon, Runnable open) {
        Button button = a.views.button(actions, a.t(label), open);
        a.views.flex(button);
        button.getLayoutParams().height = ViewGroup.LayoutParams.MATCH_PARENT;
        button.setTag(tag);
        button.setMinHeight(a.views.dp(64));
        button.setMinimumWidth(0);
        button.setPaddingRelative(a.views.dp(6), a.views.dp(8), a.views.dp(6), a.views.dp(8));
        button.setGravity(Gravity.CENTER);
        button.setCompoundDrawablesRelative(null, Icons.get(a, icon, a.accent), null, null);
        button.setCompoundDrawablePadding(a.views.dp(3));
        button.setCompoundDrawableTintList(button.getTextColors());
        return button;
    }

    void renderTvs() {
        if (a.vaultFailed) a.body.addView(a.views.text(a.t("vault_failed"), 15, a.accent));
        else if (a.lanTvs.isEmpty() && !a.showDemoTvs())
            a.body.addView(a.views.text(a.t("no_tvs"), 15, a.muted));
        renderPairedTvs();
        if (BuildConfig.DEBUG) {
            a.views.toggle(a.body, a.t("try_demo"), a.showDemoTvs(), enabled -> {
                a.prefs().edit().putBoolean("show-demo", enabled).apply();
                a.render();
            }).setTag("tv.demo.toggle");
        }
        if (a.showDemoTvs()) renderDemoTvs();
    }

    private void renderPairedTvs() {
        LinearLayout row = null;
        for (int i = 0; i < a.lanTvs.size(); i++) {
            final int index = i + 2;
            LanTv tv = a.lanTvs.get(i);
            row = tileRow(row, i);
            tile(row, "tv." + tv.key, tv.phone.name, tv.phone.profile.equals("android"), tv.online,
                    tv, () -> {
                        a.selected = index;
                        a.settingsUi.snapshot = null;
                        a.section = "";
                        a.settingsUi.clearPending();
                        a.page = "overview";
                        a.remoteUi.readRemote();
                        a.render();
                    });
        }
        if (row != null && columns() == 2 && row.getChildCount() == 1) {
            Space empty = new Space(a);
            row.addView(empty);
            a.views.flex(empty);
            // Match the tiles so LinearLayout measures the row from their content,
            // not from the zero-height spacer in the last column.
            empty.getLayoutParams().height = ViewGroup.LayoutParams.MATCH_PARENT;
        }
    }

    private void renderDemoTvs() {
        LinearLayout row = null;
        for (int i = 0; i < a.tvs.length; i++) {
            final int index = i;
            row = tileRow(row, i);
            tile(row, "tv.demo." + i, a.name(i), i == 0, a.tvs[i].getOnline(), null,
                    () -> {
                        a.selected = index;
                        a.settingsUi.snapshot = null;
                        a.section = "";
                        a.navigate("overview");
                    });
        }
    }

    private int columns() {
        Configuration config = a.getResources().getConfiguration();
        return config.screenWidthDp < 350 || config.fontScale >= 1.5f ? 1 : 2;
    }

    private LinearLayout tileRow(LinearLayout previous, int index) {
        if (index % columns() != 0) return previous;
        LinearLayout row = a.views.horizontal(a.body);
        row.setGravity(Gravity.TOP);
        ((LinearLayout.LayoutParams) row.getLayoutParams()).bottomMargin = a.views.dp(10);
        return row;
    }

    private void tile(LinearLayout row, String tag, String name, boolean androidTv, boolean online,
            LanTv paired, Runnable open) {
        String platform = androidTv ? "Android TV" : "LG webOS";
        String status = a.t(online ? "connected" : "disconnected");
        LinearLayout tile = a.views.column();
        tile.setTag(tag);
        tile.setBackground(new RippleDrawable(
                ColorStateList.valueOf((a.accent & 0x00ffffff) | 0x33000000),
                a.views.panel(24), null));
        tile.setPadding(a.views.dp(8), a.views.dp(8), a.views.dp(8), a.views.dp(8));
        tile.setFocusable(true);
        tile.setContentDescription(name + ", " + platform + ", " + status);
        tile.setOnClickListener(v -> open.run());
        row.addView(tile);
        a.views.flex(tile);
        tile.getLayoutParams().height = ViewGroup.LayoutParams.MATCH_PARENT;

        FrameLayout thumbnail = new FrameLayout(a);
        thumbnail.setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                new int[]{a.color("lapis-700"), a.ground}));
        ((android.graphics.drawable.GradientDrawable) thumbnail.getBackground()).setCornerRadius(a.views.dp(18));
        tile.addView(thumbnail, new LinearLayout.LayoutParams(-1, a.views.dp(96)));
        ImageView image = new ImageView(a);
        image.setImageDrawable(Icons.get(a, "tv", a.accent));
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        thumbnail.addView(image, new FrameLayout.LayoutParams(a.views.dp(62), a.views.dp(62), Gravity.CENTER));
        if (paired != null) {
            LinearLayout menuHost = a.views.column();
            thumbnail.addView(menuHost, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END));
            Button more = a.views.iconButton(menuHost, "more", a.t("more_actions"), () -> {
                PopupMenu menu = new PopupMenu(a, menuHost, Gravity.END);
                menu.getMenu().add(a.t("forget_tv")).setOnMenuItemClickListener(item -> {
                    confirmForget(paired);
                    return true;
                });
                menu.show();
            });
            more.setTag(paired.key + ".forget");
            more.setContentDescription(a.t("more_actions") + ", " + name);
        }

        TextView title = tileLabel(tile, name, 15, a.ink, 8);
        title.setTypeface(a.regular, Typeface.BOLD);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        tileLabel(tile, platform, 12, a.muted, 1);
        tileLabel(tile, status, 12, online ? a.accent : a.muted, 1);
    }

    private TextView tileLabel(LinearLayout tile, String label, int size, int color, int top) {
        TextView text = a.views.text(label, size, color);
        text.setPaddingRelative(a.views.dp(4), a.views.dp(top), a.views.dp(4), 0);
        text.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        tile.addView(text);
        return text;
    }

    void confirmForget(LanTv target) {
        a.views
                .dialog()
                .setTitle(a.t("forget_tv"))
                .setMessage(a.t("forget_tv_info"))
                .setNegativeButton(a.t("cancel"), null)
                .setPositiveButton(a.t("forget_tv"), (dialog, which) -> forgetTv(target))
                .show();
    }

    void forgetTv(LanTv target) {
        LanTv selectedTv = a.real();
        a.network(
                () -> {
                    a.phones.remove(target.phone);
                    return target;
                },
                removed -> {
                    a.remoteUi.invalidate();
                    a.lanTvs.remove(removed);
                    a.prefs().edit().remove("cache-" + removed.key).apply();
                    if (selectedTv == removed) {
                        a.pairingUi.cancelPairing();
                        a.settingsUi.snapshot = null;
                        a.settingsUi.clearPending();
                        a.section = "";
                        a.selected = 0;
                        a.page = "tvs";
                    } else if (selectedTv != null) a.selected = a.lanTvs.indexOf(selectedTv) + 2;
                    a.render();
                },
                () -> {
                    a.render();
                    a.notice("vault_failed");
                });
    }
}
