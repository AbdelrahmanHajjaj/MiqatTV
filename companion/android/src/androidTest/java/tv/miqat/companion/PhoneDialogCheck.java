package tv.miqat.companion;

import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.res.TypedArray;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.Animation;
import android.view.animation.AnimationUtils;
import android.view.animation.Transformation;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Checks real sheet layout and its configured entrance transform. */
final class PhoneDialogCheck {
    static void aboutPages(Instrumentation test, MainActivity a, boolean capture) throws Exception {
        Field active = PhoneUi.class.getDeclaredField("updateDialog");
        active.setAccessible(true);
        for (String page : new String[] {"changelog", "credits"}) {
            LiveUiCheck.click(test, a, "phone.about." + page);
            AlertDialog dialog = (AlertDialog) active.get(a.phoneUi);
            LiveUiCheck.untilUi(test, () -> dialog != null && dialog.getWindow().getDecorView().hasWindowFocus());
            try {
                PhoneUiCheck.on(test, () -> {
                    PhoneUiCheck.check(dialog != null && dialog.isShowing(), "About must open " + page);
                    TextView message = dialog.findViewById(android.R.id.message);
                    int direction = a.ar ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR;
                    PhoneUiCheck.check(message.getTextDirection() == direction, "About text follows the selected language");
                    Spanned text = (Spanned) message.getText();
                    String contents = text.toString();
                    boolean credits = page.equals("credits");
                    if (!credits) PhoneUiCheck.check(!contents.contains("\n\n"),
                            "The changelog must contain a single release");
                    String heading = credits ? a.ar ? "الخطوط" : "Fonts" : contents.split("\n", 2)[0];
                    String firstItem = credits ? a.ar ? "Amiri من خالد حسني" : "Amiri by Khaled Hosny" : "";
                    int start = contents.indexOf(heading + "\n• " + firstItem);
                    PhoneUiCheck.check(start >= 0 && (credits || heading.startsWith(a.ar ? "ميقات " : "Miqat ")),
                            "About must show the localized " + page + " heading followed by its items");
                    int end = start + heading.length();
                    PhoneUiCheck.check(java.util.Arrays.stream(text.getSpans(start, end, StyleSpan.class))
                            .anyMatch(span -> span.getStyle() == Typeface.BOLD && text.getSpanStart(span) == start
                                    && text.getSpanEnd(span) == end), "About must show a bold " + page + " heading");
                });
                PhoneUiCheck.capture(test, a, (a.ar ? "ar" : "en") + "-phone-" + page, capture);
            } finally {
                LiveUiCheck.key(test, KeyEvent.KEYCODE_BACK);
                LiveUiCheck.untilUi(test, a::hasWindowFocus);
            }
        }
    }

    static void updatePopup(Instrumentation test, MainActivity a, boolean capture) throws Exception {
        LiveUiCheck.click(test, a, "phone.about.check-updates");
        try {
            LiveUiCheck.until(() -> {
                AccessibilityNodeInfo root = test.getUiAutomation().getRootInActiveWindow();
                if (root == null) return false;
                var messages = root.findAccessibilityNodeInfosByViewId("android:id/message");
                if (messages.isEmpty()) return false;
                String message = String.valueOf(messages.get(0).getText());
                return message.equals(a.t("aboutNoUpdate")) || message.startsWith(a.t("aboutNewUpdate"))
                        || message.equals(a.t("aboutUpdateFailed"));
            });
            AccessibilityNodeInfo root = test.getUiAutomation().getRootInActiveWindow();
            var titles = root.findAccessibilityNodeInfosByViewId("android:id/alertTitle");
            PhoneUiCheck.check(!titles.isEmpty() && a.t("aboutCheckUpdates").contentEquals(titles.get(0).getText()),
                    "The update sheet title was missing");
            Rect title = new Rect();
            titles.get(0).getBoundsInScreen(title);
            PhoneUiCheck.check(title.top > a.getResources().getDisplayMetrics().heightPixels * .65f,
                    "Update sheet still opens as a centered Android dialog");
            PhoneUiCheck.capture(test, a, (a.ar ? "ar" : "en") + "-phone-update", capture);
        } finally {
            LiveUiCheck.key(test, KeyEvent.KEYCODE_BACK);
            LiveUiCheck.untilUi(test, a::hasWindowFocus);
        }
    }

    static void run(Instrumentation test) throws Exception {
        MainActivity a = LiveUiCheck.launch(test);
        try { check(test, a); }
        finally { PhoneUiCheck.on(test, a::finish); }
    }

    static void check(Instrumentation test, MainActivity a) throws Exception {
        AlertDialog[] active = {null};
        int[][] frames = new int[16][3];
        CountDownLatch drawn = new CountDownLatch(1);
        try {
            PhoneUiCheck.on(test, () -> {
                AlertDialog dialog = a.views.dialog().setTitle(a.t("coming_soon"))
                        .setMessage(a.t("phone_quran")).setPositiveButton(a.t("done"), null).create();
                active[0] = dialog;
                View decor = dialog.getWindow().getDecorView();
                decor.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                    int count;
                    public boolean onPreDraw() {
                        int[] location = new int[2];
                        decor.getLocationOnScreen(location);
                        frames[count][0] = location[0];
                        frames[count][1] = location[1];
                        frames[count][2] = decor.getWidth();
                        if (++count == frames.length) {
                            decor.getViewTreeObserver().removeOnPreDrawListener(this);
                            drawn.countDown();
                        } else decor.postInvalidateOnAnimation();
                        return true;
                    }
                });
                dialog.show();
            });
            PhoneUiCheck.check(drawn.await(4, TimeUnit.SECONDS), "Sheet did not draw its entrance frames");
            PhoneUiCheck.on(test, () -> {
                for (int[] frame : frames)
                    PhoneUiCheck.check(java.util.Arrays.equals(frame, frames[0]),
                            "Sheet shifted during entrance: " + java.util.Arrays.deepToString(frames));
                int style = active[0].getWindow().getAttributes().windowAnimations;
                if (style == 0) return;
                TypedArray attributes = active[0].getContext().obtainStyledAttributes(style,
                        new int[]{android.R.attr.windowEnterAnimation});
                int resource = attributes.getResourceId(0, 0);
                attributes.recycle();
                if (resource == 0) return;
                Animation animation = AnimationUtils.loadAnimation(active[0].getContext(), resource);
                animation.initialize(frames[0][2], active[0].getWindow().getDecorView().getHeight(),
                        frames[0][2], a.getResources().getDisplayMetrics().heightPixels);
                animation.setStartTime(0);
                for (long time : new long[]{0, 16, 64, 128}) {
                    Transformation transformation = new Transformation();
                    animation.getTransformation(time, transformation);
                    float[] matrix = new float[9];
                    transformation.getMatrix().getValues(matrix);
                    PhoneUiCheck.check(Math.abs(matrix[Matrix.MSCALE_X] - 1) < .0001f
                                    && Math.abs(matrix[Matrix.MTRANS_X]) < .0001f,
                            "Sheet entrance moves horizontally: " + java.util.Arrays.toString(matrix));
                }
            });
        } finally {
            if (active[0] != null) PhoneUiCheck.on(test, active[0]::dismiss);
        }
    }
}
