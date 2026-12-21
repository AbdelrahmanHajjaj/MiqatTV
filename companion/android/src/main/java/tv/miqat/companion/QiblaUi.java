package tv.miqat.companion;

import android.Manifest;
import android.content.Intent;
import android.graphics.*;
import android.location.Location;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.Settings;
import android.hardware.*;
import android.util.Log;
import android.view.*;
import android.webkit.*;
import android.widget.*;

import tv.miqat.core.QiblaRules;

/** Foreground compass. No location tracking or sensor service survives the screen. */
final class QiblaUi implements SensorEventListener {
    private static final String TAG = "MiqatQiblaUi";
    static final int LOCATION_PERMISSION = 82;

    private final MainActivity a;
    private final PhoneLocation locator;
    private Location fix;
    private String locationError = "";
    private boolean permissionAsked;
    private final SensorManager sensors;
    private final float[] rotation = new float[9], screen = new float[9], angles = new float[3];
    private Compass compass;
    private TextView status;
    private double bearing;
    private float declination;
    private boolean registered;
    private boolean mapMode;
    private WebView map;

    QiblaUi(MainActivity activity) {
        a = activity;
        locator = new PhoneLocation(a);
        sensors = a.getSystemService(SensorManager.class);
    }

    void render() {
        clear();
        a.views.segmentedChoices(
                a.body,
                "qibla.mode",
                java.util.Arrays.asList(
                        new Choices.Option("compass", a.t("phone_compass")),
                        new Choices.Option("map", a.t("phone_map"))),
                mapMode ? "map" : "compass",
                selected -> {
                    mapMode = selected.equals("map");
                    a.render();
                });
        if (mapMode) a.body.addView(a.views.text(a.t("phone_map_privacy"), 13, a.muted));
        if (!PhoneLocation.preciseAllowed(a)) {
            fix = null;
            a.body.addView(a.views.text(a.t("qibla_location_required"), 16, a.ink));
            boolean settings = permissionAsked && !a.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION);
            a.views.button(a.body, a.t(settings ? "phone_location_settings" : "qibla_allow_location"),
                    () -> {
                        if (settings) {
                            a.phoneUi.system(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", a.getPackageName(), null)));
                        } else {
                            permissionAsked = true;
                            a.requestPermissions(new String[] {Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION}, LOCATION_PERMISSION);
                        }
                    }).setTag("qibla.location.permission");
            return;
        }
        if (!PhoneLocation.usablePrecise(fix, SystemClock.elapsedRealtimeNanos())) {
            fix = null;
            if (!locationError.isEmpty()) {
                a.body.addView(a.views.text(a.t(locationError), 16, a.ink));
                a.views.button(a.body, a.t("qibla_retry_location"), () -> {
                    locationError = "";
                    a.render();
                }).setTag("qibla.location.retry");
            } else {
                a.body.addView(a.views.text(a.t("phone_location_working"), 16, a.muted));
                if (!locator.running) a.body.post(this::findLocation);
            }
            return;
        }
        Double target = QiblaRules.INSTANCE.bearing(fix.getLatitude(), fix.getLongitude());
        if (target == null) {
            a.body.addView(a.views.text(a.t("qibla_at_kaaba"), 16, a.ink));
            return;
        }
        bearing = target;
        TextView direction = a.views.text(a.t("qibla_bearing") + " · "
                + a.phoneUi.digits(String.format(java.util.Locale.US, "%.1f°", bearing)), 20, a.accent);
        direction.setTag("qibla.bearing");
        a.body.addView(direction);
        if (mapMode) {
            renderMap(fix);
            return;
        }
        compass = new Compass();
        compass.setVisibility(View.GONE);
        a.body.addView(compass);
        status = a.views.text(a.t("qibla_wait"), 15, a.ink);
        status.setTag("qibla.status");
        a.body.addView(status);
        declination =
                new GeomagneticField(
                                (float) fix.getLatitude(),
                                (float) fix.getLongitude(),
                                0,
                                System.currentTimeMillis())
                        .getDeclination();
        Sensor sensor =
                sensors == null ? null : sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        if (sensor == null && sensors != null)
            sensor = sensors.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR);
        registered =
                sensor != null
                        && sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI);
        if (!registered) status.setText(a.t("qibla_no_sensor"));
    }

    void locationPermissionResult() {
        if (a.page.equals("qibla")) a.render();
    }

    private void findLocation() {
        if (!a.phoneForeground || !a.page.equals("qibla") || fix != null || locator.running
                || !locationError.isEmpty() || !PhoneLocation.preciseAllowed(a)) return;
        locator.requestPrecise(value -> {
            fix = value;
            a.render();
        }, failure -> {
            locationError = failure.equals("phone_location_disabled")
                    ? "qibla_location_disabled" : "qibla_location_unavailable";
            a.render();
        });
    }

    private void renderMap(Location origin) {
        FrameLayout frame =
                new FrameLayout(a) {
                    @Override
                    protected void onMeasure(int width, int height) {
                        super.onMeasure(
                                width,
                                MeasureSpec.makeMeasureSpec(
                                        MeasureSpec.getSize(width), MeasureSpec.EXACTLY));
                    }
                };
        frame.setTag("qibla.map.frame");
        a.body.addView(frame, new LinearLayout.LayoutParams(-1, -2));
        status = a.views.text("", 13, a.accent);
        status.setTag("qibla.map.status");
        a.body.addView(status);
        Button retry = a.views.button(a.body, a.t("phone_retry_map"), a::render);
        retry.setTag("qibla.map.retry");
        loadMap(origin, frame, retry);
    }

    @android.annotation.SuppressLint("SetJavaScriptEnabled") // Only the bundled CSP-limited map runs scripts.
    private void loadMap(Location origin, FrameLayout frame, Button retry) {
        retry.setVisibility(View.GONE);
        try {
            String html =
                    QiblaMap.html(
                            a,
                            origin.getLatitude(),
                            origin.getLongitude(),
                            a.t("phone_kaaba"),
                            a.t("phone_map_zoom_in"),
                            a.t("phone_map_zoom_out"),
                            a.t("phone_current_location"));
            map = new WebView(a) {
                @Override
                public boolean dispatchTouchEvent(MotionEvent event) {
                    if (event.getActionMasked() == MotionEvent.ACTION_DOWN)
                        getParent().requestDisallowInterceptTouchEvent(true);
                    return super.dispatchTouchEvent(event);
                }
            };
            map.setTag("qibla.map");
            map.setContentDescription(
                    a.t("phone_qibla") + " · " + a.t("phone_map"));
            WebSettings web = map.getSettings();
            web.setJavaScriptEnabled(true);
            web.setAllowFileAccess(false);
            web.setAllowContentAccess(false);
            web.setGeolocationEnabled(false);
            CookieManager.getInstance().setAcceptThirdPartyCookies(map, false);
            web.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
            web.setUseWideViewPort(true);
            web.setLoadWithOverviewMode(true);
            web.setTextZoom(100);
            web.setUserAgentString(
                    web.getUserAgentString()
                            + " Miqat/Android"
                            + " (+https://github.com/AbdelrahmanHajjaj/MiqatTV)");
            map.setBackgroundColor(a.ground);
            map.setWebViewClient(
                    new WebViewClient() {
                        @Override
                        public boolean shouldOverrideUrlLoading(
                                WebView view, WebResourceRequest request) {
                            if (request.isForMainFrame()
                                    && request.hasGesture()
                                    && request.getUrl()
                                            .toString()
                                            .equals(
                                                    "https://www.openstreetmap.org/copyright"))
                                try {
                                    a.startActivity(
                                            new android.content.Intent(
                                                    android.content.Intent
                                                            .ACTION_VIEW,
                                                    request.getUrl()));
                                } catch (
                                        android.content
                                                        .ActivityNotFoundException
                                                unavailable) {
                                    Log.w(TAG, "Maps app unavailable", unavailable);
                                    status.setText(
                                            a.t("phone_map_unavailable"));
                                }
                            return true;
                        }

                        @Override
                        public WebResourceResponse shouldInterceptRequest(
                                WebView view, WebResourceRequest request) {
                            android.net.Uri uri = request.getUrl();
                            if ("https".equals(uri.getScheme())
                                    && "tile.openstreetmap.org"
                                            .equals(uri.getHost())
                                    && uri.getPath() != null
                                    && uri.getPath()
                                            .matches(
                                                    "/(?:[0-9]|1[0-8])/[0-9]+/[0-9]+\\.png"))
                                return null;
                            return new WebResourceResponse(
                                    "text/plain",
                                    "utf-8",
                                    new java.io.ByteArrayInputStream(
                                            new byte[0]));
                        }

                        @Override
                        public void onReceivedError(
                                WebView view,
                                WebResourceRequest request,
                                WebResourceError error) {
                            if (view == map) mapFailed(retry);
                        }

                        @Override
                        public void onReceivedHttpError(
                                WebView view,
                                WebResourceRequest request,
                                WebResourceResponse response) {
                            if (view == map) mapFailed(retry);
                        }
                    });
            frame.addView(map, new FrameLayout.LayoutParams(-1, -1));
            String page = "https://abdelrahmanhajjaj.github.io/MiqatTV/qibla/";
            map.loadDataWithBaseURL(page, html, "text/html", null, page);
        } catch (RuntimeException unavailable) {
            Log.w(TAG, "Qibla map unavailable", unavailable);
            mapFailed(retry);
        }
    }

    private void mapFailed(Button retry) {
        status.setText(a.t("phone_map_unavailable"));
        retry.setVisibility(View.VISIBLE);
    }

    void stop() {
        mapMode = false;
        locator.close();
        fix = null;
        locationError = "";
        clear();
    }

    private void clear() {
        if (registered && sensors != null) sensors.unregisterListener(this);
        registered = false;
        destroyMap();
    }

    private void destroyMap() {
        if (map == null) return;
        WebView previous = map;
        map = null;
        previous.stopLoading();
        if (previous.getParent() instanceof ViewGroup)
            ((ViewGroup) previous.getParent()).removeView(previous);
        previous.destroy();
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
        if (!registered) return;
        if (status != null) {
            status.setText(
                    accuracy < SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM
                            ? a.t("qibla_accuracy")
                            : a.t("qibla_ready"));
            if (compass != null)
                compass.setAlpha(
                        accuracy < SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM ? .35f : 1f);
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onSensorChanged(SensorEvent event) {
        if (!registered || !a.phoneForeground || !a.page.equals("qibla")) return;
        SensorManager.getRotationMatrixFromVector(rotation, event.values);
        int display = a.getWindowManager().getDefaultDisplay().getRotation();
        int x =
                display == Surface.ROTATION_90
                        ? SensorManager.AXIS_Y
                        : display == Surface.ROTATION_180
                                ? SensorManager.AXIS_MINUS_X
                                : display == Surface.ROTATION_270
                                        ? SensorManager.AXIS_MINUS_Y
                                        : SensorManager.AXIS_X;
        int y =
                display == Surface.ROTATION_90
                        ? SensorManager.AXIS_MINUS_X
                        : display == Surface.ROTATION_180
                                ? SensorManager.AXIS_MINUS_Y
                                : display == Surface.ROTATION_270
                                        ? SensorManager.AXIS_X
                                        : SensorManager.AXIS_Y;
        if (!SensorManager.remapCoordinateSystem(rotation, x, y, screen)) return;
        SensorManager.getOrientation(screen, angles);
        double north = Math.toDegrees(angles[0]) + declination;
        compass.direction = (float) ((bearing - north + 720) % 360);
        compass.setVisibility(View.VISIBLE);
        compass.invalidate();
        onAccuracyChanged(event.sensor, event.accuracy);
        compass.setContentDescription(
                String.format(
                        a.phoneUi.locale(),
                        a.t("qibla_direction"),
                        a.phoneUi.digits(
                                String.format(java.util.Locale.US, "%.0f", compass.direction))));
    }

    private final class Compass extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path arrow = new Path();
        private Shader gradient;
        float direction;

        Compass() {
            super(a);
            setTag("qibla.compass");
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        }

        @Override
        protected void onMeasure(int width, int height) {
            int size = Math.min(MeasureSpec.getSize(width), a.views.dp(280));
            setMeasuredDimension(resolveSize(size, width), resolveSize(size, height));
        }

        @Override
        protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            super.onSizeChanged(width, height, oldWidth, oldHeight);
            float radius = Math.max(1, Math.min(width, height) / 2f - a.views.dp(18));
            gradient =
                    new RadialGradient(
                            width / 2f,
                            height / 2f,
                            radius,
                            new int[] {a.surface, a.ground},
                            null,
                            Shader.TileMode.CLAMP);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float cx = getWidth() / 2f,
                    cy = getHeight() / 2f,
                    r = Math.max(1, Math.min(cx, cy) - a.views.dp(18));
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(gradient);
            canvas.drawCircle(cx, cy, r, paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(a.views.dp(1));
            paint.setColor((a.accent & 0xffffff) | 0x55000000);
            canvas.drawCircle(cx, cy, r * .98f, paint);
            paint.setColor((a.muted & 0xffffff) | 0x44000000);
            canvas.drawCircle(cx, cy, r * .76f, paint);
            paint.setColor((a.accent & 0xffffff) | 0x77000000);
            canvas.drawCircle(cx, cy, r * .39f, paint);
            for (int angle = 0; angle < 360; angle += 5) {
                int tick = canvas.save();
                canvas.rotate(angle, cx, cy);
                paint.setColor(angle % 30 == 0 ? a.accent : (a.muted & 0xffffff) | 0x77000000);
                canvas.drawLine(
                        cx, cy - r * .89f, cx, cy - r * (angle % 30 == 0 ? .8f : .85f), paint);
                canvas.restoreToCount(tick);
            }
            int save = canvas.save();
            canvas.rotate(direction, cx, cy);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor((a.accent & 0xffffff) | 0x18000000);
            arrow.reset();
            arrow.moveTo(cx, cy - r * .65f);
            arrow.lineTo(cx + r * .23f, cy + r * .25f);
            arrow.lineTo(cx - r * .23f, cy + r * .25f);
            arrow.close();
            canvas.drawPath(arrow, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(a.views.dp(2));
            paint.setColor(a.accent);
            canvas.drawLine(cx, cy + r * .22f, cx, cy - r * .4f, paint);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(cx, cy, a.views.dp(5), paint);
            float k = r * .14f, top = cy - r * .68f;
            // Rotate the bearing, keeping the Kaaba upright at the tip.
            canvas.rotate(-direction, cx, top);
            paint.setColor(a.accent);
            canvas.drawRoundRect(
                    cx - k - 3, top - k - 3, cx + k + 3, top + k + 3, k * .18f, k * .18f, paint);
            paint.setColor(0xff171b1c);
            canvas.drawRoundRect(cx - k, top - k, cx + k, top + k, k * .12f, k * .12f, paint);
            paint.setColor(a.accent);
            canvas.drawRect(cx - k, top - k * .5f, cx + k, top - k * .2f, paint);
            canvas.drawRect(cx + k * .35f, top + k * .2f, cx + k * .65f, top + k, paint);
            canvas.restoreToCount(save);
        }
    }
}
