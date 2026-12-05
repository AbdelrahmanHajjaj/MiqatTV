package tv.miqat.home;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.content.pm.ResolveInfo;
import android.provider.Settings;
import android.util.Log;
import android.widget.Toast;
import java.util.*;

/** User-selected system screens with vendor fallbacks; no shell or hidden API in the launcher. */
final class SystemScreens {
    static void open(Context a, String action) {
        for (Intent i : new Intent[]{new Intent(action), new Intent(Settings.ACTION_SETTINGS),
                new Intent(Intent.ACTION_MAIN).setPackage("com.android.tv.settings").addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)}) {
            // Some TVs resolve unsupported settings actions to a stub that only shows an error toast.
            // Starting it succeeds, so exception handling alone never reaches the working fallback.
            ResolveInfo target = a.getPackageManager().resolveActivity(i, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
            if (target != null && target.activityInfo != null
                    && "com.google.android.tv.frameworkpackagestubs".equals(target.activityInfo.packageName)) continue;
            try { if (!(a instanceof Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); a.startActivity(i); return; } catch (ActivityNotFoundException | SecurityException failure) { Log.w("MiqatSystem", "System screen could not be opened", failure); }
        }
        Toast.makeText(a, Screen.loadText(a).systemUnavailable(), Toast.LENGTH_LONG).show();
    }
    static void wifi(Context c) {
        if (android.os.Build.VERSION.SDK_INT >= 29 && InputSources.launch(c, new Intent(Settings.Panel.ACTION_WIFI))) return;
        open(c, Settings.ACTION_WIFI_SETTINGS);
    }
    static void home(Activity a) {
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            android.app.role.RoleManager roles = a.getSystemService(android.app.role.RoleManager.class);
            if (roles != null && roles.isRoleAvailable(android.app.role.RoleManager.ROLE_HOME) && !roles.isRoleHeld(android.app.role.RoleManager.ROLE_HOME)) {
                try { a.startActivityForResult(roles.createRequestRoleIntent(android.app.role.RoleManager.ROLE_HOME), 90); return; }
                catch (RuntimeException failure) { Log.w("MiqatSystem", "Home role request could not be shown", failure); }
            }
        }
        open(a, Settings.ACTION_HOME_SETTINGS);
    }
    static void dreams(Activity a) {
        Text t = Screen.loadText(a);
        List<String> labels = new ArrayList<>(), components = new ArrayList<>();
        String selected = Settings.Secure.getString(a.getContentResolver(), "screensaver_components");
        for (ResolveInfo info : a.getPackageManager().queryIntentServices(new Intent("android.service.dreams.DreamService"), 0)) {
            if (info.serviceInfo == null || !"android.permission.BIND_DREAM_SERVICE".equals(info.serviceInfo.permission)) continue;
            String component = new ComponentName(info.serviceInfo.packageName, info.serviceInfo.name).flattenToString();
            components.add(component);
            ComponentName current = selected == null ? null : ComponentName.unflattenFromString(selected);
            labels.add(info.loadLabel(a.getPackageManager()).toString() + (current != null && component.equals(current.flattenToString()) ? " ✓" : ""));
        }
        labels.add(t.saverSystem());
        new AlertDialog.Builder(Ui.dialogContext(a)).setTitle(t.screensaver()).setItems(labels.toArray(new String[0]), (d, index) -> {
            if (index == components.size()) { open(a, Settings.ACTION_DREAM_SETTINGS); return; }
            try {
                if (!Settings.Secure.putString(a.getContentResolver(), "screensaver_components", components.get(index))
                        || !Settings.Secure.putInt(a.getContentResolver(), "screensaver_enabled", 1)) throw new SecurityException();
                Toast.makeText(a, t.saved(), Toast.LENGTH_SHORT).show();
            } catch (SecurityException e) { Log.w("MiqatSystem", "Screensaver could not be set", e); open(a, Settings.ACTION_DREAM_SETTINGS); }
        }).setNegativeButton(t.back(), null).show();
    }
}
