package tv.miqat.installer;

import android.content.SharedPreferences;
import java.io.IOException;
import java.util.Map;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import tv.miqat.companion.core.AndroidPackageUpdate;

final class PairedDebuggingRecords {
    private static final String SERIAL = "paired-serial-";
    private static final String HOST = "paired-host-";
    private static final String PORT = "paired-port-";
    private static final String PREVIOUS = "repair-pairing-";

    private PairedDebuggingRecords() {}

    static boolean has(SharedPreferences records, String pin) {
        return records.contains(SERIAL + pin);
    }

    static int port(SharedPreferences records, String pin, String host) {
        if (has(records, pin)) {
            return host.equals(records.getString(HOST + pin, "")) ? records.getInt(PORT + pin, 0) : 0;
        }
        return records.getInt("port-" + host, 0);
    }

    static boolean validSerial(String value) {
        return value != null && value.matches("[A-Za-z0-9_-]{4,80}") && !value.equalsIgnoreCase("unknown");
    }

    static synchronized void verify(SharedPreferences records, String pin, String host, String actual)
            throws IOException {
        verify(records, pin, host, actual, null);
    }

    private static void verify(SharedPreferences records, String pin, String host, String actual, String retiring)
            throws IOException {
        if (pin == null || !pin.matches("[0-9a-f]{64}") || host == null || host.isEmpty())
            throw new IOException("Invalid paired TV connection");
        if (!validSerial(actual))
            throw new IOException("TV debugging identity unavailable");
        String key = SERIAL + pin;
        boolean known = has(records, pin);
        if (known && !actual.equals(records.getString(key, ""))) throw new IOException("Paired TV debugging identity changed");
        for (Map.Entry<String, ?> entry : records.getAll().entrySet()) {
            if (retiring != null && (entry.getKey().equals(SERIAL + retiring) || entry.getKey().equals(HOST + retiring))) continue;
            if (entry.getKey().startsWith(SERIAL) && !entry.getKey().equals(key) && actual.equals(entry.getValue()))
                throw new IOException("TV debugging identity belongs to another pairing");
            if (!known && entry.getKey().startsWith(HOST) && host.equals(entry.getValue()))
                throw new IOException("Previously saved address belongs to another pairing");
            if (!known && entry.getKey().startsWith("serial-") && !entry.getKey().equals("serial-" + host)
                    && !(retiring != null && entry.getKey().equals("serial-" + records.getString(HOST + retiring, "")))
                    && actual.equals(entry.getValue()))
                throw new IOException("Legacy debugging identity has a different saved address");
        }
        if (!known && (records.contains("serial-" + host) || records.contains("port-" + host))
                && !actual.equals(records.getString("serial-" + host, "")))
            throw new IOException("Previously saved TV debugging identity changed");
    }

    static synchronized void confirm(SharedPreferences records, String pin, String host, int port, String actual)
            throws IOException {
        confirm(records, pin, host, port, actual, null);
    }

    static synchronized void afterPairing(SharedPreferences records, String previous, String pin) throws IOException {
        if (previous == null || previous.equals(pin) || !has(records, previous) || has(records, pin)) return;
        if (!records.edit().putString(PREVIOUS + pin, previous).commit())
            throw new IOException("Could not save the selected TV for installation repair");
    }

    static synchronized List<String> serialOwners(SharedPreferences records, String actual) {
        List<String> owners = new ArrayList<>();
        for (Map.Entry<String, ?> entry : records.getAll().entrySet())
            if (entry.getKey().startsWith(SERIAL) && actual.equals(entry.getValue()))
                owners.add(entry.getKey().substring(SERIAL.length()));
        return owners;
    }

    static synchronized void repair(SharedPreferences records, String pin, String host, int port, String actual,
            String previousPin, Set<String> savedPairings) throws IOException {
        if (!savedPairings.contains(pin)) throw new IOException("Selected TV is no longer paired");
        if (has(records, pin)) {
            confirm(records, pin, host, port, actual);
            return;
        }
        String previous = AndroidPackageUpdate.INSTANCE.obsoleteInstallation(serialOwners(records, actual),
                savedPairings, records.getString(PREVIOUS + pin, null));
        if (previous == null || !previous.equals(previousPin)) throw new IOException("TV installation record does not identify one obsolete pairing");
        confirm(records, pin, host, port, actual, previous);
    }

    private static void confirm(SharedPreferences records, String pin, String host, int port, String actual,
            String retiring) throws IOException {
        if (port <= 0 || port > 65535) throw new IOException("Invalid paired TV port");
        verify(records, pin, host, actual, retiring);
        if (actual.equals(records.getString(SERIAL + pin, null)) && host.equals(records.getString(HOST + pin, null))
                && records.getInt(PORT + pin, 0) == port) return;
        SharedPreferences.Editor editor = records.edit().remove(PREVIOUS + pin);
        if (retiring != null) {
            String previousHost = records.getString(HOST + retiring, null);
            editor.remove(SERIAL + retiring).remove(HOST + retiring).remove(PORT + retiring);
            if (previousHost != null && actual.equals(records.getString("serial-" + previousHost, null)))
                editor.remove("serial-" + previousHost).remove("port-" + previousHost);
            if (actual.equals(records.getString("serial-" + host, null)))
                editor.remove("serial-" + host).remove("port-" + host);
        }
        if (!editor.putString(SERIAL + pin, actual).putString(HOST + pin, host).putInt(PORT + pin, port).commit())
            throw new IOException("Could not save paired TV debugging identity");
    }
}
