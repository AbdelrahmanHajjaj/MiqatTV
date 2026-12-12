package tv.miqat.companion;

import android.content.res.ColorStateList;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.*;
import android.widget.*;
import java.io.IOException;
import java.net.URISyntaxException;
import java.security.GeneralSecurityException;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONException;

/** Foreground approval journey and polling; transport/credential storage remain separate. */
final class PairingUi {
    private static final String TAG = "MiqatPairingUi";
    private final MainActivity a;
    private Session session;
    String pairState = "", pairCode = "";
    private final Handler polling = new Handler(Looper.getMainLooper());
    private boolean offerSync;
    String repairPin;

    PairingUi(MainActivity activity) {
        a = activity;
    }

    private record Retained(Session session, String state, boolean offerSync) {}
    private record Result(Phones.Phone phone, Exception failure) {}

    private static final class Session {
        final PairRequest request;
        final String previousPin;
        private final Handler replies = new Handler(Looper.getMainLooper());
        private final ExecutorService io = Executors.newSingleThreadExecutor();
        PairingUi attached;
        private Result ready;
        private boolean closed, running;

        Session(PairRequest request, PairingUi attached) {
            this.request = request;
            this.attached = attached;
            this.previousPin = attached.repairPin;
        }

        void submit(Callable<Phones.Phone> exchange) {
            if (closed || running) return;
            running = true;
            io.execute(() -> {
                Result result;
                try {
                    result = new Result(exchange.call(), null);
                } catch (Exception failure) {
                    if (LanTv.isProtocolMismatch(failure))
                        Log.i(TAG, "TV companion protocol differs during pairing", failure);
                    else Log.w(TAG, "Pairing exchange failed", PhoneFailure.redact(failure));
                    result = new Result(null, failure);
                }
                Result reply = result;
                replies.post(() -> {
                    running = false;
                    if (closed) return;
                    ready = reply;
                    deliver();
                });
            });
        }

        void deliver() {
            if (attached == null || ready == null) return;
            Result reply = ready;
            ready = null;
            attached.completed(this, reply);
        }

        void close() {
            closed = true;
            attached = null;
            ready = null;
            io.shutdownNow();
        }
    }

    Object retain() {
        if (session == null && !offerSync) return null;
        Retained retained = new Retained(session, pairState, offerSync);
        if (session != null) {
            pause();
            session.attached = null;
            session = null;
        }
        return retained;
    }

    void resume(Object retained) {
        if (!(retained instanceof Retained saved)) return;
        if (!a.page.equals("pair")) {
            if (saved.session() != null) saved.session().close();
            return;
        }
        offerSync = saved.offerSync();
        session = saved.session();
        if (session == null) return;
        pairState = saved.state();
        pairCode = session.request.code;
        if (pairState.equals("requesting")) requestBusy(true);
        a.render();
        session.attached = this;
        session.deliver();
    }

    void pause() {
        polling.removeCallbacksAndMessages(null);
    }

    void openAfterSetup() {
        a.navigate("pair");
        offerSync = true;
    }

    void openRepair(String pin) {
        a.navigate("pair");
        LanTv selected = a.real();
        repairPin = selected != null && "android".equals(selected.phone.profile) && selected.phone.pin.equals(pin) ? pin : null;
    }

    void render() {
        if (pairState.equals("requesting") || pairState.equals("waiting")) {
            boolean waiting = pairState.equals("waiting");
            LinearLayout progress = a.views.card(a.body);
            progress.setTag("pair.progress");
            pairStep(progress, a.t("pair_found"), true, false);
            pairStep(progress, a.t("pair_verify"), waiting, !waiting);
            pairStep(progress, a.t("pair_approve"), false, waiting);
            if (waiting) {
                a.body.addView(a.views.text(a.t("pair_match"), 16, a.ink));
                TextView code = a.views.text(pairCode, 44, a.accent);
                code.setTag("pair.code");
                code.setLetterSpacing(.16f);
                code.setTextDirection(View.TEXT_DIRECTION_LTR);
                code.setGravity(Gravity.CENTER);
                code.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
                a.body.addView(code);
            }
            TextView status =
                    a.views.text(a.t(waiting ? "pair_waiting" : "pair_connecting"), 15, a.muted);
            status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            a.body.addView(status);
            Button cancel =
                    a.views.secondaryAction(
                            a.views.secondaryActions(a.views.actionBar(a.actionHost)),
                            a.t("cancel"),
                            () -> {
                                cancelPairing();
                                a.render();
                            });
            a.views.leadingIcon(cancel, "close");
            cancel.setTag("pair.cancel");
            return;
        }
        a.views.numberedSteps(a.body, a.t("tv_pair_steps"), "pair.instruction");
        a.body.addView(a.views.text(a.t("phone_name"), 13, a.muted));
        EditText name = new EditText(a);
        name.setImeOptions(
                name.getImeOptions() | android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN);

        name.setSingleLine(true);
        name.setText(a.prefs().getString("phone-name", android.os.Build.MODEL));
        name.setHint(a.t("phone_name"));
        name.setTextColor(a.ink);
        name.setHintTextColor(a.muted);
        name.setPadding(a.views.dp(16), a.views.dp(12), a.views.dp(16), a.views.dp(12));
        name.setBackground(a.views.background(a.surface, 14));
        a.body.addView(name);
        Button scan =
                a.views.bindAction(
                        a.views.primaryAction(
                                a.views.actionBar(a.actionHost),
                                a.t("scan_qr"),
                                () -> {
                                    String value = name.getText().toString().trim();
                                    if (value.isEmpty() || value.length() > 64) {
                                        name.setError(a.t("invalid"));
                                        return;
                                    }
                                    a.prefs().edit().putString("phone-name", value).apply();
                                    cancelPairing();
                                    a.startActivityForResult(
                                            new android.content.Intent(a, ScanActivity.class), 71);
                                }),
                        "scan-pairing-code");
        scan.setEnabled(!a.vaultFailed);
        scan.setTag("pair.scan");
        a.views.leadingIcon(scan, "scan");
        if (a.showDemoTvs())
            a.views.bindAction(
                    a.views.button(
                            a.body,
                            a.t("simulate_pair"),
                            () -> a.info(a.t("pair"), a.t("pair_done"))),
                    "simulate-pairing");
    }

    void pairStep(LinearLayout parent, String label, boolean complete, boolean active) {
        LinearLayout row = a.views.horizontal(parent);
        row.setMinimumHeight(a.views.dp(56));
        if (active && a.views.motionEnabled()) {
            ProgressBar spinner = new ProgressBar(a);
            spinner.setIndeterminateTintList(ColorStateList.valueOf(a.accent));
            spinner.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            row.addView(spinner, new LinearLayout.LayoutParams(a.views.dp(24), a.views.dp(24)));
        } else {
            ImageView glyph = new ImageView(a);
            glyph.setImageDrawable(
                    Icons.get(a, complete ? "check" : "tv", complete ? a.accent : a.muted));
            glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            row.addView(glyph, new LinearLayout.LayoutParams(a.views.dp(24), a.views.dp(24)));
        }
        TextView title = a.views.text(label, 15, complete || active ? a.ink : a.muted);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.setMarginStart(a.views.dp(16));
        row.addView(title, lp);
    }

    void beginPairing(String qr) {
        cancelPairing();
        if (a.networkBusy) return;
        a.page = "pair";
        try {
            requestPairing(new PairRequest(qr, a, a.phones));
        } catch (IOException | JSONException | URISyntaxException | GeneralSecurityException
                | IllegalArgumentException | IllegalStateException invalid) {
            Log.w(TAG, "Pairing code invalid", PhoneFailure.redact(invalid));
            a.render();
            a.notice("invalid_qr");
        }
    }

    private void requestPairing(PairRequest request) {
        Session requesting = new Session(request, this);
        session = requesting;
        pairState = "requesting";
        requestBusy(true);
        a.render();
        String name = a.prefs().getString("phone-name", android.os.Build.MODEL);
        String phoneName = name.substring(0, Math.min(64, name.length()));
        requesting.submit(() -> {
            Phones.Phone known = request.reconnect();
            if (known == null) request.request(phoneName);
            return confirmedForRepair(known, requesting.previousPin);
        });
    }

    private Phones.Phone confirmedForRepair(Phones.Phone confirmed, String previousPin) {
        if (confirmed != null && previousPin != null && "android".equals(confirmed.profile)) {
            try {
                tv.miqat.installer.PairedAndroidUpdate.afterPairing(a, previousPin, confirmed.pin);
            } catch (IOException storageFailure) {
                Log.w(TAG, "Could not record the TV selected for installation repair", storageFailure);
            }
        }
        return confirmed;
    }

    private void requestBusy(boolean busy) {
        a.networkBusy = busy;
        a.networkMessage = busy ? "pair_connecting" : "working";
    }

    private void completed(Session finished, Result result) {
        if (session != finished || a.isDestroyed()) return;
        if (!a.page.equals("pair")) {
            cancelPairing();
            return;
        }
        boolean initial = pairState.equals("requesting");
        if (initial) requestBusy(false);
        if (result.failure() != null) {
            cancelPairing();
            a.render();
            a.notice(LanTv.protocolUpdateMessage(result.failure(), "pair_failed"));
            return;
        }
        if (result.phone() != null) {
            paired(result.phone());
            return;
        }
        if (initial) {
            pairState = "waiting";
            pairCode = finished.request.code;
            a.render();
        }
        schedulePoll();
    }

    void schedulePoll() {
        Session waiting = session;
        if (!a.phoneForeground || !a.page.equals("pair") || !pairState.equals("waiting")
                || waiting == null || waiting.running) return;
        polling.removeCallbacksAndMessages(null);
        polling.postDelayed(() -> {
            if (session == waiting && a.phoneForeground && a.page.equals("pair"))
                waiting.submit(() -> confirmedForRepair(waiting.request.poll(), waiting.previousPin));
        }, 1500);
    }

    void paired(Phones.Phone phone) {
        try {
            a.addPhone(phone);
            a.selected = 2;
            for (int i = 0; i < a.lanTvs.size(); i++)
                if (a.lanTvs.get(i).phone.pin.equals(phone.pin)) a.selected = i + 2;
            a.real().online = true;
            a.settingsUi.snapshot = null;
            a.settingsUi.clearPending();
            boolean sync = offerSync;
            cancelPairing();
            repairPin = null;
            a.page = sync ? "settings" : "overview";
            a.section = sync ? "sync" : "";
            if (sync) a.render();
            else a.remoteUi.readRemote();
            a.notice("paired");
        } catch (Exception failed) {
            Log.e(TAG, "Pairing vault failed", failed);
            cancelPairing();
            a.render();
            a.notice("vault_failed");
        }
    }

    void cancelPairing() {
        offerSync = false;
        if (session != null) {
            if (pairState.equals("requesting")) requestBusy(false);
            session.close();
            session = null;
        }
        pause();
        pairState = "";
        pairCode = "";
    }
}
