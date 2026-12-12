package tv.miqat.installer;

import android.content.SharedPreferences;
import java.io.IOException;
import java.util.Map;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import tv.miqat.companion.core.AndroidPackageUpdate;

final class PairedDebuggingRecords {
    private static final String SERIAL = "paired-serial-";
    private static final String HOST = "paired-host-";
    private static final String PORT = "paired-port-";
    private static final String PREVIOUS = "repair-pairing-";
    record PreviousInstallation(String pairingPin, String legacyHost, Integer legacyPort) {
        String storedHost(SharedPreferences records) {
            return pairingPin == null ? legacyHost : records.getString(HOST + pairingPin, null);
        }
    }

    private PairedDebuggingRecords() {}

    static synchronized void remember(SharedPreferences records, String host, int port, String serial) {
        records.edit().putInt("port-" + host, port).putString("serial-" + host, serial).apply();
    }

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

    private static void verify(SharedPreferences records, String pin, String host, String actual, PreviousInstallation retiring)
            throws IOException {
        if (pin == null || !pin.matches("[0-9a-f]{64}") || host == null || host.isEmpty())
            throw new IOException("Invalid paired TV connection");
        if (!validSerial(actual))
            throw new IOException("TV debugging identity unavailable");
        String key = SERIAL + pin;
        String retiringPin = retiring == null ? null : retiring.pairingPin();
        String previousHost = retiring == null ? null : retiring.storedHost(records);
        boolean known = has(records, pin);
        Map<String, ?> stored = records.getAll();
        boolean currentLegacy = actual.equals(stored.get("serial-" + host));
        if (known && !actual.equals(records.getString(key, ""))) throw new IOException("Paired TV debugging identity changed");
        for (Map.Entry<String, ?> entry : stored.entrySet()) {
            if (retiringPin != null && (entry.getKey().equals(SERIAL + retiringPin) || entry.getKey().equals(HOST + retiringPin))) continue;
            if (entry.getKey().startsWith(SERIAL) && !entry.getKey().equals(key) && actual.equals(entry.getValue()))
                throw new IOException("TV debugging identity belongs to another pairing");
            if (!known && entry.getKey().startsWith(HOST) && host.equals(entry.getValue()))
                throw new IOException("Previously saved address belongs to another pairing");
            if (!known && !currentLegacy && entry.getKey().startsWith("serial-")
                    && !(previousHost != null && entry.getKey().equals("serial-" + previousHost))
                    && actual.equals(entry.getValue()))
                throw new IOException("Legacy debugging identity has a different saved address");
        }
        if (!known && (records.contains("serial-" + host) || records.contains("port-" + host))
                && !currentLegacy)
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

    static synchronized PreviousInstallation previousInstallation(SharedPreferences records, String pin, String host,
            String actual) throws IOException {
        if (has(records, pin)) {
            verify(records, pin, host, actual);
            return null;
        }
        Map<String, ?> stored = records.getAll();
        List<String> owners = new ArrayList<>();
        List<String> legacyHosts = new ArrayList<>();
        Set<String> pairedHosts = new HashSet<>();
        for (Map.Entry<String, ?> entry : stored.entrySet()) {
            if (entry.getKey().startsWith(SERIAL) && actual.equals(entry.getValue()))
                owners.add(entry.getKey().substring(SERIAL.length()));
            if (entry.getKey().startsWith("serial-") && actual.equals(entry.getValue()))
                legacyHosts.add(entry.getKey().substring("serial-".length()));
            if (entry.getKey().startsWith(HOST) && entry.getValue() instanceof String pairedHost)
                pairedHosts.add(pairedHost);
        }
        if (owners.size() > 1) throw new IOException("More than one saved TV has this debugging identity");
        if (owners.size() == 1) return new PreviousInstallation(owners.get(0), null, null);
        String legacyHost = AndroidPackageUpdate.INSTANCE.movedLegacyInstallation(legacyHosts, pairedHosts, host);
        if (legacyHost == null) {
            verify(records, pin, host, actual);
            return null;
        }
        Object port = stored.get("port-" + legacyHost);
        if (port != null && (!(port instanceof Integer number) || number <= 0 || number > 65535))
            throw new IOException("Invalid legacy TV debugging port");
        PreviousInstallation previous = new PreviousInstallation(null, legacyHost, (Integer)port);
        verify(records, pin, host, actual, previous);
        return previous;
    }

    static synchronized void repair(SharedPreferences records, String pin, String host, int port, String actual,
            PreviousInstallation expected, Set<String> savedPairings) throws IOException {
        if (!savedPairings.contains(pin)) throw new IOException("Selected TV is no longer paired");
        if (has(records, pin)) {
            if (actual.equals(records.getString(SERIAL + pin, null)) && host.equals(records.getString(HOST + pin, null))
                    && port == records.getInt(PORT + pin, 0)) return;
            throw new IOException("Selected TV installation changed during verification");
        }
        PreviousInstallation previous = previousInstallation(records, pin, host, actual);
        if (!expected.equals(previous)) throw new IOException("TV installation record changed during verification");
        String owner = previous.pairingPin();
        if (owner != null && AndroidPackageUpdate.INSTANCE.obsoleteInstallation(java.util.Collections.singletonList(owner),
                savedPairings, records.getString(PREVIOUS + pin, null)) == null)
            throw new IOException("TV installation record does not identify one obsolete pairing");
        confirm(records, pin, host, port, actual, previous);
    }

    private static void confirm(SharedPreferences records, String pin, String host, int port, String actual,
            PreviousInstallation retiring) throws IOException {
        if (port <= 0 || port > 65535) throw new IOException("Invalid paired TV port");
        verify(records, pin, host, actual, retiring);
        Map<String, ?> stored = records.getAll();
        boolean clearCurrent = actual.equals(stored.get("serial-" + host));
        if (!clearCurrent && actual.equals(stored.get(SERIAL + pin)) && host.equals(stored.get(HOST + pin))
                && Integer.valueOf(port).equals(stored.get(PORT + pin))) return;
        SharedPreferences.Editor editor = records.edit().remove(PREVIOUS + pin);
        if (retiring != null && retiring.pairingPin() != null) {
            String previousPin = retiring.pairingPin();
            editor.remove(SERIAL + previousPin).remove(HOST + previousPin).remove(PORT + previousPin);
        }
        if (retiring != null && retiring.legacyHost() != null) {
            String source = retiring.legacyHost();
            if (!actual.equals(stored.get("serial-" + source))
                    || !java.util.Objects.equals(retiring.legacyPort(), stored.get("port-" + source)))
                throw new IOException("Legacy installation changed during verification");
            editor.remove("serial-" + source).remove("port-" + source);
        }
        if (clearCurrent) editor.remove("serial-" + host).remove("port-" + host);
        if (!editor.putString(SERIAL + pin, actual).putString(HOST + pin, host).putInt(PORT + pin, port).commit())
            throw new IOException("Could not save paired TV debugging identity");
    }
}
