package tv.miqat.installer;

import android.content.SharedPreferences;
import java.io.IOException;
import java.util.Map;

final class PairedDebuggingRecords {
    private static final String SERIAL = "paired-serial-";
    private static final String HOST = "paired-host-";
    private static final String PORT = "paired-port-";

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
        if (pin == null || !pin.matches("[0-9a-f]{64}") || host == null || host.isEmpty())
            throw new IOException("Invalid paired TV connection");
        if (!validSerial(actual))
            throw new IOException("TV debugging identity unavailable");
        String key = SERIAL + pin;
        boolean known = has(records, pin);
        if (known && !actual.equals(records.getString(key, ""))) throw new IOException("Paired TV debugging identity changed");
        for (Map.Entry<String, ?> entry : records.getAll().entrySet()) {
            if (entry.getKey().startsWith(SERIAL) && !entry.getKey().equals(key) && actual.equals(entry.getValue()))
                throw new IOException("TV debugging identity belongs to another pairing");
            if (!known && entry.getKey().startsWith(HOST) && host.equals(entry.getValue()))
                throw new IOException("Previously saved address belongs to another pairing");
            if (!known && entry.getKey().startsWith("serial-") && !entry.getKey().equals("serial-" + host)
                    && actual.equals(entry.getValue()))
                throw new IOException("Legacy debugging identity has a different saved address");
        }
        if (!known && (records.contains("serial-" + host) || records.contains("port-" + host))
                && !actual.equals(records.getString("serial-" + host, "")))
            throw new IOException("Previously saved TV debugging identity changed");
    }

    static synchronized void confirm(SharedPreferences records, String pin, String host, int port, String actual)
            throws IOException {
        if (port <= 0 || port > 65535) throw new IOException("Invalid paired TV port");
        verify(records, pin, host, actual);
        if (actual.equals(records.getString(SERIAL + pin, null)) && host.equals(records.getString(HOST + pin, null))
                && records.getInt(PORT + pin, 0) == port) return;
        if (!records.edit().putString(SERIAL + pin, actual).putString(HOST + pin, host).putInt(PORT + pin, port).commit())
            throw new IOException("Could not save paired TV debugging identity");
    }
}
