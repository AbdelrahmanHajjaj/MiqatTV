package tv.miqat.installer;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;
import io.github.muntashirakon.adb.AdbPairingRequiredException;

/** Updates only Miqat on a TV previously authorized by the phone installer. */
public final class PairedAndroidUpdate implements AutoCloseable {
    public record Version(String name, long code) {}
    private final Adb adb;
    private final Tv tv;

    public static boolean remembered(Context context, String host, String pin, String previousHost) {
        SharedPreferences stored = settings(context);
        boolean legacy = !stored.getString("serial-" + host, "").isEmpty()
                && (stored.contains("port-" + host) || host.equals(previousHost));
        return (PairedDebuggingRecords.has(stored, pin) || legacy)
                && new File(context.getFilesDir(), "adb.key").isFile()
                && new File(context.getFilesDir(), "adb.crt").isFile();
    }

    public static void afterPairing(Context context, String previous, String pin) throws IOException {
        PairedDebuggingRecords.afterPairing(settings(context), previous, pin);
    }

    public static final class MatchedInstallation {
        private final SharedPreferences records;
        private final String host, pin, serial;
        private final PairedDebuggingRecords.PreviousInstallation previous;
        private final int port;

        private MatchedInstallation(SharedPreferences records, String host, int port, String pin, String serial,
                PairedDebuggingRecords.PreviousInstallation previous) {
            this.records = records;
            this.host = host;
            this.port = port;
            this.pin = pin;
            this.serial = serial;
            this.previous = previous;
        }

        public void save(String currentPin, java.util.Set<String> savedPairings) throws IOException {
            if (!pin.equals(currentPin)) throw new IOException("Selected TV changed during installation repair");
            PairedDebuggingRecords.repair(records, pin, host, port, serial, previous, savedPairings);
        }
    }

    interface SetupQuery {
        String read(String path) throws IOException, InterruptedException;
    }

    static final class MissingLegacyComparison extends IOException {
        private static final long serialVersionUID = 1L;
        private final String host, pin, serial;
        private final PairedDebuggingRecords.PreviousInstallation previous;

        private MissingLegacyComparison(String host, String pin, String serial,
                PairedDebuggingRecords.PreviousInstallation previous) {
            super("Installed Miqat lacks a pairing comparison");
            this.host = host;
            this.pin = pin;
            this.serial = serial;
            this.previous = previous;
        }

        android.os.Bundle save() {
            android.os.Bundle state = new android.os.Bundle();
            state.putString("host", host);
            state.putString("pin", pin);
            state.putString("serial", serial);
            if (previous.equals(PairedDebuggingRecords.PreviousInstallation.NEW_BINDING)) state.putBoolean("newBinding", true);
            state.putString("previousPin", previous.pairingPin());
            state.putString("previousHost", previous.host());
            if (previous.port() != null) state.putInt("previousPort", previous.port());
            return state;
        }

        static MissingLegacyComparison restore(android.os.Bundle state, String host, String pin, SharedPreferences records) throws IOException {
            if (state == null || host == null || pin == null || !host.equals(state.getString("host"))
                    || !pin.equals(state.getString("pin")) || !pin.matches("[0-9a-f]{64}"))
                throw new IOException("The selected TV changed during the manual update");
            String serial = state.getString("serial"), previousHost = state.getString("previousHost");
            String previousPin = state.getString("previousPin");
            Integer previousPort = state.containsKey("previousPort") ? state.getInt("previousPort") : null;
            if (!PairedDebuggingRecords.validSerial(serial)) throw new IOException("Invalid selected TV installation identity");
            boolean newBinding = state.getBoolean("newBinding");
            PairedDebuggingRecords.PreviousInstallation saved;
            if (newBinding) {
                if (previousPin != null || previousHost != null || previousPort != null)
                    throw new IOException("An independent update cannot replace a previous installation");
                saved = PairedDebuggingRecords.PreviousInstallation.NEW_BINDING;
            } else {
                if (previousHost == null || previousHost.isEmpty() || previousPin != null && (!pin.equals(previousPin) || previousPort == null)
                        || previousPort != null && (previousPort <= 0 || previousPort > 65535))
                    throw new IOException("Missing previous installation for the manual update");
                saved = new PairedDebuggingRecords.PreviousInstallation(previousPin, previousHost, previousPort);
            }
            if ((newBinding || previousPin != null) && !saved.equals(PairedDebuggingRecords.previousInstallation(records, pin, host, serial)))
                throw new IOException("The selected installation changed during the manual update");
            return new MissingLegacyComparison(host, pin, serial, saved);
        }

        MatchedInstallation afterUpdate(SharedPreferences records, int port, String currentHost, String currentPin,
                String currentSerial, Version expected, Version installed, SetupQuery query) throws IOException, InterruptedException {
            if (!host.equals(currentHost) || !pin.equals(currentPin) || !serial.equals(currentSerial)
                    || !expected.equals(installed))
                throw new IOException("Selected TV or installed version changed");
            MatchedInstallation match = checkRepair(records, host, port, pin, serial, query);
            if (match == null || !previous.equals(match.previous))
                throw new IOException("Previous installation changed during the manual update");
            return match;
        }
    }

    static MatchedInstallation checkRepair(SharedPreferences records, String host, int port, String pin, String serial, SetupQuery query)
            throws IOException, InterruptedException {
        if (pin == null || !pin.matches("[0-9a-f]{64}") || !PairedDebuggingRecords.validSerial(serial))
            throw new IOException("Invalid selected TV installation identity");
        PairedDebuggingRecords.PreviousInstallation previous = PairedDebuggingRecords.previousInstallation(records, pin, host, serial);
        if (previous == null) return null;
        String comparison = query.read("matches-pairing/" + pin);
        if (comparison == null && (previous.pairingPin() == null || pin.equals(previous.pairingPin())))
            throw new MissingLegacyComparison(host, pin, serial, previous);
        if (!"true".equals(comparison))
            throw new IOException("Selected TV pairing did not match the installed app");
        return new MatchedInstallation(records, host, port, pin, serial, previous);
    }

    static void remember(Context context, String host, int port, Adb adb) throws IOException, InterruptedException {
        if (host == null || port <= 0) return;
        remember(context, host, port, serial(adb));
    }

    static void remember(Context context, String host, int port, String serial) {
        PairedDebuggingRecords.remember(settings(context), host, port, serial);
    }

    static int rememberedPort(Context context, String host, String pin) {
        return PairedDebuggingRecords.port(settings(context), pin, host);
    }

    static void rememberPaired(Context context, String pin, String host, int port, String serial) throws IOException {
        PairedDebuggingRecords.confirm(settings(context), pin, host, port, serial);
    }

    public PairedAndroidUpdate(Context context, String host, String pin, String previousHost) throws Exception {
        if (!remembered(context, host, pin, previousHost)) throw new IOException("No remembered Android TV connection");
        int port = rememberedPort(context, host, pin);
        adb = new Adb(context);
        tv = new Tv(adb);
        adb.setTimeout(7, TimeUnit.SECONDS);
        try {
            if (!connect(adb, host, port)) {
                int discovered = wirelessPort(context, host);
                if (discovered != port && connect(adb, host, discovered)) port = discovered;
                else if (port != Finder.CLASSIC_PORT && connect(adb, host, Finder.CLASSIC_PORT)) port = Finder.CLASSIC_PORT;
                else throw new IOException("TV debugging is unavailable");
            }
            confirmConnection(context, host, port, pin, adb);
        } catch (Exception failure) {
            try { close(); } catch (IOException closing) { Log.w("MiqatInstaller", "Could not close the failed connection", closing); failure.addSuppressed(closing); }
            throw failure;
        }
    }

    static int reconnectManual(Context context, String host, int previous, Adb adb) throws IOException, InterruptedException {
        return reconnectPort(wirelessPort(context, host), previous, port -> connect(adb, host, port));
    }

    interface PortConnection {
        boolean open(int port) throws IOException, InterruptedException;
    }

    static int reconnectPort(int advertised, int previous, PortConnection connection) throws IOException, InterruptedException {
        if (advertised > 0 && advertised != previous && connection.open(advertised)) return advertised;
        if (connection.open(previous)) return previous;
        throw new IOException("TV debugging is unavailable");
    }

    private static boolean connect(Adb adb, String host, int port) throws IOException, InterruptedException {
        if (port <= 0) return false;
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        adb.disconnect();
        try {
            return adb.connect(host, port);
        } catch (IOException | AdbPairingRequiredException unavailable) {
            Log.w("MiqatInstaller", "Could not connect to the paired TV", unavailable);
            return false;
        }
    }

    private static int wirelessPort(Context context, String host) throws InterruptedException {
        CountDownLatch found = new CountDownLatch(1);
        AtomicInteger port = new AtomicInteger();
        Finder finder = new Finder(context, candidates -> {
            for (Finder.Tv candidate : candidates)
                if (host.equals(candidate.host) && candidate.tls > 0) {
                    port.set(candidate.tls);
                    found.countDown();
                    return;
                }
        });
        try {
            finder.startWireless();
            found.await(5, TimeUnit.SECONDS);
            return port.get();
        } finally {
            finder.stop();
        }
    }

    public Version version() throws IOException, InterruptedException {
        return version(tv);
    }

    static Version version(Tv tv) throws IOException, InterruptedException {
        String name = tv.miqatVersion();
        long code = tv.miqatVersionCode();
        if (name == null || code < 1) throw new IOException("Miqat is missing from the paired Android TV");
        return new Version(name, code);
    }

    private static final String LOCAL_DIRECTORY = "paired-update-apks";

    static synchronized File importLocal(Context context, android.net.Uri source) throws IOException {
        java.nio.file.Path directory = java.nio.file.Files.createDirectories(context.getCacheDir().toPath().resolve(LOCAL_DIRECTORY));
        File destination = directory.resolve(java.util.UUID.randomUUID() + ".apk").toFile();
        File selected = PackageImport.copy(context.getContentResolver().openInputStream(source), destination,
                PackageImport.MAX_APK_BYTES, file -> archiveVersion(context, file));
        try (java.nio.file.DirectoryStream<java.nio.file.Path> previous = java.nio.file.Files.newDirectoryStream(directory, "*.apk")) {
            for (java.nio.file.Path file : previous)
                if (!file.equals(selected.toPath())) java.nio.file.Files.deleteIfExists(file);
        }
        return selected;
    }

    public static File localPackage(Context context, String name) throws IOException {
        if (name == null || !name.matches("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}[.]apk"))
            throw new IOException("Invalid local update selection");
        File file = new File(new File(context.getCacheDir(), LOCAL_DIRECTORY), name);
        if (!file.isFile()) throw new IOException("The selected local update is no longer available");
        return file;
    }

    @SuppressWarnings("deprecation")
    public static Version archiveVersion(Context context, File file) throws IOException {
        return archiveVersion(context.getPackageManager().getPackageArchiveInfo(file.getPath(), 0));
    }

    @SuppressWarnings("deprecation")
    static Version archiveVersion(PackageInfo archive) throws IOException {
        long code = archive == null ? -1 : android.os.Build.VERSION.SDK_INT >= 28
                ? archive.getLongVersionCode() : archive.versionCode;
        if (archive == null || !Setup.PACKAGE.equals(archive.packageName)
                || archive.versionName == null || archive.versionName.isEmpty() || code <= 0)
            throw new IOException("Invalid Miqat Android TV package");
        return new Version(archive.versionName, code);
    }

    static void requireArchiveVersion(Context context, File file, Version expected) throws IOException {
        if (!expected.equals(archiveVersion(context, file)))
            throw new IOException("Miqat Android TV package disagrees with the selected release");
    }

    public void install(Context context, File file, Version expected, IntConsumer progress) throws Exception {
        requireArchiveVersion(context, file, expected);
        if (expected.code() <= version().code()) throw new IOException("A newer version is required");
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        String result = adb.install(file, fraction -> progress.accept(Math.round(100 * fraction)));
        if (!result.startsWith("Success") || !version().equals(expected))
            throw new IOException("The TV did not confirm the Miqat update");
    }

    static void confirmConnection(Context context, String host, int port, String pin, Adb adb) throws IOException, InterruptedException {
        confirmConnection(settings(context), host, port, pin, serial(adb), new Tv(adb)::query);
    }

    static void confirmConnection(SharedPreferences records, String host, int port, String pin, String serial, SetupQuery query)
            throws IOException, InterruptedException {
        MatchedInstallation match = checkRepair(records, host, port, pin, serial, query);
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        if (match == null) PairedDebuggingRecords.confirm(records, pin, host, port, serial);
        else PairedDebuggingRecords.confirmCurrent(records, pin, host, port, serial, match.previous);
    }

    static String serial(Adb adb) throws IOException, InterruptedException {
        String value = adb.shell("getprop ro.serialno").out;
        return PairedDebuggingRecords.validSerial(value) ? value : "";
    }

    static SharedPreferences settings(Context context) {
        return context.getSharedPreferences("android-tv-installation", Context.MODE_PRIVATE);
    }

    @Override public void close() throws IOException { adb.disconnect(); }
}
