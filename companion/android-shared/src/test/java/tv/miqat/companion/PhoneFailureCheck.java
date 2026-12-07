package tv.miqat.companion;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.UnknownHostException;
import java.util.Arrays;

public final class PhoneFailureCheck {
    public static void main(String[] args) {
        UnknownHostException dns = new UnknownHostException("private-test-host.example");
        IOException failure = new IOException("private-test-response", dns);
        failure.addSuppressed(new NumberFormatException("private-test-settings"));
        failure.setStackTrace(new StackTraceElement[] {
                new StackTraceElement("PhoneSource", "parse", "PhoneSource.java", 21),
                new StackTraceElement("PhoneCaller", "load", "PhoneCaller.java", 57),
        });

        PhoneFailure safe = PhoneFailure.redact(failure);
        if (safe.getCause() != null || safe.getSuppressed().length != 0
                || !Arrays.equals(failure.getStackTrace(), safe.getStackTrace()))
            throw new AssertionError("Safe diagnostics must retain only the original frames");
        StringWriter output = new StringWriter();
        safe.printStackTrace(new PrintWriter(output));
        String trace = output.toString();
        if (!trace.startsWith(IOException.class.getName()) || !trace.contains("PhoneSource.parse(PhoneSource.java:21)")
                || !trace.contains("PhoneCaller.load(PhoneCaller.java:57)") || trace.contains("private-test-"))
            throw new AssertionError("Safe diagnostics must show the source type and frames without payloads");

        if (!PhoneFailure.dnsSuffix(dns).equals(": DNS lookup failed")
                || !PhoneFailure.dnsSuffix(failure).equals(PhoneFailure.dnsSuffix(dns))
                || !PhoneFailure.dnsSuffix(safe).isEmpty())
            throw new AssertionError("Explain DNS failure without passing a raw network exception to Android Log");
        IOException first = new IOException();
        IOException second = new IOException(first);
        first.initCause(second);
        if (!PhoneFailure.dnsSuffix(first).isEmpty())
            throw new AssertionError("A cyclic unrelated failure must not prevent reporting");
        System.out.println("PASS: phone failure diagnostics keep source types, frames and the fixed DNS reason without input");
    }
}
