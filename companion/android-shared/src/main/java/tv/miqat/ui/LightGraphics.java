package tv.miqat.ui;

import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Bitmap;

/** Reads this device's memory once and applies the shared rule for lighter graphics. */
public final class LightGraphics {
    private static Boolean light;

    private LightGraphics() {}

    public static boolean on(Context context) {
        if (light == null) {
            ActivityManager manager = context.getSystemService(ActivityManager.class);
            ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
            manager.getMemoryInfo(memory);
            light = tv.miqat.core.DeviceGraphics.INSTANCE.light(memory.totalMem, manager.isLowRamDevice());
        }
        return light;
    }

    /** Sixteen-bit colour halves a full-screen image. Full colour until the device has been read. */
    public static Bitmap.Config format() {
        return Boolean.TRUE.equals(light) ? Bitmap.Config.RGB_565 : Bitmap.Config.ARGB_8888;
    }
}
