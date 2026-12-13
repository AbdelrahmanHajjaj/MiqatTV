package tv.miqat.home;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;

public final class UpdateVisitCoverActivity extends Activity {
    static final String MARKER = "Update visit cover";

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        View marker = new View(this);
        marker.setContentDescription(MARKER);
        marker.setFocusable(true);
        setContentView(marker);
        marker.requestFocus();
    }
}
