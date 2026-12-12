package tv.miqat.installer;

import android.content.SharedPreferences;
import java.io.IOException;
import java.util.Map;
import java.util.HashMap;
import java.util.Set;
import tv.miqat.companion.core.AndroidPackageUpdate;

final class PairedDebuggingRecords {
    private static final String SERIAL = "paired-serial-";
    private static final String HOST = "paired-host-";
    private static final String PORT = "paired-port-";
    private static final String PREVIOUS = "repair-pairing-";
    record PreviousInstallation(String pairingPin, String host, Integer port) {
        static final PreviousInstallation NEW_BINDING = new PreviousInstallation(null, null, null);
        String legacyHost() { return pairingPin == null ? host : null; }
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

    static synchronized void confirm(SharedPreferences records, String pin, String host, int port, String actual)
            throws IOException {
        if (previousInstallation(records, pin, host, actual) != null)
            throw new IOException("The installation needs a protected pairing comparison");
        writeBinding(records, pin, host, port, actual, null);
    }

    static synchronized void afterPairing(SharedPreferences records, String previous, String pin) throws IOException {
        if (previous == null || previous.equals(pin) || !has(records, previous) || has(records, pin)) return;
        if (!records.edit().putString(PREVIOUS + pin, previous).commit())
            throw new IOException("Could not save the selected TV for installation repair");
    }

    static synchronized PreviousInstallation previousInstallation(SharedPreferences records, String pin, String host,
            String actual) throws IOException {
        if (pin == null || !pin.matches("[0-9a-f]{64}") || host == null || host.isEmpty() || !validSerial(actual))
            throw new IOException("Invalid paired TV installation identity");
        Map<String, ?> stored = records.getAll();
        AndroidPackageUpdate.Records installations = new AndroidPackageUpdate.Records(entries(stored, SERIAL),
                entries(stored, HOST), entries(stored, "serial-"), stored.containsKey("port-" + host),
                records.getString(PREVIOUS + pin, null));
        AndroidPackageUpdate.Source source = AndroidPackageUpdate.INSTANCE.installationSource(installations, pin, host, actual);
        if (source == AndroidPackageUpdate.Source.Current.INSTANCE) return null;
        if (source instanceof AndroidPackageUpdate.Source.Pairing pairing)
            return pinnedSource(stored, pairing.getPin());
        if (source == AndroidPackageUpdate.Source.NewBinding.INSTANCE)
            return PreviousInstallation.NEW_BINDING;
        if (source instanceof AndroidPackageUpdate.Source.Legacy legacy) return legacySource(stored, legacy.getHost());
        throw new IOException("TV installation records conflict with the selected pairing");
    }

    private static PreviousInstallation pinnedSource(Map<String, ?> stored, String owner) throws IOException {
        Object host = stored.get(HOST + owner), port = stored.get(PORT + owner);
        if (!(host instanceof String address) || address.isEmpty() || !(port instanceof Integer number) || number <= 0 || number > 65535)
            throw new IOException("Incomplete paired TV installation");
        return new PreviousInstallation(owner, address, number);
    }

    private static Map<String, String> entries(Map<String, ?> stored, String prefix) throws IOException {
        Map<String, String> values = new HashMap<>();
        for (Map.Entry<String, ?> entry : stored.entrySet()) {
            if (!entry.getKey().startsWith(prefix)) continue;
            if (!(entry.getValue() instanceof String value)) throw new IOException("Invalid stored TV installation record");
            values.put(entry.getKey().substring(prefix.length()), value);
        }
        return values;
    }

    private static PreviousInstallation legacySource(Map<String, ?> stored, String host) throws IOException {
        Object port = stored.get("port-" + host);
        if (port != null && (!(port instanceof Integer number) || number <= 0 || number > 65535))
            throw new IOException("Invalid legacy TV debugging port");
        return new PreviousInstallation(null, host, (Integer)port);
    }

    static synchronized void repair(SharedPreferences records, String pin, String host, int port, String actual,
            PreviousInstallation expected, Set<String> savedPairings) throws IOException {
        if (!savedPairings.contains(pin)) throw new IOException("Selected TV is no longer paired");
        if (!pin.equals(expected.pairingPin()) && actual.equals(records.getString(SERIAL + pin, null)) && host.equals(records.getString(HOST + pin, null))
                && port == records.getInt(PORT + pin, 0)) return;
        PreviousInstallation previous = previousInstallation(records, pin, host, actual);
        if (!expected.equals(previous)) throw new IOException("TV installation record changed during verification");
        String retired = AndroidPackageUpdate.INSTANCE.retiredPredecessor(previous.pairingPin(), pin, savedPairings);
        writeBinding(records, pin, host, port, actual, retired);
    }

    static synchronized void confirmCurrent(SharedPreferences records, String pin, String host, int port, String actual,
            PreviousInstallation expected) throws IOException {
        if (!(expected.equals(PreviousInstallation.NEW_BINDING) || pin.equals(expected.pairingPin()) || host.equals(expected.legacyHost()))
                || !expected.equals(previousInstallation(records, pin, host, actual)))
            throw new IOException("The installation needs pairing repair");
        writeBinding(records, pin, host, port, actual, null);
    }

    private static void writeBinding(SharedPreferences records, String pin, String host, int port, String actual,
            String selectedPredecessor) throws IOException {
        if (port <= 0 || port > 65535) throw new IOException("Invalid paired TV port");
        Map<String, ?> stored = records.getAll();
        if (actual.equals(stored.get(SERIAL + pin)) && host.equals(stored.get(HOST + pin))
                && Integer.valueOf(port).equals(stored.get(PORT + pin))) return;
        SharedPreferences.Editor editor = records.edit().remove(PREVIOUS + pin);
        if (selectedPredecessor != null)
            editor.remove(SERIAL + selectedPredecessor).remove(HOST + selectedPredecessor).remove(PORT + selectedPredecessor);
        if (!editor.putString(SERIAL + pin, actual).putString(HOST + pin, host).putInt(PORT + pin, port).commit())
            throw new IOException("Could not save paired TV debugging identity");
    }
}
