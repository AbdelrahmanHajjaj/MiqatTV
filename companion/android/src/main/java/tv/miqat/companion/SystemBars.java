package tv.miqat.companion;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import tv.miqat.core.LightPalette;

/** Colours the system bars. From Android 15 pages draw behind them, so the page is inset and paints the strips around it. */
final class SystemBars {
    private SystemBars() {}

    // One call covers every supported Android version.
    @SuppressWarnings("deprecation")
    static void paint(Window window, int status, int navigation) {
        View decor = window.getDecorView();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            View content = window.findViewById(android.R.id.content);
            if (content.getBackground() instanceof Strips) ((Strips) content.getBackground()).colors(status, navigation);
            else inset(content, new Strips(status, navigation));
            window.setNavigationBarContrastEnforced(false);
            icons(decor, status, ((Strips) content.getBackground()).behindNavigation());
        } else {
            window.setStatusBarColor(status);
            window.setNavigationBarColor(navigation);
            int flags = decor.getSystemUiVisibility()
                    & ~(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
            if (LightPalette.INSTANCE.isLight(status)) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (LightPalette.INSTANCE.isLight(navigation)) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            decor.setSystemUiVisibility(flags);
        }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    private static void icons(View decor, int status, int navigation) {
        WindowInsetsController bars = decor.getWindowInsetsController();
        if (bars == null) return;
        int light = (LightPalette.INSTANCE.isLight(status) ? WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS : 0)
                | (LightPalette.INSTANCE.isLight(navigation) ? WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS : 0);
        bars.setSystemBarsAppearance(light, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    private static void inset(View content, Strips strips) {
        content.setBackground(strips);
        content.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets edge = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()
                    | WindowInsets.Type.ime());
            view.setPadding(edge.left, edge.top, edge.right, edge.bottom);
            strips.edges(edge.left, edge.top, edge.right, edge.bottom,
                    insets.getInsets(WindowInsets.Type.navigationBars()).bottom == 0);
            icons(view.getRootView(), strips.status, strips.behindNavigation());
            return WindowInsets.CONSUMED;
        });
        content.requestApplyInsets();
    }

    private static final class Strips extends Drawable {
        private final Paint paint = new Paint();
        private int status, navigation;
        private final Rect edge = new Rect();
        private boolean sideNavigation;

        Strips(int status, int navigation) {
            this.status = status;
            this.navigation = navigation;
        }

        void colors(int newStatus, int newNavigation) {
            status = newStatus;
            navigation = newNavigation;
            invalidateSelf();
        }

        void edges(int left, int top, int right, int bottom, boolean navigationAtSide) {
            edge.set(left, top, right, bottom);
            sideNavigation = navigationAtSide;
            invalidateSelf();
        }

        int behindNavigation() { return sideNavigation ? status : navigation; }

        @Override public void draw(Canvas canvas) {
            canvas.drawColor(navigation);
            paint.setColor(status);
            int width = getBounds().width(), bottom = getBounds().height() - edge.bottom;
            canvas.drawRect(0, 0, width, edge.top, paint);
            canvas.drawRect(0, 0, edge.left, bottom, paint);
            canvas.drawRect(width - edge.right, 0, width, bottom, paint);
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter filter) {}
        @SuppressWarnings("deprecation")
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }
}
