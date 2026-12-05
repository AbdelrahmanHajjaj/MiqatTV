package tv.miqat.home;

import android.content.Context;
import android.content.Intent;

public final class AdhanPreviewActivity extends NowActivity {
    static Intent intent(Context context, int prayer, boolean full) {
        return new Intent(context, AdhanPreviewActivity.class).putExtra("prayer", prayer).putExtra("full", full);
    }
}
