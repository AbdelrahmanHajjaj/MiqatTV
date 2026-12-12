package tv.miqat.installer;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;

final class ManualUpdateExport {
    static final int REQUEST = 82;

    private ManualUpdateExport() {}

    static void choose(Activity activity, PairedAndroidUpdate.Version version) {
        Intent create = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/vnd.android.package-archive")
                .putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                .putExtra(Intent.EXTRA_TITLE, "Miqat-Android-TV-" + version.code() + ".apk");
        activity.startActivityForResult(create, REQUEST);
    }

    static void write(Context context, Uri destination, File apk) throws IOException {
        if (destination == null || !ContentResolver.SCHEME_CONTENT.equals(destination.getScheme()))
            throw new IOException("Choose a document for the TV update");
        try (OutputStream output = context.getContentResolver().openOutputStream(destination, "wt")) {
            if (output == null) throw new IOException("Cannot open the selected update destination");
            Files.copy(apk.toPath(), output);
        }
    }
}
