package tv.miqat.companion.about;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.view.View;
import android.view.ViewParent;
import android.widget.ScrollView;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** One automatic presentation per installed upgrade. The About action is always available. */
public final class ReleaseNotes {
    private ReleaseNotes() {}

    public static AlertDialog showAfterUpdate(AlertDialog.Builder builder, boolean ar, String title, String close) {
        Context context = builder.getContext();
        return claimAfterUpdate(context) ? show(builder, ar, title, changelog(context, ar), close) : null;
    }

    public static boolean claimAfterUpdate(Context context) {
        SharedPreferences prefs = context.getSharedPreferences("miqat-release-notes", Context.MODE_PRIVATE);
        return claim(prefs, AboutMiqat.packageInfo(context));
    }

    static synchronized boolean claim(SharedPreferences prefs, PackageInfo installed) {
        long current = AboutUpdates.code(installed);
        long previous = prefs.getLong("version", -1);
        if (current <= previous || !prefs.edit().putLong("version", current).commit()) return false;
        return previous >= 0 || installed.lastUpdateTime > installed.firstInstallTime;
    }

    public static String changelog(Context context, boolean ar) {
        try (InputStream input = context.getAssets().open("changelog.json")) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int read; (read = input.read(buffer)) != -1; ) bytes.write(buffer, 0, read);
            JSONArray releases = new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8)).getJSONArray("releases");
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < releases.length(); i++) {
                JSONObject release = releases.getJSONObject(i);
                if (text.length() > 0) text.append("\n\n");
                text.append(release.getJSONObject("title").getString(ar ? "ar" : "en"));
                JSONArray changes = release.getJSONArray("changes");
                for (int j = 0; j < changes.length(); j++)
                    text.append("\n• ").append(changes.getJSONObject(j).getString(ar ? "ar" : "en"));
            }
            return text.toString();
        } catch (IOException | JSONException failure) {
            throw new IllegalStateException("Bundled changelog unreadable", failure);
        }
    }

    public static AlertDialog show(AlertDialog.Builder builder, boolean rtl, String title,
                                  String notes, String close) {
        AlertDialog dialog = builder.setTitle(title).setMessage(notes)
                .setPositiveButton(close, null).show();
        dialog.getWindow().getDecorView().setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        for (ViewParent parent = dialog.findViewById(android.R.id.message).getParent(); parent instanceof View; parent = parent.getParent()) {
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
