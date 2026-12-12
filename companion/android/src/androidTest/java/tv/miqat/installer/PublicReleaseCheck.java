package tv.miqat.installer;

import android.content.Context;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import org.json.*;

/** Deterministic native parser and interrupted-download checks; no network or TV. */
public final class PublicReleaseCheck {
    public static void showManualUpdate(MainActivity installer, String instruction, PairedAndroidUpdate.Version candidate,
            Runnable checkInstalled) {
        installer.showManualUpdate(instruction, () -> ManualUpdateExport.choose(installer, candidate), checkInstalled);
    }

    public static void writeManualUpdate(Context context, android.net.Uri destination, File apk) throws IOException {
        ManualUpdateExport.write(context, destination, apk);
    }

    public static void openManualExport(android.app.Instrumentation test, MainActivity installer, File fixture, String grantFingerprint) throws Exception {
        String host = installer.getIntent().getStringExtra(MainActivity.EXTRA_SETUP_HOST);
        String pin = installer.getIntent().getStringExtra(MainActivity.EXTRA_PAIRED_PIN);
        String serial = "MANUAL_EXPORT_FIXTURE";
        String oldHost = "192.0.2.34";
        android.content.SharedPreferences records = installer.getSharedPreferences("manual-export-test", Context.MODE_PRIVATE);
        check(!records.contains("serial-" + oldHost), "Manual export fixture must start empty");
        try {
            check(records.edit().putString("serial-" + oldHost, serial).commit(), "Cannot prepare manual export fixture");
            PairedAndroidUpdate.checkRepair(records, host, 5555, pin, serial, path -> null);
            throw new AssertionError("Expected an installed legacy TV without a comparison");
        } catch (PairedAndroidUpdate.MissingLegacyComparison previous) {
            PairedAndroidUpdate.Version version = PairedAndroidUpdate.archiveVersion(installer, fixture);
            rejects(() -> ManualUpdatePackage.freeze(installer, null, null, version));
            ManualUpdatePackage candidate = ManualUpdatePackage.freeze(installer, fixture, null, version);
            rejects(() -> new ManualTvUpdate(previous, grantFingerprint, version, candidate, "", 5555));
            rejects(() -> new ManualTvUpdate(previous, grantFingerprint, new PairedAndroidUpdate.Version(version.name(), version.code() + 1),
                    candidate, "", 5555));
            ManualTvUpdate selection = new ManualTvUpdate(previous, grantFingerprint, new PairedAndroidUpdate.Version("0.7.19", 1),
                    candidate, installer.manualUpdateInstruction(false, version.name()), 5555);
            test.runOnMainSync(() -> installer.showManualUpdate(selection));
        } finally {
            check(records.edit().remove("serial-" + oldHost).commit(), "Cannot clear the manual export fixture");
        }
    }

    public static void verifyPairedConnection(android.app.Instrumentation test, MainActivity installer, int port, String pin, String serial) throws Exception {
        pairedDebuggingRecords(test.getTargetContext());
        String host = installer.getIntent().getStringExtra(MainActivity.EXTRA_SETUP_HOST);
        PairedAndroidUpdate.checkRepair(PairedAndroidUpdate.settings(installer), host, port, pin, serial, comparison(pin, "true"))
                .save(pin, Set.of(pin));
        test.runOnMainSync(() -> {
            installer.finishPairedConnection(pin);
            check(installer.isFinishing(), "A paired connection must return before first-install setup");
        });
    }

    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    interface Bad {void run()throws Exception;}
    private static void rejects(Bad bad)throws Exception{try{bad.run();}catch(IOException expected){return;}throw new AssertionError("Invalid release/download accepted");}
    private static JSONObject asset(String name,String digest)throws Exception{return new JSONObject().put("name",name).put("size",2048).put("state","uploaded").put("digest",digest).put("browser_download_url","https://github.com/AbdelrahmanHajjaj/MiqatTV/releases/download/v1.0.0-staging.1/"+name);}
    private static JSONObject release(JSONArray assets)throws Exception{return new JSONObject().put("draft",false).put("prerelease",true).put("published_at","2026-11-19T10:00:00Z").put("tag_name","v1.0.0-staging.1").put("assets",assets);}
    private static void pairedDebuggingRecords(Context context) throws Exception {
        android.content.SharedPreferences records = context.getSharedPreferences("test-paired-debugging-records", 0);
        check(records.getAll().isEmpty(), "Empty test records required");
        String first = "a".repeat(64), second = "b".repeat(64), third = "c".repeat(64);
        String oldHost = "192.0.2.11", newHost = "192.0.2.12";
        try {
            records.edit().putInt("port-" + oldHost, 5000).putString("serial-" + oldHost, "FIRST_TV").apply();
            rejects(() -> PairedAndroidUpdate.confirmConnection(records, oldHost, 5000, first, "DIFFERENT_TV", comparison(first, "false")));
            PairedAndroidUpdate.confirmConnection(records, oldHost, 5000, first, "FIRST_TV", comparison(first, "true"));
            PairedAndroidUpdate.confirmConnection(records, newHost, 6000, second, "SECOND_TV", comparison(second, "true"));
            PairedAndroidUpdate.confirmConnection(records, newHost, 7000, first, "FIRST_TV", comparison(first, "true"));
            check(PairedDebuggingRecords.port(records, first, oldHost) == 0
                            && PairedDebuggingRecords.port(records, first, newHost) == 7000
                            && PairedDebuggingRecords.port(records, second, newHost) == 6000
                            && "FIRST_TV".equals(records.getString("serial-" + oldHost, null))
                            && records.getInt("port-" + oldHost, 0) == 5000,
                    "Moving a verified TV must preserve the other TV and the unbound legacy address");
            String incompleteHost = "192.0.2.15", oldOnlyHost = "192.0.2.16";
            records.edit().putString("serial-" + oldHost, "FIRST_TV").putInt("port-" + oldHost, 5000)
                    .putInt("port-" + incompleteHost, 5050)
                    .putString("serial-" + oldOnlyHost, "LEGACY_ONLY").apply();
            java.util.Map<String, ?> before = records.getAll();
            rejects(() -> PairedAndroidUpdate.confirmConnection(records, incompleteHost, 5050, third, "THIRD_TV", comparison(third, "false")));
            rejects(() -> PairedAndroidUpdate.confirmConnection(records, "192.0.2.17", 5050, third, "LEGACY_ONLY", comparison(third, "false")));
            rejects(() -> PairedAndroidUpdate.confirmConnection(records, newHost, 8000, first, "SECOND_TV", comparison(first, "true")));
            rejects(() -> PairedAndroidUpdate.confirmConnection(records, newHost, 8000, third, "THIRD_TV", comparison(third, "false")));
            rejects(() -> PairedAndroidUpdate.confirmConnection(records, "192.0.2.13", 8000, third, "FIRST_TV", comparison(third, "false")));
            rejects(() -> PairedAndroidUpdate.confirmConnection(records, oldHost, 8000, first, "", comparison(first, "false")));
            rejects(() -> PairedAndroidUpdate.confirmConnection(records, oldHost, 8000, "", "FIRST_TV", comparison("", "false")));
            check(records.getAll().equals(before), "A refused connection must retain every TV's saved identity");
            PairedAndroidUpdate.SetupQuery unexpected = path -> { throw new AssertionError("Unexpected setup query"); };
            rejects(() -> PairedAndroidUpdate.checkRepair(records, newHost, 7000, first, "FIRST_TV", comparison(first, "false")));
            PairedAndroidUpdate.checkRepair(records, newHost, 7000, first, "FIRST_TV", comparison(first, "true"))
                    .save(first, Set.of(first, second));
            check(records.getAll().equals(before), "A known endpoint still authenticates and preserves its saved binding");
            rejects(() -> PairedAndroidUpdate.checkRepair(records, oldHost, 7000, third, "UNRELATED_TV", comparison(third, "false")));
            rejects(() -> PairedAndroidUpdate.checkRepair(records, oldHost, 7000, "invalid/path", "FIRST_TV", unexpected));
            for (String answer : new String[]{null, "false", "1", "true extra"}) {
                rejects(() -> PairedAndroidUpdate.checkRepair(records, oldHost, 7000, third, "FIRST_TV", path -> {
                    check(path.equals("matches-pairing/" + third), "The setup query must check the selected pairing");
                    return answer;
                }));
            }
            PairedAndroidUpdate.MatchedInstallation match = PairedAndroidUpdate.checkRepair(
                    records, "192.0.2.24", 7000, third, "FIRST_TV", path -> "true");
            Set<String> allSaved = Set.of(first, second, third);
            rejects(() -> match.save(second, allSaved));
            rejects(() -> match.save(third, Set.of(second)));
            check(records.getAll().equals(before), "A refused repair must preserve every recorded installation");
            PairedDebuggingRecords.afterPairing(records, first, third);
            rejects(() -> PairedAndroidUpdate.checkRepair(records, newHost, 7000, third, "FIRST_TV", path -> "true")
                    .save(third, allSaved));
            PairedAndroidUpdate.checkRepair(records, oldHost, 7000, third, "FIRST_TV", path -> "true").save(third, allSaved);
            check(PairedDebuggingRecords.port(records, first, newHost) == 7000 && PairedDebuggingRecords.port(records, third, oldHost) == 7000
                            && PairedDebuggingRecords.port(records, second, newHost) == 6000
                            && "FIRST_TV".equals(records.getString("serial-" + oldHost, null))
                            && records.getInt("port-" + oldHost, 0) == 5000
                            && "LEGACY_ONLY".equals(records.getString("serial-" + oldOnlyHost, null)),
                    "A comparison for the scanned TV cannot retire a different still-paired TV with the same serial");
            String fourth = "d".repeat(64);
            PairedDebuggingRecords.remember(records, oldHost, 7000, "FIRST_TV");
            Map<String, Object> independent = new HashMap<>(records.getAll());
            PairedAndroidUpdate.MatchedInstallation forgotten = PairedAndroidUpdate.checkRepair(
                    records, "192.0.2.18", 8000, fourth, "FIRST_TV", path -> "true");
            forgotten.save(fourth, Set.of(second, fourth));
            independent.put("paired-serial-" + fourth, "FIRST_TV");
            independent.put("paired-host-" + fourth, "192.0.2.18");
            independent.put("paired-port-" + fourth, 8000);
            check(records.getAll().equals(independent), "A forgotten pin must survive without an explicit replacement");
            movedLegacyInstallation(records, second, newHost);
            currentLegacyInstallation(records);
            sameSerialConnections(records, "2".repeat(64), "3".repeat(64), "192.0.2.40", "192.0.2.41", "SHARED_ONE", false);
            sameSerialConnections(records, "4".repeat(64), "5".repeat(64), "192.0.2.45", "192.0.2.44", "SHARED_TWO", true);
            for (boolean setup : List.of(false, true)) separateTvRecords(context, setup);
            independentLegacyUpdate(records, "8c".repeat(32), "9b".repeat(32), "MANUAL_SHARED_ID");
            independentLegacyUpdate(records, "ad".repeat(32), "be".repeat(32), "");
            optionalPredecessorSerial(records, "c1", "c2", "", "NOW_VISIBLE", false, true);
            optionalPredecessorSerial(records, "c3", "c4", "HISTORIC", "unknown", false, true);
            optionalPredecessorSerial(records, "c5", "c6", "", "", true, false);
            optionalPredecessorSerial(records, "c7", "c8", "HISTORIC", "DIFFERENT", false, false);
        } finally {
            check(records.edit().clear().commit(), "Could not remove the test records");
        }
    }

    private static PairedAndroidUpdate.SetupQuery comparison(String pin, String answer) {
        return path -> {
            check(path.equals("matches-pairing/" + pin), "Comparison must identify the selected TV");
            return answer;
        };
    }

    private static void optionalPredecessorSerial(android.content.SharedPreferences records, String oldId, String newId,
            String savedSerial, String observedSerial, boolean keepPaired, boolean retire) throws Exception {
        String old = oldId.repeat(32), selected = newId.repeat(32);
        String host = "192.0.2." + Integer.parseInt(oldId, 16);
        PairedAndroidUpdate.confirmConnection(records, host, 5100, old, savedSerial, comparison(old, "true"));
        PairedDebuggingRecords.afterPairing(records, old, selected);
        Map<String, ?> before = records.getAll();
        for (String reply : new String[]{null, "false", "invalid"}) {
            rejects(() -> PairedAndroidUpdate.checkRepair(records, host, 5200, selected, observedSerial, comparison(selected, reply)));
        }
        PairedAndroidUpdate.MatchedInstallation match = PairedAndroidUpdate.checkRepair(
                records, host, 5200, selected, observedSerial, comparison(selected, "true"));
        rejects(() -> match.save(selected, Set.of(old)));
        if (retire) {
            check(records.edit().putString("paired-serial-" + old, "CHANGED").commit(), "Could not change predecessor metadata");
            rejects(() -> match.save(selected, Set.of(selected)));
            check(records.edit().putString("paired-serial-" + old, savedSerial).commit(), "Could not restore predecessor metadata");
        }
        check(before.equals(records.getAll()), "Refused or stale repair must preserve every installation");
        match.save(selected, keepPaired ? Set.of(old, selected) : Set.of(selected));
        Map<String, Object> expected = new HashMap<>(before);
        expected.remove("repair-pairing-" + selected);
        if (retire) {
            expected.remove("paired-host-" + old);
            expected.remove("paired-port-" + old);
            expected.remove("paired-serial-" + old);
        }
        expected.put("paired-host-" + selected, host);
        expected.put("paired-port-" + selected, 5200);
        expected.put("paired-serial-" + selected, "unknown".equals(observedSerial) ? "" : observedSerial);
        check(records.getAll().equals(expected), "Only the verified pairing and its eligible predecessor may change");
    }

    private static void independentLegacyUpdate(android.content.SharedPreferences records,
            String old, String selected, String serial) throws Exception {
        String host = "192.0.2.72";
        PairedAndroidUpdate.confirmConnection(records, "192.0.2.71", 7100, old, serial, comparison(old, "true"));
        Map<String, ?> before = records.getAll();
        PairedAndroidUpdate.MissingLegacyComparison missing;
        try {
            PairedAndroidUpdate.checkRepair(records, host, 7200, selected, serial, comparison(selected, null));
            throw new AssertionError("An independent protocol-1 TV needs manual update recovery");
        } catch (PairedAndroidUpdate.MissingLegacyComparison legacy) {
            missing = legacy;
        }
        android.os.Bundle state = missing.save();
        android.os.Bundle withPredecessor = new android.os.Bundle(state);
        withPredecessor.putString("previousPin", old);
        rejects(() -> PairedAndroidUpdate.MissingLegacyComparison.restore(withPredecessor, host, selected, records));
        rejects(() -> PairedAndroidUpdate.MissingLegacyComparison.restore(state, host, old, records));
        PairedAndroidUpdate.MissingLegacyComparison restored = PairedAndroidUpdate.MissingLegacyComparison.restore(state, host, selected, records);
        PairedAndroidUpdate.Version expected = new PairedAndroidUpdate.Version("0.8.0", 880);
        for (String reply : new String[]{null, "false", "invalid"})
            rejects(() -> restored.afterUpdate(records, 7201, host, selected, serial, expected, expected, comparison(selected, reply)));
        rejects(() -> restored.afterUpdate(records, 7201, host, selected, serial, expected,
                new PairedAndroidUpdate.Version("0.7.20", 16), comparison(selected, "true")));
        PairedAndroidUpdate.MatchedInstallation verified = restored.afterUpdate(records, 7201, host, selected, serial, expected,
                expected, comparison(selected, "true"));
        rejects(() -> verified.save(selected, Set.of(old)));
        check(records.getAll().equals(before), "Preparing an independent update or failing to verify it must preserve every record");
        verified.save(selected, Set.of(selected));
        Map<String, Object> bound = new HashMap<>(before);
        bound.put("paired-serial-" + selected, serial);
        bound.put("paired-host-" + selected, host);
        bound.put("paired-port-" + selected, 7201);
        check(records.getAll().equals(bound), "Independent manual recovery may establish only the selected pin, even if its peer was forgotten");
        rejects(() -> PairedAndroidUpdate.MissingLegacyComparison.restore(state, host, selected, records));
        rejects(() -> restored.afterUpdate(records, 7201, host, selected, serial, expected, expected, comparison(selected, "true")));
        check(records.getAll().equals(bound), "A stale independent snapshot may not reinterpret an existing binding");
    }

    private static void separateTvRecords(Context context, boolean setup) throws Exception {
        android.content.SharedPreferences records = context.getSharedPreferences("test-separate-tv-records", 0);
        check(records.getAll().isEmpty(), "Empty TV record fixture required");
        String first = "10".repeat(32), second = "20".repeat(32), third = "30".repeat(32);
        String original = "40".repeat(32), newlyPaired = "50".repeat(32);
        String serial = "IDENTICAL_DEBUG_ID", reusedSerial = "REUSED_ADDRESS_ID";
        try {
            verifySeparateTv(records, first, "192.0.2.51", 5100, serial, Set.of(first), setup);
            verifySeparateTv(records, first, "192.0.2.51", 5101, serial, Set.of(first), setup);
            verifySeparateTv(records, first, "192.0.2.58", 5101, serial, Set.of(first), setup);
            verifySeparateTv(records, second, "192.0.2.52", 5200, serial, Set.of(first, second), setup);
            verifySeparateTv(records, third, "192.0.2.53", 5300, serial, Set.of(first, second, third), setup);

            String oldAddress = "192.0.2.54", movedAddress = "192.0.2.55";
            PairedDebuggingRecords.remember(records, oldAddress, 5400, reusedSerial);
            Set<String> saved = Set.of(original, newlyPaired, first, second, third);
            verifySeparateTv(records, newlyPaired, oldAddress, 5450, reusedSerial, saved, setup);
            verifySeparateTv(records, original, movedAddress, 5500, reusedSerial, saved, setup);

            String earlier = "60".repeat(32), different = "70".repeat(32), sharedSerial = "MOVED_ADDRESS_ID";
            String earlierHost = "192.0.2.56", differentHost = "192.0.2.57";
            PairedDebuggingRecords.remember(records, earlierHost, 5600, sharedSerial);
            Set<String> paired = Set.of(earlier, different);
            verifySeparateTv(records, different, differentHost, 5700, sharedSerial, paired, true);
            verifySeparateTv(records, earlier, earlierHost, 5600, sharedSerial, paired, setup);
            String serialless = "80".repeat(32), seriallessHost = "192.0.2.59";
            PairedDebuggingRecords.remember(records, seriallessHost, 5900, "");
            check(PairedDebuggingRecords.remembered(records, serialless, seriallessHost, null)
                            && PairedDebuggingRecords.port(records, serialless, seriallessHost) == 5900,
                    "An old endpoint remains available for verification when the TV hid its serial");
            verifySeparateTv(records, serialless, seriallessHost, 5900, "unknown", Set.of(first, serialless), setup);
            knownLegacyUpdate(records, seriallessHost, 5900, serialless, first, "");
            verifySeparateTv(records, serialless, seriallessHost, 5950, "NOW_VISIBLE", Set.of(first, serialless), setup);
            verifySeparateTv(records, serialless, seriallessHost, 5951, "", Set.of(first, serialless), setup);
        } finally {
            check(records.edit().clear().commit(), "Could not remove the separate TV records");
        }
    }

    private static void verifySeparateTv(android.content.SharedPreferences records, String pin, String host,
            int port, String serial, Set<String> saved, boolean setup) throws Exception {
        Map<String, ?> before = records.getAll();
        for (String answer : new String[]{null, "false", "invalid"}) {
            if (setup) rejects(() -> PairedAndroidUpdate.checkRepair(records, host, port, pin, serial, comparison(pin, answer)));
            else rejects(() -> PairedAndroidUpdate.confirmConnection(records, host, port, pin, serial, comparison(pin, answer)));
            check(records.getAll().equals(before), "Missing or negative comparison must preserve all TV records");
        }
        if (setup) {
            PairedAndroidUpdate.MatchedInstallation verified =
                    PairedAndroidUpdate.checkRepair(records, host, port, pin, serial, comparison(pin, "true"));
            check(verified != null, "Adding a same-serial TV requires proof");
            Set<String> revoked = new HashSet<>(saved);
            revoked.remove(pin);
            rejects(() -> verified.save(pin, revoked));
            check(records.getAll().equals(before), "A revoked pairing cannot save an installation");
            verified.save(pin, saved);
        } else {
            PairedAndroidUpdate.confirmConnection(records, host, port, pin, serial, comparison(pin, "true"));
        }
        Map<String, Object> expected = new HashMap<>(before);
        String serialKey = "paired-serial-" + pin;
        expected.put(serialKey, serial.isEmpty() || "unknown".equals(serial) ? expected.getOrDefault(serialKey, "") : serial);
        expected.put("paired-host-" + pin, host);
        expected.put("paired-port-" + pin, port);
        check(records.getAll().equals(expected), "Only the verified TV's own installation may change");
    }

    private static void sameSerialConnections(android.content.SharedPreferences records, String first, String second,
            String firstHost, String secondHost, String serial, boolean reuseAddress) throws Exception {
        PairedDebuggingRecords.remember(records, firstHost, 5100, serial);
        PairedDebuggingRecords.remember(records, secondHost, 5200, serial);
        PairedAndroidUpdate.confirmConnection(records, firstHost, 5100, first, serial, comparison(first, "true"));
        check(records.getInt("port-" + firstHost, 0) == 5100 && records.getInt("port-" + secondHost, 0) == 5200,
                "Verifying the selected TV must preserve both legacy addresses");
        Map<String, ?> before = records.getAll();
        for (String answer : new String[]{null, "false", "invalid"}) {
            rejects(() -> PairedAndroidUpdate.confirmConnection(records, secondHost, 5300, first, serial, path -> answer));
            rejects(() -> PairedAndroidUpdate.confirmConnection(records, secondHost, 5200, second, serial, path -> answer));
        }
        check(records.getAll().equals(before), "An absent or negative comparison must preserve both TVs' records");
        if (reuseAddress) {
            PairedAndroidUpdate.confirmConnection(records, secondHost, 5300, first, serial, path -> "true");
            check(serial.equals(records.getString("serial-" + secondHost, null)) && records.getInt("port-" + secondHost, 0) == 5200,
                    "A known TV moving to the other TV's address must preserve the other's legacy connection");
        }
        try {
            PairedAndroidUpdate.checkRepair(records, secondHost, 5200, second, serial, path -> null);
            throw new AssertionError("An older duplicate-serial TV needs the manual update route");
        } catch (PairedAndroidUpdate.MissingLegacyComparison missing) {
            PairedAndroidUpdate.MissingLegacyComparison.restore(missing.save(), secondHost, second, records);
        }
        PairedAndroidUpdate.SetupQuery secondProof = path -> {
            check(path.equals("matches-pairing/" + second), "The comparison must name the selected second TV");
            return "true";
        };
        PairedAndroidUpdate.confirmConnection(records, secondHost, 5200, second, serial, secondProof);
        String firstAddress = reuseAddress ? secondHost : firstHost;
        int firstPort = reuseAddress ? 5300 : 5100;
        check(PairedDebuggingRecords.port(records, first, firstAddress) == firstPort
                        && PairedDebuggingRecords.port(records, second, secondHost) == 5200
                        && serial.equals(records.getString("serial-" + secondHost, null))
                        && records.getInt("port-" + secondHost, 0) == 5200,
                "Both pinned TVs must retain independent ports and ambiguous legacy ownership must be preserved");
        knownLegacyUpdate(records, firstAddress, firstPort, first, second, serial);
        PairedAndroidUpdate.confirmConnection(records, secondHost, 5250, second, serial, secondProof);
        String replacement = (reuseAddress ? "6" : "7").repeat(64);
        String moved = reuseAddress ? "192.0.2.46" : "192.0.2.42";
        rejects(() -> PairedAndroidUpdate.checkRepair(records, moved, 5500, replacement, serial, comparison(replacement, "false")));
        PairedDebuggingRecords.afterPairing(records, second, replacement);
        before = records.getAll();
        try {
            PairedAndroidUpdate.checkRepair(records, moved, 5500, replacement, serial, path -> null);
            throw new AssertionError("An obsolete pairing requires an affirmative comparison");
        } catch (IOException rejected) {
            check(!(rejected instanceof PairedAndroidUpdate.MissingLegacyComparison),
                    "An unrelated pin cannot authorize manual update recovery");
        }
        rejects(() -> PairedAndroidUpdate.checkRepair(records, moved, 5500, replacement, serial, path -> "false"));
        check(records.getAll().equals(before), "An unverified re-pair must not retire either TV");
        PairedAndroidUpdate.checkRepair(records, moved, 5500, replacement, serial, path -> "true")
                .save(replacement, Set.of(first, replacement));
        check(!PairedDebuggingRecords.has(records, second) && PairedDebuggingRecords.port(records, first, firstAddress) == firstPort
                        && PairedDebuggingRecords.port(records, replacement, moved) == 5500,
                "Verified re-pairing must retire only the explicitly selected pin");
    }

    private static void knownLegacyUpdate(android.content.SharedPreferences records, String host, int port,
            String first, String second, String serial) throws Exception {
        Map<String, ?> before = records.getAll();
        for (String reply : List.of("false", "invalid")) {
            try {
                PairedAndroidUpdate.checkRepair(records, host, port, first, serial, path -> reply);
                throw new AssertionError("Rejected comparison accepted for a known TV");
            } catch (IOException rejected) {
                check(!(rejected instanceof PairedAndroidUpdate.MissingLegacyComparison),
                        "A negative or malformed comparison cannot offer a manual update for a known TV");
            }
        }
        PairedAndroidUpdate.MissingLegacyComparison missing;
        try {
            PairedAndroidUpdate.checkRepair(records, host, port, first, serial, path -> null);
            throw new AssertionError("The protocol-1 TV needs manual update after its duplicate serial was confirmed");
        } catch (PairedAndroidUpdate.MissingLegacyComparison old) {
            missing = old;
        }
        android.os.Bundle saved = missing.save();
        rejects(() -> PairedAndroidUpdate.MissingLegacyComparison.restore(saved, host, second, records));
        PairedAndroidUpdate.MissingLegacyComparison restored = PairedAndroidUpdate.MissingLegacyComparison.restore(saved, host, first, records);
        PairedAndroidUpdate.Version expected = new PairedAndroidUpdate.Version("0.8.0", 880);
        PairedAndroidUpdate.SetupQuery proof = path -> {
            check(path.equals("matches-pairing/" + first), "The updated TV must confirm its own fingerprint");
            return "true";
        };
        rejects(() -> restored.afterUpdate(records, port, host, second, serial, expected, expected, proof));
        rejects(() -> restored.afterUpdate(records, port, host, first, serial, expected, expected, path -> "false"));
        PairedAndroidUpdate.MatchedInstallation match = restored.afterUpdate(records, port, host, first, serial, expected, expected, proof);
        rejects(() -> match.save(first, Set.of(second)));
        rejects(() -> match.save(second, Set.of(first, second)));
        check(records.getAll().equals(before), "Changed pairing or missing proof must preserve both TVs");
        PairedAndroidUpdate.confirmConnection(records, host, port + 1, first, serial, proof);
        Map<String, ?> changed = records.getAll();
        rejects(() -> PairedAndroidUpdate.MissingLegacyComparison.restore(saved, host, first, records));
        rejects(() -> restored.afterUpdate(records, port, host, first, serial, expected, expected, proof));
        rejects(() -> match.save(first, Set.of(first, second)));
        check(records.getAll().equals(changed), "A pending manual update must preserve a newer installation record");
        PairedAndroidUpdate.confirmConnection(records, host, port, first, serial, proof);
        restored.afterUpdate(records, port, host, first, serial, expected, expected, proof).save(first, Set.of(first, second));
        check(records.getAll().equals(before), "Confirming the old TV's update must preserve the other TV's installation");
    }

    private static void currentLegacyInstallation(android.content.SharedPreferences records) throws Exception {
        String pin = "f".repeat(64), serial = "CURRENT_LEGACY_TV";
        String older = "192.0.2.31", current = "192.0.2.32", moved = "192.0.2.33";
        check(records.edit().putString("serial-" + current, serial).putInt("port-" + current, 5100)
                        .putString("serial-" + older, serial).putInt("port-" + older, 5050).commit(),
                "Cannot prepare a current and historical legacy address for the same serial");
        Map<String, ?> before = records.getAll();
        rejects(() -> PairedAndroidUpdate.checkRepair(records, moved, 6100, pin, serial, comparison(pin, "false")));
        rejects(() -> PairedAndroidUpdate.confirmConnection(records, current, 6100, pin, "DIFFERENT_TV", comparison(pin, "false")));
        check(records.getAll().equals(before), "A different serial or ambiguous noncurrent address must preserve all records");
        rejects(() -> PairedAndroidUpdate.confirmConnection(records, current, 6100, pin, serial, comparison(pin, "false")));
        PairedAndroidUpdate.confirmConnection(records, current, 6100, pin, serial, comparison(pin, "true"));
        Map<String, Object> bound = new HashMap<>(before);
        bound.put("paired-serial-" + pin, serial);
        bound.put("paired-host-" + pin, current);
        bound.put("paired-port-" + pin, 6100);
        check(records.getAll().equals(bound), "Saving the selected TV must preserve both legacy tuples");
        rejects(() -> PairedAndroidUpdate.confirmConnection(records, current, 6100, pin, serial, comparison(pin, "false")));
        PairedAndroidUpdate.confirmConnection(records, current, 6100, pin, serial, path -> "true");
        check(records.getAll().equals(bound), "A known pairing must preserve the legacy record at its address");
        PairedDebuggingRecords.remember(records, current, 6300, serial);
        PairedAndroidUpdate.confirmConnection(records, moved, 6200, pin, serial, comparison(pin, "true"));
        bound.put("paired-host-" + pin, moved);
        bound.put("paired-port-" + pin, 6200);
        bound.put("serial-" + current, serial);
        bound.put("port-" + current, 6300);
        check(records.getAll().equals(bound), "Moving the verified pairing must preserve the replacement TV and historical records");
        String nextPin = "1".repeat(64);
        check(PairedDebuggingRecords.port(records, nextPin, current) == 6300 && PairedDebuggingRecords.port(records, pin, current) == 0
                        && PairedDebuggingRecords.port(records, pin, moved) == 6200,
                "The second TV keeps its legacy port even though it reports the same serial as the TV that moved");
    }

    private static void movedLegacyInstallation(android.content.SharedPreferences records, String otherPin, String otherHost)
            throws Exception {
        String pin = "e".repeat(64), serial = "MOVED_LEGACY_TV";
        String oldHost = "192.0.2.21", newHost = "192.0.2.22", duplicate = "192.0.2.23";
        check(records.edit().putString("serial-" + oldHost, serial).putInt("port-" + oldHost, 5100).commit(),
                "Cannot prepare the older installer record");
        Map<String, ?> before = records.getAll();
        for (String reply : new String[]{"false", "true extra"}) {
            try {
                PairedAndroidUpdate.checkRepair(records, newHost, 6100, pin, serial, path -> reply);
                throw new AssertionError("Rejected provider reply accepted");
            } catch (IOException rejected) {
                check(!(rejected instanceof PairedAndroidUpdate.MissingLegacyComparison),
                        "A present but negative or malformed capability must not offer the manual guide");
            }
        }
        List<Integer> tried = new ArrayList<>();
        int changedPort = PairedAndroidUpdate.reconnectPort(6200, 6100, port -> {
            tried.add(port);
            return true;
        });
        check(changedPort == 6200 && tried.equals(List.of(6200)), "Check must use the newly advertised port");
        tried.clear();
        int fallback = PairedAndroidUpdate.reconnectPort(6200, 6100, port -> {
            tried.add(port);
            return port == 6100;
        });
        check(fallback == 6100 && tried.equals(List.of(6200, 6100)), "An unreachable new port must fall back to the captured port");
        for (int advertised : new int[]{0, 6100}) {
            tried.clear();
            rejects(() -> PairedAndroidUpdate.reconnectPort(advertised, 6100, port -> {
                tried.add(port);
                return false;
            }));
            check(tried.equals(List.of(6100)), "An absent or unchanged advertisement must try only the captured port");
        }
        check(records.getAll().equals(before), "Finding a new port must not change installation records");
        PairedAndroidUpdate.MissingLegacyComparison previous;
        try {
            PairedAndroidUpdate.checkRepair(records, newHost, 6100, pin, serial, path -> null);
            throw new AssertionError("Missing comparison was accepted");
        } catch (PairedAndroidUpdate.MissingLegacyComparison missing) {
            previous = missing;
        }
        PairedAndroidUpdate.Version old = new PairedAndroidUpdate.Version("0.7.20", 16);
        PairedAndroidUpdate.Version selected = new PairedAndroidUpdate.Version("0.8.0", 880);
        JSONObject info = new JSONObject().put("version", old.name());
        check(!ManualTvUpdate.supportsManualUpdate(null, old)
                        && !ManualTvUpdate.supportsManualUpdate(info.put("api", 3), old)
                        && !ManualTvUpdate.supportsManualUpdate(info.put("api", "2"), old)
                        && !ManualTvUpdate.supportsManualUpdate(info.put("api", 2), selected)
                        && ManualTvUpdate.supportsManualUpdate(info, old),
                "Only the installed legacy provider with the expected version can offer a manual update");
        PairedAndroidUpdate.SetupQuery noQuery = path -> { throw new AssertionError("Ambiguous installation requested proof"); };
        rejects(() -> previous.afterUpdate(records, 6100, newHost, pin, serial, selected, old, noQuery));
        rejects(() -> previous.afterUpdate(records, 6100, newHost, pin, serial, selected,
                new PairedAndroidUpdate.Version(selected.name(), selected.code() + 1), noQuery));
        rejects(() -> previous.afterUpdate(records, 6100, oldHost, pin, serial, selected, selected, noQuery));
        rejects(() -> previous.afterUpdate(records, 6100, newHost, otherPin, serial, selected, selected, noQuery));
        rejects(() -> previous.afterUpdate(records, 6100, newHost, pin, "OTHER_TV", selected, selected, noQuery));
        for (String reply : new String[]{null, "false", "invalid"})
            rejects(() -> previous.afterUpdate(records, 6100, newHost, pin, serial, selected, selected, path -> reply));
        rejects(() -> PairedAndroidUpdate.checkRepair(records, oldHost, 5100, pin, serial, comparison(pin, "false")));
        check(PairedAndroidUpdate.checkRepair(records, oldHost, 5100, pin, serial, comparison(pin, "true")) != null,
                "A TV at the old address must prove its selected pairing");
        rejects(() -> PairedAndroidUpdate.checkRepair(records, otherHost, 6100, pin, serial, comparison(pin, "false")));
        check(records.edit().putString("serial-" + duplicate, serial).commit(), "Cannot prepare a competing legacy owner");
        rejects(() -> PairedAndroidUpdate.checkRepair(records, newHost, 6100, pin, serial, comparison(pin, "false")));
        check(records.edit().remove("serial-" + duplicate).commit(), "Cannot remove the competing test record");
        check(records.getAll().equals(before), "Missing or ambiguous proof must preserve all installation records");

        PairedAndroidUpdate.MatchedInstallation match = PairedAndroidUpdate.checkRepair(records, newHost, 6100, pin, serial, path -> {
            check(path.equals("matches-pairing/" + pin), "The legacy migration must ask the installed app about the selected pairing");
            return "true";
        });
        Set<String> pairings = Set.of(pin, otherPin);
        rejects(() -> match.save(pin, Set.of(otherPin)));
        rejects(() -> match.save(otherPin, pairings));
        check(records.edit().putString("serial-" + newHost, "ANOTHER_LEGACY_TV").commit(), "Cannot prepare a reused address");
        rejects(() -> match.save(pin, pairings));
        check("ANOTHER_LEGACY_TV".equals(records.getString("serial-" + newHost, null)) && !PairedDebuggingRecords.has(records, pin),
                "A conflicting legacy destination must keep its record");
        check(records.edit().remove("serial-" + newHost).commit(), "Cannot remove the competing test destination");
        check(records.edit().putInt("port-" + oldHost, 5200).commit(), "Cannot change the old install after comparison");
        rejects(() -> match.save(pin, pairings));
        check(!PairedDebuggingRecords.has(records, pin) && records.getInt("port-" + oldHost, 0) == 5200,
                "The migration must not overwrite a record that changed after verification");
        check(records.edit().putInt("port-" + oldHost, 5100).commit(), "Cannot restore the older installation record");
        PairedAndroidUpdate.MatchedInstallation fresh = previous.afterUpdate(
                records, changedPort, newHost, pin, serial, selected, selected, path -> "true");
        fresh.save(pin, pairings);
        Map<String, Object> migrated = new HashMap<>(before);
        migrated.put("paired-serial-" + pin, serial);
        migrated.put("paired-host-" + pin, newHost);
        migrated.put("paired-port-" + pin, changedPort);
        check(records.getAll().equals(migrated), "Verifying the moved TV must add its pairing and preserve the legacy host");
    }

    public static void run(Context context)throws Exception {
        pairedDebuggingRecords(context);
        manualUpdateSupport();
        String hash="a".repeat(64);JSONObject apk=asset("miqat.apk","sha256:"+hash);JSONObject r=release(new JSONArray().put(apk));
        check(PublicRelease.parse(new JSONArray().put(r).toString(),false,"staging").staging,"Staging release not labelled");
        rejects(()->PublicRelease.parse(new JSONArray().put(r).toString(),false));
        JSONObject productionApk=asset("miqat.apk","sha256:"+hash).put("browser_download_url",
                "https://github.com/AbdelrahmanHajjaj/MiqatTV/releases/download/v0.9.0/miqat.apk");
        JSONObject production=release(new JSONArray().put(productionApk)).put("prerelease",false)
                .put("tag_name","v0.9.0").put("published_at","2026-11-18T10:00:00Z");
        JSONObject oldPreview=release(new JSONArray().put(apk)).put("tag_name","v1.0.0-preview.1")
                .put("published_at","2026-11-20T10:00:00Z");
        String mixed=new JSONArray().put(production).put(r).put(oldPreview).toString();
        check(!PublicRelease.parse(mixed,false).staging,"Production must be the default");
        check(PublicRelease.parse(mixed,false,"staging").tag.equals("v1.0.0-staging.1"),"Staging must ignore old previews");
        PublicRelease.Asset staged = PublicRelease.parse(mixed, false, "staging");
        check(staged.version().equals("1.0.0") && staged.stagingAndroidCode() == 100000001,
                "Staging update must compare the same code that the signed build uses");
        rejects(() -> PublicRelease.parse(mixed, false).stagingAndroidCode());
        rejects(()->PublicRelease.parse(mixed,false,"other"));
        rejects(()->PublicRelease.parse("[]",false));rejects(()->PublicRelease.parse("broken",false));
        r.put("draft",true);rejects(()->PublicRelease.parse(new JSONArray().put(r).toString(),false,"staging"));r.put("draft",false);
        apk.put("browser_download_url","https://github.com/another/project/releases/download/v1.0.0-staging.1/miqat.apk");rejects(()->PublicRelease.parse(new JSONArray().put(r).toString(),false,"staging"));
        apk.put("browser_download_url","http://github.com/AbdelrahmanHajjaj/MiqatTV/releases/download/v1.0.0-staging.1/miqat.apk");rejects(()->PublicRelease.parse(new JSONArray().put(r).toString(),false,"staging"));
        r.put("assets",new JSONArray().put(asset("miqat.apk","")));rejects(()->PublicRelease.parse(new JSONArray().put(r).toString(),false,"staging"));
        r.put("assets",new JSONArray().put(asset("miqat.apk","")).put(asset("SHA256SUMS","")));
        check(PublicRelease.parse(new JSONArray().put(r).toString(),false,"staging").digest.isEmpty(),"Checksums fallback unavailable");
        r.put("assets",new JSONArray().put(asset("tv.miqat.webos_0.2.28_all.ipk","sha256:"+hash)));
        check(PublicRelease.parse(new JSONArray().put(r).toString(),true,"staging").name.endsWith(".ipk"),"Versioned LG asset unavailable");
        r.getJSONArray("assets").put(asset("tv.miqat.webos_0.2.29_all.ipk","sha256:"+hash));rejects(()->PublicRelease.parse(new JSONArray().put(r).toString(),true,"staging"));
        check(PublicRelease.checksum(hash+"  ./miqat.apk\n","miqat.apk").equals(hash),"sha256sum path prefix");
        rejects(()->PublicRelease.checksum(hash+"  miqat.apk\n"+hash+" *miqat.apk","miqat.apk"));
        rejects(()->PublicRelease.checksum(hash+"  other.apk","miqat.apk"));
        File directory=Files.createTempDirectory(context.getCacheDir().toPath(),"release-check-").toFile();
        byte[] bytes=new byte[2048];new Random(7).nextBytes(bytes);StringBuilder digest=new StringBuilder();for(byte b:MessageDigest.getInstance("SHA-256").digest(bytes))digest.append(String.format(Locale.US,"%02x",b&255));
        File target=new File(directory,"miqat.apk");byte[] previous={1,2,3};Files.write(target.toPath(),previous);
        try {
            rejects(()->PackageImport.copy(new ByteArrayInputStream(bytes),target,4096,file->{throw new IOException("Invalid package");}));
            check(Arrays.equals(previous,Files.readAllBytes(target.toPath())),"Invalid local package replaced the previous selection");
            rejects(()->PackageImport.copy(new ByteArrayInputStream(bytes),target,1024,file->{}));
            check(Arrays.equals(previous,Files.readAllBytes(target.toPath())),"Oversized local package replaced the previous selection");
            InputStream interrupted=new InputStream(){@Override public int read()throws IOException{throw new InterruptedIOException("Lost provider");}};
            rejects(()->PackageImport.copy(interrupted,target,4096,file->{}));
            check(Arrays.equals(previous,Files.readAllBytes(target.toPath())),"Interrupted local provider destroyed the selection");
            check(directory.list().length==1,"Local selection leaked a partial package");
            // Exercise Android's real APK parser before the atomic import publishes its temp file.
            File archive=new File(directory,"archive.apk");
            PackageImport.copy(new FileInputStream(context.getApplicationInfo().sourceDir),archive,100L*1024*1024,file->{
                android.content.pm.PackageInfo info=context.getPackageManager().getPackageArchiveInfo(file.getPath(),0);
                if(info==null||!context.getPackageName().equals(info.packageName))throw new IOException("Android rejected the staged APK");
            });
            check(archive.isFile()&&archive.length()>1024,"Native APK import was not committed");Files.delete(archive.toPath());
            try{Thread.currentThread().interrupt();rejects(()->PublicRelease.save(new ByteArrayInputStream(bytes),directory,"miqat.apk",bytes.length,digest.toString(),(done,total)->{}));}finally{Thread.interrupted();}
            check(Arrays.equals(previous,Files.readAllBytes(target.toPath())),"Cancelled download destroyed the previous package");
            rejects(()->PublicRelease.save(new ByteArrayInputStream(bytes),directory,"miqat.apk",bytes.length,hash,(done,total)->{}));
            check(Arrays.equals(previous,Files.readAllBytes(target.toPath())),"Bad digest destroyed previous file");
            rejects(()->PublicRelease.save(new ByteArrayInputStream(Arrays.copyOf(bytes,1000)),directory,"miqat.apk",bytes.length,digest.toString(),(done,total)->{}));
            check(Arrays.equals(previous,Files.readAllBytes(target.toPath())),"Truncation destroyed previous file");
            rejects(()->PublicRelease.save(new ByteArrayInputStream(bytes),directory,"../escape",bytes.length,digest.toString(),(done,total)->{}));
            List<Long> progress = new ArrayList<>();
            InputStream chunks = new ByteArrayInputStream(bytes) {
                @Override public synchronized int read(byte[] buffer, int offset, int length) {
                    return super.read(buffer, offset, Math.min(length, 512));
                }
            };
            PublicRelease.save(chunks,directory,"miqat.apk",bytes.length,digest.toString(),(done,total)->{
                check(total == bytes.length, "Progress must use the release size");
                progress.add(done);
            });
            check(progress.equals(Arrays.asList(512L, 1024L, 1536L, 2048L)), "Download progress must track bytes copied");
            check(Arrays.equals(bytes,Files.readAllBytes(target.toPath())),"Verified bytes did not replace file");
            check(directory.list().length==1,"Partial download leaked");
        }finally{for(File file:Objects.requireNonNull(directory.listFiles()))Files.delete(file.toPath());Files.delete(directory.toPath());}
    }

    @SuppressWarnings("deprecation")
    private static void manualUpdateSupport() throws Exception {
        String capability = "tv.miqat.home.setup.matchesPairing";
        android.content.pm.PackageInfo archive = new android.content.pm.PackageInfo();
        archive.packageName = Setup.PACKAGE;
        archive.versionName = "0.8.0";
        archive.versionCode = 80;
        PairedAndroidUpdate.Version selected = new PairedAndroidUpdate.Version("0.8.0", 80);
        archive.applicationInfo = new android.content.pm.ApplicationInfo();
        rejects(() -> ManualUpdatePackage.requireSupport(archive, selected));
        archive.applicationInfo.metaData = new android.os.Bundle();
        rejects(() -> ManualUpdatePackage.requireSupport(archive, selected));
        archive.applicationInfo.metaData.putBoolean(capability, false);
        rejects(() -> ManualUpdatePackage.requireSupport(archive, selected));
        archive.applicationInfo.metaData.putBoolean(capability, true);
        ManualUpdatePackage.requireSupport(archive, selected);
        rejects(() -> ManualUpdatePackage.requireSupport(archive, new PairedAndroidUpdate.Version("0.7.20", 80)));
        rejects(() -> ManualUpdatePackage.requireSupport(archive, new PairedAndroidUpdate.Version("0.8.0", 79)));
        archive.packageName = "tv.miqat.companion";
        rejects(() -> ManualUpdatePackage.requireSupport(archive, selected));
    }
}
