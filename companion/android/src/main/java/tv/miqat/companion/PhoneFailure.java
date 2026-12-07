package tv.miqat.companion;

import java.net.UnknownHostException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

final class PhoneFailure extends Exception {
    private static final long serialVersionUID = 1L;

    private PhoneFailure(Throwable error) {
        super(error.getClass().getName(), null, false, true);
        setStackTrace(error.getStackTrace());
    }

    static PhoneFailure redact(Throwable error) {
        return new PhoneFailure(error);
    }

    static String dnsSuffix(Throwable error) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable cause = error; cause != null && seen.add(cause); cause = cause.getCause()) {
            if (cause instanceof UnknownHostException) return ": DNS lookup failed";
        }
        return "";
    }

    @Override public String toString() {
        return getMessage();
    }
}
