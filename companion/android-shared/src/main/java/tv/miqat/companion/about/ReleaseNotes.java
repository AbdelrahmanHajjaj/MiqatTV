package tv.miqat.companion.about;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.view.View;
import android.view.ViewParent;
import android.widget.ScrollView;
import android.widget.TextView;

public final class ReleaseNotes {
    private ReleaseNotes() {}

    public static AlertDialog showAfterUpdate(AlertDialog.Builder builder, boolean ar, String title, String close) {
        Context context = builder.getContext();
        return claimAfterUpdate(context) ? show(builder, ar, title, AboutText.changelog(context, ar), close) : null;
    }

    public static boolean claimAfterUpdate(Context context) {
        SharedPreferences prefs = context.getSharedPreferences("miqat-release-notes", Context.MODE_PRIVATE);
        PackageInfo installed = AboutMiqat.packageInfo(context);
        long code = AboutUpdates.code(installed);
        return !UpdateConfirmation.awaitingQuietResult(context, code)
                && claim(prefs, installed) && !UpdateConfirmation.quietUpgrade(context, code);
    }

    static synchronized boolean claim(SharedPreferences prefs, PackageInfo installed) {
        long current = AboutUpdates.code(installed);
        long previous = prefs.getLong("version", -1);
        if (current <= previous || !prefs.edit().putLong("version", current).commit()) return false;
        return previous >= 0 || installed.lastUpdateTime > installed.firstInstallTime;
    }

    public static AlertDialog show(AlertDialog.Builder builder, boolean rtl, String title,
                                  CharSequence notes, String close) {
        AlertDialog dialog = builder.setTitle(title).setMessage(notes)
                .setPositiveButton(close, null).show();
        dialog.getWindow().getDecorView().setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        TextView message = dialog.findViewById(android.R.id.message);
        message.setTextDirection(rtl ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
        for (ViewParent parent = message.getParent(); parent instanceof View; parent = parent.getParent()) {
            if (parent instanceof ScrollView) {
                ScrollView scroll = (ScrollView) parent;
                scroll.setFocusable(true);
                scroll.requestFocus();
                break;
            }
        }
        return dialog;
    }
}
